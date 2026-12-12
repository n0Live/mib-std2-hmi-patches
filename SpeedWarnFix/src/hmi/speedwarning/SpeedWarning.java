package hmi.speedwarning;

import hmi.patches.log.PatchLogger;
import java.util.WeakHashMap;
import org.dsi.ifc.carkombi.BCMenueConfiguration;
import org.dsi.ifc.carkombi.DSICarKombi;

/** Restores the speed warning menu when the cluster reports it disabled. */
public final class SpeedWarning {
    private static final int MAX_ATTEMPTS = 3;
    private static final long MIN_INTERVAL_MS = 5000L;
    private static final long QUIET_INTERVAL_MS = 30000L;
    private static final WeakHashMap STATES = new WeakHashMap();
    private final int[] attempts = new int[DSICarKombi.BCMENUE_MAX_VALUES];
    private final long[] lastAttempt = new long[DSICarKombi.BCMENUE_MAX_VALUES];
    private final long[] lastDisabled = new long[DSICarKombi.BCMENUE_MAX_VALUES];

    private SpeedWarning() { }

    public static void update(Object target, DSICarKombi cluster, BCMenueConfiguration config,
                              int validity, int menu) {
        if (config == null || validity != 1) return;
        try {
            stateFor(target).restore(cluster, config, menu);
        } catch (Throwable failure) {
            PatchLogger.SPEED_WARNING.error("Cluster update failed: " + failure);
        }
    }

    private static synchronized SpeedWarning stateFor(Object target) {
        SpeedWarning state = (SpeedWarning) STATES.get(target);
        if (state == null) {
            state = new SpeedWarning();
            STATES.put(target, state);
        }
        return state;
    }

    private synchronized void restore(DSICarKombi cluster, BCMenueConfiguration config, int menu) {
        if (config.speedWarningFIS) {
            if (attempts[menu] > 0) {
                attempts[menu] = 0;
                PatchLogger.SPEED_WARNING.info("Menu " + menu + ": cluster confirmed speedWarningFIS=true");
            }
            return;
        }
        if (cluster == null) return;

        long now = System.currentTimeMillis();
        long previous = lastDisabled[menu];
        lastDisabled[menu] = now;
        if (now < previous || now - previous >= QUIET_INTERVAL_MS) attempts[menu] = 0;
        int count = attempts[menu];
        if (count > 0 && now - lastAttempt[menu] < MIN_INTERVAL_MS) return;
        if (count >= MAX_ATTEMPTS) {
            if (count == MAX_ATTEMPTS) {
                ++attempts[menu];
                PatchLogger.SPEED_WARNING.warn("Menu " + menu + ": cluster still reports speedWarningFIS=false after " + count + " requests");
            }
            return;
        }

        BCMenueConfiguration out = new BCMenueConfiguration();
        out.cruisingRange = config.cruisingRange;
        out.averageConsumption = config.averageConsumption;
        out.currentConsumption = config.currentConsumption;
        out.averageSpeed = config.averageSpeed;
        out.drivingTime = config.drivingTime;
        out.drivenDistance = config.drivenDistance;
        out.menueDisplay = config.menueDisplay;
        out.refuelVolume = config.refuelVolume;
        out.speedWarningFIS = true;
        out.coolantTemp = config.coolantTemp;
        out.secondarySpeed = config.secondarySpeed;
        out.resetTime = config.resetTime;
        out.comfortPowerConsumption = config.comfortPowerConsumption;
        out.zeroEmissionTime = config.zeroEmissionTime;
        out.zeroEmissionDistance = config.zeroEmissionDistance;
        lastAttempt[menu] = now;
        ++attempts[menu];
        PatchLogger.SPEED_WARNING.info("Menu " + menu + ": enabling speedWarningFIS, attempt " + attempts[menu]);
        cluster.setBCMenueConfig(out, menu);
    }
}
