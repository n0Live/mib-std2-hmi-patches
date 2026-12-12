package hmi.awd;

import de.vw.mib.graphics.image.BufferImage;
import de.vw.mib.graphics.image.ImageFormat;
import hmi.parameters.Instrument;
import hmi.parameters.InstrumentProvider;
import hmi.parameters.ReadingHold;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ServiceLoader;

/** Checks the handoff between producer snapshots, the optional provider and display values. */
public final class VerifyOffroad {
    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static AwdTelemetry.Snapshot snapshot(int started, int sequence, boolean running) {
        return snapshot(started, sequence, running, sequence);
    }

    private static AwdTelemetry.Snapshot snapshot(int started, int sequence, boolean running, int observation) {
        String count = "\"observations\":" + observation + ",";
        return new AwdTelemetry.Snapshot("{\"schema\":1,\"pid\":8,\"started_monotonic_ms\":" + started
            + ",\"published_monotonic_ms\":" + (started+sequence*100) + ",\"sequence\":" + sequence
            + ",\"running\":" + running
            + ",\"allrad\":{" + count + "\"fresh\":true,\"age_ms\":30,\"ttl_ms\":1000,\"nominal_command_percent\":25.2}"
            + ",\"wheels\":{" + count + "\"fresh\":true,\"age_ms\":40,\"ttl_ms\":250,\"speed_kmh\":[34.995,null,100.26,0]}"
            + ",\"parameters\":{" + count + "\"fresh\":true,\"age_ms\":2900,\"ttl_ms\":3000}"
            + ",\"slope\":{" + count + "\"fresh\":true,\"age_ms\":0,\"ttl_ms\":3000,\"grade_percent\":-3.2}}");
    }

    private static AwdTelemetry.Snapshot motion(int step, int direction, boolean abs) {
        return motion(step,direction,abs,"");
    }

    private static AwdTelemetry.Snapshot motion(int step, int direction, boolean abs, String inertia) {
        // Speed magnitude rises at 1 m/s². The accelerometer also sees +0.5 m/s² of gravity.
        return motion(step,direction,abs,inertia,8+step*0.45,direction==1 ? -0.5 : 1.5);
    }

    private static AwdTelemetry.Snapshot motion(int step,int direction,boolean abs,String inertia,
                                               double speed,double longitudinal) {
        int tick=1000+step*125;
        String meta="\"observations\":"+step+",\"fresh\":true,\"ttl_ms\":250,\"age_ms\":0,\"last_source_tick_raw\":"+tick;
        return new AwdTelemetry.Snapshot("{\"schema\":1,\"pid\":8,\"started_monotonic_ms\":1000,"
                + "\"published_monotonic_ms\":"+tick+",\"sequence\":"+step+",\"running\":true,"
            + "\"esp\":{"+meta+",\"vehicle_speed_kmh\":"+speed+",\"speed_quality_raw\":0,"
                + "\"abs_braking\":"+abs+",\"asr_request\":false,\"msr_request\":false,\"eds_intervention\":false,"
                + "\"esp_intervention\":false,\"ebv_intervention\":false},"
                + "\"esp_inertial\":{"+meta+",\"longitudinal_mps2\":"+longitudinal+inertia+"},"
            + "\"moving_grade\":{\"observations\":"+step+",\"age_ms\":0,\"ttl_ms\":500,"
                +"\"fresh\":true,\"sine_ppm\":50986},"
                + "\"wheels\":{"+meta+",\"speed_kmh\":[null,null,null,null],"
                + "\"direction_raw\":[3,3,"+direction+","+direction+"]}}");
    }

