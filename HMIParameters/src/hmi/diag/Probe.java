package hmi.diag;

import hmi.patches.log.PatchLogger;
import java.util.*;
import org.dsi.ifc.carvehiclestates.*;
public final class Probe implements DSICarVehicleStatesListener {
    private static Probe instance;
    private final Hashtable times = new Hashtable();
    private static boolean subscribed;

    public static synchronized void connect(DSICarVehicleStates service) {
        if (subscribed)
            return;
        try {
            if (service == null)
                throw new IllegalStateException("null service");
            if (instance == null) {
                instance = new Probe();
            }
            service.setNotification(new int[] {11, 12, 13, 14, 15, 16, 17}, instance);
            subscribed = true;
            PatchLogger.PARAMETERS.info("DSI SUBSCRIBED attributes=11,12,13,14,15,16,17 debugFile=" + PatchLogger.isDebug());
        } catch (Throwable e) {
            PatchLogger.PARAMETERS.error("DSI SUBSCRIBE_FAILED " + e);
        }
    }

    public static synchronized void debugEvent(String message) {
        PatchLogger.PARAMETERS.trace(message);
    }

    private void record(String name, Object[] args) {
        try {
            long now = System.currentTimeMillis();
            synchronized (times) {
                Long last = (Long) times.get(name);
                if (name.indexOf("ViewOption") < 0 && last != null && now >= last.longValue() && now - last.longValue() < 200)
                    return;
                times.put(name, new Long(now));
            }
            StringBuffer b = new StringBuffer(name);
            if (args != null)
                for (int i = 0; i < args.length; i++)
                    b.append(" arg").append(i).append('=').append(String.valueOf(args[i]));
            PatchLogger.PARAMETERS.trace(b.toString());
        } catch (Throwable e) {
            PatchLogger.PARAMETERS.warn("CALLBACK_ERROR " + e);
        }
    }

    public void updateOilLevelViewOption(org.dsi.ifc.global.CarViewOption a0, int a1) {
        if (PatchLogger.isDebug())
            record("updateOilLevelViewOption", new Object[] {a0, new Integer(a1)});
    }

    public void updateOilLevelData(org.dsi.ifc.carvehiclestates.OilLevelData a0, int a1) {
        if (PatchLogger.isDebug())
            record("updateOilLevelData", new Object[] {a0, new Integer(a1)});
    }

    public void updateVINViewOption(org.dsi.ifc.global.CarViewOption a0, int a1) {
        if (PatchLogger.isDebug())
            record("updateVINViewOption", new Object[] {a0, new Integer(a1)});
    }

    public void updateVINData(java.lang.String a0, int a1) { /* VIN is not needed for gauge diagnostics. */
    }

    public void updateKeyViewOption(org.dsi.ifc.global.CarViewOption a0, int a1) {
        if (PatchLogger.isDebug())
            record("updateKeyViewOption", new Object[] {a0, new Integer(a1)});
    }

    public void updateKeyData(org.dsi.ifc.carvehiclestates.KeyData a0, int a1) {
        if (PatchLogger.isDebug())
            record("updateKeyData", new Object[] {a0, new Integer(a1)});
    }

    public void updateDrvSchoolSystem(boolean a0, int a1) {
        if (PatchLogger.isDebug())
            record("updateDrvSchoolSystem", new Object[] {new Boolean(a0), new Integer(a1)});
    }

    public void updateVehicleInfoViewOptions(org.dsi.ifc.carvehiclestates.VehicleInfoViewOptions a0, int a1) {
        if (PatchLogger.isDebug())
            record("updateVehicleInfoViewOptions", new Object[] {a0, new Integer(a1)});
    }
    public void updateDynamicVehicleInfoHighFrequentViewOptions(
        org.dsi.ifc.carvehiclestates.DynamicVehicleInfoHighFrequentViewOptions a0, int a1) {
        hmi.battery.GaugeSignals.availability(2, a0 == null ? null : a0.currentTorque, a1);
        hmi.battery.GaugeSignals.availability(3, a0 == null ? null : a0.engineSpeed, a1);
        if (PatchLogger.isDebug())
            record("updateDynamicVehicleInfoHighFrequentViewOptions", new Object[] {a0, new Integer(a1)});
    }
    public void updateDynamicVehicleInfoMidFrequentViewOptions(
        org.dsi.ifc.carvehiclestates.DynamicVehicleInfoMidFrequentViewOptions a0, int a1) {
        hmi.battery.GaugeSignals.availability(1, a0 == null ? null : a0.gearboxOilTemperature, a1);
        hmi.battery.BatteryState.availability(
            a1 == 1 && a0 != null && a0.batteryVoltage != null && a0.batteryVoltage.state == 2);
        if (PatchLogger.isDebug())
            record("updateDynamicVehicleInfoMidFrequentViewOptions", new Object[] {a0, new Integer(a1)});
    }
    public void updateDynamicVehicleInfoHighFrequent(
        org.dsi.ifc.carvehiclestates.DynamicVehicleInfoHighFrequent a0, int a1) {
        hmi.battery.GaugeSignals.update(2, a0 == null ? -1 : a0.currentTorque, a1);
        hmi.battery.GaugeSignals.update(3, a0 == null ? -1 : a0.engineSpeed, a1);
        if (PatchLogger.isDebug())
            record("updateDynamicVehicleInfoHighFrequent", new Object[] {a0, new Integer(a1)});
    }
    public void updateDynamicVehicleInfoMidFrequent(
        org.dsi.ifc.carvehiclestates.DynamicVehicleInfoMidFrequent a0, int a1) {
        hmi.battery.GaugeSignals.update(1, a0 == null ? -1 : a0.gearboxOilTemperature, a1);
        hmi.battery.BatteryState.value(
            a0 == null ? Float.NaN : a0.batteryVoltage, a1, System.currentTimeMillis());
        if (PatchLogger.isDebug())
            record("updateDynamicVehicleInfoMidFrequent", new Object[] {a0, new Integer(a1)});
    }
    public void updateSemiStaticVehicleDataViewOptions(
        org.dsi.ifc.carvehiclestates.SemiStaticDataViewOptions a0, int a1) {
        if (PatchLogger.isDebug())
            record("updateSemiStaticVehicleDataViewOptions", new Object[] {a0, new Integer(a1)});
    }

    public void updateSemiStaticVehicleData(org.dsi.ifc.carvehiclestates.SemiStaticVehicleData a0, int a1) {
        if (PatchLogger.isDebug())
            record("updateSemiStaticVehicleData", new Object[] {a0, new Integer(a1)});
    }

    public void updateDynamicVehicleInfoSCR(org.dsi.ifc.carvehiclestates.DynamicVehicleInfoSCR a0, int a1) {
        if (PatchLogger.isDebug())
            record("updateDynamicVehicleInfoSCR", new Object[] {a0, new Integer(a1)});
    }

    public void asyncException(int a0, java.lang.String a1, int a2) {
        PatchLogger.PARAMETERS.error("DSI ASYNC_EXCEPTION code=" + a0 + " request=" + a2 + " " + a1);
        if (PatchLogger.isDebug())
            record("asyncException", new Object[] {new Integer(a0), a1, new Integer(a2)});
    }
}
