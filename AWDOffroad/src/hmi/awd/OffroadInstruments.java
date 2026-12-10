package hmi.awd;

import de.vw.mib.graphics.Color;
import de.vw.mib.graphics.Color4b;
import de.vw.mib.graphics.Insets;
import de.vw.mib.graphics.font.FontAttribs;
import de.vw.mib.graphics.font.layout.TextLayout;
import de.vw.mib.graphics.font.spi.layout.TextLineLayout;
import de.vw.mib.view.internal.AbstractViewHandler;
import de.vw.mib.view.internal.CloneData;
import de.vw.mib.view.internal.OffroadSteering;
import de.vw.mib.view.internal.OffroadUnits;
import de.vw.mib.widgets.AbstractWidget;
import de.vw.mib.widgets.models.InstrumentsModel;
import de.vw.mib.graphics.Graphics3D;
import de.vw.mib.graphics.Rectangle;
import de.vw.mib.widgets.ListItem;
import de.vw.mib.widgets.TextArea;
import de.vw.mib.widgets.internal.ServiceManager;
import de.vw.mib.widgets.models.ListItemModel;
import de.vw.mib.widgets.models.TextAreaModel;
import de.vw.mib.widgets.models.WidgetModel;
import de.vw.mib.widgets.models.ViewModel;
import de.vw.mib.widgets.ui.TextAreaUI;
import hmi.parameters.Instrument;
import hmi.parameters.InstrumentProvider;
import hmi.parameters.ReadingHold;
import hmi.patches.log.PatchLogger;

/** Drivetrain and grade instruments for the two Off-road screens. */
public final class OffroadInstruments implements InstrumentProvider {
    private static final String MISSING = "\u2014";
    static final int[] WHEEL_X = {24, 76, 24, 76};
    static final int[] WHEEL_Y = {33, 33, 66, 66};
    static final int CLUTCH_Y = 53;
    static final int GRADE_Y = 73;
    static final int ROLL_FONT = 7;
    static final int UNIT_FONT = 6;
    static final int WHEEL_FONT = 11;
    static final int GRADE_FONT = 12;
    private static final Color MUTED = new Color(Color4b.LIGHT_GRAY);
    static final int UNIT_GRAY = 135;
    private static final Color UNIT = new Color(new Color4b(UNIT_GRAY,UNIT_GRAY,UNIT_GRAY));
    private static final Color SLIP = new Color(new Color4b(255, 71, 64));

    public Instrument[] instrumentsFor(String screen) {
        if (OFFROAD.equals(screen) || DRIVE_MODE_OFFROAD.equals(screen))
            return new Instrument[] {new Entry(false), new Entry(true)};
        return null;
    }

    static String speed(double kmh) {
        if (!(kmh >= 0 && kmh <= 999)) return MISSING;
        return Long.toString(Math.round(kmh));
    }

    static boolean differs(double wheel, double esp, boolean highlighted) {
        if (Double.isNaN(wheel) || Double.isNaN(esp)) return false;
        double threshold = Math.max(2.0, esp*0.20);
        return Math.abs(wheel-esp) >= threshold*(highlighted ? 0.75 : 1.0);
    }

    static String wheelSpeed(double kmh, int unit) {
        return unit == 0 ? speed(kmh) : unit == 1 ? speed(kmh/1.609344) : MISSING;
    }

    static String number(double value, boolean signed, char decimal) {
        if (Double.isNaN(value)) return MISSING;
        long tenths = Math.round(Math.abs(value)*10);
        String sign = tenths == 0 ? "" : value < 0 ? "\u2212" : signed ? "+" : "";
        return sign + tenths/10 + decimal + tenths%10;
    }

    static String gradeText(double value, char decimal) {
        return Double.isNaN(value) ? MISSING : number(value,true,decimal)+"%";
    }

    static String rollText(double degrees) {
        if (Double.isNaN(degrees)) return MISSING;
        long whole = Math.round(Math.abs(degrees));
        return whole==0 ? "" : (degrees<0 ? "\u2212" : "+") + whole + "\u00b0";
    }

    private static final class Entry implements Instrument.WithTemplate {
        private final boolean grade;

        Entry(boolean grade) { this.grade = grade; }

        public String id() { return grade ? "ListItem_OffroadGrade" : "ListItem_OffroadDrivetrain"; }
        public String templateId() { return "ListItem_SteeringAngle"; }