    private static void checkBank(int direction, double yaw, double bank) {
        AwdTelemetry.Heartbeat heartbeat=new AwdTelemetry.Heartbeat();
        AwdTelemetry.Reading reading=null;
        for (int step=0;step<=10;step++) {
            double velocity=(direction==1 ? -1 : 1)*(8+step*0.45)/3.6;
            double lateral=velocity*Math.toRadians(yaw)/9.80665
                    +Math.sin(Math.toRadians(bank))*Math.sqrt(1-Math.pow(0.5/9.80665,2));
            String imu=",\"lateral_g\":"+lateral+",\"lateral_quality_raw\":0,\"yaw_quality_raw\":0,"
                    +"\"yaw_sign_raw\":"+(yaw<0?1:0)+",\"yaw_rate_magnitude_deg_s\":"+Math.abs(yaw);
            reading=heartbeat.accept(motion(step,direction,false,imu),1000+125*step);
        }
        require(Math.abs(reading.estimatedRoll(2250)-bank)<0.01,"signed turn and pitch compensation");
        require(Double.isNaN(reading.estimatedRoll(2751)),"frozen roll expires");
        String validYaw=",\"lateral_g\":0,\"lateral_quality_raw\":0,\"yaw_quality_raw\":0,"
                +"\"yaw_sign_raw\":0,\"yaw_rate_magnitude_deg_s\":12";
        reading=heartbeat.accept(motion(11,direction,true,validYaw),2375);
        require(Double.isNaN(reading.estimatedRoll(2375)),"intervention invalidates roll");
        reading=heartbeat.accept(motion(12,3,false,validYaw),2500);
        require(Double.isNaN(reading.estimatedRoll(2500)),"unknown moving direction invalidates roll");
        reading=heartbeat.accept(motion(13,direction,false),2625);
        require(Double.isNaN(reading.estimatedRoll(2625)),"older snapshots without yaw and lateral remain usable");
    }

    private static void checkCompensation(int direction) {
        AwdTelemetry.Heartbeat heartbeat=new AwdTelemetry.Heartbeat();
        AwdTelemetry.Reading reading=null;
        for (int i=0; i<=10; i++)
            reading=heartbeat.accept(motion(i,direction,false),1000+i*125);
        require(Math.abs(reading.estimatedGrade(2250)-5.105)<0.01,"signed J5 grade consumed");
        require(Double.isNaN(reading.estimatedGrade(2751)),"frozen estimate expires");
        reading=heartbeat.accept(motion(11,direction,true),2375);
        require(Double.isNaN(reading.estimatedGrade(2375)),"intervention resets window");
    }

