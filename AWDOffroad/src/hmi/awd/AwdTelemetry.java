package hmi.awd;

import java.io.File;
import java.io.IOException;
import java.util.Hashtable;
import java.util.Vector;
import hmi.patches.log.PatchLogger;

/** Reads the receiver's alternating RAM snapshots off the HMI thread. */
final class AwdTelemetry implements Runnable {
    private static final long HEARTBEAT_LIMIT_MS = 2000;
    private static final File SLOT_0 = new File("/tmp/awd-state-0.json");
    private static final File SLOT_1 = new File("/tmp/awd-state-1.json");
    private static boolean started;
    private static volatile Reading reading;
    private static volatile AttitudeSample grade=AttitudeSample.MISSING, roll=AttitudeSample.MISSING;
    private static String lastGradeSource, lastRollSource;
    private static boolean lastHeld, lastRollHeld;
    private static final StringBuffer sourceChanges = new StringBuffer();

    static synchronized void start() {
        if (started) return;
        Thread thread = new Thread(new AwdTelemetry(), "AWD-snapshots");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
        started = true;
    }

    static Reading current() { return reading; }
    static AttitudeSample grade(long now) { return grade.visible(now); }
    static AttitudeSample roll(long now) { return roll.visible(now); }

    static synchronized void displaySources(long now, String grade, boolean held, String roll, boolean rollHeld) {
        if (grade.equals(lastGradeSource) && roll.equals(lastRollSource) && held==lastHeld && rollHeld==lastRollHeld)
            return;
        lastGradeSource=grade;
        lastRollSource=roll;
        lastHeld=held;
        lastRollHeld=rollHeld;
        if (sourceChanges.length()>4096) sourceChanges.setLength(0);
        sourceChanges.append(now).append(" grade=").append(grade).append(" held=").append(held)
                .append(" roll=").append(roll).append(" roll_held=").append(rollHeld).append('\n');
    }

    static synchronized String takeSourceChanges() {
        if (sourceChanges.length()==0) return null;
        String rows=sourceChanges.toString();
        sourceChanges.setLength(0);
        return rows;
    }

    public void run() {
        Heartbeat heartbeat = new Heartbeat();
        boolean debug = PatchLogger.isDebug();
        DiagnosticFiles diagnostics = debug ? new DiagnosticFiles(new File("/tmp")) : null;
        DiagnosticFiles timingFiles = debug ? new DiagnosticFiles(new File("/tmp")) : null;
        HmiTiming.enable(debug);
        long lastTiming = 0;
        while (true) {
            Snapshot snapshot = newer(read(SLOT_0), read(SLOT_1));
            long now = System.currentTimeMillis();
            reading = heartbeat.accept(snapshot, now);
            updateAttitude(reading,now);
            if (debug) {
                if (now < lastTiming || now - lastTiming >= 2000) {
                    try { logTiming(timingFiles,now,snapshot,reading); }
                    catch (IOException unavailable) { /* Keep consuming snapshots. */ }
                    lastTiming = now;
                }
                String changes = takeSourceChanges();
                if (changes != null) {
                    try { diagnostics.appendLog("attitude", changes); }
                    catch (IOException unavailable) { /* Diagnostics must not interrupt snapshot updates. */ }
                }
            }
            try { Thread.sleep(125); }
            catch (InterruptedException stop) {
                HmiTiming.enable(false);
                reading=null;
                grade=roll=AttitudeSample.MISSING;
                return;
            }
        }
    }

