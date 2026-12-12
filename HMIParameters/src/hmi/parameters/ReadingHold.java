package hmi.parameters;

import java.util.Hashtable;

/** Retains the last usable sample independently for each field of an instrument. */
public final class ReadingHold {
    public static final long DURATION_MS = 5000;
    private final Hashtable samples = new Hashtable();
    private long checkedAt = Long.MIN_VALUE;

    public double value(int field, double incoming, long sampledAt, long now) {
        if (now < checkedAt) samples.clear();
        checkedAt = now;
        Integer key = new Integer(field);
        Sample last = (Sample) samples.get(key);
        long age = now - sampledAt;
        if (!Double.isNaN(incoming) && !Double.isInfinite(incoming) && age >= 0 && age < DURATION_MS
                && (last == null || sampledAt > last.at)) {
            last = new Sample(incoming, sampledAt);
            samples.put(key, last);
        }
        if (last != null && now - last.at < DURATION_MS) return last.value;
        samples.remove(key);
        return Double.NaN;
    }

    public double missing(int field, long now) {
        return value(field, Double.NaN, now, now);
    }

    private static final class Sample {
        final double value;
        final long at;

        Sample(double value, long at) {
            this.value = value;
            this.at = at;
        }
    }
}
