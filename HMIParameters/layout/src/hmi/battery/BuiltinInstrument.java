package hmi.battery;

import de.vw.mib.view.internal.AbstractViewHandler;
import de.vw.mib.view.internal.CloneData;
import de.vw.mib.widgets.AbstractWidget;
import de.vw.mib.widgets.ListItem;
import de.vw.mib.widgets.models.*;
import hmi.parameters.Instrument;
import hmi.parameters.ReadingHold;
import hmi.patches.log.PatchLogger;

/** The built-in gauge presentation, using the same panel contract as add-ons. */
public final class BuiltinInstrument implements Instrument {
    private final Gauge spec;
    private boolean fallbackScaleReported;
    private int signalState;

    private BuiltinInstrument(Gauge spec) {
        this.spec = spec;
    }

    public static Instrument[] forScreen(boolean sport) {
        Gauge[] gauges = sport ? Gauge.SPORT : Gauge.OFFROAD;
        Instrument[] instruments = new Instrument[gauges.length];
        for (int i = 0; i < gauges.length; i++) instruments[i] = new BuiltinInstrument(gauges[i]);
        return instruments;
    }

    public String id() {
        return spec.name;
    }

    public void applySportStyle(WidgetModel[] stockItems, CloneData data) {
        SportStyle.apply(stockItems, data, spec);
    }

    public static void releaseSportStyle(CloneData data) {
        SportStyle.release(data);
    }

    public Display mount(final CloneData data, ListItemModel template,
                         final AbstractViewHandler owner, final boolean sport, boolean master) {
        ListItemModel item = (ListItemModel) data.widgets[0];
        for (int i = 1; i < data.widgets.length; i++) {
            WidgetModel widget = data.widgets[i];
            if (widget instanceof InstrumentsModel) {
                InstrumentsModel gauge = (InstrumentsModel) widget;
                configureScale(gauge, spec, template, owner, sport);
                gauge.set_valueMin(spec.min);
                gauge.set_valueMax(spec.max);
                gauge.set_warningZoneAngles(new int[] {0, 0});
                gauge.set_performEnterAnimation(false);
                ((AbstractWidget) gauge).set_easing(null);
                gauge.set_value(spec.min + 1);
                gauge.set_alpha(255);
                gauge.set_visible(true);
            } else if (widget instanceof StaticImageModel) {
                widget.set_visible(false);
            } else if (widget instanceof TextAreaModel) {
                TextAreaModel label = (TextAreaModel) widget;
                label.set_text("");
                if (isValueLabel(widget)) {
                    label.set_visible(true);
                    label.set_alpha(255);
                }
                if (isValueLabel(widget) && (!sport || spec.icon != null)) {
                    label.set_x(54);
                    label.set_width(146);
                }
            }
        }
        if (spec.icon != null)
            GaugeIcon.attach(
                (ListItem) item, spec.icon(spec == Gauge.GEARBOX && owner.hmiUsesFahrenheit()), master, data);
        if (!sport) GaugeDecoration.attachUnit(data, spec, master);
        return new Display() {
            public void update(long now, ReadingHold readings) { paint(data, owner, sport, now); }
        };
    }

