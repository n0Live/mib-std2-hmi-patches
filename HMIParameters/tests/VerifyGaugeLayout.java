package hmi.battery;

import de.vw.mib.animation.control.AnimationManager;
import de.vw.mib.configuration.ConfigurationManager;
import de.vw.mib.graphics.Color;
import de.vw.mib.graphics.Graphics3D;
import de.vw.mib.graphics.Insets;
import de.vw.mib.graphics.Rectangle;
import de.vw.mib.graphics.drawable.DrawableManager;
import de.vw.mib.graphics.drawable.image.ImageDrawable;
import de.vw.mib.graphics.drawable.image.ScaleImageDrawable;
import de.vw.mib.graphics.font.FontAttribs;
import de.vw.mib.graphics.image.BufferImage;
import de.vw.mib.graphics.image.Image;
import de.vw.mib.graphics.image.ImageFormat;
import de.vw.mib.graphics.image.ImageManager;
import de.vw.mib.graphics.image.ScaleImage;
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
import de.vw.mib.widgets.Instruments;
import de.vw.mib.widgets.StaticImage;
import de.vw.mib.widgets.ListItem;
import de.vw.mib.widgets.TextArea;
import de.vw.mib.widgets.controller.DefaultFlowListController;
import de.vw.mib.widgets.interfaces.WidgetCloneFactory;
import de.vw.mib.widgets.internal.ServiceManager;
import de.vw.mib.widgets.models.FlowListModel;
import de.vw.mib.widgets.models.ListItemModel;
import de.vw.mib.widgets.models.WidgetModel;
import de.vw.mib.widgets.ui.WidgetUI;
import hmi.parameters.Instrument;
import hmi.parameters.InstrumentPanel;
import hmi.parameters.InstrumentProvider;
import hmi.parameters.ReadingHold;
import java.awt.image.BufferedImage;
import java.lang.reflect.*;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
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
        Path selectionDirectory = Files.createTempDirectory("hmi-gauges-");
        selectionDirectory.toFile().deleteOnExit();
        Path storage = selectionDirectory.resolve("late-storage");
        storage.toFile().deleteOnExit();
        Path selections = storage.resolve("selections.properties");
        System.setProperty("hmi.parameters.selection.path", selections.toString());
        selections.toFile().deleteOnExit();
        ServiceManager.loggerFactory = new EmptyLoggerFactory();
        de.vw.mib.animation.internal.ServiceManager.loggerFactory = ServiceManager.loggerFactory;
        ServiceManager.animationManager = (AnimationManager) proxy(AnimationManager.class,
                VerifyGaugeLayout::primitiveDefault);
        ServiceManager.configurationManager = (ConfigurationManager) proxy(ConfigurationManager.class,
                (p,m,a) -> {
                    if (m.getName().equals("getPrimaryFuelType")) return primaryFuel;
                    return m.getName().equals("getCurrentGuiLanguage") ? "en" : false;
                });
        if ("with-addon".equals(providerCheck)) checkOffroadRendering();
        try (JarFile jar = new JarFile(args[0])) {
            for (String filename : new String[]{"battery.png", "gearbox-c.png", "gearbox-f.png"}) {
                check(jar.getJarEntry("hmi/gauges/" + filename) == null, "source image packed in the JAR");
                BufferedImage image = ImageIO.read(Paths.get(args[2], filename).toFile());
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
        check(gearboxValue.get_x() * 2 + gearboxValue.get_width() == gearboxList.get_width() + 8,
                "gearbox label matches the stock temperature label offset");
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
        checkSportStyle();
        checkSevenSegment();
        checkSportRealTubes();
        checkStockLabelsFillLater();
        checkHold();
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

    private static void checkOffroadRendering() throws Exception {
        Class<?> registry = Class.forName("hmi.parameters.Instruments");
        Method forScreen = accessibleMethod(registry, "forScreen", String.class);
        ImageManager previous = ServiceManager.imageManager;
        try {
            Instrument[] offroad = (Instrument[]) forScreen.invoke(null, InstrumentProvider.OFFROAD);
            Instrument[] popup = (Instrument[]) forScreen.invoke(null, InstrumentProvider.DRIVE_MODE_OFFROAD);
            checkDrivetrainPaint(offroad[3], true, 254, 0x548ca3c8);
            checkDrivetrainPaint(popup[3], true, 320, 0xb27748da);
            checkDrivetrainPaint(popup[3], false, 254, 0x758266bd);
        } finally {
            ServiceManager.imageManager = previous;
        }
        System.out.println("AWD rendering verified for both Off-road screens and alternate skin layers.");
    }

    private static void checkDrivetrainPaint(Instrument instrument, boolean withHighlight, int size,
                                            int rimColor) throws Exception {
        int tick = (127*254+216)*4;
        int edge = (127*254+228)*4;
        ByteBuffer stockPixels = ByteBuffer.allocateDirect(254*254*4);
        stockPixels.putInt(tick, 0xff9030ff);
        stockPixels.putInt(edge, rimColor);
        BufferImage stockRim = new BufferImage(1, stockPixels, ImageFormat.FORMAT_RGBA8, 254, 254, false);
        BufferImage highlight = new BufferImage(2, ByteBuffer.allocateDirect(254*254*4),
                ImageFormat.FORMAT_RGBA8, 254, 254, false);
        ServiceManager.imageManager = (ImageManager) proxy(ImageManager.class, (p,m,a) -> {
            if (!m.getName().equals("getImageFromCurrentSkin")) return primitiveDefault(p,m,a);
            int id = ((ScaleImage) a[0]).getImageId();
            if (id == 1) return stockRim;
            if (id == 2 && withHighlight) return highlight;
            throw new AssertionError("unexpected skin image " + id);
        });

        ListItem list = list("ListItem_SteeringAngle", size);
        Instruments frame = gaugeWidget("Instruments_SteeringAngle", size);
        WidgetUI stockUI = (WidgetUI) proxy(WidgetUI.class, VerifyGaugeLayout::primitiveDefault);
        frame.setUI(stockUI);
        // Firmware assigns these fields during widget initialization.
        setInstrumentImage(frame, "backgroundImage", new Image(new ScaleImage(1, new Insets(),
                ScaleImage.SCALEMODE_INTERPOLATE)));
        setInstrumentImage(frame, "foregroundImage", withHighlight
                ? new Image(new ScaleImage(2, new Insets(), ScaleImage.SCALEMODE_INTERPOLATE)) : new Image());
        TextArea value = text("TextArea_SteeringAngle_Value", 92, 104, 78, 45, new FontAttribs("default", 30));
        frame.setChildren(new WidgetModel[]{value});
        list.setChildren(new WidgetModel[]{frame});
        CloneData data = new CloneData(3, 1);
        data.widgets[0] = list;
        data.widgets[1] = frame;
        data.widgets[2] = value;
        instrument.mount(data, list, null, false, true);
        check(frame.getUI() == stockUI && !frame.is_visible(), "drivetrain preserves the stock renderer for reuse");
        WidgetModel drivetrain = list.getChild(1);
        check(drivetrain != frame && instrument.id().equals("ListItem_" + drivetrain.get_name())
                && drivetrain.is_visible(), "drivetrain draws in a separate widget");
        check(drivetrain.get_width() == size && drivetrain.get_height() == size, "drivetrain matches stock gauge bounds");
        check(data.widgets[1] == frame && data.widgets[2] == value, "only stock widgets return to the shared pool");

        List<DrawnLayer> drawn = new ArrayList<>();
        DrawableManager manager = (DrawableManager) proxy(DrawableManager.class, (p,m,a) -> {
            switch (m.getName()) {
                case "createScaleImageDrawable": return recordDraws(ScaleImageDrawable.class, drawn);
                case "createImageDrawable": return recordDraws(ImageDrawable.class, drawn);
                default: return primitiveDefault(p,m,a);
            }
        });
        Graphics3D graphics = (Graphics3D) proxy(Graphics3D.class,
                (p,m,a) -> m.getName().equals("getDrawableManager") ? manager : primitiveDefault(p,m,a));
        Rectangle bounds = new Rectangle(0, 0, size, size);
        drivetrain.getUI().paint(graphics, null, drivetrain, bounds, bounds, 1f);
        check(drawn.size() == (withHighlight ? 5 : 4), "drivetrain paints bezel, body, two wheels and the optional highlight");
        BufferImage bezel = drawn.get(0).image;
        check(drawn.get(0).width == size && drawn.get(0).height == size, "bezel spans the stock gauge bounds");
        check(bezel.getBuffer().getInt(tick) == 0 && bezel.getBuffer().getInt(edge) == rimColor,
                "drivetrain paint removes the steering scale and preserves the current skin's bezel");
        check(stockPixels.getInt(tick) == 0xff9030ff, "stock steering gauge keeps its scale");
        DrawnLayer body = drawn.get(1);
        int bodySize = size*200/254;
        check(body.width == bodySize && body.height == bodySize && body.x == (size-bodySize)/2
                && body.y == (size-bodySize)/2, "vehicle artwork stays centered and inside the stock bezel");
        check(body.image.getWidth() == 256 && body.image.getBuffer().get((90*256+128)*4+3) == 0,
                "body texture leaves the skin visible through it");
        check(drawn.get(2).image.getWidth() == 64 && drawn.get(2).image == drawn.get(3).image,
                "front wheels paint separately over the body");
        if (withHighlight) check(drawn.get(4).image == highlight, "current skin highlight paints above the vehicle");
        list.deInit();
        check(frame.getUI() == stockUI, "closing Off-road leaves the original renderer for the next Sport view");
    }

    private static void setInstrumentImage(Instruments frame, String property, Image image) throws Exception {
        Field field = Instruments.class.getDeclaredField(property);
        field.setAccessible(true);
        field.set(frame, image);
    }

    private static Object recordDraws(Class<?> drawable, List<DrawnLayer> drawn) {
        BufferImage[] images = new BufferImage[2];
        float[] alpha = {1f};
        int[] size = new int[2];
        return proxy(drawable, (p,m,a) -> {
            switch (m.getName()) {
                case "setImage":
                    if (a.length == 1) images[0] = (BufferImage) a[0];
                    else images[(Integer) a[0]] = (BufferImage) a[1];
                    return null;
                case "getImage": return images[a == null ? 0 : (Integer) a[0]];
                case "setAlpha": alpha[0] = (Float) a[0]; return null;
                case "setWidth":
                case "setDestinationWidth": size[0] = (Integer) a[0]; return null;
                case "setHeight":
                case "setDestinationHeight": size[1] = (Integer) a[0]; return null;
                case "draw":
                    check(alpha[0] == 1f, "fully visible dial draws every layer at full opacity");
                    drawn.add(new DrawnLayer(images[0], size[0], size[1],
                            a == null ? 0 : ((Number) a[0]).floatValue(),
                            a == null ? 0 : ((Number) a[1]).floatValue()));
                    return null;
                default: return primitiveDefault(p,m,a);
            }
        });
    }

    private static final class DrawnLayer {
        final BufferImage image;
        final int width, height;
        final float x, y;

        DrawnLayer(BufferImage image, int width, int height, float x, float y) {
            this.image = image;
            this.width = width;
            this.height = height;
            this.x = x;
            this.y = y;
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
        Field storedChoices = InstrumentPanel.class.getDeclaredField("choices");
        storedChoices.setAccessible(true);
        Object choices = storedChoices.get(null);
        Class<?> storeType = choices.getClass();
        Method start = accessibleMethod(storeType, "start");
        Method ready = accessibleMethod(storeType, "ready");
        Method get = accessibleMethod(storeType, "get", String.class);
        Method remember = accessibleMethod(storeType, "remember", String.class, String.class);
        start.invoke(choices);
        check(!(Boolean)ready.invoke(choices), "unavailable directory must not look like an empty store");
        remember.invoke(choices, "TubeTest", Gauge.TORQUE.name);
        Path available = Files.createTempDirectory(file.getParent().getParent(), "available-");
        Files.write(available.resolve(file.getFileName()), ("TubeTest=" + Gauge.BATTERY.name + "\n").getBytes("UTF-8"));
        Files.move(available, file.getParent());
        for (int attempt = 0; attempt < 80 && !(Boolean)ready.invoke(choices); attempt++) Thread.sleep(50);
        check((Boolean)ready.invoke(choices), "selection store did not recover when storage appeared");
        check(Gauge.BATTERY.name.equals(get.invoke(choices, "TubeTest")), "early notification overwrote stored choice");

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
            remember.invoke(choices, key, Gauge.BATTERY.name);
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
            check(Gauge.BATTERY.name.equals(get.invoke(choices, key)), "startup changed saved choice");
            if (!sport) {
                refresh.invoke(slot, now + 10000);
                flow.set_absSelectedIndex(0);
                fireSelection(controller, false);
                check(flow.get_absSelectedIndex() == 2, "late stock setter reset the restored off-road gauge");
                check(Gauge.BATTERY.name.equals(get.invoke(choices, key)), "late stock setter overwrote saved choice");
            }

            flow.moveTo(0);
            fireSelection(controller, sport);
            check(Gauge.TORQUE.name.equals(get.invoke(choices, key)), "selection listener did not record the first item");
            flow.moveTo(2);
            fireSelection(controller, sport);
            check(Gauge.BATTERY.name.equals(get.invoke(choices, key)), "selected the wrong item after skipping a disabled one");
            String finalChoice = Gauge.BATTERY.name;
            if (driveModeOffroad) {
                flow.moveTo(0);
                fireSelection(controller, false);
                finalChoice = Gauge.TORQUE.name;
            }
            awaitChoice(file, key, finalChoice);
        }
        Constructor<?> createStore = storeType.getDeclaredConstructor(java.io.File.class);
        createStore.setAccessible(true);
        Object reopened = createStore.newInstance(file.toFile());
        start.invoke(reopened);
        for (int attempt = 0; attempt < 80 && !(Boolean)ready.invoke(reopened); attempt++) Thread.sleep(50);
        check(Gauge.BATTERY.name.equals(get.invoke(reopened, "TubeTest")), "Sport selection did not reload");
        check(Gauge.BATTERY.name.equals(get.invoke(reopened, "CAR_MAIN_OFFROAD.TubeTest")), "Off-road selection did not reload");
        check(Gauge.TORQUE.name.equals(get.invoke(reopened, "FPA_OFFROAD.Tube1")), "drive mode popup selection did not reload");

        String external = "ListItem_OffroadGrade";
        String key = "CAR_MAIN_OFFROAD.TubeExternal";
        remember.invoke(choices, key, external);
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
        check(external.equals(get.invoke(choices, key)), "stock fallback overwrote missing add-on");
        absent.moveTo(2);
        fireSelection(controller, false);
        check(Gauge.BATTERY.name.equals(get.invoke(choices, key)), "explicit choice replaces missing add-on");
        System.out.println("Sport, Off-road and drive mode popup selections verified.");
    }

    private static void awaitChoice(Path file, String key, String expected) throws Exception {
        for (int attempt = 0; attempt < 80; attempt++) {
            Properties written = new Properties();
            try (java.io.InputStream input = Files.newInputStream(file)) {
                written.load(input);
                if (expected.equals(written.getProperty(key))) return;
            } catch (java.nio.file.NoSuchFileException publishing) {
                // On Windows the filename can be briefly absent during replacement.
            }
            Thread.sleep(50);
        }
        throw new AssertionError("active-screen save did not reach disk: " + key);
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

    private static void checkSportStyle() {
        // Stock engine oil entry of the same tube, as laid out by the skin.
        CloneData power = gauge("ListItem_Power");
        CloneData oil = gauge("ListItem_OilTemp");
        TextArea oilValue = (TextArea) oil.widgets[1];
        oilValue.set_x(40);
        oilValue.set_y(70);
        oilValue.set_width(160);
        oilValue.set_height(56);
        oilValue.set_font(new FontAttribs("Digital", 48));
        WidgetModel[] stock = {power.widgets[0], oil.widgets[0]};
        check(SportStyle.donor(stock) == oil.widgets[0], "sport donor is the stock oil entry");
        int stockCenter = 40 + 160 / 2;

        CloneData battery = gauge(Gauge.BATTERY);
        ListItem batteryList = (ListItem) battery.widgets[0];
        TextArea batteryValue = (TextArea) battery.widgets[1];
        GaugeIcon.attach(batteryList, "battery.png", true, battery);
        SportStyle.apply(stock, battery, Gauge.BATTERY);
        check(batteryValue.get_x() + batteryValue.get_width() / 2 == stockCenter, "sport value centered on the stock value");
        check(batteryValue.get_y() == 70 && batteryValue.get_height() == 56, "sport value uses the stock value box");
        check(batteryValue.get_alignmentHorizontal() == TextAreaModel.ALIGNMENTHORIZONTAL_CENTER, "sport value text centered");
        check("Digital".equals(batteryValue.get_font().getName()), "sport value uses the stock font");
        check(batteryValue.get_font().getSize() == 48, "battery starts at the stock font size");
        String plain = GaugePresentation.text(Gauge.BATTERY, 1470, false, batteryValue, true, System.currentTimeMillis());
        check(plain.equals("14.70") && batteryValue.get_font().getSize() == 48,
                "plain battery text that fits keeps the stock font size, got " + batteryValue.get_font().getSize());
        GaugeIcon batteryIcon = (GaugeIcon) batteryList.getChild(1);
        check(batteryIcon.get_x() + batteryIcon.get_width() / 2 == stockCenter, "sport icon centered under the value");
        check(batteryIcon.get_y() >= 70 + 56, "sport icon below the value");
        batteryIcon.deInit();

        CloneData gearbox = gauge(Gauge.GEARBOX);
        TextArea gearboxValue = (TextArea) gearbox.widgets[1];
        SportStyle.apply(stock, gearbox, Gauge.GEARBOX);
        check(gearboxValue.get_font().getSize() == 48, "gearbox keeps the stock font size");
        check(gearboxValue.get_x() + gearboxValue.get_width() / 2 == stockCenter, "gearbox value centered");

        // Small side tube: besides the icon centred under the value, the stock entry holds other
        // images (a unit sign, a red zone) away from the centre. Only the centred one counts.
        WidgetModel[] parent = new WidgetModel[1];
        WidgetModel offCentre = image(parent, "Image_Unit", 176, 140, 24, 24);
        WidgetModel centred = image(parent, "Image_Temperature", 93, 130, 54, 54);
        WidgetModel[][] kids = {{oilValue, offCentre, centred}};
        parent[0] = (WidgetModel) proxy(ListItemModel.class, (p, m, a) -> {
            switch (m.getName()) {
                case "getChildren": return kids[0];
                case "get_name": return "ListItem_OilTemp";
                case "get_width": return 250;
                case "get_height": return 240;
                default: return primitiveDefault(p, m, a);
            }
        });
        WidgetModel[] sideStock = {power.widgets[0], parent[0]};
        CloneData side = gauge(Gauge.BATTERY);
        ListItem sideList = (ListItem) side.widgets[0];
        GaugeIcon.attach(sideList, "battery.png", true, side);
        SportStyle.apply(sideStock, side, Gauge.BATTERY);
        GaugeIcon sideIcon = (GaugeIcon) sideList.getChild(1);
        check(sideIcon.get_x() + sideIcon.get_width() / 2 == stockCenter, "side tube icon centred, off-centre unit image ignored");
        check(sideIcon.get_y() + sideIcon.get_height() / 2 == 130 + 27, "side tube icon at the height of the centred stock icon");
        sideIcon.deInit();

        kids[0] = new WidgetModel[] {oilValue, offCentre};
        CloneData lone = gauge(Gauge.BATTERY);
        ListItem loneList = (ListItem) lone.widgets[0];
        GaugeIcon.attach(loneList, "battery.png", true, lone);
        SportStyle.apply(sideStock, lone, Gauge.BATTERY);
        GaugeIcon loneIcon = (GaugeIcon) loneList.getChild(1);
        check(loneIcon.get_x() + loneIcon.get_width() / 2 == stockCenter, "only an off-centre image: icon still centred");
        check(loneIcon.get_y() == 70 + 56 + 2, "only an off-centre image: icon just below the value");
        loneIcon.deInit();

        CloneData torque = gauge(Gauge.TORQUE);
        TextArea torqueValue = (TextArea) torque.widgets[1];
        int x = torqueValue.get_x();
        SportStyle.apply(new WidgetModel[] {power.widgets[0]}, torque, Gauge.TORQUE);
        check(torqueValue.get_x() == x && "default".equals(torqueValue.get_font().getName()),
                "without a stock temperature entry the clone stays unchanged");
        System.out.println("Sport stock value box, font and icon position verified.");
    }

    private static void checkHold() {
        // Battery voltage and gearbox oil: mid-frequency data, held through gaps and short glitches.
        long t0 = System.currentTimeMillis();
        BatteryState.availability(true);
        BatteryState.value(14.7f, 1, t0);
        check(BatteryState.hundredths(t0) == 1470, "battery shown");
        check(BatteryState.hundredths(t0 + 6000) == 1470, "battery held through a 6 s gap");
        check(BatteryState.hundredths(t0 + 31000) == -1, "battery hidden after 30 s without data");
        check(BatteryState.hundredths(t0 + 1000) == -1, "wall-clock rollback did not revive expired battery data");
        BatteryState.value(14.6f, 1, t0);
        BatteryState.value(Float.NaN, 0, t0 + 100);
        check(BatteryState.hundredths(t0 + 1000) == 1460, "single invalid battery sample ignored");
        check(BatteryState.hundredths(t0 + 3200) == -1, "battery hidden after 3 s of invalid data");
        BatteryState.value(14.5f, 1, t0 + 3300);
        check(BatteryState.hundredths(t0 + 3400) == 1450, "battery back after a valid sample");
        long off = System.currentTimeMillis();
        BatteryState.availability(false);
        BatteryState.value(14.4f, 1, off);
        check(BatteryState.hundredths(off + 1000) == 1440, "short availability drop ignored");
        check(BatteryState.hundredths(off + 3500) == -1, "battery hidden when unavailable for 3 s");
        BatteryState.availability(true);
        BatteryState.value(14.4f, 1, System.currentTimeMillis());
        check(BatteryState.hundredths(System.currentTimeMillis()) == 1440, "battery back after availability and new data");

        GaugeSignals.availability(1, new CarViewOption(2, 0), 1);
        GaugeSignals.update(1, 85, 1);
        long t1 = System.currentTimeMillis();
        check(GaugeSignals.read(1, t1) == 85, "gearbox shown");
        check(GaugeSignals.read(1, t1 + 6000) == 85, "gearbox held through a 6 s gap");
        check(GaugeSignals.read(1, t1 + 31000) == -1, "gearbox hidden after 30 s without data");
        GaugeSignals.update(1, 85, 1);
        GaugeSignals.update(1, 255, 1);
        check(GaugeSignals.read(1, System.currentTimeMillis() + 1000) == 85, "single out-of-range gearbox sample ignored");
        check(GaugeSignals.read(1, System.currentTimeMillis() + 3500) == -1, "gearbox hidden after 3 s of invalid data");
        GaugeSignals.update(1, 86, 1);
        check(GaugeSignals.read(1, System.currentTimeMillis()) == 86, "gearbox back");

        // Torque and RPM keep the original behaviour: 5 s freshness, no grace.
        GaugeSignals.availability(2, new CarViewOption(2, 0), 1);
        GaugeSignals.update(2, 100, 1);
        long t2 = System.currentTimeMillis();
        check(GaugeSignals.read(2, t2 + 4000) == 100 && GaugeSignals.read(2, t2 + 6000) == -1, "torque 5 s freshness");
        GaugeSignals.update(2, 100, 0);
        check(GaugeSignals.read(2, System.currentTimeMillis()) == -1, "invalid torque hidden at once");
        GaugeSignals.update(2, 100, 1);

        // A clock set behind the last sample: the sample's age is unknown, so the reading is
        // hidden until a new valid sample arrives.
        long t3 = System.currentTimeMillis();
        BatteryState.availability(true);
        BatteryState.value(14.3f, 1, t3);
        check(Gauge.BATTERY.reading(t3 - 1) == 1430, "a sample newer than the frame remains valid");
        check(BatteryState.hundredths(t3 + 1000) == 1430, "battery shown before the clock change");
        check(BatteryState.hundredths(t3 - 60000) == -1, "battery hidden when the clock is behind the last sample");
        check(BatteryState.hundredths(t3 - 1) == -1, "battery hidden 1 ms behind the last sample");
        check(BatteryState.hundredths(t3 + 1) == -1, "clock catch-up cannot revive the battery sample");
        BatteryState.value(14.2f, 1, t3 - 60000);
        check(BatteryState.hundredths(t3 - 59000) == 1420, "battery back after a valid sample on the new clock");
        BatteryState.value(Float.NaN, 0, t3 - 58000);
        check(BatteryState.hundredths(t3 - 58500) == -1, "invalid period started after the current time: hidden");
        check(BatteryState.hundredths(t3 - 57900) == -1, "clock catch-up cannot reopen the invalid grace period");
        BatteryState.value(14.1f, 1, t3 - 58400);
        check(BatteryState.hundredths(t3 - 58300) == 1410, "battery back after a valid sample");
        GaugeSignals.availability(1, new CarViewOption(2, 0), 1);
        GaugeSignals.update(1, 87, 1);
        long t4 = System.currentTimeMillis();
        check(GaugeSignals.read(1, t4 - 60000) == -1, "gearbox hidden when the clock is behind the last sample");
        check(GaugeSignals.read(1, t4 + 1) == -1, "clock catch-up cannot revive the gearbox sample");
        GaugeSignals.update(1, 88, 1);
        check(GaugeSignals.read(1, System.currentTimeMillis()) == 88, "gearbox back after a valid sample");
        System.out.println("Signal hold verified.");
    }

    // Sport tubes as a P0480T unit reported them in the gauge log: the middle tube's
    // entries are 300x300, the side tubes' 234x234. In both, the stock children of the gauge keep
    // the coordinates of the 300 px skin background, and the gauge paints its children scaled by
    // its width / 300 (AbstractInstrumentsUI.calcScaleFactor + paintContent). Widgets on the list
    // item itself are painted unscaled.
    private static final int SKIN_BACKGROUND = 300;

    private static void checkSportRealTubes() {
        int[] sizes = {300, 234};
        for (int t = 0; t < sizes.length; t++) {
            int size = sizes[t];
            FontAttribs digits = new FontAttribs("VWThesis_MIB_Regular.ttf", 63);
            ListItem oilList = list("ListItem_OilTemp", size);
            Instruments oilGauge = gaugeWidget("Instruments_OilTemp", size);
            TextArea oilValue = text("TextArea_Value", 86, 108, 128, 74, digits);
            StaticImage oilIcon = staticImage("Icon_OilTemp_C", 122, 170, 54, 54);
            TextArea oilBackground = text("TextArea_Value_Background", 86, 108, 128, 74, digits);
            oilBackground.set_colorForeground(UNLIT);
            // As logged on a P0480T unit: "888" = U+F818 x3, value "---" = U+F81C x3.
            oilBackground.set_text("\uf818\uf818\uf818");
            oilValue.set_text("\uf81c\uf81c\uf81c");
            oilGauge.setChildren(new WidgetModel[] {oilBackground,
                    oilValue, oilIcon, staticImage("Icon_OilTemp_F", 122, 170, 54, 54)});
            oilList.setChildren(new WidgetModel[] {oilGauge});
            ListItem coolantList = list("ListItem_CoolantTemp", size);
            Instruments coolantGauge = gaugeWidget("Instruments_CoolantTemp", size);
            coolantGauge.setChildren(new WidgetModel[] {text("TextArea_Value", 86, 108, 128, 74, digits)});
            coolantList.setChildren(new WidgetModel[] {coolantGauge});
            WidgetModel[] stock = {list("ListItem_BoostPressure", size), list("ListItem_GMeter", size),
                    coolantList, gauge("ListItem_Power").widgets[0], oilList};

            Gauge[] specs = {Gauge.BATTERY, Gauge.GEARBOX};
            for (int g = 0; g < specs.length; g++) {
                ListItem cloneList = list(specs[g].name, size);
                Instruments cloneGauge = gaugeWidget("Instruments_Power", size);
                TextArea value = text("TextLabel_Value", 54, 108, 146, 74, digits);
                TextArea unit = text("TextLabel_Unit", 114, 178, 70, 32, new FontAttribs("VWThesis_MIB_Light.ttf", 27));
                TextArea background = text("TextLabel_Value_Background", 86, 108, 130, 74, digits);
                cloneGauge.setChildren(new WidgetModel[] {background, value, unit});
                cloneList.setChildren(new WidgetModel[] {cloneGauge});
                CloneData data = new CloneData(5, 1);
                data.widgets[0] = cloneList;
                data.widgets[1] = cloneGauge;
                data.widgets[2] = background;
                data.widgets[3] = value;
                data.widgets[4] = unit;
                GaugeIcon.attach(cloneList, specs[g] == Gauge.BATTERY ? "battery.png" : "gearbox-c.png", true, data);
                GaugeIcon icon = GaugeIcon.find(cloneList);
                check(icon != null && icon.getParent() == cloneList, "icon starts on the list item");
                SportStyle.apply(stock, data, specs[g]);

                String where = specs[g].name + " in the " + size + " px tube: ";
                check(GaugeIcon.find(cloneList) == icon, where + "icon still found after the move");
                check(icon.getParent() == cloneGauge, where + "icon sits in the gauge next to the value, like the stock icon");
                check(cloneList.getChildCount() == 1 && cloneGauge.getChildCount() == 4, where + "icon moved, not copied");
                double[] iconBox = painted(icon, cloneList);
                double[] stockIconBox = painted(oilIcon, oilList);
                double[] valueBox = painted(value, cloneList);
                double[] stockValueBox = painted(oilValue, oilList);
                double centre = size / 2.0;
                check(near(valueBox[0] + valueBox[2] / 2, centre, 1), where + "value centred in the tube, got "
                        + (valueBox[0] + valueBox[2] / 2) + " of " + centre);
                check(near(stockValueBox[0] + stockValueBox[2] / 2, centre, 1), where + "stock value centred (model check)");
                check(near(iconBox[0] + iconBox[2] / 2, centre, 1), where + "icon centred in the tube, got "
                        + (iconBox[0] + iconBox[2] / 2) + " of " + centre);
                check(near(iconBox[1] + iconBox[3] / 2, stockIconBox[1] + stockIconBox[3] / 2, 1),
                        where + "icon at the height of the stock icon, got " + (iconBox[1] + iconBox[3] / 2)
                        + " vs " + (stockIconBox[1] + stockIconBox[3] / 2));
                check(near(iconBox[2], stockIconBox[2], 1) && near(iconBox[3], stockIconBox[3], 1),
                        where + "icon painted as large as the stock icon, got " + iconBox[2] + " vs " + stockIconBox[2]);
                // The stock value box is taller than its digits; the stock icon overlaps its bottom too.
                check(iconBox[1] > valueBox[1] + valueBox[3] / 2, where + "icon below the middle of the value");
                GaugeIcon.update(cloneList, "gearbox-f.png");
                check(GaugeIcon.find(cloneList) == icon, where + "unit switch updates the moved icon");
                icon.deInit();

                // Seven-segment digits over a dark "888" background, like the stock values.
                check(value.get_font().getSize() == 63, where + "seven-segment digits at the stock size, got "
                        + value.get_font().getSize());
                check(SevenSegment.width(specs[g], 63) <= value.get_width(), where + "digits fit the value box");
                long now = System.currentTimeMillis();
                boolean battery = specs[g] == Gauge.BATTERY;
                int reading = battery ? 1210 : 18;
                String shown = GaugePresentation.text(specs[g], reading, false, value, true, now);
                check(shown.equals(seg(battery ? "12.10" : "018")), where + "seven-segment value, got " + hex(shown));
                check(background.get_text().equals(SevenSegment.background(shown)), where + "unlit background, got "
                        + hex(background.get_text()));
                check(background.get_text().equals(battery ? seg("88.88") : oilBackground.get_text()),
                        where + "background like the stock one");
                double[] backBox = painted(background, cloneList);
                check(java.util.Arrays.equals(backBox, painted(value, cloneList)), where + "background box = value box");
                check(background.get_alignmentHorizontal() == value.get_alignmentHorizontal()
                        && background.get_alignmentVertical() == value.get_alignmentVertical()
                        && background.get_baselineOffset() == value.get_baselineOffset(), where + "background aligned like the value");
                check(background.get_font().getName().equals(value.get_font().getName())
                        && background.get_font().getSize() == value.get_font().getSize(), where + "background font = value font");
                check(background.get_colorForeground() == UNLIT, where + "background in the stock unlit colour");
                check(cloneGauge.getChild(0) == background && cloneGauge.getChild(1) == value,
                        where + "background painted before the value");
                String missing = GaugePresentation.text(specs[g], -1, false, value, true, now);
                check(missing.equals(seg(battery ? "--.--" : "---")), where + "no value: hyphens, got " + hex(missing));
                check(background.get_text().equals(SevenSegment.background(shown)), where + "background unchanged without a value");
                if (!battery) {
                    check(GaugePresentation.text(specs[g], 18, true, value, true, now).equals(seg("064")), where + "Fahrenheit");
                    check(GaugePresentation.text(specs[g], 136, false, value, true, now).equals(seg("136"))
                            && value.get_colorForeground() == Color.RED, where + "red over the limit");
                    GaugePresentation.text(specs[g], 18, false, value, true, now);
                }
                check(GaugePresentation.text(specs[g], reading, false, value, false, now).indexOf(SevenSegment.ZERO) < 0,
                        where + "Offroad keeps the plain text");
            }
        }
        System.out.println("Sport icon in the gauge container: centred and stock size in the 300 and 234 px tubes.");
    }

    private static final Color UNLIT = new Color(0xff242424);

    // Amundsen's 254 x 254 Sport tube starts with empty stock labels. When they fill in,
    // the readings keep the stock size and RPM switches to unpadded seven-segment digits.
    private static void checkStockLabelsFillLater() {
        int size = 254;
        FontAttribs digits = new FontAttribs("SkodaProScreen-Regular_Switched.ttf", 30);
        ListItem oilList = list("ListItem_OilTemp", size);
        Instruments oilGauge = gaugeWidget("Instruments_OilTemp", size);
        TextArea oilValue = text("TextArea_Value", 86, 108, 128, 74, digits);
        TextArea oilBackground = text("TextArea_Value_Background", 86, 108, 128, 74, digits);
        oilBackground.set_colorForeground(UNLIT);
        oilGauge.setChildren(new WidgetModel[] {oilBackground, oilValue,
                staticImage("Icon_OilTemp_C", 122, 170, 54, 54)});
        oilList.setChildren(new WidgetModel[] {oilGauge});
        WidgetModel[] stock = {gauge("ListItem_Power").widgets[0], oilList};
        check(!SportStyle.segmentLook(oilValue), "empty stock labels: no seven-segment look yet");

        Gauge[] specs = {Gauge.BATTERY, Gauge.RPM, Gauge.GEARBOX, Gauge.TORQUE};
        int[] readings = {1210, 850, 18, 45};
        String[] segmentTexts = {"12.10", "850", "018", "045"};
        TextArea[] values = new TextArea[specs.length];
        TextArea[] backgrounds = new TextArea[specs.length];
        for (int g = 0; g < specs.length; g++) {
            ListItem cloneList = list(specs[g].name, size);
            Instruments cloneGauge = gaugeWidget("Instruments_Power", size);
            values[g] = text("TextLabel_Value", 54, 108, 146, 74, digits);
            backgrounds[g] = text("TextLabel_Value_Background", 86, 108, 130, 74, digits);
            TextArea unit = text("TextLabel_Unit", 114, 178, 70, 32, new FontAttribs("SkinLight.ttf", 14));
            cloneGauge.setChildren(new WidgetModel[] {backgrounds[g], values[g], unit});
            cloneList.setChildren(new WidgetModel[] {cloneGauge});
            CloneData data = new CloneData(5, 1);
            data.widgets[0] = cloneList;
            data.widgets[1] = cloneGauge;
            data.widgets[2] = backgrounds[g];
            data.widgets[3] = values[g];
            data.widgets[4] = unit;
            SportStyle.apply(stock, data, specs[g]);
            check(values[g].get_font().getSize() == 30, specs[g].name + ": stock size at setup, got "
                    + values[g].get_font().getSize());
        }
        long now = System.currentTimeMillis();
        for (int g = 0; g < specs.length; g++) {
            String shown = GaugePresentation.text(specs[g], readings[g], false, values[g], true, now);
            check(shown.indexOf(SevenSegment.ZERO) < 0, specs[g].name + ": plain text while the stock labels are empty");
            check(values[g].get_font().getSize() == 30, specs[g].name + ": plain text keeps the stock size, got "
                    + values[g].get_font().getSize());
        }

        // The stock labels fill in, as logged on the unit: "888" background, "---" value.
        oilBackground.set_text(seg("888"));
        oilValue.set_text(seg("---"));
        for (int g = 0; g < specs.length; g++) {
            String where = specs[g].name + " after the stock labels filled in: ";
            String shown = GaugePresentation.text(specs[g], readings[g], false, values[g], true, now);
            check(shown.equals(seg(segmentTexts[g])), where + "seven-segment value, got " + hex(shown));
            check(values[g].get_font().getSize() == 30, where + "stock size 30, got " + values[g].get_font().getSize());
            check(backgrounds[g].get_font().getSize() == 30, where + "background at the value size");
            check(backgrounds[g].get_text().equals(SevenSegment.background(shown)), where + "unlit background");
        }
        check(GaugePresentation.text(Gauge.RPM, 0, false, values[1], true, now).equals(seg("0"))
                && backgrounds[1].get_text().equals(seg("8")), "Amundsen zero RPM uses one digit and one background segment");
        check(GaugePresentation.text(Gauge.RPM, -1, false, values[1], true, now).equals(seg("----")),
                "Amundsen keeps the missing RPM indication");
        System.out.println("Stock labels that fill in after setup: all readings at the stock size.");
    }

    // Stock formatter output (FixFormatBaseImpl.fmt*7Segment): fixed digit count, zero padded,
    // U+F810 + digit, U+F81B point, U+F81C hyphen.
    private static void checkSevenSegment() {
        check(SevenSegment.ZERO == '\uf810' && SevenSegment.POINT == '\uf81b' && SevenSegment.HYPHEN == '\uf81c'
                && SevenSegment.EIGHT == '\uf818', "firmware MonospaceConstants");
        check(SevenSegment.text(Gauge.BATTERY, 1210, false).equals(seg("12.10")), "battery 12.10");
        check(SevenSegment.text(Gauge.BATTERY, 985, false).equals(seg("09.85")), "battery below 10 V zero padded");
        check(SevenSegment.text(Gauge.BATTERY, 1405, false).equals(seg("14.05")), "battery 14.05");
        check(SevenSegment.text(Gauge.BATTERY, -1, false).equals(seg("--.--")), "battery missing");
        check(SevenSegment.text(Gauge.GEARBOX, 7, false).equals(seg("007")), "gearbox zero padded");
        check(SevenSegment.text(Gauge.GEARBOX, 150, true).equals(seg("302")), "gearbox Fahrenheit");
        check(SevenSegment.text(Gauge.GEARBOX, -1, true).equals(seg("---")), "gearbox missing");
        check(SevenSegment.text(Gauge.TORQUE, 45, false).equals(seg("045")), "torque");
        check(SevenSegment.text(Gauge.RPM, 850, false).equals(seg("0850")), "rpm idle");
        check(SevenSegment.text(Gauge.RPM, 6500, false).equals(seg("6500")), "rpm high");
        check(SevenSegment.text(Gauge.RPM, -1, false).equals(seg("----")), "rpm missing");
        // Advances of the unit's own font (VWThesis_MIB_Regular.ttf on a P0480T unit).
        check(SevenSegment.width(Gauge.BATTERY, 63) == 147, "12.10 width at the stock size");
        check(SevenSegment.width(Gauge.RPM, 63) == 137, "four RPM digits width at the stock size");
        check(SevenSegment.width(Gauge.GEARBOX, 63) == 103, "three digits like the stock 090");
        check(SevenSegment.fittingSize(Gauge.BATTERY, 63, 192) == 63, "12.10 fits the Sport value box");
        check(SevenSegment.fittingSize(Gauge.BATTERY, 63, 100) == 42, "too narrow a box shrinks the digits");
        // Plain digits of the same font are proportional: 1 363, 4 583, point 206, 7 474, 0 650.
        check(SevenSegment.width("14.70", 1000) == 2276, "plain text width from the font advances");
        check(SevenSegment.width(seg("12.10"), 63) == SevenSegment.width(Gauge.BATTERY, 63), "seven-segment text width");
        check(SevenSegment.fittingSize("14.70", 48, 200) == 48, "plain text that fits keeps the size");
        check(SevenSegment.fittingSize("14.70", 48, 100) == 43, "plain text wider than the room shrinks");
        check(SevenSegment.background(seg("12.10")).equals(seg("88.88")), "background keeps the point");
        check(SevenSegment.background(seg("---")).equals(seg("888")), "background of hyphens");
        check(SevenSegment.isSegments(seg("888")) && !SevenSegment.isSegments("888") && !SevenSegment.isSegments(""),
                "seven-segment detection");
        System.out.println("Seven-segment strings match the firmware formatter.");
    }

    private static String seg(String ascii) {
        StringBuilder out = new StringBuilder();
        for (char c : ascii.toCharArray()) {
            if (c == '.') out.append('\uf81b');
            else if (c == '-') out.append('\uf81c');
            else out.append((char) ('\uf810' + c - '0'));
        }
        return out.toString();
    }

    private static String hex(String text) {
        StringBuilder out = new StringBuilder();
        for (char c : text.toCharArray()) out.append(Integer.toHexString(c)).append(' ');
        return out.toString().trim();
    }

    // Painted box in the list item's pixels: children of a gauge are scaled by its width / skin.
    private static double[] painted(WidgetModel widget, WidgetModel root) {
        double x = widget.get_x(), y = widget.get_y(), w = widget.get_width(), h = widget.get_height();
        WidgetModel parent = widget.getParent();
        while (parent != null && parent != root) {
            double scale = parent instanceof InstrumentsModel ? parent.get_width() / (double) SKIN_BACKGROUND : 1;
            x = parent.get_x() + x * scale;
            y = parent.get_y() + y * scale;
            w *= scale;
            h *= scale;
            parent = parent.getParent();
        }
        check(parent == root, "widget is inside the list item");
        return new double[] {x, y, w, h};
    }

    private static boolean near(double a, double b, double tolerance) {
        return Math.abs(a - b) <= tolerance;
    }

    private static ListItem list(String name, int size) {
        ListItem list = new ListItem();
        list.init(false, 255, true, null, true, size, false, name, 0, new Insets(), true, size, 0, 0);
        return list;
    }

    private static Instruments gaugeWidget(String name, int size) {
        Instruments gauge = new Instruments();
        gauge.init(false, 255, true, null, true, size, false, name, 0, new Insets(), true, size, 0, 0);
        return gauge;
    }

    private static StaticImage staticImage(String name, int x, int y, int w, int h) {
        StaticImage image = new StaticImage();
        image.init(false, 255, true, null, true, h, false, name, 0, new Insets(), true, w, x, y);
        try {
            // set_image needs a running view; the stock skin sets the field at init.
            Field field = StaticImage.class.getDeclaredField("image");
            field.setAccessible(true);
            field.set(image, new Image());
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        return image;
    }

    private static TextArea text(String name, int x, int y, int w, int h, FontAttribs font) {
        TextArea text = new TextArea();
        text.init(false, 1, 0, 255, true, 0, 0, 0, Color.BLACK, Color.WHITE, Color.BLACK,
                Color.BLACK, 0, 0, null, true, font,
                Color.BLACK, 0, false, h, false, 0, 0, name, new Insets(), false,
                false, 0, "", new Insets(), true, 1, w, x, y);
        return text;
    }

    private static Object primitiveDefault(Object p, Method m, Object[] a) {
        switch (m.getName()) {
            case "hashCode": return System.identityHashCode(p);
            case "equals": return p == a[0];
            case "toString": return "proxy";
            case "is_visible": return true;
            case "get_alpha": return 255;
        }
        Class<?> r = m.getReturnType();
        if (r == boolean.class) return false;
        if (r == int.class) return 0;
        if (r == long.class) return 0L;
        if (r == float.class) return 0f;
        return null;
    }

    private static WidgetModel image(WidgetModel[] parent, String name, int x, int y, int w, int h) {
        return (WidgetModel) proxy(StaticImageModel.class, (p, m, a) -> {
            switch (m.getName()) {
                case "get_x": return x;
                case "get_y": return y;
                case "get_width": return w;
                case "get_height": return h;
                case "get_name": return name;
                case "get_image": return new Image();
                case "getParent": return parent[0];
                default: return primitiveDefault(p, m, a);
            }
        });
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
                AbstractViewHandler.class, boolean.class, long.class);
        paint.invoke(instrument, data, null, false, System.currentTimeMillis());
    }

    private static void checkReadingHold() {
        ReadingHold hold = new ReadingHold();
        check(hold.value(0, 0, 15100, 15100) == 0, "valid zero is a reading");
        check(hold.value(1, 8, 15200, 15200) == 8, "independent field");
        check(hold.value(0, 2, 15050, 15300) == 0, "older sample ignored");
        check(hold.missing(1, 15300) == 8, "one field does not overwrite another");
        check(Double.isNaN(hold.missing(0, 9000)), "clock rollback clears the hold");
    }
}
