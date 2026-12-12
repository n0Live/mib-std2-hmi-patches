package hmi.battery;

import hmi.patches.log.PatchLogger;

/**
 * Freshness of one vehicle signal. A reading stays visible while the last valid sample is
 * younger than {@code hold}; invalid samples and a lost availability flag hide it only after
 * they lasted {@code grace} ms. Each change between shown and hidden is logged with its reason.
 * Callers synchronize.
 */
final class Hold {
    private static int logged;
    private static final int LOG_LIMIT = 120;

    private final String name;
    private final long hold;
    private final long grace;
    private long good;
    private long badSince;
    private long offSince;
    private long checkedAt = Long.MIN_VALUE;
    private boolean available;
    private boolean shown;
    private long hiddenAt;
    private long maxGap;

    Hold(String name, long hold, long grace) {
        this.name = name;
        this.hold = hold;
        this.grace = grace;
    }

    void sample(boolean ok, long now, String detail) {
        resetAfterClockRollback(now);
        if (ok) {
            // Samples come every 7.5-10.6 s on a P0480T unit; log only a new longest gap or an
            // unusual one, so the 120-line budget lasts a whole drive.
            long gap = good == 0 ? 0 : now - good;
            if (gap > 5000 && (gap > maxGap || gap > 12000))
                log("GAUGES GAP " + name + " ms=" + gap + (gap > maxGap ? " longest" : ""));
            if (gap > maxGap)
                maxGap = gap;
            good = now;
            badSince = 0;
        } else {
            if (badSince == 0) {
                badSince = now;
                log("GAUGES INVALID " + name + " " + detail);
            }
        }
    }

    void availability(boolean ok, long now, String detail) {
        resetAfterClockRollback(now);
        if (ok != available)
            log("GAUGES AVAILABLE " + name + " " + ok + " " + detail);
        if (ok)
            offSince = 0;
        else if (available)
            offSince = now;
        available = ok;
    }

    /**
     * Null while the reading may be shown, otherwise why it is hidden. Discard times from
     * before a rollback so the previous sample cannot reappear as the clock catches up.
     */
    String reason(long now) {
        if (resetAfterClockRollback(now))
            return "clock rollback";
        if (!available && (offSince == 0 || now - offSince >= grace))
            return "unavailable";
        if (good == 0)
            return "nodata";
        if (badSince != 0 && now - badSince >= grace)
            return "invalid";
        long age = now - good;
        if (age > hold)
            return "stale age=" + age;
        return null;
    }

    private boolean resetAfterClockRollback(long now) {
        boolean rollback = now < checkedAt;
        checkedAt = now;
        if (!rollback) return false;
        good = 0;
        badSince = 0;
        offSince = 0;
        hiddenAt = 0;
        return true;
    }

    boolean fresh(long now) {
        String why = reason(now);
        boolean ok = why == null;
        if (ok != shown) {
            if (ok)
                log("GAUGES SHOWN " + name + (hiddenAt == 0 ? "" : " hiddenMs=" + (now - hiddenAt)));
            else
                log("GAUGES HIDDEN " + name + " reason=" + why);
            hiddenAt = ok ? 0 : now;
            shown = ok;
        }
        return ok;
    }

    private static synchronized void log(String message) {
        if (!PatchLogger.isDebug() || logged >= LOG_LIMIT)
            return;
        logged++;
        PatchLogger.PARAMETERS.trace(logged == LOG_LIMIT ? message + " (log limit reached)" : message);
    }
}
