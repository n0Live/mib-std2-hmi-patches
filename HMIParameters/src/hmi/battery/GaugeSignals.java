package hmi.battery;

import org.dsi.ifc.global.CarViewOption;
import hmi.parameters.ReadingHold;

public final class GaugeSignals {
    private static final int[] values = new int[4];
    private static final long[] updated = new long[4];
    private static final boolean[] available = new boolean[4];

    private GaugeSignals() {
    }

    public static synchronized void update(int index, int value, int validity) {
        updated[index] =
            validity == 1 && value >= 0 && (index != 1 || value <= 180) ? System.currentTimeMillis() : 0;
        values[index] = value;
    }

    public static synchronized void availability(int index, CarViewOption option, int validity) {
        available[index] = validity == 1 && option != null && option.state == 2;
    }

    // DSI callbacks update the sample; the UI reads it on its timer thread.
    static synchronized int read(int index, long now) {
        long age = now - updated[index];
        return available[index] && updated[index] != 0 && age >= 0 && age < ReadingHold.DURATION_MS
                ? values[index] : -1;
    }

    static synchronized double held(int index, ReadingHold hold, long now) {
        return hold.value(0, available[index] && updated[index] != 0 ? values[index] : Double.NaN,
                updated[index], now);
    }
}
