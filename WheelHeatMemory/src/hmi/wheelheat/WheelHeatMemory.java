package hmi.wheelheat;

import de.vw.mib.asl.framework.internal.framework.ServiceManager;
import de.vw.mib.asl.internal.car.climate.ClimateMainController;
import de.vw.mib.genericevents.ThreadSwitchingTarget;
import org.dsi.ifc.caraircondition.AirconSteeringWheelHeater;
import org.dsi.ifc.carcomfort.DSICarComfort;

public final class WheelHeatMemory implements Runnable {
    private static final int VALID = 1;
    private static final int RESET_ALL = DSICarComfort.USERPROFILECONTROL_SETDEFAULT_ALL;
    private static final int RESET_ACTIVE = DSICarComfort.USERPROFILECONTROL_SETDEFAULT_ACTIVE;
    private static final int COPY = DSICarComfort.USERPROFILECONTROL_COPYACTIVETOTARGET;
    private static final int SWITCH = DSICarComfort.USERPROFILECONTROL_SETACTIVETOTARGET;
    private static final int OPERATION_TIMEOUT = 30000;
    private static final int RESTORE_TIMEOUT = 5000;
    private static final int MANUAL_TIMEOUT = 2000;
    private static final WheelHeatStore STORE = new WheelHeatStore();
    private static final Runnable RESTORE = new WheelHeatMemory();

    private static int activeProfile;
    private static int operation;
    private static int operationProfile;
    private static int copySourceProfile;
    private static long operationDeadline;
    private static boolean switchAcknowledged;
    private static boolean switchFinished;

    private static int manualProfile;
    private static int manualStep;
    private static boolean manualHeating;
    private static long manualDeadline;

    private static ClimateMainController climate;
    private static boolean heaterValid;
    private static int restoreProfile;
    private static long restoreDeadline;
    private static boolean queued;
    private static boolean restoring;

    private WheelHeatMemory() {
    }

    public static synchronized void profileRequest(int control, int target) {
        expire();
        operation = control;
        operationProfile = control == RESET_ACTIVE ? activeProfile : target;
        if (control == COPY) {
            copySourceProfile = activeProfile;
        }
        operationDeadline = System.currentTimeMillis() + OPERATION_TIMEOUT;
        switchAcknowledged = false;
        switchFinished = false;
        manualProfile = 0;
        restoreProfile = 0;
        STORE.flush();
    }

    public static synchronized void activeUser(int profile, int validity) {
        expire();
        if (validity != VALID) {
            return;
        }
        if (activeProfile != profile) {
            activeProfile = profile;
            manualProfile = 0;
            restoreProfile = 0;
        }
        completeSwitch();
    }

    public static synchronized void profileAck(int target, boolean success, int control) {
        expire();
        if (operation == 0 || operation != control) {
            return;
        }
        if (control == SWITCH) {
            if (target == operationProfile) {
                if (success) {
                    switchAcknowledged = true;
                    completeSwitch();
                } else {
                    operation = 0;
                }
            }
            return;
        }
        if (control == COPY) {
            if (success && target == operationProfile && target > 0
                    && copySourceProfile > 0 && copySourceProfile != target) {
                STORE.copy(copySourceProfile, target);
            } else if (success && target != operationProfile) {
                WheelHeatStore.log("COPY_TARGET_MISMATCH requested=" + operationProfile
                        + " acknowledged=" + target);
            }
        } else if (success && (control == RESET_ALL || (control == RESET_ACTIVE && operationProfile > 0))) {
            STORE.reset(operationProfileForReset(control));
        }
        operation = 0;
    }

    private static int operationProfileForReset(int control) {
        return control == RESET_ALL ? 0 : operationProfile;
    }

    public static synchronized void profileProcessing(int control, boolean processing, int validity) {
        expire();
        if (operation == SWITCH && control == SWITCH && !processing && validity == VALID) {
            switchFinished = true;
            completeSwitch();
        }
    }

    private static void completeSwitch() {
        if (operation != SWITCH || !switchAcknowledged || !switchFinished
                || activeProfile <= 0 || activeProfile != operationProfile) {
            return;
        }
        operation = 0;
        if (STORE.stepFor(activeProfile) != 0) {
            restoreProfile = activeProfile;
            restoreDeadline = System.currentTimeMillis() + RESTORE_TIMEOUT;
            queueRestore();
        }
    }

    public static synchronized void manualRequest(AirconSteeringWheelHeater request) {
        expire();
        if (!restoring && activeProfile > 0 && operation == 0 && validStep(request)) {
            restoreProfile = 0;
            manualProfile = activeProfile;
            manualStep = request.heatingStep;
            manualHeating = request.heating;
            manualDeadline = System.currentTimeMillis() + MANUAL_TIMEOUT;
        }
    }

    public static synchronized void heaterUpdate(ClimateMainController controller,
            AirconSteeringWheelHeater value, int validity) {
        expire();
        climate = controller;
        heaterValid = validity == VALID && validStep(value);
        if (heaterValid && manualProfile > 0 && manualProfile == activeProfile
                && value.heatingStep == manualStep && value.heating == manualHeating) {
            int profile = manualProfile;
            manualProfile = 0;
            STORE.save(profile, manualStep);
        }
        queueRestore();
    }

    private static boolean validStep(AirconSteeringWheelHeater value) {
        return value != null && value.heatingStep >= 1 && value.heatingStep <= 3;
    }

    private static void expire() {
        long now = System.currentTimeMillis();
        if (operation != 0 && now > operationDeadline) {
            operation = 0;
        }
        if (manualProfile != 0 && now > manualDeadline) {
            manualProfile = 0;
        }
        if (restoreProfile != 0 && now > restoreDeadline) {
            restoreProfile = 0;
        }
    }

    private static void queueRestore() {
        ThreadSwitchingTarget thread = ServiceManager.aslThreadSwitch;
        if (restoreProfile > 0 && heaterValid && !queued && thread != null) {
            queued = true;
            try {
                thread.enqueue(RESTORE);
            } catch (RuntimeException e) {
                queued = false;
                WheelHeatStore.log("QUEUE_FAILED " + e);
            }
        }
    }

    public void run() {
        restore();
    }

    private static synchronized void restore() {
        queued = false;
        expire();
        if (restoreProfile <= 0 || restoreProfile != activeProfile || operation != 0
                || !heaterValid || !climate.isClimateServiceAvailable()) {
            return;
        }
        int profile = restoreProfile;
        int step = STORE.stepFor(profile);
        restoreProfile = 0;
        AirconSteeringWheelHeater current = climate.getCurrentSteeringWheelHeater();
        if (step == 0 || !validStep(current) || current.heatingStep == step) {
            return;
        }
        try {
            restoring = true;
            climate.setSteeringWheelHeaterValueOnly(step - 1);
            WheelHeatStore.log("RESTORE profile=" + profile + " step=" + step);
        } catch (RuntimeException e) {
            WheelHeatStore.log("RESTORE_FAILED " + e);
        } finally {
            restoring = false;
        }
    }
}
