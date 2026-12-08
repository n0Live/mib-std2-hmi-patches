package hmi.awd;

/** Counts completed instrument updates. The HMI caller only touches in-memory state. */
final class HmiTiming {
    private static volatile boolean enabled;
    private static int selected;
    private static long last=-1, maxGap, ticks, fresh, samples, changes, lastSample=-1;
    private static String lastText;

    private HmiTiming() { }

    static synchronized void enable(boolean active) {
        if (active==enabled) return;
        enabled=active;
        reset();
    }

    static synchronized void selected(boolean active) {
        if (active) {
            if (selected++ == 0) reset();
        } else if (selected > 0 && --selected == 0) {
            last = -1;
        }
    }

    private static void reset() {
        last=lastSample=-1;
        maxGap=ticks=fresh=samples=changes=0;
        lastText=null;
    }

    static void note(long now,AttitudeSample pitch,String text) {
        if (enabled) record(now,pitch,text);
    }

    private static synchronized void record(long now,AttitudeSample pitch,String text) {
        if (!enabled || selected == 0) return;
        long gap=now-last;
        // Several cloned widgets can receive the same 250 ms panel update.
        if (last>=0 && gap>=0 && gap<100) return;
        if (last>=0 && gap>maxGap) maxGap=gap;
        last=now;
        ++ticks;
        long age=now-pitch.at;
        if ("esp_j5".equals(pitch.source) && age>=0 && age<=500) {
            ++fresh;
            if (pitch.at!=lastSample) {
                ++samples;
                lastSample=pitch.at;
            }
        }
        if (lastText!=null && !text.equals(lastText)) ++changes;
        lastText=text;
    }

    static synchronized long[] read() {
        return new long[] {last,maxGap,ticks,fresh,samples,changes};
    }
}