        public Display mount(CloneData data, ListItemModel template, final AbstractViewHandler owner,
                             boolean sport, boolean master) {
            ListItem list = (ListItem)data.widgets[0];
            TextAreaModel stockValue = null;
            InstrumentsModel frame = null;
            for (int i = 1; i < data.widgets.length; i++) {
                WidgetModel widget = data.widgets[i];
                if (widget instanceof TextAreaModel && ("TextLabel_Value".equals(widget.get_name())
                        || "TextArea_Value".equals(widget.get_name())
                        || "TextArea_SteeringAngle_Value".equals(widget.get_name()))) stockValue = (TextAreaModel)widget;
                if (widget instanceof InstrumentsModel) frame = (InstrumentsModel)widget;
                widget.set_visible(false);
            }
            if (stockValue == null) throw new IllegalStateException("missing instrument font");
            if (frame == null) throw new IllegalStateException("missing stock instrument frame");
            final OffroadFace.DrivetrainUI drivetrain;
            if (grade) drivetrain = null;
            else {
                AbstractWidget frameWidget = (AbstractWidget)frame;
                drivetrain = new OffroadFace.DrivetrainUI(frameWidget);
                frameWidget.setUI(drivetrain);
            }
            frame.set_alpha(255);
            frame.set_visible(!grade);
            int size = grade ? Math.min(frame.get_width(), frame.get_height())*204/254
                    : OffroadFace.drivetrainSize(frame.get_width(), frame.get_height());
            if (size <= 0) throw new IllegalStateException("invalid instrument size");
            int x = frame.get_x()+(frame.get_width()-size)/2;
            int y = frame.get_y()+(frame.get_height()-size)/2;
            final OffroadFace face = grade ? new OffroadFace(0, size, x, y) : null;
            final TextArea[] labels = new TextArea[grade ? 1 : 10];
            final boolean[] highlighted = new boolean[4];
            TextArea rollLabel = null;
            if (grade) {
                labels[0] = label(stockValue, "OffroadGrade", size, x, y, 50, GRADE_Y, 58, GRADE_FONT);
                rollLabel = label(stockValue, "OffroadRoll", size, x, y, 50, 50, 100, ROLL_FONT);
                rollLabel.set_height(size);
                rollLabel.set_y(y);
                rollLabel.setUI(new RollLabelUI(face));
            } else {
                for (int wheel = 0; wheel < 4; wheel++)
                    labels[wheel] = label(stockValue, "OffroadWheel" + wheel, size, x, y,
                            WHEEL_X[wheel], WHEEL_Y[wheel], 28, WHEEL_FONT);
                labels[4] = label(stockValue, "OffroadClutch", size, x, y, 50, CLUTCH_Y, 46, WHEEL_FONT);
                for (int wheel=0; wheel<4; wheel++) {
                    labels[5+wheel] = label(stockValue, "OffroadUnit"+wheel, size, x, y,
                            WHEEL_X[wheel], WHEEL_Y[wheel]+9, 28, UNIT_FONT);
                    labels[5+wheel].set_colorForeground(UNIT);
                }
                labels[9] = label(stockValue, "OffroadClutchUnit", size, x, y, 50, CLUTCH_Y, 14, UNIT_FONT);
                labels[9].set_alignmentHorizontal(TextAreaModel.ALIGNMENTHORIZONTAL_LEFT);
                labels[9].set_colorForeground(UNIT);
                labels[9].set_text("");
            }
            final TextArea bank = rollLabel;
            WidgetModel[] old = list.getChildren();
            int labelStart=old.length+(grade ? 4 : 0);
            WidgetModel[] all = new WidgetModel[labelStart+labels.length];
            System.arraycopy(old, 0, all, 0, old.length);
            if (grade) {
                all[old.length]=face;
                all[old.length+1]=bank;
                all[old.length+2]=new OffroadFace(OffroadFace.REFERENCE,size,x,y);
                all[old.length+3]=new OffroadFace(OffroadFace.BEZEL,size,x,y);
            }
            System.arraycopy(labels, 0, all, labelStart, labels.length);
            for (int i = old.length; i < all.length; i++) all[i].init(list.getView());
            list.setChildren(all);
            if (!master) for (int i = old.length; i < all.length; i++) all[i].activate();
            return new SelectionAware() {
                private boolean active;

                public void selected(boolean selected) {
                    if (active == selected) return;
                    AwdTelemetry.selected(selected);
                    if (grade && PatchLogger.isDebug()) HmiTiming.selected(selected);
                    active = selected;
                }

                public void update(long now, ReadingHold readings) {
                    AwdTelemetry.Reading reading = AwdTelemetry.current();
                    if (grade) {
                        AttitudeSample pitch=AwdTelemetry.grade(now);
                        AttitudeSample roll=AwdTelemetry.roll(now);
                        boolean pitchHeld=pitch.gray(now), rollHeld=roll.gray(now);
                        face.setAttitude(pitch.value,(float)roll.value);
                        set(bank,rollText(roll.value));
                        color(bank,rollHeld ? UNIT : Color.WHITE);
                        color(labels[0],pitchHeld ? UNIT : Color.WHITE);
                        String text=gradeText(pitch.value,decimal());
                        set(labels[0],text);
                        if (active && PatchLogger.isDebug()) {
                            AwdTelemetry.displaySources(now,pitch.source,pitchHeld,roll.source,rollHeld);
                            HmiTiming.note(now,pitch,text);
                        }
                    } else {
                        drivetrain.setSteering(OffroadSteering.angle(owner));
                        int unit = OffroadUnits.speedUnit();
                        String unitName = OffroadUnits.label(owner, unit);
                        double esp = reading == null ? Double.NaN : reading.wheelReference(now);
                        for (int wheel = 0; wheel < 4; wheel++) {
                            double fresh = reading == null ? Double.NaN : reading.wheel(wheel, now);
                            double value = readings.value(wheel, fresh, reading == null ? now : reading.wheelTime(), now);
                            highlighted[wheel] = differs(fresh, esp, highlighted[wheel]);
                            color(labels[wheel], highlighted[wheel] ? SLIP : Color.WHITE);
                            set(labels[wheel], wheelSpeed(value, unit));
                            set(labels[5+wheel], unitName);
                        }
                        double clutch = reading == null ? Double.NaN : reading.lastClutch(now);
                        if (reading == null) clutch = readings.missing(4, now);
                        else readings.value(4, clutch, reading.clutchTime(), now);
                        color(labels[4], reading == null || Double.isNaN(reading.clutch(now)) ? MUTED : Color.WHITE);
                        set(labels[4], number(clutch, false, decimal()));
                        placeClutchUnit(labels[4], labels[9], clutch);
                    }
                }
            };
        }
    }

