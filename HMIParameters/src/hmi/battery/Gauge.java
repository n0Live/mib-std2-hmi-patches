package hmi.battery;

import hmi.patches.log.PatchLogger;
import hmi.parameters.ReadingHold;
import java.util.Properties;
import java.io.InputStream;
import de.vw.mib.widgets.internal.ServiceManager;

final class Gauge {
    static final int GEARBOX_MIN_F = 120;
    static final int GEARBOX_MAX_F = 310;
    static final Gauge BATTERY = new Gauge("Battery", "voltage", "battery.png", 800, 1600, 0);
    static final Gauge GEARBOX = new Gauge("GearboxOil", "temperature", "gearbox-c.png", 50, 150, 1);
    static final Gauge TORQUE = new Gauge("Torque", "torque", null, 0, 600, 2);
    static final Gauge RPM = new Gauge("Rpm", "rpm", null, 0, 8000, 3);
    static final Gauge[] SPORT = {BATTERY, GEARBOX, TORQUE, RPM};
    static final Gauge[] OFFROAD = {BATTERY, GEARBOX, TORQUE};
    private static final Properties LABELS = loadLabels();

    final String name, unit, icon;
    final int min, max, index;

    private Gauge(String id, String unit, String icon, int min, int max, int index) {
        this.name = "ListItem_" + id;
        this.unit = unit;
        this.icon = icon;
        this.min = min;
        this.max = max;
        this.index = index;
    }

    private static Properties loadLabels() {
        Properties result = new Properties();
        try {
            InputStream in = Gauge.class.getResourceAsStream("/hmi/gauges/units.properties");
            if (in == null)
                throw new java.io.IOException("missing units.properties");
            try {
                result.load(in);
            } finally {
                in.close();
            }
        } catch (Exception e) {
            PatchLogger.PARAMETERS.warn("GAUGES LABELS_FAILED " + e);
        }
        return result;
    }

    String label() {
        return localized(unit, "unit." + unit);
    }

    String localized(String key, String fallback) {
        String lang = ServiceManager.configurationManager.getCurrentGuiLanguage();
        if (lang != null) {
            lang = lang.replace('-', '_');
            int split = lang.indexOf('_');
            String base = split < 0 ? lang : lang.substring(0, split);
            String label = LABELS.getProperty(lang + "." + key, LABELS.getProperty(base + "." + key));
            if (label != null)
                return label;
        }
        return LABELS.getProperty(fallback, "");
    }

    int reading(long now) {
        return index == 0 ? BatteryState.hundredths(now) : GaugeSignals.read(index, now);
    }

    int heldReading(ReadingHold hold, long now) {
        double value = index == 0 ? BatteryState.heldHundredths(hold, now) : GaugeSignals.held(index, hold, now);
        return Double.isNaN(value) ? -1 : (int) value;
    }

    int needle(int reading) {
        return reading <= 0 ? min : Math.max(min, Math.min(max, reading));
    }

    static int fahrenheit(int celsius) {
        return Math.round(celsius * 9.0f / 5.0f + 32.0f);
    }

    String icon(boolean fahrenheit) {
        return this == GEARBOX && fahrenheit ? "gearbox-f.png" : icon;
    }

    String text(int reading, boolean fahrenheit) {
        if (reading < 0)
            return "- - -";
        int shown = fahrenheit ? fahrenheit(reading) : reading;
        String value = this == BATTERY ? BatteryState.text(reading) : Integer.toString(shown);
        String decimal = localized("decimal", "unit.decimal");
        return decimal.length() == 0 ? value : value.replace('.', decimal.charAt(0));
    }
}