    private static void logTiming(DiagnosticFiles files,long now,Snapshot s,Reading reading) throws IOException {
        long[] hmi=HmiTiming.read();
        long idle=hmi[0]>=0 && now>=hmi[0] ? now-hmi[0] : -1;
        double speed=reading==null ? Double.NaN : reading.value(reading.snapshot.speed,0,now);
        Channel moving=s==null ? null : s.movingGrade;
        String nativeState=s==null ? "" : ",\"j5_pid\":"+s.pid+",\"j5_started_ms\":"+s.started
                +",\"j5_ms\":"+s.published+",\"j5_seq\":"+s.sequence+",\"j5_running\":"+s.running;
        long gradeAge=moving==null || !moving.fresh ? -1 : moving.age;
        String nativeGrade=moving==null ? "" : ",\"j5_grade_count\":"+moving.observation
                +",\"j5_grade_age_ms\":"+gradeAge;
        String row="{\"wall_ms\":"+now+nativeState+nativeGrade
                +",\"speed_kmh\":"+(Double.isNaN(speed) ? "null" : Double.toString(speed))
                +",\"hmi_idle_ms\":"+idle+",\"hmi_max_gap_ms\":"+hmi[1]+",\"hmi_ticks\":"+hmi[2]
                +",\"hmi_j5_fresh\":"+hmi[3]+",\"hmi_j5_updates\":"+hmi[4]
                +",\"hmi_text_changes\":"+hmi[5]+"}\n";
        files.appendLog("timing",row);
    }

    private static void updateAttitude(Reading reading,long now) {
        double direct=reading==null ? Double.NaN : reading.grade(now);
        if (reading!=null && reading.stationary && !Double.isNaN(reading.estimatedGrade(now)))
            grade=grade.accept(reading.estimatedGrade(now),reading.estimateTime(),"esp_stopped",now);
        else if (!Double.isNaN(direct)) grade=grade.accept(direct,reading.gradeTime(),"motor16",now);
        else if (reading!=null) grade=grade.accept(reading.estimatedGrade(now),reading.estimateTime(),
                reading.snapshot.movingGrade==null ? "esp" : "esp_j5",now);
        else grade=grade.visible(now);

        if (reading!=null) roll=roll.accept(reading.estimatedRoll(now),reading.rollTime(),"esp",now);
        else roll=roll.visible(now);
    }