    public static void main(String[] args) throws Exception {
        checkSlotCache();
        checkStockRim(254);
        checkStockRim(508);
        HmiTiming.enable(true);
        HmiTiming.selected(true);
        AttitudeSample j5=new AttitudeSample(1.2,1000,"esp_j5");
        HmiTiming.note(1020,j5,"+1.2%");
        HmiTiming.note(1021,j5,"+1.2%");
        HmiTiming.note(1270,j5,"+1.2%");
        HmiTiming.note(2040,new AttitudeSample(1.4,1990,"esp_j5"),"+1.4%");
        HmiTiming.note(2290,j5,"+1.4%");
        long[] timing=HmiTiming.read();
        require(timing[0]==2290 && timing[1]==770 && timing[2]==4 && timing[3]==3
                && timing[4]==2 && timing[5]==1,"timing counts stalls, de-duplicates clones and ignores held data");
        HmiTiming.selected(false);
        HmiTiming.note(4000,j5,"+1.2%");
        require(HmiTiming.read()[0] == -1 && HmiTiming.read()[2] == 4, "closed view is not a stall");
        HmiTiming.selected(true);
        HmiTiming.note(6000,j5,"+1.2%");
        require(HmiTiming.read()[1] == 0 && HmiTiming.read()[2] == 1, "new view starts a fresh timing session");
        HmiTiming.selected(false);
        HmiTiming.enable(false);
        HmiTiming.note(2500,j5,"+1.2%");
        require(HmiTiming.read()[2]==0,"timing disabled");
        AwdTelemetry.Heartbeat parked=new AwdTelemetry.Heartbeat();
        AwdTelemetry.Reading tilt=null;
        String levelBank=",\"lateral_g\":0,\"lateral_quality_raw\":0,\"yaw_quality_raw\":0,"
                +"\"yaw_sign_raw\":0,\"yaw_rate_magnitude_deg_s\":0";
        for (int i=0;i<=8;i++) {
            AwdTelemetry.Snapshot frame=motion(i,3,false,levelBank,0,i==8 ? 0.523 : 0.492);
            tilt=parked.accept(frame,1000+i*125);
        }
        require(tilt.stationary && tilt.estimatedGrade(2000)>5.0 && tilt.estimatedGrade(2000)<5.15,
                "zero speed supports a smoothed grade with unknown wheel direction");
        require(tilt.estimatedRoll(2000)==0 && OffroadInstruments.rollText(tilt.estimatedRoll(2000)).isEmpty(),
                "zero lateral acceleration at a stop shows no roll");
        require(!parked.accept(motion(9,0,false),2125).stationary,"movement leaves stationary estimator");
        checkCompensation(0);
        checkCompensation(1);
        checkBank(0,18,0);
        checkBank(0,-18,-9);
        checkBank(1,18,9);
        checkBank(1,-18,0);
        require("+6\u00b0".equals(OffroadInstruments.rollText(5.8))
                && "\u22126\u00b0".equals(OffroadInstruments.rollText(-5.8))
                && "".equals(OffroadInstruments.rollText(0))
                && "".equals(OffroadInstruments.rollText(-0.49))
                && "\u2014".equals(OffroadInstruments.rollText(Double.NaN)), "signed, zero and missing bank");
        for (int offset=-56; offset<=56; offset++) {
            int dx=OffroadFace.rollLabelX(offset)-64+12;
            float dy=Math.abs(OffroadFace.rollLabelY(offset)-64)+5;
            require(dx*dx+dy*dy<=60*60 && OffroadFace.rollLabelY(offset)+5<OffroadFace.LEVEL_LINE+offset*0.5f,
                    "bank label stays above line and inside bezel under rotation");
        }
        AwdTelemetry.displaySources(100,"esp",false,"esp",false);
        AwdTelemetry.displaySources(200,"esp",false,"esp",false);
        AwdTelemetry.displaySources(300,"motor16",true,"tad",true);
        require("100 grade=esp held=false roll=esp roll_held=false\n300 grade=motor16 held=true roll=tad roll_held=true\n"
                .equals(AwdTelemetry.takeSourceChanges()) && AwdTelemetry.takeSourceChanges()==null,
                "log only displayed source transitions");
        AttitudeSample sample=AttitudeSample.MISSING.accept(-3.2,1000,"esp",1100);
        require(sample.visible(5999)==sample && !sample.gray(5999), "normal color for five seconds");
        require(sample.gray(6000) && sample.visible(60999)==sample, "gray hold through 59.999 seconds");
        require(sample.accept(-3.2,1000,"esp",60000)==sample
                && sample.visible(61000)==AttitudeSample.MISSING, "duplicate sample cannot prolong hold");
        require(sample.accept(-4,60000,"esp",60005).value==-4 && !sample.accept(-4,60000,"esp",60005).gray(60005),
                "fresh sample restores white immediately");
        require(OffroadFace.ease(0)==0 && OffroadFace.ease(1)==1 && OffroadFace.ease(0.25f)<0.25f
                && OffroadFace.ease(0.75f)>0.75f,"horizon easing at each end");
        InstrumentProvider provider = ServiceLoader.load(InstrumentProvider.class).iterator().next();
        require(provider instanceof OffroadInstruments, "off-road provider on classpath");
        require(provider.instrumentsFor(InstrumentProvider.SPORT) == null, "provider does not add Sport gauges");
        Instrument[] entries = provider.instrumentsFor(InstrumentProvider.OFFROAD);
        Instrument[] popup = provider.instrumentsFor(InstrumentProvider.DRIVE_MODE_OFFROAD);
        require(entries.length == 2 && !entries[0].id().equals(entries[1].id()), "two unique list entries");
        require(popup.length == 2 && popup[0].id().equals(entries[0].id())
                && popup[1].id().equals(entries[1].id()), "same entries in DriveMode");
        require(((Instrument.WithTemplate)entries[0]).templateId().equals("ListItem_SteeringAngle")
                && ((Instrument.WithTemplate)entries[1]).templateId().equals("ListItem_SteeringAngle"), "stock frames");
        require("62".equals(OffroadInstruments.wheelSpeed(100,1)), "mph conversion precedes rounding");
        require(OffroadInstruments.differs(12.1,10,false) && OffroadInstruments.differs(7.9,10,false)
                && !OffroadInstruments.differs(1,0,false) && !OffroadInstruments.differs(98,100,false)
                && OffroadInstruments.differs(11.6,10,true) && !OffroadInstruments.differs(11.6,10,false)
                && !OffroadInstruments.differs(Double.NaN,0,true) && !OffroadInstruments.differs(15,Double.NaN,true),
                "independent bidirectional wheel warning with hysteresis");
        require(OffroadFace.gradeOffset(0.8)>=3 && OffroadFace.gradeOffset(-0.8)<=-3, "sub-percent sensitivity");

        AwdTelemetry.Heartbeat heartbeat = new AwdTelemetry.Heartbeat();
        require(heartbeat.accept(snapshot(500, 1, true), 1000) == null, "first snapshot requires a heartbeat");
        AwdTelemetry.Reading reading = heartbeat.accept(snapshot(500, 2, true), 1100);
        require("35".equals(OffroadInstruments.speed(reading.wheel(0, 1150))), "integer rounding");
        require("100".equals(OffroadInstruments.speed(reading.wheel(2, 1150))), "three-digit wheel");
        require("0".equals(OffroadInstruments.speed(reading.wheel(3, 1150))), "zero remains zero");
        require(Double.isNaN(reading.wheel(1, 1150)), "missing wheel independent of others");
        require(Double.isNaN(reading.wheel(0, 1201)), "calibration age limits wheel speed");
        require("25,2".equals(OffroadInstruments.number(reading.clutch(1150), false, ',')), "centred clutch number");
        require("\u22123,2%".equals(OffroadInstruments.gradeText(reading.grade(1150), ',')), "signed grade");
        require(Double.isNaN(reading.clutch(2100)), "clutch own TTL");
        require(heartbeat.accept(snapshot(500, 1, true), 3201) == null, "older slot cannot renew frozen heartbeat");
        require(heartbeat.accept(snapshot(1000, 1, true), 3300) == null, "receiver restart requires a heartbeat");
        require(heartbeat.accept(snapshot(1000, 2, true), 3400) != null, "new producer advances");
        require(heartbeat.accept(snapshot(1000, 3, false), 3500) == null, "stopped receiver clears readings");
        require(heartbeat.accept(snapshot(1000, 3, true), 1000) == null, "clock rollback requires a heartbeat");

        heartbeat = new AwdTelemetry.Heartbeat();
        heartbeat.accept(snapshot(500, 1, true), 1000);
        reading = heartbeat.accept(snapshot(500, 2, true), 1100);
        ReadingHold shared = new ReadingHold();
        require(shared.value(0, reading.grade(1100), reading.gradeTime(), 1100) == -3.2, "new slope is retained");
        reading = heartbeat.accept(snapshot(500, 3, true, 2), 1250);
        require(reading.gradeTime() == 1100, "same CAN observation keeps its original age");
        require(shared.value(0, reading.grade(1250), reading.gradeTime(), 1250) == -3.2, "redraw uses retained value");
        require(shared.missing(0, 6099) == -3.2, "short blackout keeps slope");
        require(Double.isNaN(shared.missing(0, 6100)), "duplicate snapshot cannot extend hold");

        AwdTelemetry.Snapshot retained = new AwdTelemetry.Snapshot(
            "{\"schema\":1,\"pid\":9,\"started_monotonic_ms\":500,\"published_monotonic_ms\":1900,"
            + "\"sequence\":14,\"running\":true,\"allrad\":{\"seen\":true,\"fresh\":false,"
            + "\"age_ms\":1200,\"ttl_ms\":1000,\"observations\":3,\"nominal_command_percent\":null,"
            + "\"last_nominal_command_percent\":25.2}}");
        retained.anchor(null, 2000);
        reading = new AwdTelemetry.Reading(retained, 2000, Double.NaN, 0, false);
        require(Double.isNaN(reading.clutch(2000)) && reading.lastClutch(2000) == 25.2,
            "release snapshot supplies a stale clutch reading without raw CAN bytes");

        byte[] level = OffroadFace.rgba(0);
        require(OffroadFace.gradeOffset(Double.NaN)==0 && "\u2014".equals(OffroadInstruments.gradeText(Double.NaN,',')),
                "missing grade displays a level horizon and dash");
        byte[] uphill = OffroadFace.rgba(11);
        require(level[3] == 0 && uphill[(56*128+67)*4] != level[(56*128+67)*4],
                "round face and moving horizon");
        byte[] bezel=OffroadFace.rgba(OffroadFace.BEZEL);
        int bezelSize=OffroadFace.textureSize(OffroadFace.BEZEL);
        require(bezel[3]==0 && bezel[(bezelSize*bezelSize/2+bezelSize/2)*4+3]==0
                && (bezel[(bezelSize*2+bezelSize/2)*4+3]&255)>128,
                "foreground bezel covers the circumference only");
        byte[] wheel=OffroadFace.rgba(OffroadFace.WHEEL);
        int wheelSize=OffroadFace.textureSize(OffroadFace.WHEEL);
        require(wheel.length==wheelSize*wheelSize*4 && wheel[3]==0
                && (wheel[(wheelSize*wheelSize/2+wheelSize/2)*4+3]&255)==255,
                "independent wheel sprite has a transparent surround");
        int dialSize = OffroadFace.textureSize(OffroadFace.DRIVETRAIN);
        byte[] dial = OffroadFace.rgba(OffroadFace.DRIVETRAIN);
        int clutchPixels=0;
        for (int y=155; y<175; y++) for (int x=110; x<145; x++)
            if ((dial[(y*dialSize+x)*4+3]&255)>=240) clutchPixels++;
        require(dialSize == 256 && dial.length == dialSize*dialSize*4
                && dial[(40*dialSize+80)*4+3]==0 && dial[(90*dialSize+128)*4+3]==0
                && (dial[(135*dialSize+128)*4+3]&255)==128
                && clutchPixels>20,
                "transparent artwork exposes the stock dial and keeps the clutch graphic and label backing");
        System.out.println("AWDOffroad instruments: provider, rounding, heartbeat, TTL and horizon checks passed");
    }