    private static void placeClutchUnit(TextArea number, TextArea unit, double value) {
        TextLayout layout = Double.isNaN(value) ? null : number.getTextLayout();
        if (layout == null || !number.get_text().equals(layout.getText()) || layout.getLineCount()==0) {
            set(unit,"");
            return;
        }
        TextLineLayout line = layout.getTextLine(0);
        if (line.getGlyphCount()==0) { set(unit,""); return; }
        int last = line.getGlyphCount()-1;
        int width = line.getGlyph(last).getX() + line.getGlyph(last).getWidth() - line.getGlyph(0).getX();
        int left = number.get_x() + (number.get_width()+width)/2 + 2;
        if (unit.get_x()!=left) unit.set_x(left);
        set(unit,"%");
    }

    private static final class RollLabelUI extends TextAreaUI {
        private final OffroadFace face;
        RollLabelUI(OffroadFace face) { this.face=face; }

        protected void paintContent(Graphics3D g, ViewModel view, WidgetModel model, Rectangle clip,
                                    Rectangle bounds, float alpha, TextLayout layout, Color4b color, int x, int y) {
            if (layout==null) return;
            int size=model.get_width(), offset=face.offset();
            float scale=(float)size/OffroadFace.SIZE;
            g.pushMatrix(Graphics3D.MATRIX_VIEW);
            try {
                face.rotateHorizon(g,size);
                g.translateMatrix(Graphics3D.MATRIX_VIEW,scale*(OffroadFace.rollLabelX(offset)-OffroadFace.SIZE/2),
                        scale*(OffroadFace.rollLabelY(offset)-OffroadFace.SIZE/2),0);
                super.paintContent(g,view,model,clip,bounds,alpha,layout,color,x,y);
            } finally { g.popMatrix(Graphics3D.MATRIX_VIEW); }
        }
    }

    private static TextArea label(TextAreaModel stock, String name, int size, int x, int y,
                                  int cx, int cy, int width, int fontSize) {
        int w = width*size/100;
        int height = Math.max(12, size*18/100);
        FontAttribs font = new FontAttribs(stock.get_font());
        font.setSize(Math.max(9, size*fontSize/100));
        Color transparent = new Color(Color4b.BLACK_TRANSPARENT);
        TextArea label = new TextArea();
        label.init(false, TextAreaModel.ALIGNMENTHORIZONTAL_CENTER, TextAreaModel.ALIGNMENTVERTICAL_CENTER,
                255, true, 0, 0, 0, transparent, Color.WHITE, transparent, transparent, 0, 0, null,
                true, font, transparent, 0, false, height, false, TextAreaModel.LINEBREAKMODE_NONE,
                0, name, new Insets(), false, false, 0, MISSING, new Insets(), true, 1,
                w, x+cx*size/100-w/2, y+cy*size/100-height/2);
        label.setUI(new TextAreaUI());
        return label;
    }

    private static void set(TextArea label, String value) {
        if (!value.equals(label.get_text())) label.set_text(value);
    }

    private static void color(TextArea label, Color value) {
        if (label.get_colorForeground() != value) label.set_colorForeground(value);
    }

    private static char decimal() {
        String language = ServiceManager.configurationManager == null ? null
                : ServiceManager.configurationManager.getCurrentGuiLanguage();
        return language != null && language.startsWith("en") ? '.' : ',';
    }
}
