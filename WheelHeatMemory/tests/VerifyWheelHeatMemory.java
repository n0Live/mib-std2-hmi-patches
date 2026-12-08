import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Queue;

import de.vw.mib.asl.ASLPropertyManager;
import de.vw.mib.asl.api.system.factoryreset.FactoryResetCallback;
import de.vw.mib.asl.framework.internal.framework.ServiceManager;
import de.vw.mib.asl.internal.car.climate.ClimateMainController;
import de.vw.mib.asl.internal.car.climate.ClimateTargetServices;
import de.vw.mib.asl.internal.car.personal.ASLTargetPersonalisation;
import de.vw.mib.asl.internal.car.personal.DriverListHMIDelegater;
import de.vw.mib.bap.array.asg.ASGArrayList;
import de.vw.mib.bap.datatypes.BAPArrayDataList;
import de.vw.mib.bap.datatypes.BAPArrayElement;
import de.vw.mib.genericevents.AbstractTarget;
import de.vw.mib.genericevents.EventGeneric;
import de.vw.mib.genericevents.ThreadSwitchingTarget;
import de.vw.mib.log4mib.Logger;
import org.dsi.ifc.caraircondition.AirconSteeringWheelHeater;
import org.dsi.ifc.caraircondition.DSICarAirCondition;
import org.dsi.ifc.carcomfort.DSICarComfort;
import sun.misc.Unsafe;

public final class VerifyWheelHeatMemory {
    private static final int A = 1;
    private static final int B = 3;
    private final Queue<Runnable> aslQueue = new ArrayDeque<>();
    private final List<AirconSteeringWheelHeater> commands = new ArrayList<>();
    private final List<Integer> profileCommands = new ArrayList<>();
    private final ClimateMainController climate;
    private final ASLTargetPersonalisation profile;
    private final Path store;

    private VerifyWheelHeatMemory(Unsafe unsafe, Path directory) throws Exception {
        store = directory.resolve("wheel-heat.properties");
        System.setProperty("hmi.wheelheat.memory.path", store.toString());
        ServiceManager.aslPropertyManager = proxy(ASLPropertyManager.class, (obj, method, args) -> null);
        ServiceManager.aslThreadSwitch = proxy(ThreadSwitchingTarget.class, (obj, method, args) -> {
            check(method.getName().equals("enqueue"), method.toString());
            aslQueue.add((Runnable) args[0]);
            return null;
        });

        DSICarAirCondition aircon = proxy(DSICarAirCondition.class, (obj, method, args) -> {
            check(method.getName().equals("setAirconSteeringWheelHeater"), method.toString());
            commands.add((AirconSteeringWheelHeater) args[0]);
            return null;
        });
        climate = (ClimateMainController) unsafe.allocateInstance(ClimateMainController.class);
        set(climate, ClimateMainController.class, "climateTarget",
                proxy(ClimateTargetServices.class, (obj, method, args) -> aircon));
        set(climate, ClimateMainController.class, "currentSteeringWheelHeater", heater(1));
        set(climate, ClimateMainController.class, "isClimateServiceAvailable", true);

        profile = (ASLTargetPersonalisation) unsafe.allocateInstance(ASLTargetPersonalisation.class);
        set(profile, AbstractTarget.class, "logger",
                proxy(Logger.class, (obj, method, args) -> Boolean.FALSE));
        set(profile, ASLTargetPersonalisation.class, "dsiCarComfort",
                proxy(DSICarComfort.class, (obj, method, args) -> {
                    check(method.getName().equals("startDoorLockingUserProfileControl"), method.toString());
                    profileCommands.add((Integer) args[0]);
                    profileCommands.add((Integer) args[1]);
                    return null;
                }));
        installProfileField(unsafe, "personalConfig");
        installProfileField(unsafe, "userProfileOnOff");
        Object reset = installProfileField(unsafe, "resetParticipant");
        set(reset, reset.getClass(), "callback",
                proxy(FactoryResetCallback.class, (obj, method, args) -> null));
        BAPArrayDataList data = proxy(BAPArrayDataList.class,
                (obj, method, args) -> new BAPArrayElement[0]);
        DriverListHMIDelegater drivers = (DriverListHMIDelegater)
                unsafe.allocateInstance(DriverListHMIDelegater.class);
        set(drivers, DriverListHMIDelegater.class, "driverProfilesList",
                proxy(ASGArrayList.class, (obj, method, args) -> data));
        set(profile, ASLTargetPersonalisation.class, "driverListHMIDelegater", drivers);
    }