    private void paint(CloneData data, AbstractViewHandler owner, boolean sport, long now) {
        int reading = spec.reading(now);
        int state = reading >= 0 ? 1 : 2;
        if (state != signalState && owner != null) {
            String label = "GAUGES " + owner.getName() + " " + spec.name;
            if (state == 1) PatchLogger.PARAMETERS.info(label + " DATA_AVAILABLE");
            else if (signalState == 1) PatchLogger.PARAMETERS.warn(label + " DATA_LOST");
            else PatchLogger.PARAMETERS.info(label + " WAITING_FOR_DATA");
            signalState = state;
        }
        boolean fahrenheit = spec == Gauge.GEARBOX && owner.hmiUsesFahrenheit();
        String unit = spec.label();
        if (!sport) GaugeDecoration.updateUnit(data, spec, unit);
        if (spec == Gauge.GEARBOX) {
            GaugeIcon.update((ListItem) data.widgets[0], spec.icon(fahrenheit));
        }
        for (int i = 1; i < data.widgets.length; i++) {
            WidgetModel widget = data.widgets[i];
            if (widget instanceof InstrumentsModel) {
                InstrumentsModel gauge = (InstrumentsModel) widget;
                int value = spec.needle(reading);
                if (spec == Gauge.GEARBOX) {
                    int min = fahrenheit ? Gauge.GEARBOX_MIN_F : spec.min;
                    int max = fahrenheit ? Gauge.GEARBOX_MAX_F : spec.max;
                    if (gauge.get_valueMin() != min) {
                        gauge.set_scaleValues(new int[] {min, max});
                        gauge.set_valueMin(min);
                        gauge.set_valueMax(max);
                    }
                    if (fahrenheit) {
                        value = reading <= spec.min ? min : Math.min(max, Gauge.fahrenheit(reading));
                    }
                }
                GaugePresentation.paintNeedle(gauge, value, spec, reading, now);
            } else if (widget instanceof TextAreaModel) {
                TextAreaModel label = (TextAreaModel) widget;
                String text = null;
                if (isValueLabel(widget)) {
                    text = GaugePresentation.text(spec, reading, fahrenheit, label, sport, now);
                } else if ("TextLabel_Unit".equals(widget.get_name())) {
                    text = spec.icon == null ? unit : "";
                }
                if (text != null && !text.equals(label.get_text()))
                    label.set_text(text);
            }
        }
    }

    void configureScale(InstrumentsModel gauge, Gauge spec, ListItemModel template,
                    AbstractViewHandler owner, boolean sport) {
        int[] angles = null;
        WidgetModel[] original = ((CloneData) template.getCloneData()).widgets;
        for (int i = 1; i < original.length; i++) {
            if (original[i] instanceof InstrumentsModel) {
                angles = endpoints(((InstrumentsModel) original[i]).get_scaleParams());
                if (angles != null)
                    break;
            }
        }
        if (angles == null)
            angles = endpoints(gauge.get_scaleParams());
        if (angles == null) {
            String field = sport ? "carSportDisplayInstrumentsPowerKWScaleParamsSkinValue"
                                 : "carMainOffroadInstrumentsOilTempCScaleParamsSkinValue";
            try {
                java.lang.reflect.Field skin = owner.getClass().getDeclaredField(field);
                skin.setAccessible(true);
                angles = endpoints((int[]) skin.get(owner));
            } catch (Exception e) {
                hmi.diag.Probe.debugEvent("GAUGES SCALE_SKIN_UNAVAILABLE " + field + " " + e);
            }
        }
        if (angles == null) {
            if (!fallbackScaleReported) {
                PatchLogger.PARAMETERS.warn("GAUGES " + owner.getName() + " using fallback scale angles");
                fallbackScaleReported = true;
            }
            angles = new int[] {225, 135};
        }
        gauge.set_scaleParams(angles);
        gauge.set_scaleValues(new int[] {spec.min, spec.max});
        // Align ticks with the exact arc used for the pointer.
        int span = (angles[1] - angles[0] + 360) % 360;
        int[] ticks = new int[9];
        int[] types = new int[ticks.length];
        for (int i = 0; i < ticks.length; i++) {
            ticks[i] = (angles[0] + i * span / (ticks.length - 1)) % 360;
            types[i] = i % 2;
        }
        gauge.set_scaleStrokeAngles(ticks);
        gauge.set_scaleStrokeTypes(types);
    }

    int[] endpoints(int[] angles) {
        if (angles == null || angles.length < 2)
            return null;
        int start = ((angles[0] % 360) + 360) % 360;
        int end = ((angles[angles.length - 1] % 360) + 360) % 360;
        return start == end ? null : new int[] {start, end};
    }

    public static boolean isValueLabel(WidgetModel widget) {
        String name = widget.get_name();
        return "TextLabel_Value".equals(name) || "TextArea_Value".equals(name);
    }
}
