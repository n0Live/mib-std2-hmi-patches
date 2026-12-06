package hmi.battery;

import de.vw.mib.configuration.ConfigurationManager;
import de.vw.mib.graphics.Color;
import de.vw.mib.graphics.Graphics3D;
import de.vw.mib.graphics.Insets;
import de.vw.mib.graphics.drawable.DrawableManager;
import de.vw.mib.graphics.drawable.image.ImageDrawable;
import de.vw.mib.graphics.font.FontAttribs;
import de.vw.mib.graphics.image.BufferImage;
import de.vw.mib.graphics.image.Image;
import de.vw.mib.widgets.models.InstrumentsModel;
import de.vw.mib.widgets.models.StaticImageModel;
import de.vw.mib.widgets.models.TextAreaModel;
import de.vw.mib.log4mib.internal.EmptyLoggerFactory;
import de.vw.mib.datapool.ModelDatapool;
import de.vw.mib.view.internal.AbstractViewHandler;
import de.vw.mib.view.internal.AbstractWithServicesViewHandler;
import de.vw.mib.view.internal.CloneData;
import de.vw.mib.view.internal.ViewHandlerServices;
import de.vw.mib.widgets.FlowList;
import de.vw.mib.widgets.ListItem;
import de.vw.mib.widgets.TextArea;
import de.vw.mib.widgets.controller.DefaultFlowListController;
import de.vw.mib.widgets.interfaces.WidgetCloneFactory;
import de.vw.mib.widgets.internal.ServiceManager;
import de.vw.mib.widgets.models.FlowListModel;
import de.vw.mib.widgets.models.ListItemModel;
import de.vw.mib.widgets.models.WidgetModel;
import hmi.parameters.Instrument;
import hmi.parameters.InstrumentPanel;
import hmi.parameters.InstrumentProvider;
import hmi.parameters.ReadingHold;
import java.awt.image.BufferedImage;
import java.lang.reflect.*;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.Vector;
import java.util.jar.JarFile;
import javax.imageio.ImageIO;
import org.dsi.ifc.global.CarViewOption;

public final class VerifyGaugeLayout {
    private static BufferImage currentIcon;
    private static int drawCount;
    private static int primaryFuel;

