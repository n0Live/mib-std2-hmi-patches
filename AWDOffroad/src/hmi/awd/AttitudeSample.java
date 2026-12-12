package hmi.awd;

/** One usable observation, with hold deadlines measured from its source timestamp. */
final class AttitudeSample {
    static final AttitudeSample MISSING=new AttitudeSample(Double.NaN,0,"missing");
    private static final long NORMAL_MS=5000, EXPIRES_MS=60000;
    final double value;
    final long at;
    final String source;

    AttitudeSample(double value,long at,String source) {
        this.value=value;
        this.at=at;
        this.source=source;
    }

    AttitudeSample visible(long now) {
        return now>=at && now-at<EXPIRES_MS ? this : MISSING;
    }

    boolean gray(long now) { return this!=MISSING && now-at>=NORMAL_MS; }

    AttitudeSample accept(double next,long sampledAt,String nextSource,long now) {
        if (Double.isNaN(next)) return visible(now);
        if (now<at || sampledAt>at || (sampledAt==at && !source.equals(nextSource)))
            return new AttitudeSample(next,sampledAt,nextSource);
        return visible(now);
    }
}