    public static void main(String[] args) throws Exception {
        Field singleton = Unsafe.class.getDeclaredField("theUnsafe");
        singleton.setAccessible(true);
        Path directory = Files.createTempDirectory("wheel-heat-");
        try {
            Unsafe unsafe = (Unsafe) singleton.get(null);
            if (args.length == 0) {
                new VerifyWheelHeatMemory(unsafe, directory).verify();
                verifyCorruptStore(directory);
                System.out.println("Verified per-profile DSI confirmation, two-way restore, disk reload, "
                        + "failed operations, profile copy, and both reset paths");
            } else {
                new VerifyWheelHeatMemory(unsafe, directory.resolve("late-storage")).verifyOffline();
                System.out.println("Verified restore without storage and reconciliation after storage returns");
            }
        } finally {
            try (java.util.stream.Stream<Path> files = Files.walk(directory)) {
                Path[] paths = files.sorted(java.util.Comparator.reverseOrder()).toArray(Path[]::new);
                for (Path path : paths) {
                    Files.deleteIfExists(path);
                }
            }
        }
    }

    private void verifyOffline() throws Exception {
        active(A);
        update(3);
        select(1);
        check(!Files.exists(store), "Storage directory should still be unavailable");

        switchRequest(B);
        update(3);
        active(B);
        finishSwitch(B);
        select(2);
        commands.clear();
        switchRequest(A);
        update(3);
        active(A);
        finishSwitch(A);
        runQueued();
        assertRestored(1);
        update(1);

        active(4);
        requestCopy(B);
        profile.dsiCarComfortAcknowledgeDoorLockingUserProfileControl(B, true);
        commands.clear();
        switchRequest(B);
        active(B);
        finishSwitch(B);
        runQueued();
        assertRestored(2);
        update(2);
        requestReset("resetDriver", 2);
        profile.dsiCarComfortAcknowledgeDoorLockingUserProfileControl(0, true);
        requestCopy(5);
        profile.dsiCarComfortAcknowledgeDoorLockingUserProfileControl(5, true);

        Files.createDirectory(store.getParent());
        Properties previous = new Properties();
        previous.setProperty("1", "3");
        previous.setProperty("3", "2");
        previous.setProperty("4", "1");
        previous.setProperty("5", "2");
        try (OutputStream output = Files.newOutputStream(store)) {
            previous.store(output, null);
        }
        switchRequest(A);
        checkSaved(A, "1");
        checkSaved(B, null);
        checkSaved(4, "1");
        checkSaved(5, null);
        checkReload(A, 1);
        checkReload(B, 0);
    }