    private static void checkStockRim(int side) {
        ByteBuffer pixels=ByteBuffer.allocateDirect(side*side*4);
        int center=side/2;
        int tick=(center*side+center+89*side/254)*4;
        int edge=(center*side+center+101*side/254)*4;
        pixels.put(tick+3,(byte)255);
        pixels.putInt(edge,0x556677bb);
        BufferImage stock=new BufferImage(side,pixels,ImageFormat.FORMAT_RGBA8,side,side,false);
        BufferImage rim=OffroadFace.rimLayer(0,stock);
        require(rim.getBuffer().get(tick+3)==0 && rim.getBuffer().getInt(edge)==0x556677bb,
                "side scale removed and native bezel color and alpha preserved");
        require((pixels.get(tick+3)&255)==255 && OffroadFace.rimLayer(0,stock)==rim
                && OffroadFace.rimLayer(0,rim)==rim,"stock buffer stays intact and the mask is reused");
    }

    private static void checkSlotCache() throws Exception {
        Path root = Files.createTempDirectory("awd-snapshot-cache-");
        Path zero = root.resolve("awd-state-0.json");
        Path one = root.resolve("awd-state-1.json");
        try {
            String first = "{\"schema\":1,\"pid\":8,\"started_monotonic_ms\":1000,"
                    + "\"published_monotonic_ms\":1000,\"sequence\":0,\"running\":true}";
            Files.write(zero,first.getBytes(StandardCharsets.UTF_8));
            SnapshotSlots slots = new SnapshotSlots(root.toFile());
            AwdTelemetry.Snapshot original = slots.read();
            require(original != null && slots.read() == original, "unchanged slot reused");
            String next = first.replace("\"sequence\":0", "\"sequence\":1");
            Files.write(one,next.getBytes(StandardCharsets.UTF_8));
            require(slots.read().sequence == 1, "newer slot selected");
            Files.write(one,"{".getBytes(StandardCharsets.UTF_8));
            require(slots.read() == original, "torn slot falls back to the other slot");
        } finally {
            Files.deleteIfExists(zero);
            Files.deleteIfExists(one);
            Files.delete(root);
        }
    }
}