    private static Snapshot read(File file) {
        try {
            return new Snapshot(new String(DiagnosticFiles.read(file, 8192), "UTF-8"));
        } catch (IOException incomplete) {
            return null;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    static Snapshot newer(Snapshot a, Snapshot b) {
        return a == null || (b != null && b.after(a)) ? b : a;
    }

    static final class Heartbeat {
        private Snapshot last;
        private long lastPoll;
        private long changedAt;
        private boolean confirmed;
        private final RoadGrade terrain = new RoadGrade();
        private final SpeedHistory speeds = new SpeedHistory();
        private final RollEstimate roll = new RollEstimate();

        Reading accept(Snapshot next, long now) {
            if (now < lastPoll) {
                last = null;
                confirmed = false;
            }
            lastPoll = now;
            if (next != null && (last == null || next.after(last)
                    || (!next.sameInstance(last) && now-changedAt > HEARTBEAT_LIMIT_MS))) {
                boolean sameInstance = last != null && next.sameInstance(last);
                next.anchor(sameInstance ? last : null, now);
                if (!sameInstance || !next.running) {
                    terrain.clear();
                    speeds.clear();
                    roll.clear();
                }
                if (next.running) {
                    speeds.observe(next);
                    roll.observe(next, sameInstance ? last : null, speeds, now);
                    terrain.observe(next, speeds, now);
                }
                confirmed = sameInstance && next.sequence > last.sequence;
                last = next;
                changedAt = now;
            }
            if (!confirmed || !last.running || now - changedAt > HEARTBEAT_LIMIT_MS) return null;
            return new Reading(last, changedAt, terrain.result, terrain.at, terrain.stationary);
        }
    }

    static final class Reading {
        private final Snapshot snapshot;
        private final long changedAt;
        private final double estimate;
        private final long estimateAt;
        final boolean stationary;

        Reading(Snapshot snapshot, long changedAt, double estimate, long estimateAt,boolean stationary) {
            this.snapshot = snapshot;
            this.changedAt = changedAt;
            this.estimate = estimate;
            this.estimateAt = estimateAt;
            this.stationary = stationary;
        }

        double value(Channel channel, int field, long now) {
            long elapsed = now - changedAt;
            if (elapsed < 0 || elapsed > HEARTBEAT_LIMIT_MS || channel == null || !channel.fresh
                    || !channel.usable(now)) return Double.NaN;
            return channel.values[field];
        }

        double wheel(int wheel, long now) {
            // The wheel calculation is only valid while its calibration remains fresh.
            Channel parameters = snapshot.parameters;
            if (parameters == null || !parameters.usable(now)) return Double.NaN;
            return value(snapshot.wheels, wheel, now);
        }
        double clutch(long now) { return value(snapshot.clutch, 0, now); }
        double grade(long now) { return retained(snapshot.slope, now, 500); }
        double estimatedGrade(long now) {
            return now >= estimateAt && now-estimateAt <= 500 && live(now) ? estimate : Double.NaN;
        }
        double lastClutch(long now) { return retained(snapshot.clutch, now, 12000); }

        double estimatedRoll(long now) {
            if (!live(now) || now<snapshot.rollAt || now-snapshot.rollAt>500) return Double.NaN;
            double grade = grade(now);
            if (Double.isNaN(grade)) grade = estimatedGrade(now);
            double tangent = Double.isNaN(grade) ? 0 : grade/100;
            double sine = snapshot.bankGravity * Math.sqrt(1+tangent*tangent);
            return Math.abs(sine)<=1 ? Math.asin(sine)*180/Math.PI : Double.NaN;
        }

        private boolean live(long now) { return now >= changedAt && now-changedAt <= HEARTBEAT_LIMIT_MS; }

        private double retained(Channel channel, long now, int limit) {
            if (!live(now) || channel == null || now < channel.sampledAt || now-channel.sampledAt > limit)
                return Double.NaN;
            return channel.values[0];
        }

        double wheelReference(long now) {
            return snapshot.goodSpeed && !Double.isNaN(value(snapshot.speed,0,now))
                    ? snapshot.wheelReference : Double.NaN;
        }
        long wheelTime() { return sampleTime(snapshot.wheels); }
        long clutchTime() { return sampleTime(snapshot.clutch); }
        long gradeTime() { return sampleTime(snapshot.slope); }
        long rollTime() { return snapshot.rollAt; }
        long estimateTime() { return estimateAt; }

        private static long sampleTime(Channel channel) { return channel == null ? 0 : channel.sampledAt; }
    }

    static final class Snapshot {
        final long started, published, sequence, pid;
        final boolean running;
        final Channel clutch, wheels, slope, parameters, speed, longitudinal, movingGrade;
        final boolean goodSpeed, quiet;
        final int direction;
        final double lateralG, yawDegPerSec;
        double bankGravity = Double.NaN;
        long rollAt;
        double wheelReference = Double.NaN;

        Snapshot(String json) {
            Json parser = new Json(json);
            Hashtable root = (Hashtable) parser.value(0);
            parser.space();
            if (parser.at != json.length() || number(root.get("schema")) != 1)
                throw new IllegalArgumentException("invalid snapshot");
            started = nonnegative(root.get("started_monotonic_ms"));
            published = nonnegative(root.get("published_monotonic_ms"));
            sequence = nonnegative(root.get("sequence"));
            pid = nonnegative(root.get("pid"));
            running = ((Boolean)root.get("running")).booleanValue();
            if (published < started) throw new IllegalArgumentException("invalid producer time");
            clutch = channel(root, "allrad", "nominal_command_percent", 1, 0, 100);
            wheels = channel(root, "wheels", "speed_kmh", 4, 0, 330);
            slope = channel(root, "slope", "grade_percent", 1, -101.6, 101.6);
            parameters = channel(root, "parameters", "", 0, 0, 0);
            speed = channel(root, "esp", "vehicle_speed_kmh", 1, 0, 330);
            longitudinal = channel(root, "esp_inertial", "longitudinal_mps2", 1, -16, 16);
            movingGrade = channel(root,"moving_grade","sine_ppm",1,-719999,719999);
            Hashtable imu = (Hashtable)root.get("esp_inertial");
            lateralG = imu!=null && number(imu.get("lateral_quality_raw"))==0
                    ? number(imu.get("lateral_g")) : Double.NaN;
            yawDegPerSec = signedYaw(imu);
            Hashtable wheelMap = (Hashtable)root.get("wheels");
            Object directions = wheelMap == null ? null : wheelMap.get("direction_raw");
            direction = rearDirection(directions);
            Hashtable esp = (Hashtable)root.get("esp");
            goodSpeed = esp != null && number(esp.get("speed_quality_raw")) == 0;
            quiet = goodSpeed && Boolean.FALSE.equals(esp.get("abs_braking"))
                    && Boolean.FALSE.equals(esp.get("asr_request")) && Boolean.FALSE.equals(esp.get("msr_request"))
                    && Boolean.FALSE.equals(esp.get("eds_intervention")) && Boolean.FALSE.equals(esp.get("esp_intervention"))
                    && Boolean.FALSE.equals(esp.get("ebv_intervention"));
            restoreHeld(clutch, (Hashtable) root.get("allrad"), "last_nominal_command_percent", 0, 100);
            restoreHeld(slope, (Hashtable) root.get("slope"), "last_grade_percent", -101.6, 101.6);
        }

        private static double signedYaw(Hashtable imu) {
            if (imu==null || number(imu.get("yaw_quality_raw"))!=0) return Double.NaN;
            double magnitude=number(imu.get("yaw_rate_magnitude_deg_s"));
            double sign=number(imu.get("yaw_sign_raw"));
            if (!(magnitude>=0 && magnitude<=163.82) || !(sign==0 || sign==1)) return Double.NaN;
            return sign==1 ? -magnitude : magnitude;
        }

        private static int rearDirection(Object raw) {
            if (!(raw instanceof Vector) || ((Vector)raw).size()!=4) return 0;
            Vector d=(Vector)raw;
            double left=number(d.elementAt(2)), right=number(d.elementAt(3));
            if (left!=right) return 0;
            return left==0 ? 1 : left==1 ? -1 : 0;
        }

        private void restoreHeld(Channel channel, Hashtable map, String field, double min, double max) {
            if (!running || channel == null || channel.fresh || !Boolean.TRUE.equals(map.get("seen"))) return;
            double value = number(map.get(field));
            if (value >= min && value <= max) channel.values[0] = value;
        }

        boolean after(Snapshot other) {
            if (started != other.started) return started > other.started;
            if (published != other.published) return published > other.published;
            return sequence > other.sequence;
        }

        boolean sameInstance(Snapshot other) { return pid == other.pid && started == other.started; }

        void anchor(Snapshot previous, long now) {
            anchor(clutch, previous == null ? null : previous.clutch, now);
            anchor(wheels, previous == null ? null : previous.wheels, now);
            anchor(slope, previous == null ? null : previous.slope, now);
            anchor(parameters, previous == null ? null : previous.parameters, now);
            anchor(speed, previous == null ? null : previous.speed, now);
            anchor(longitudinal, previous == null ? null : previous.longitudinal, now);
            anchor(movingGrade, previous == null ? null : previous.movingGrade, now);
        }

        private void anchor(Channel current, Channel previous, long now) {
            if (current == null) return;
            // Repeated snapshots of one CAN observation must not extend the hold.
            current.sampledAt = previous != null && previous.observation == current.observation
                    ? previous.sampledAt : now - current.age;
        }
    }

    /** Match the average pulse speed to ESP at the midpoint of its own interval. */
    private static final class SpeedHistory {
        final long[] ticks = new long[12];
        final double[] values = new double[12];
        int count, head;
        long wheel = -1, midpoint = -1;

        void clear() { count = head = 0; wheel = midpoint = -1; }

        void observe(Snapshot s) {
            if (s.wheels != null && s.wheels.tick >= 0 && s.wheels.tick != wheel) {
                long dt = s.wheels.tick-wheel;
                midpoint = wheel >= 0 && dt >= 150 && dt <= 250 ? wheel+dt/2 : -1;
                wheel = s.wheels.tick;
            }
            Channel speed = s.speed;
            if (!s.goodSpeed || speed == null || !speed.fresh || speed.tick < 0 || Double.isNaN(speed.values[0])) {
                count = head = 0;
                return;
            }
            if (count==0 || ticks[(head+11)%12] != speed.tick) {
                ticks[head] = speed.tick;
                values[head] = speed.values[0];
                head = (head+1)%12;
                if (count<12) count++;
            }
            s.wheelReference = interpolate(midpoint);
        }

        double interpolate(long t) {
            for (int i=1; i<count; i++) {
                int hi = (head+12-i)%12, lo = (hi+11)%12;
                long a=ticks[lo], b=ticks[hi];
                if (a<=t && t<=b && b>a && b-a<=300 && t-a<=175 && b-t<=175)
                    return values[lo]+(values[hi]-values[lo])*(t-a)/(b-a);
            }
            return Double.NaN;
        }

        boolean stoppedBefore(long t) {
            long newer=t;
            for (int i=1; i<=count; i++) {
                int index=(head+12-i)%12;
                long tick=ticks[index];
                if (tick>t) continue;
                if (values[index]!=0 || newer-tick>300) return false;
                if (t-tick>=400) return true;
                newer=tick;
            }
            return false;
        }
    }

    /** Lateral specific force minus the acceleration of the turn, in g. */
    private static final class RollEstimate {
        // Median ESP_02 lateral reading on the Kodiaq's relatively level park capture.
        static final double LEVEL_G = -0.01;
        double gravity = Double.NaN;
        long tick = -1, sampledAt;

        void clear() { gravity=Double.NaN; tick=-1; }

        void observe(Snapshot s, Snapshot previous, SpeedHistory speeds, long now) {
            if (!usable(s,now)) {
                clear();
                return;
            }
            // If ESP_02 arrived ahead of ESP_21, the next snapshot may bracket it.
            if (previous!=null && usable(previous,now)) sample(previous,speeds,now);
            sample(s,speeds,now);
            s.bankGravity=gravity;
            s.rollAt=sampledAt;
        }

        private boolean usable(Snapshot s,long now) {
            return s.quiet && s.speed!=null && s.speed.usable(now) && s.longitudinal!=null
                    && s.longitudinal.usable(now) && s.longitudinal.tick>=0
                    && (s.speed.values[0]==0 || (s.direction!=0 && s.wheels!=null && s.wheels.usable(now)))
                    && Math.abs(s.lateralG)<=1.27 && !Double.isNaN(s.yawDegPerSec);
        }

        private void sample(Snapshot s,SpeedHistory speeds,long now) {
            Channel imu=s.longitudinal;
            if (imu.tick<=tick) return;
            double kmh=speeds.interpolate(imu.tick);
            if (Double.isNaN(kmh)) return;
            int dir=s.wheels!=null && s.wheels.usable(now)
                    && Math.abs(s.wheels.tick-imu.tick)<=250 ? s.direction : 0;
            if (kmh>0 && dir==0) { clear(); return; }
            double turnG=(dir*kmh/3.6)*(s.yawDegPerSec*Math.PI/180)/9.80665;
            double residual=s.lateralG-LEVEL_G-turnG;
            if (Math.abs(residual)>1) { clear(); return; }
            long dt=imu.tick-tick;
            if (tick<0 || dt>500) gravity=residual;
            else gravity+=(residual-gravity)*dt/(400.0+dt);
            tick=imu.tick;
            sampledAt=imu.sampledAt;
        }
    }

    /** Integrate longitudinal specific force and subtract the signed change of
     * speed over the same interval. Both channels use the M30 millisecond clock. */
    private static final class RoadGrade {
        final long[] ticks = new long[20];
        final double[] accel = new double[20], velocity = new double[20];
        int count, direction;
        long at;
        double result = Double.NaN;
        Channel pending;
        int pendingDir;
        boolean stationary;
        long stationaryTick;

        void clear() { count=0; direction=0; pending=null; result=Double.NaN; stationary=false; }

        void observe(Snapshot s, SpeedHistory speeds, long now) {
            Channel imu=s.longitudinal;
            if (!s.quiet || imu==null || s.speed==null || !s.speed.usable(now)
                    || (imu.fresh && Double.isNaN(imu.values[0]))) {
                clear();
                return;
            }
            // At a confirmed stop the kinematic term is zero. A fresh force sample can
            // lead the latest speed frame without waiting for another interpolation bracket.
            if (s.speed.values[0]==0 && imu.usable(now) && Math.abs(imu.tick-s.speed.tick)<=250
                    && speeds.stoppedBefore(Math.min(imu.tick,s.speed.tick))) {
                observeStopped(imu);
                return;
            }
            if (stationary) clear();
            if (s.movingGrade!=null) {
                result=s.movingGrade.usable(now) ? percent(s.movingGrade.values[0]/1000000) : Double.NaN;
                at=s.movingGrade.sampledAt;
                return;
            }
            if (pending!=null && pending.usable(now)) append(pending,pendingDir,speeds);
            pending=null;
            if (!imu.usable(now) || imu.tick<0) return;
            int dir=s.wheels!=null && s.wheels.usable(now) ? s.direction : 0;
            if (imu.tick > s.speed.tick) {
                pending=imu;
                pendingDir=dir;
            } else append(imu,dir,speeds);
        }

        void observeStopped(Channel imu) {
            if (stationary && imu.tick==stationaryTick) return;
            double sine=imu.values[0]/9.80665;
            if (!(Math.abs(sine)<0.72)) { clear(); return; }
            double percent=percent(sine);
            long dt=imu.tick-stationaryTick;
            if (!stationary || dt<=0 || dt>500) {
                clear();
                result=percent;
            } else result+=(percent-result)*dt/(1600.0+dt);
            stationary=true;
            stationaryTick=imu.tick;
            at=imu.sampledAt;
        }

        void append(Channel imu, int dir, SpeedHistory speeds) {
            long t=imu.tick;
            if (count>0 && ticks[count-1]==t) return;
            double v=speeds.interpolate(t);
            if (Double.isNaN(v)) return;
            if (v>0 && dir==0) { clear(); return; }
            if ((direction!=0 && dir!=0 && direction!=dir) ||
                    (count>0 && (t<=ticks[count-1] || t-ticks[count-1]>400))) clear();
            if (dir!=0) direction=dir;
            int skip=0;
            while (skip<count && (t-ticks[skip]>1200 || count-skip==ticks.length)) skip++;
            if (skip>0) {
                count-=skip;
                System.arraycopy(ticks,skip,ticks,0,count);
                System.arraycopy(accel,skip,accel,0,count);
                System.arraycopy(velocity,skip,velocity,0,count);
            }
            ticks[count]=t; accel[count]=imu.values[0]; velocity[count++]=dir*v/3.6;
            long duration=t-ticks[0];
            // At a confirmed standstill a shorter IMU window suffices after a gap.
            if (duration<750 && !(duration>=150 && v==0 && velocity[0]==0 && speeds.stoppedBefore(t))) return;
            double integral=0;
            for (int i=1; i<count; i++)
                integral+=(accel[i]+accel[i-1])*0.5*(ticks[i]-ticks[i-1]);
            double sine=(integral-1000*(velocity[count-1]-velocity[0]))/(9.80665*duration);
            result=percent(sine);
            at=imu.sampledAt;
        }

        private static double percent(double sine) {
            return Math.abs(sine)<0.72 ? 100*sine/Math.sqrt(1-sine*sine) : Double.NaN;
        }
    }

    private static Channel channel(Hashtable root, String name, String field, int length,
                                   double min, double max) {
        Hashtable map = (Hashtable)root.get(name);
        return map == null ? null : new Channel(map, field, length, min, max);
    }

    private static final class Channel {
        final boolean fresh;
        final long age, ttl, observation, tick;
        long sampledAt;
        final double[] values;

        Channel(Hashtable map, String field, int length, double min, double max) {
            fresh = ((Boolean)map.get("fresh")).booleanValue();
            age = fresh || Boolean.TRUE.equals(map.get("seen")) ? nonnegative(map.get("age_ms")) : 0;
            tick = map.get("last_source_tick_raw") instanceof Long ? nonnegative(map.get("last_source_tick_raw")) : -1;
            ttl = nonnegative(map.get("ttl_ms"));
            observation = nonnegative(map.get("observations"));
            if (ttl > 60000) throw new IllegalArgumentException("invalid TTL");
            values = new double[length];
            Object raw = map.get(field);
            for (int i = 0; i < length; i++) {
                double v = number(length == 1 ? raw : ((Vector)raw).elementAt(i));
                values[i] = v >= min && v <= max ? v : Double.NaN;
            }
        }

        boolean usable(long now) {
            long ageAtRender = now - sampledAt;
            return fresh && ageAtRender >= 0 && ageAtRender <= ttl;
        }
    }

    private static double number(Object value) {
        return value instanceof Number ? ((Number)value).doubleValue() : Double.NaN;
    }

    private static long nonnegative(Object value) {
        if (!(value instanceof Long) || ((Long)value).longValue() < 0)
            throw new IllegalArgumentException("invalid snapshot counter");
        return ((Long)value).longValue();
    }

    // The producer emits ASCII keys and strings without escapes, and integer/decimal numbers.
    private static final class Json {
        private static final Object NULL = new Object();
        final String text;
        int at;

        Json(String text) { this.text = text; }

        void space() {
            while (at < text.length() && text.charAt(at) <= ' ') at++;
        }

        boolean take(char c) {
            space();
            if (at >= text.length() || text.charAt(at) != c) return false;
            at++;
            return true;
        }

        void expect(char c) {
            if (!take(c)) throw new IllegalArgumentException("expected JSON delimiter");
        }

        String string() {
            expect('"');
            int start = at;
            while (at < text.length() && text.charAt(at) != '"') {
                char c = text.charAt(at++);
                if (c < 32 || c == 92) throw new IllegalArgumentException("invalid snapshot string");
            }
            if (at == text.length()) throw new IllegalArgumentException("incomplete string");
            return text.substring(start, at++);
        }

        Object value(int depth) {
            space();
            if (at == text.length() || depth > 6) throw new IllegalArgumentException("incomplete snapshot");
            if (take('{')) {
                Hashtable map = new Hashtable();
                if (take('}')) return map;
                do {
                    String key = string();
                    expect(':');
                    if (map.put(key, value(depth+1)) != null)
                        throw new IllegalArgumentException("duplicate snapshot key");
                } while (take(','));
                expect('}');
                return map;
            }
            if (take('[')) {
                Vector array = new Vector();
                if (take(']')) return array;
                do { array.addElement(value(depth+1)); } while (take(','));
                expect(']');
                return array;
            }
            if (text.charAt(at) == '"') return string();
            if (text.startsWith("null", at)) { at += 4; return NULL; }
            if (text.startsWith("true", at)) { at += 4; return Boolean.TRUE; }
            if (text.startsWith("false", at)) { at += 5; return Boolean.FALSE; }
            int start = at;
            if (text.charAt(at) == '-') at++;
            digits();
            if (at < text.length() && text.charAt(at) == '.') {
                at++;
                digits();
                return new Double(text.substring(start, at));
            }
            return Long.valueOf(text.substring(start, at));
        }

        private void digits() {
            int start = at;
            while (at < text.length() && text.charAt(at) >= '0' && text.charAt(at) <= '9') at++;
            if (at == start) throw new IllegalArgumentException("invalid snapshot number");
        }
    }
}