    private void verify() throws Exception {
        active(A);
        update(1);
        climate.setSteeringWheelHeaterValueOnly(1);
        check(!Files.exists(store), "Unconfirmed manual request reached storage");
        climate.updateAirconSteeringWheelHeater(heater(2), 0);
        check(!Files.exists(store), "Invalid DSI reply reached storage");
        update(2);
        select(1);
        checkSaved(A, "1");

        switchRequest(B);
        update(3);
        active(B);
        finishSwitch(B);
        check(aslQueue.isEmpty(), "An unknown profile generated a restore");
        select(2);
        checkSaved(B, "2");
        checkReload(A, 1);
        checkReload(B, 2);

        commands.clear();
        switchRequest(A);
        update(3);
        active(A);
        profile.dsiCarComfortAcknowledgeDoorLockingUserProfileControl(A, true);
        check(aslQueue.isEmpty(), "Restore was queued before the switch finished");
        profile.dsiCarComfortUpdateDoorLockingUserProfileControlProcessing(true, 4, true, 1);
        profile.dsiCarComfortUpdateDoorLockingUserProfileControlProcessing(true, 4, false, 0);
        check(aslQueue.isEmpty(), "Processing still active or invalid");
        finishProcessing();
        check(aslQueue.size() == 1, "Expected exactly one queued restore");
        runQueued();
        assertRestored(1);
        update(1);
        finishProcessing();
        check(aslQueue.isEmpty(), "Duplicate completion queued another restore");
        checkSaved(A, "1");

        commands.clear();
        switchRequest(B);
        active(B);
        finishSwitch(B);
        runQueued();
        assertRestored(2);
        update(2);

        commands.clear();
        switchRequest(A);
        active(A);
        profile.dsiCarComfortAcknowledgeDoorLockingUserProfileControl(A, false);
        finishProcessing();
        check(aslQueue.isEmpty() && commands.isEmpty(), "Rejected switch generated a command");

        requestReset("resetDriver", 2);
        checkSaved(A, "1");
        profile.dsiCarComfortAcknowledgeDoorLockingUserProfileControl(0, false);
        checkSaved(A, "1");
        requestReset("resetDriver", 2);
        profile.dsiCarComfortAcknowledgeDoorLockingUserProfileControl(0, true);
        checkSaved(A, null);
        checkSaved(B, "2");
        checkReload(A, 0);

        commands.clear();
        switchRequest(B);
        active(B);
        update(3);
        finishSwitch(B);
        check(aslQueue.size() == 1, "Expected queued restore for B");
        switchRequest(A);
        runQueued();
        check(commands.isEmpty(), "A stale restore ran after a new switch");
        active(A);
        finishSwitch(A);
        check(aslQueue.isEmpty(), "Reset profile restored an old step");

        requestReset("resetAll", 1);
        checkSaved(B, "2");
        profile.dsiCarComfortAcknowledgeDoorLockingUserProfileControl(0, true);
        checkSaved(B, null);
        checkReload(B, 0);

        verifyCopy();
    }

    private void verifyCopy() throws Exception {
        active(A);
        select(1);
        active(B);
        select(2);
        active(A);
        commands.clear();

        requestCopy(B);
        checkSaved(B, "2");
        profile.dsiCarComfortAcknowledgeDoorLockingUserProfileControl(B, false);
        checkSaved(B, "2");

        requestCopy(B);
        profile.dsiCarComfortAcknowledgeDoorLockingUserProfileControl(4, true);
        checkSaved(B, "2");
        checkSaved(4, null);

        requestCopy(B);
        active(4);
        profile.dsiCarComfortAcknowledgeDoorLockingUserProfileControl(B, true);
        checkSaved(A, "1");
        checkReload(B, 1);
        check(aslQueue.isEmpty() && commands.isEmpty(), "Copy sent a climate command");

        requestCopy(B);
        profile.dsiCarComfortAcknowledgeDoorLockingUserProfileControl(B, false);
        checkReload(B, 1);

        switchRequest(B);
        active(B);
        finishSwitch(B);
        runQueued();
        assertRestored(1);

        active(4);
        commands.clear();
        requestCopy(B);
        checkSaved(B, "1");
        profile.dsiCarComfortAcknowledgeDoorLockingUserProfileControl(B, true);
        checkSaved(B, null);
        checkReload(B, 0);
        checkSaved(A, "1");
        switchRequest(B);
        active(B);
        finishSwitch(B);
        check(aslQueue.isEmpty() && commands.isEmpty(), "Cleared profile restored a level");
    }

    private void requestCopy(int destination) throws Exception {
        EventGeneric event = new EventGeneric();
        event.setInt(1, destination);
        Method copy = ASLTargetPersonalisation.class.getDeclaredMethod("copyDriver", EventGeneric.class);
        copy.setAccessible(true);
        copy.invoke(profile, event);
        checkProfileCommand(3, destination);
    }

    private void select(int step) {
        climate.setSteeringWheelHeaterValueOnly(step - 1);
        update(step);
    }

    private void update(int step) {
        climate.updateAirconSteeringWheelHeater(heater(step), 1);
    }

    private void active(int reference) {
        profile.dsiCarComfortUpdateDoorLockingActiveUser(reference, 1);
    }

    private void switchRequest(int reference) throws Exception {
        EventGeneric event = new EventGeneric();
        event.setInt(0, reference);
        Method change = ASLTargetPersonalisation.class.getDeclaredMethod("setActiveDriver", EventGeneric.class);
        change.setAccessible(true);
        change.invoke(profile, event);
        checkProfileCommand(4, reference);
    }