    private static Object proxy(Class<?> type, InvocationHandler handler) {
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler);
    }

    private static void check(boolean ok, String description) {
        if (!ok) throw new AssertionError(description);
    }

    public static void main(String[] args) throws Exception {
        String providerCheck = args.length > 1 ? args[1] : "";
        checkProviders(providerCheck);
        if ("with-providers".equals(providerCheck)) return;
        checkReadingHold();
        Path selections = Files.createTempFile("hmi-gauges-", ".properties");
        System.setProperty("hmi.parameters.selection.path", selections.toString());
        selections.toFile().deleteOnExit();
        ServiceManager.loggerFactory = new EmptyLoggerFactory();
        de.vw.mib.animation.internal.ServiceManager.loggerFactory = ServiceManager.loggerFactory;
        ServiceManager.configurationManager = (ConfigurationManager) proxy(ConfigurationManager.class,
                (p,m,a) -> {
                    if (m.getName().equals("getPrimaryFuelType")) return primaryFuel;
                    return m.getName().equals("getCurrentGuiLanguage") ? "en" : false;
                });
        try (JarFile jar = new JarFile(args[0])) {
            for (String filename : new String[]{"battery.png", "gearbox-c.png", "gearbox-f.png"}) {
                BufferedImage image = ImageIO.read(jar.getInputStream(jar.getJarEntry("hmi/gauges/" + filename)));
                ByteBuffer buffer = IconPixels.buffer(filename);
                check(buffer.isDirect() && buffer.remaining() == 54 * 54 * 4, "RGBA buffer");
                for (int y = 0; y < 54; y++) {
                    for (int x = 0; x < 54; x++) {
                        int argb = image.getRGB(x, y);
                        check(buffer.getInt() == ((argb << 8) | (argb >>> 24)), filename);
                    }
                }
            }
        }

        CloneData torque = gauge(Gauge.TORQUE);
        ListItem torqueList = (ListItem) torque.widgets[0];
        TextArea torqueValue = (TextArea) torque.widgets[1];
        GaugeDecoration.attachUnit(torque, Gauge.TORQUE, true);
        check(torqueList.getChildCount() == 2, "missing separate unit");
        TextArea torqueUnit = (TextArea) torqueList.getChild(1);
        check(torqueUnit.isPaintable(), "invisible unit");
        check(torqueUnit.get_y() >= torqueValue.get_y() + torqueValue.get_height(), "unit overlaps value");
        paintTorque(torque);
        check("212".equals(torqueValue.get_text()), "unexpected inline unit: " + torqueValue.get_text());
        check(Gauge.TORQUE.label().equals(torqueUnit.get_text()), "incorrect separate unit");

        ImageDrawable drawable = (ImageDrawable) proxy(ImageDrawable.class, (p,m,a) -> {
            if (m.getName().equals("setImage")) currentIcon = (BufferImage) a[0];
            if (m.getName().equals("draw")) drawCount++;
            return null;
        });
        DrawableManager manager = (DrawableManager) proxy(DrawableManager.class,
                (p,m,a) -> m.getName().equals("createImageDrawable") ? drawable : null);
        Graphics3D graphics = (Graphics3D) proxy(Graphics3D.class,
                (p,m,a) -> m.getName().equals("getDrawableManager") ? manager : null);

        CloneData gearbox = gauge(Gauge.GEARBOX);
        ListItem gearboxList = (ListItem) gearbox.widgets[0];
        TextArea gearboxValue = (TextArea) gearbox.widgets[1];
        gearboxValue.set_x(20);
        gearboxValue.set_alignmentHorizontal(TextAreaModel.ALIGNMENTHORIZONTAL_LEFT);
        gearboxValue.set_padding(new Insets(2, 6, 3, 0));
        GaugeDecoration.attachUnit(gearbox, Gauge.GEARBOX, true);
        check(gearboxValue.get_x() * 2 + gearboxValue.get_width() == gearboxList.get_width(),
                "gearbox label centered within the gauge");
        check(gearboxValue.get_alignmentHorizontal() == TextAreaModel.ALIGNMENTHORIZONTAL_CENTER,
                "gearbox text centered inside the label");
        check(gearboxValue.get_padding().left == gearboxValue.get_padding().right,
                "gearbox horizontal padding is balanced");
        check(gearboxList.getChildCount() == 1, "gearbox must not get a text unit");
        GaugeIcon.attach(gearboxList, "gearbox-c.png", true, gearbox);
        GaugeIcon icon = (GaugeIcon) gearboxList.getChild(1);
        check(icon.isPaintable() && icon.get_y() == 119, "screenshot fallback geometry");
        icon.paint(graphics, null, null, null, 1f);
        BufferImage celsius = currentIcon;
        GaugeIcon.update(gearboxList, "gearbox-f.png");
        icon.paint(graphics, null, null, null, 1f);
        check(drawCount == 2 && currentIcon != celsius, "°C/°F icon update");
        icon.deInit();

        CloneData plainBattery = gauge(Gauge.BATTERY);
        CloneData battery = new CloneData(3, 1);
        System.arraycopy(plainBattery.widgets, 0, battery.widgets, 0, 2);
        battery.widgets[2] = (StaticImageModel) proxy(StaticImageModel.class, (p,m,a) -> {
            switch (m.getName()) {
                case "get_width":
                case "get_height": return 48;
                case "get_image": return new Image();
                case "get_name": return "Image_StockIcon";
                case "get_y": return 122;
                default: return null;
            }
        });
        ListItem batteryList = (ListItem) battery.widgets[0];
        GaugeDecoration.attachUnit(battery, Gauge.BATTERY, true);
        check(batteryList.getChildCount() == 1, "battery must not get a text unit");
        GaugeIcon.attach(batteryList, "battery.png", true, battery);
        GaugeIcon batteryIcon = (GaugeIcon) batteryList.getChild(1);
        check(batteryIcon.get_y() == 119, "alignment with stock icon center");
        batteryIcon.paint(graphics, null, null, null, 1f);
        check(drawCount == 3, "battery icon draw");
        checkReadingPresentation();
        checkStockTemperatures();
        checkSelections(selections);
        System.out.println("Offroad unit, icon alignment, temperature text and RPM verified.");
    }

    private static void checkProviders(String scenario) throws Exception {
        Class<?> registry = Class.forName("hmi.parameters.Instruments");
        Method forScreen = accessibleMethod(registry, "forScreen", String.class);
        Instrument[] sport = (Instrument[]) forScreen.invoke(null, InstrumentProvider.SPORT);
        Instrument[] offroad = (Instrument[]) forScreen.invoke(null, InstrumentProvider.OFFROAD);
        Instrument[] popup = (Instrument[]) forScreen.invoke(null, InstrumentProvider.DRIVE_MODE_OFFROAD);
        if ("with-providers".equals(scenario)) {
            check(sport.length == 5 && "ListItem_ExternalSport".equals(sport[4].id()), "external Sport gauge");
            check(offroad.length == 4 && "ListItem_ExternalOffroad".equals(offroad[3].id()), "menu-only gauge");
            check(popup.length == 4 && "ListItem_ExternalPopup".equals(popup[3].id()), "DriveMode-only gauge");
            check(SportProvider.created == 1, "duplicate provider class should be instantiated once");
            for (int i = 0; i < 4; i++) check(sport[i] instanceof BuiltinInstrument, "built-in ID takes precedence");
            System.out.println("Two boot classpath providers and independent screen selection verified.");
            return;
        }
        boolean addon = "with-addon".equals(scenario);
        check(sport.length == 4 && popup.length == (addon ? 5 : 3), "Sport and DriveMode provider");
        check(offroad.length == (addon ? 5 : 3), "main Off-road provider");
        if (addon) {
            for (Instrument[] entries : new Instrument[][]{offroad, popup}) {
                check("ListItem_OffroadDrivetrain".equals(entries[3].id()), "appended drivetrain");
                check("ListItem_OffroadGrade".equals(entries[4].id()), "appended grade");
            }
        }
    }

    public static final class SportProvider implements InstrumentProvider {
        static int created;

        public SportProvider() {
            created++;
        }

        public Instrument[] instrumentsFor(String screen) {
            if (DRIVE_MODE_OFFROAD.equals(screen)) throw new IllegalStateException("test provider failure");
            if (!SPORT.equals(screen)) return null;
            Instrument sport = new ProviderEntry("ListItem_ExternalSport");
            return new Instrument[]{sport, sport, new ProviderEntry(Gauge.BATTERY.name)};
        }
    }

    public static final class OffroadProvider implements InstrumentProvider {
        public Instrument[] instrumentsFor(String screen) {
            if (OFFROAD.equals(screen)) return new Instrument[]{new ProviderEntry("ListItem_ExternalOffroad")};
            if (DRIVE_MODE_OFFROAD.equals(screen)) return new Instrument[]{new ProviderEntry("ListItem_ExternalPopup")};
            return null;
        }
    }

    private static final class ProviderEntry implements Instrument {
        private final String id;

        ProviderEntry(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        public Display mount(CloneData data, ListItemModel template, AbstractViewHandler owner,
                             boolean sport, boolean master) {
            throw new AssertionError("registry checks do not mount instruments");
        }
    }

    private static void checkSelections(Path file) throws Exception {
        Constructor<InstrumentPanel> uiConstructor = InstrumentPanel.class.getDeclaredConstructor(
                AbstractViewHandler.class, boolean.class, boolean.class);
        uiConstructor.setAccessible(true);
        Class<?> slotType = Class.forName("hmi.parameters.InstrumentPanel$Slot");
        Constructor<?> slotConstructor = slotType.getDeclaredConstructor(
                InstrumentPanel.class, FlowList.class, ListItemModel.class, int.class);
        slotConstructor.setAccessible(true);
        Method activate = accessibleMethod(slotType, "activate");
        Method refresh = accessibleMethod(slotType, "refresh", long.class);
        Method save = accessibleMethod(InstrumentPanel.class, "saveChoices", boolean.class);
        Field storedChoices = InstrumentPanel.class.getDeclaredField("choices");
        storedChoices.setAccessible(true);
        Properties choices = (Properties) storedChoices.get(null);

        check(InstrumentPanel.isDriveModeOffroad("skin name", "generated.de.vw.mib.car.view.internal.Pmfso"),
                "drive mode popup handler");
        check(!InstrumentPanel.isDriveModeOffroad("CAR_MAIN_OFFROAD", "generated.de.vw.mib.car.view.internal.Cmop"),
                "menu Off-road must keep its existing keys");
        InstrumentPanel popup = uiConstructor.newInstance(null, false, true);
        Method findTemplate = accessibleMethod(InstrumentPanel.class, "findTemplate", FlowList.class);
        FlowList popupFlow = new FlowList();
        popupFlow.setWidgetCloneFactory((WidgetCloneFactory) slotConstructor.newInstance(popup, popupFlow, null, 0));
        CloneData labelOnly = gauge("PopupListItem_Title");
        ((ListItem) labelOnly.widgets[0]).setCloneData(labelOnly);
        popupFlow.setChildren(new WidgetModel[] {labelOnly.widgets[0]});
        check(findTemplate.invoke(popup, popupFlow) == null, "popup title is not an instrument template");
        CloneData sample = gauge("PopupListItem_Temperature");
        CloneData instrument = new CloneData(3, 1);
        instrument.widgets[0] = sample.widgets[0];
        instrument.widgets[1] = sample.widgets[1];
        instrument.widgets[2] = (WidgetModel) proxy(InstrumentsModel.class, (p, m, a) -> null);
        ((ListItem) instrument.widgets[0]).setCloneData(instrument);
        popupFlow.setChildren(new WidgetModel[] {labelOnly.widgets[0], instrument.widgets[0]});
        check(findTemplate.invoke(popup, popupFlow) == instrument.widgets[0], "popup template with alternate skin name");

        AbstractViewHandler owner = new SelectionView();
        for (int screen = 0; screen < 3; screen++) {
            boolean sport = screen == 0;
            boolean driveModeOffroad = screen == 2;
            SelectionFlow flow = new SelectionFlow(sport ? FlowListModel.OUTLINE_CARROUSEL : FlowListModel.OUTLINE_VERTICAL);
            flow.set_name("TubeTest");
            flow.setChildren(new WidgetModel[0]);
            flow.set_itemCount(2); // FlowList exposes the enabled count, but the battery's absolute index is 2.
            flow.set_absSelectedIndex(0);
            DefaultFlowListController controller = new DefaultFlowListController();
            flow.setController(controller);
            String key = driveModeOffroad ? "FPA_OFFROAD.Tube1"
                    : sport ? "TubeTest" : "CAR_MAIN_OFFROAD.TubeTest";
            choices.setProperty(key, Gauge.BATTERY.name);
            Object slot = slotConstructor.newInstance(uiConstructor.newInstance(owner, sport, driveModeOffroad), flow, null, 0);
            flow.setWidgetCloneFactory((WidgetCloneFactory) slot);
            activate.invoke(slot);
            long now = System.currentTimeMillis();
            fireSelection(controller, sport);
            refresh.invoke(slot, now + (driveModeOffroad ? 0 : 750));
            check(flow.get_absSelectedIndex() == 0, "applied selection before the list was ready");
            flow.ready = true;
            if (!sport) {
                // The startup layout has selected the saved item but its snap is still in flight.
                flow.moveTo(2);
                flow.visibleIndex = 0;
                flow.snapActive = true;
            }
            refresh.invoke(slot, now + (driveModeOffroad ? 1 : 1000));
            check(flow.get_absSelectedIndex() == 2, "did not restore saved gauge");
            check(flow.visibleIndex == 1 && !flow.snapActive, "did not centre the restored gauge");
            check(Gauge.BATTERY.name.equals(choices.getProperty(key)), "startup changed saved choice");
            if (!sport) {
                refresh.invoke(slot, now + 10000);
                flow.set_absSelectedIndex(0);
                fireSelection(controller, false);
                check(flow.get_absSelectedIndex() == 2, "late stock setter reset the restored off-road gauge");
                check(Gauge.BATTERY.name.equals(choices.getProperty(key)), "late stock setter overwrote saved choice");
            }

            flow.moveTo(0);
            fireSelection(controller, sport);
            check(Gauge.TORQUE.name.equals(choices.getProperty(key)), "selection listener did not record the first item");
            flow.moveTo(2);
            fireSelection(controller, sport);
            check(Gauge.BATTERY.name.equals(choices.getProperty(key)), "selected the wrong item after skipping a disabled one");
            String finalChoice = Gauge.BATTERY.name;
            if (driveModeOffroad) {
                flow.moveTo(0);
                fireSelection(controller, false);
                finalChoice = Gauge.TORQUE.name;
            }
            save.invoke(null, false);
            Field saveAt = InstrumentPanel.class.getDeclaredField("choicesSaveAt");
            saveAt.setAccessible(true);
            check(saveAt.getLong(null) > 0, "selection missing deferred save");
            saveAt.setLong(null, now - 1);
            save.invoke(null, false);
            Properties written = new Properties();
            try (java.io.InputStream input = Files.newInputStream(file)) {
                written.load(input);
            }
            check(finalChoice.equals(written.getProperty(key)), "active-screen save did not reach disk");
        }
        choices.clear();
        accessibleMethod(InstrumentPanel.class, "loadChoices").invoke(null);
        check(Gauge.BATTERY.name.equals(choices.getProperty("TubeTest")), "Sport selection did not reload");
        check(Gauge.BATTERY.name.equals(choices.getProperty("CAR_MAIN_OFFROAD.TubeTest")), "Off-road selection did not reload");
        check(Gauge.TORQUE.name.equals(choices.getProperty("FPA_OFFROAD.Tube1")), "drive mode popup selection did not reload");

        String external = "ListItem_OffroadGrade";
        String key = "CAR_MAIN_OFFROAD.TubeExternal";
        choices.setProperty(key, external);
        SelectionFlow absent = new SelectionFlow(FlowListModel.OUTLINE_VERTICAL);
        absent.set_name("TubeExternal");
        absent.setChildren(new WidgetModel[0]);
        absent.set_itemCount(2);
        absent.ready = true;
        DefaultFlowListController controller = new DefaultFlowListController();
        absent.setController(controller);
        Object slot = slotConstructor.newInstance(uiConstructor.newInstance(owner, false, false), absent, null, 0);
        absent.setWidgetCloneFactory((WidgetCloneFactory)slot);
        activate.invoke(slot);
        refresh.invoke(slot, System.currentTimeMillis()+3000);
        absent.set_absSelectedIndex(0);
        fireSelection(controller, false);
        check(external.equals(choices.getProperty(key)), "stock fallback overwrote missing add-on");
        absent.moveTo(2);
        fireSelection(controller, false);
        check(Gauge.BATTERY.name.equals(choices.getProperty(key)), "explicit choice replaces missing add-on");
        System.out.println("Sport, Off-road and drive mode popup selections verified.");
    }

    private static Method accessibleMethod(Class<?> type, String name, Class<?>... arguments) throws Exception {
        Method method = type.getDeclaredMethod(name, arguments);
        method.setAccessible(true);
        return method;
    }

    private static void fireSelection(DefaultFlowListController controller, boolean sport) {
        if (sport)
            controller.fire_selectionChanged();
        else
            controller.fireAbsSelectionChanged();
    }

    private static final class SelectionView extends AbstractWithServicesViewHandler {
        SelectionView() {
            ModelDatapool datapool = (ModelDatapool) proxy(ModelDatapool.class, (p, m, a) -> 0);
            services = (ViewHandlerServices) proxy(ViewHandlerServices.class, (p, m, a) -> datapool);
        }

        public String getName() { return "CAR_MAIN_OFFROAD"; }
        public void datapoolValueChanged(int propertyId) { }
        protected int getInternalViewId() { return 0; }
        protected short[][] getUITypes() { return new short[0][]; }
        protected void initWidgets() { }
    }

    private static final class SelectionFlow extends FlowList {
        private final int outline;
        private final ListItemModel[] items = {
            (ListItemModel) gauge(Gauge.TORQUE).widgets[0],
            (ListItemModel) gauge(Gauge.GEARBOX).widgets[0],
            (ListItemModel) gauge(Gauge.BATTERY).widgets[0],
        };
        private int targetIndex;
        int visibleIndex;
        boolean snapActive;
        boolean ready;

        SelectionFlow(int outline) { this.outline = outline; }

        public int get_outline() { return outline; }
        public int getEnabledItemCount() { return ready ? 2 : 0; }
        public int getAbsIndexByEnabledIndex(int index) { return index == 1 ? 2 : index; }
        public int getEnabledIndexByAbsIndex(int index) { return index == 2 ? 1 : index == 0 ? 0 : -1; }
        public ListItemModel getItemMaster(int index) { return ready ? items[index] : null; }
        public int getTargetSelectedIndex() { return targetIndex; }
        public void setTargetSelectedIndex(int index, int direction) {
            if (snapActive && targetIndex == index) return;
            targetIndex = visibleIndex = index;
        }
        public void stopSnapAnimation() { snapActive = false; }
        protected void selectedIndexChanged(int previousIndex) { }

        void moveTo(int index) {
            set_selectedIndex(getEnabledIndexByAbsIndex(index));
            setTargetSelectedIndex(getEnabledIndexByAbsIndex(index), 0);
        }
    }

    private static void checkReadingPresentation() {
        long now = System.currentTimeMillis();
        TextArea temperature = (TextArea) gauge(Gauge.GEARBOX).widgets[1];
        check("42°".equals(GaugePresentation.text(Gauge.GEARBOX, 42, false, temperature, false, now)), "Celsius degree");
        check("108°".equals(GaugePresentation.text(Gauge.GEARBOX, 42, true, temperature, false, now)), "Fahrenheit degree");
        check(Gauge.GEARBOX.text(-1, false).equals(GaugePresentation.text(Gauge.GEARBOX, -1, false, temperature, false, now)),
                "degree shown for missing data");

        check("042".equals(GaugePresentation.text(Gauge.GEARBOX, 42, false, temperature, true, now)), "Sport Celsius");
        check("039".equals(GaugePresentation.text(Gauge.GEARBOX, 4, true, temperature, true, now)), "Sport Fahrenheit");
        check(!GaugePresentation.isRed(Gauge.GEARBOX, 135, now), "gearbox at limit");
        check(GaugePresentation.isRed(Gauge.GEARBOX, 136, now), "gearbox over limit");
        check(GaugePresentation.isRed(Gauge.BATTERY, 1150, now), "battery low");
        check(!GaugePresentation.isRed(Gauge.BATTERY, 1151, now), "battery above low");
        check(GaugePresentation.isRed(Gauge.BATTERY, 1520, now), "battery high");
        check(!GaugePresentation.isRed(Gauge.BATTERY, 1519, now), "battery below high");
        check(!GaugePresentation.isRed(Gauge.BATTERY, -1, now), "battery unavailable");
        GaugeSignals.availability(3, new CarViewOption(2, 0), 1);
        GaugeSignals.update(3, 750, 1);
        now = System.currentTimeMillis();
        check(GaugePresentation.isRed(Gauge.BATTERY, 1180, now), "battery with live RPM");
        check(!GaugePresentation.isRed(Gauge.BATTERY, 1181, now), "battery above running threshold");
        check(!GaugePresentation.isRed(Gauge.BATTERY, 1180, now + 6000), "stale RPM");
        GaugeSignals.update(3, 0, 1);
        check(!GaugePresentation.isRed(Gauge.BATTERY, 1180, System.currentTimeMillis()), "zero RPM");

        final int[] state = new int[]{8000, 0};
        final Color[] basePointer = new Color[]{Color.WHITE};
        final Color[][] pointer = new Color[][]{basePointer};
        InstrumentsModel instrument = (InstrumentsModel) proxy(InstrumentsModel.class, (p,m,a) -> {
            switch (m.getName()) {
                case "get_valueMax": return state[0];
                case "set_valueMax": state[0] = (Integer) a[0]; return null;
                case "set_value": state[1] = (Integer) a[0]; return null;
                case "get_pointerColors": return pointer[0];
                case "set_pointerColors": pointer[0] = (Color[]) a[0]; return null;
                case "get_pointerIdx":
                case "hashCode": return 1;
                case "equals": return p == a[0];
                default: return null;
            }
        });
        TextArea rpm = (TextArea) gauge(Gauge.RPM).widgets[1];
        for (int fuel : new int[]{0, 1}) {
            primaryFuel = fuel;
            int max = fuel == 1 ? 6000 : 8000;
            int threshold = fuel == 1 ? 5000 : 6000;
            check(GaugePresentation.redline(fuel) == threshold, "incorrect redline");
            GaugePresentation.paintNeedle(instrument, 0, Gauge.RPM, threshold - 1, now);
            GaugePresentation.text(Gauge.RPM, threshold - 1, false, rpm, true, now);
            check(state[0] == max && state[1] == threshold - 1, "incorrect RPM scale");
            GaugePresentation.paintNeedle(instrument, 0, Gauge.RPM, threshold, now);
            GaugePresentation.text(Gauge.RPM, threshold, false, rpm, true, now);
            check(pointer[0][1] == Color.RED && rpm.get_colorForeground() == Color.RED, "red not activated");
            GaugePresentation.paintNeedle(instrument, 0, Gauge.RPM, max + 500, now);
            check(state[1] == max, "needle beyond scale");
            GaugePresentation.paintNeedle(instrument, 0, Gauge.RPM, threshold - 1, now);
            GaugePresentation.text(Gauge.RPM, threshold - 1, false, rpm, true, now);
            check(pointer[0] == basePointer && rpm.get_colorForeground() == Color.WHITE, "normal colors not restored");
        }
    }

    private static void checkStockTemperatures() {
        for (String name : new String[] {"ListItem_OilTemp", "ListItem_WaterTemp", "ListItem_CoolantTemp"}) {
            boolean oil = name.indexOf("Oil") >= 0;
            int celsius = oil ? 125 : 115;
            CloneData data = gauge(name);
            ListItem master = (ListItem) data.widgets[0];
            CloneData cloneData = gauge(name);
            master.getItemClones().add(cloneData.widgets[0]);
            TextArea value = (TextArea) cloneData.widgets[1];
            for (boolean fahrenheit : new boolean[] {false, true}) {
                int limit = fahrenheit ? Gauge.fahrenheit(celsius) : celsius;
                value.set_text(Integer.toString(limit));
                StockTemperatures.refresh(new WidgetModel[] {master}, fahrenheit);
                check(value.get_colorForeground() == Color.WHITE, name + " at limit");
                value.set_text(Integer.toString(limit + 1));
                StockTemperatures.refresh(new WidgetModel[] {master}, fahrenheit);
                check(value.get_colorForeground() == Color.RED, name + " over limit");
                value.set_text("- - -");
                StockTemperatures.refresh(new WidgetModel[] {master}, fahrenheit);
                check(value.get_colorForeground() == Color.WHITE, name + " invalid restored");
            }
        }
    }

    private static CloneData gauge(Gauge gauge) {
        return gauge(gauge.name);
    }

    private static CloneData gauge(String name) {
        ListItem list = new ListItem();
        list.init(false, 255, true, null, true, 240, false, name, 0, new Insets(), true, 250, 0, 0);
        TextArea value = new TextArea();
        value.init(false, 1, 0, 255, true, 0, 0, 0, Color.BLACK, Color.WHITE, Color.BLACK,
                Color.BLACK, 0, 0, null, true, new FontAttribs("default", 30),
                Color.BLACK, 0, false, 40, false, 0, 0, "TextArea_Value", new Insets(), false,
                false, 0, "", new Insets(), true, 1, 146, 54, 90);
        list.setChildren(new WidgetModel[]{value});
        CloneData data = new CloneData(2, 1);
        data.widgets[0] = list;
        data.widgets[1] = value;
        return data;
    }

    private static void paintTorque(CloneData data) throws Exception {
        Constructor<BuiltinInstrument> ctor = BuiltinInstrument.class.getDeclaredConstructor(Gauge.class);
        ctor.setAccessible(true);
        BuiltinInstrument instrument = ctor.newInstance(Gauge.TORQUE);
        GaugeSignals.availability(2, new CarViewOption(2, 0), 1);
        GaugeSignals.update(2, 212, 1);
        Method paint = accessibleMethod(BuiltinInstrument.class, "paint", CloneData.class,
                AbstractViewHandler.class, boolean.class, long.class, ReadingHold.class);
        paint.invoke(instrument, data, null, false, System.currentTimeMillis(), new ReadingHold());
    }

    private static void checkReadingHold() {
        ReadingHold hold = new ReadingHold();
        BatteryState.availability(true);
        BatteryState.value(12.4f, 1, 10000);
        check(Gauge.BATTERY.heldReading(hold, 10000) == 1240, "battery sample acquired");
        BatteryState.value(0, 0, 11000);
        check(Gauge.BATTERY.heldReading(hold, 14999) == 1240, "battery survives invalid callback");
        check(Gauge.BATTERY.heldReading(hold, 15000) == -1, "expires five seconds after original sample");
        check(hold.value(0, 0, 15100, 15100) == 0, "valid zero is a reading");
        check(hold.value(1, 8, 15200, 15200) == 8, "independent field");
        check(hold.value(0, 2, 15050, 15300) == 0, "older sample ignored");
        check(hold.missing(1, 15300) == 8, "one field does not overwrite another");
        check(Double.isNaN(hold.missing(0, 9000)), "clock rollback clears the hold");
        BatteryState.availability(false);
    }
}
