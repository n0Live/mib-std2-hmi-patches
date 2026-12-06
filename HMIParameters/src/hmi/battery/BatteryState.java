package hmi.battery;
import hmi.parameters.ReadingHold;
/** Thread-safe snapshot. No GUI work on DSI callback threads. */
public final class BatteryState {
    private static float voltage;
    private static long updated;
    private static boolean valid, available;
    public static synchronized void value(float v, int validity, long now) {
        voltage = v;
        updated = now;
        valid = validity == 1 && !Float.isNaN(v) && !Float.isInfinite(v) && v >= 0 && v <= 30;
    }

    public static synchronized void availability(boolean enabled) {
        available = enabled;
    }

    public static synchronized int hundredths(long now) {
        return available && valid && now >= updated && now - updated < ReadingHold.DURATION_MS
                ? Math.round(voltage * 100) : -1;
    }

    static synchronized double heldHundredths(ReadingHold hold, long now) {
        return hold.value(0, available && valid ? Math.round(voltage * 100) : Double.NaN, updated, now);
    }

    public static String text(int v) {
        if (v < 0)
            return "- - -";
        return String.valueOf(v / 100) + "." + (v % 100 < 10 ? "0" : "") + (v % 100);
    }

    private BatteryState() {
    }
}