    private void finishSwitch(int reference) {
        profile.dsiCarComfortAcknowledgeDoorLockingUserProfileControl(reference, true);
        finishProcessing();
    }

    private void finishProcessing() {
        profile.dsiCarComfortUpdateDoorLockingUserProfileControlProcessing(true, 4, false, 1);
    }

    private void requestReset(String name, int control) throws Exception {
        Method method = ASLTargetPersonalisation.class.getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(profile);
        checkProfileCommand(control, 0);
    }

    private void checkProfileCommand(int control, int reference) {
        check(profileCommands.size() == 2 && profileCommands.get(0) == control
                && profileCommands.get(1) == reference, "Unexpected stock profile command");
        profileCommands.clear();
    }

    private void runQueued() {
        check(aslQueue.size() == 1, "Unexpected ASL queue size");
        aslQueue.remove().run();
    }

    private void assertRestored(int step) {
        check(commands.size() == 1, "Expected exactly one restore command");
        AirconSteeringWheelHeater value = commands.get(0);
        check(value.heatingStep == step && !value.heating && !value.currentState
                && value.autoHeating && !value.adjustViaSeatHeating,
                "Restore did not preserve the original heater flags");
    }

    private void checkSaved(int reference, String expected) throws Exception {
        awaitSaved(store, reference, expected);
    }

    private static void awaitSaved(Path file, int reference, String expected) throws Exception {
        for (int attempt = 0; attempt < 100; attempt++) {
            Properties values = new Properties();
            try (InputStream input = Files.newInputStream(file)) {
                values.load(input);
                if (java.util.Objects.equals(values.getProperty(Integer.toString(reference)), expected)) return;
            } catch (java.nio.file.NoSuchFileException | IllegalArgumentException publishing) {
            }
            Thread.sleep(25);
        }
        throw new AssertionError("Profile " + reference + " did not persist " + expected);
    }

    private void checkReload(int reference, int expected) throws Exception {
        checkSaved(reference, expected == 0 ? null : Integer.toString(expected));
        Class<?> type = Class.forName("hmi.wheelheat.WheelHeatStore");
        Constructor<?> constructor = type.getDeclaredConstructor();
        constructor.setAccessible(true);
        Method stepFor = type.getDeclaredMethod("stepFor", int.class);
        stepFor.setAccessible(true);
        check(((Integer) stepFor.invoke(constructor.newInstance(), reference)) == expected,
                "Reloaded profile value is incorrect");
    }

    private static void verifyCorruptStore(Path directory) throws Exception {
        Path file = directory.resolve("damaged.properties");
        Path backup = directory.resolve("damaged.properties.bak");
        byte[] malformed = "1=\\u0XYZ\n".getBytes("US-ASCII");
        Files.write(file, malformed);
        Files.write(backup, "3=1\n".getBytes("US-ASCII"));
        System.setProperty("hmi.wheelheat.memory.path", file.toString());
        Class<?> type = Class.forName("hmi.wheelheat.WheelHeatStore");
        Constructor<?> create = type.getDeclaredConstructor();
        create.setAccessible(true);
        Method save = type.getDeclaredMethod("save", int.class, int.class);
        save.setAccessible(true);
        save.invoke(create.newInstance(), 1, 2);
        awaitSaved(file, 1, "2");
        awaitSaved(file, 3, "1");
        check(java.util.Arrays.equals(malformed, Files.readAllBytes(directory.resolve("damaged.properties.corrupt"))),
                "Malformed original was not preserved");
    }

    private Object installProfileField(Unsafe unsafe, String name) throws Exception {
        Field field = ASLTargetPersonalisation.class.getDeclaredField(name);
        field.setAccessible(true);
        Object value = unsafe.allocateInstance(field.getType());
        field.set(profile, value);
        return value;
    }

    private static AirconSteeringWheelHeater heater(int step) {
        return new AirconSteeringWheelHeater(false, false, true, false, step);
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(VerifyWheelHeatMemory.class.getClassLoader(),
                new Class<?>[] {type}, handler));
    }

    private static void set(Object object, Class<?> owner, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
