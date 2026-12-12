package hmi.parameters;

import hmi.battery.BuiltinInstrument;
import hmi.battery.StockTemperatures;

import hmi.patches.log.PatchLogger;
import de.vw.mib.view.internal.*;
import de.vw.mib.widgets.*;
import de.vw.mib.widgets.models.*;
import de.vw.mib.widgets.interfaces.*;
import de.vw.mib.widgets.list.ListItemTransfer;
import de.vw.mib.widgets.event.OutEventListener;
import de.vw.mib.widgets.internal.ServiceManager;
import java.util.*;
import java.io.*;

/** Explicit lifecycle integration in AbstractViewHandler; scoped to the Sport and Offroad displays. */
public final class InstrumentPanel implements Runnable {
    private static final Hashtable sessions = new Hashtable();
    private static final Hashtable heldReadings = new Hashtable();
    private static final SelectionStore choices = new SelectionStore(new File(System.getProperty(
        "hmi.parameters.selection.path", "/tsd/var/hmi-parameters.selection")));
    final AbstractViewHandler owner;
    final boolean sport;
    private final boolean driveModeOffroad;
    private final Instrument[] instruments;
    private final String template;
    private final Vector slots = new Vector();
    private de.vw.mib.timer.Timer timer;
    private boolean active;
    private InstrumentPanel(AbstractViewHandler h, boolean sport, boolean driveModeOffroad) {
        owner = h;
        this.sport = sport;
        this.driveModeOffroad = driveModeOffroad;
        String screen = sport ? InstrumentProvider.SPORT : driveModeOffroad
            ? InstrumentProvider.DRIVE_MODE_OFFROAD : InstrumentProvider.OFFROAD;
        instruments = Instruments.forScreen(screen);
        template = sport ? "ListItem_Power" : "ListItem_OilTemp";
    }

    public static void install(AbstractViewHandler h) {
        boolean sport = "CAR_SPORT_DISPLAY".equals(h.getName());
        boolean driveModeOffroad = isDriveModeOffroad(h.getName(), h.getClass().getName());
        boolean offroad = (h.getName() != null && h.getName().startsWith("CAR_MAIN_OFFROAD"))
            || h.getClass().getName().endsWith(".Cmop");
        if ((!sport && !offroad && !driveModeOffroad) || sessions.containsKey(h))
            return;
        InstrumentPanel s = new InstrumentPanel(h, sport, driveModeOffroad);
        try {
            s.scan(h.getView());
            if (s.slots.size() != 3)
                throw new IllegalStateException("expected 3 tube lists, found " + s.slots.size());
            choices.start();
            sessions.put(h, s);
            for (int i = 0; i < s.slots.size(); i++)
                ((Slot) s.slots.elementAt(i)).install();
            PatchLogger.PARAMETERS.info("GAUGES INSTALLED " + s.instruments.length + " items per tube; view=" + h.getName());
        } catch (Throwable e) {
            PatchLogger.PARAMETERS.error("GAUGES INSTALL_FAILED view=" + h.getName() + " " + e);
            s.rollback();
            sessions.remove(h);
        }
    }

    public static boolean isDriveModeOffroad(String viewName, String handlerName) {
        return "PO_MISC_FPA_SKODA_OFFROAD".equals(viewName) || handlerName.endsWith(".Pmfso");
    }

    private void scan(WidgetModel w) {
        if (w instanceof FlowList) {
            FlowList flow = (FlowList) w;
            boolean namedTube = w.get_name() != null && w.get_name().indexOf("Tube") >= 0;
            if (driveModeOffroad || namedTube) {
                ListItemModel source = findTemplate(flow);
                if (source != null)
                    slots.addElement(new Slot(flow, source, slots.size()));
                else if (!driveModeOffroad)
                    throw new IllegalStateException("unexpected tube structure: " + flow.get_name());
            }
        }
        if (w instanceof ContainerModel) {
            WidgetModel[] c = ((ContainerModel) w).getChildren();
            if (c != null)
                for (int i = 0; i < c.length; i++)
                    scan(c[i]);
        }
    }

    private ListItemModel findTemplate(FlowList flow) {
        if (flow.getWidgetCloneFactory() == null || flow.getChildren() == null)
            return null;
        int count = 0;
        ListItemModel preferred = null;
        ListItemModel fallback = null;
        WidgetModel[] c = flow.getChildren();
        for (int i = 0; i < c.length; i++) {
            if (c[i] instanceof ListItemModel) {
                count++;
                ListItemModel item = (ListItemModel) c[i];
                if (template.equals(item.get_name()))
                    preferred = item;
                else if (driveModeOffroad && fallback == null && isInstrumentTemplate(item))
                    fallback = item;
            }
        }
        // The popup uses the same stock instrument IDs, but its skin can name the widgets differently.
        if (!driveModeOffroad && count != 5)
            return null;
        return preferred != null ? preferred : fallback;
    }

    private static boolean isInstrumentTemplate(ListItemModel item) {
        Object data = item.getCloneData();
        if (!(data instanceof CloneData))
            return false;
        WidgetModel[] widgets = ((CloneData) data).widgets;
        boolean instrument = false;
        boolean value = false;
        for (int i = 1; i < widgets.length; i++) {
            if (widgets[i] instanceof InstrumentsModel)
                instrument = true;
            if (widgets[i] instanceof TextAreaModel && BuiltinInstrument.isValueLabel(widgets[i]))
                value = true;
        }
        return instrument && value;
    }

    public static void activate(AbstractViewHandler h) {
        InstrumentPanel s = (InstrumentPanel) sessions.get(h);
        if (s == null)
            return;
        try {
            s.active = true;
            for (int i = 0; i < s.slots.size(); i++)
                ((Slot) s.slots.elementAt(i)).activate();
            s.run();
            if (!s.active)
                return;
            s.timer = ServiceManager.timerManager.createTimer(
                "HMI Instruments", 250, true, s, ServiceManager.eventDispatcher);
            s.timer.start();
            PatchLogger.PARAMETERS.info("GAUGES ACTIVE UI timer");
        } catch (Throwable e) {
            PatchLogger.PARAMETERS.error("GAUGES ACTIVATE_FAILED " + e);
            s.stop();
        }
    }

    public static void deactivate(AbstractViewHandler h) {
        InstrumentPanel s = (InstrumentPanel) sessions.get(h);
        if (s != null) {
            s.stop();
            choices.flush();
        }
    }

    // FlowList applies this to absolute index writes from the stock view and layout.
    // User scrolling uses the target selection and updates offroadChoice through its event.
    public static int offroadSelection(FlowList flow, int requested) {
        WidgetCloneFactory factory = flow.getWidgetCloneFactory();
        if (requested < 0 || !(factory instanceof Slot))
            return requested;
        Slot slot = (Slot) factory;
        if (!slot.listening || slot.offroadChoice == null)
            return requested;
        int saved = slot.findChoice(slot.offroadChoice);
        if (saved < 0) slot.fallbackIndex = requested;
        return saved >= 0 ? saved : requested;
    }

    public static void dispose(AbstractViewHandler h) {
        InstrumentPanel s = (InstrumentPanel) sessions.remove(h);
        if (s == null)
            return;
        s.stop();
        choices.flush();
        for (int i = 0; i < s.slots.size(); i++)
            try {
                ((Slot) s.slots.elementAt(i)).dispose(true);
            } catch (Throwable e) {
                PatchLogger.PARAMETERS.error("GAUGES DISPOSE_FAILED " + e);
            }
        PatchLogger.PARAMETERS.info("GAUGES DISPOSED");
    }

    private void stop() {
        active = false;
        if (timer != null) {
            timer.stop();
            timer = null;
        }
        for (int i = 0; i < slots.size(); i++)
            ((Slot) slots.elementAt(i)).deactivate();
    }

    private void rollback() {
        stop();
        for (int i = slots.size() - 1; i >= 0; i--)
            try {
                ((Slot) slots.elementAt(i)).dispose(false);
            } catch (Throwable e) {
                PatchLogger.PARAMETERS.error("GAUGES ROLLBACK_FAILED " + e);
            }
    }

    public void run() {
        if (!active)
            return;
        try {
            long now = System.currentTimeMillis();
            for (int i = 0; i < slots.size(); i++)
                ((Slot) slots.elementAt(i)).refresh(now);
        } catch (Throwable e) {
            PatchLogger.PARAMETERS.error("GAUGES UPDATE_FAILED view=" + owner.getName() + " " + e);
            stop();
        }
    }

    private static final class DisplayEntry {
        final Instrument instrument;
        final CloneData data;
        final ReadingHold readings;
        Instrument.Display display;

        DisplayEntry(Instrument instrument, Instrument.Display display, CloneData data) {
            this.instrument = instrument;
            this.display = display;
            this.data = data;
            this.readings = holdFor(instrument.id());
        }
    }

    private static synchronized ReadingHold holdFor(String id) {
        ReadingHold hold = (ReadingHold) heldReadings.get(id);
        if (hold == null) {
            hold = new ReadingHold();
            heldReadings.put(id, hold);
        }
        return hold;
    }

    private final class Slot implements WidgetCloneFactory, ListItemTransfer, OutEventListener {
        final FlowList flow;
        final WidgetModel[] originalChildren;
        final WidgetCloneFactory factory;
        final ListItemTransfer transfer;
        final Vector owned = new Vector();
        final Hashtable displays = new Hashtable();
        final ListItemModel source;
        final int position;
        boolean installed;
        final Vector masters = new Vector();
        int mapping = -1;
        boolean listening;
        String pendingChoice;
        String offroadChoice;
        int fallbackIndex = -1;
        long restoreFrom;
        long restoreUntil;
        long lastRestoreCheck;
        boolean waitingForChoices;
        private Instrument.SelectionAware activeDisplay;
        Slot(FlowList f, ListItemModel source, int position) {
            flow = f;
            this.source = source;
            this.position = position;
            originalChildren = f.getChildren();
            factory = f.getWidgetCloneFactory();
            transfer = f.getListItemTransfer();
        }

        void install() {
            installed = true;
            Vector entries = new Vector();
            Hashtable names = new Hashtable();
            for (int i = 0; i < originalChildren.length; i++) {
                String name = originalChildren[i].get_name();
                if (name != null) names.put(name, Boolean.TRUE);
            }
            for (int i = 0; i < instruments.length; i++) {
                if (names.containsKey(instruments[i].id())) continue;
                ListItemModel item = make(instruments[i], true);
                if (item != null) entries.addElement(item);
            }
            WidgetModel[] children = new WidgetModel[originalChildren.length + entries.size()];
            System.arraycopy(originalChildren, 0, children, 0, originalChildren.length);
            for (int i = 0; i < entries.size(); i++)
                children[originalChildren.length + i] = (WidgetModel) entries.elementAt(i);
            flow.setWidgetCloneFactory(this);
            flow.setListItemTransfer(this);
            flow.setChildren(children);
        }

        ListItemModel make(Instrument instrument, boolean master) {
            ListItemModel template = source;
            if (instrument instanceof Instrument.WithTemplate) {
                String id = ((Instrument.WithTemplate)instrument).templateId();
                for (int i = 0; i < originalChildren.length; i++)
                    if (originalChildren[i] instanceof ListItemModel && id.equals(originalChildren[i].get_name()))
                        template = (ListItemModel)originalChildren[i];
            }
            CloneData data = createItem(instrument, template);
            Instrument.Display display = null;
            try {
                display = instrument.mount(data, template, owner, sport, master);
                if (display == null) throw new IllegalStateException("instrument returned no display");
                if (sport && instrument instanceof BuiltinInstrument)
                    ((BuiltinInstrument) instrument).applySportStyle(originalChildren, data);
            } catch (RuntimeException e) {
                data = mountFailed(instrument, master, data, e);
            } catch (LinkageError e) {
                data = mountFailed(instrument, master, data, e);
            }
            if (data == null) return null;
            ListItemModel item = (ListItemModel) data.widgets[0];
            DisplayEntry entry = new DisplayEntry(instrument, display, data);
            owned.addElement(data);
            displays.put(item, entry);
            if (master) masters.addElement(item);
            update(entry, System.currentTimeMillis());
            return item;
        }

        private CloneData createItem(Instrument instrument, ListItemModel template) {
            CloneData data = owner.hmiInstrumentClone(template);
            ListItemModel item = (ListItemModel) data.widgets[0];
            item.set_name(instrument.id());
            item.setListItemControl(null);
            item.set_limitation(-1);
            item.set_visible(true);
            item.set_enabled(true);
            item.setDummy(false);
            return data;
        }

        private CloneData mountFailed(Instrument instrument, boolean master, CloneData data, Throwable error) {
            destroy(data, false);
            PatchLogger.PARAMETERS.warn("INSTRUMENT MOUNT_FAILED " + instrument.id() + " " + error);
            if (master) return null;
            // FlowList needs a clone for an already registered master.
            CloneData fallback = createItem(instrument, source);
            for (int i = 1; i < fallback.widgets.length; i++) fallback.widgets[i].set_visible(false);
            return fallback;
        }

        public WidgetCloneable createWidgetCloneable(WidgetCloneable widget) {
            DisplayEntry entry = (DisplayEntry) displays.get(widget);
            return entry == null ? factory.createWidgetCloneable(widget)
                                 : (WidgetCloneable) make(entry.instrument, false);
        }

        public void destroyWidgetCloneable(WidgetCloneable widget) {
            CloneData data = (CloneData) widget.getCloneData();
            if (owned.removeElement(data)) {
                displays.remove(widget);
                destroy(data, false);
            } else {
                factory.destroyWidgetCloneable(widget);
            }
        }

        public boolean transferData(ListItemModel item, int column, int row) {
            DisplayEntry entry = (DisplayEntry) displays.get(item);
            if (entry != null) {
                update(entry, System.currentTimeMillis());
                return true;
            }
            return transfer != null && transfer.transferData(item, column, row);
        }

        void refresh(long now) {
            StockTemperatures.refresh(originalChildren, owner);
            restoreChoice(now);
            int index = flow.get_absSelectedIndex();
            ListItemModel centred = index < 0 ? null : flow.getItemMaster(index);
            DisplayEntry selected = centred == null ? null : (DisplayEntry) displays.get(centred);
            select(selected != null && selected.display instanceof Instrument.SelectionAware
                    ? (Instrument.SelectionAware) selected.display : null);
            long renderTime = System.currentTimeMillis();
            boolean scrolling = flow.isSnapAnimationActive();
            for (int i = 0; i < owned.size(); i++) {
                CloneData data = (CloneData) owned.elementAt(i);
                DisplayEntry entry = (DisplayEntry) displays.get(data.widgets[0]);
                if (entry == null) continue;
                if (!scrolling && entry.display instanceof Instrument.SelectionAware
                        && (selected == null || selected.instrument != entry.instrument)) continue;
                update(entry, renderTime);
            }
        }

        private void select(Instrument.SelectionAware next) {
            if (activeDisplay == next) return;
            Instrument.SelectionAware previous = activeDisplay;
            activeDisplay = null;
            notifySelection(previous, false);
            if (notifySelection(next, true)) activeDisplay = next;
        }

        private boolean notifySelection(Instrument.SelectionAware display, boolean active) {
            if (display == null) return false;
            try {
                display.selected(active);
                return true;
            } catch (RuntimeException e) {
                PatchLogger.PARAMETERS.warn("INSTRUMENT SELECTION_FAILED " + e);
            } catch (LinkageError e) {
                PatchLogger.PARAMETERS.warn("INSTRUMENT SELECTION_FAILED " + e);
            }
            return false;
        }

        private void update(DisplayEntry entry, long now) {
            if (entry.display == null) return;
            try {
                entry.display.update(now, entry.readings);
            } catch (RuntimeException e) {
                fail(entry, e);
            } catch (LinkageError e) {
                fail(entry, e);
            }
        }

        private void fail(DisplayEntry entry, Throwable error) {
            if (activeDisplay == entry.display) select(null);
            entry.display = null;
            WidgetModel[] children = ((ListItemModel) entry.data.widgets[0]).getChildren();
            for (int i = 0; i < children.length; i++) children[i].set_visible(false);
            PatchLogger.PARAMETERS.warn("INSTRUMENT UPDATE_FAILED " + entry.instrument.id() + " " + error);
        }

        String choiceKey() {
            if (driveModeOffroad)
                return "FPA_OFFROAD.Tube" + (position + 1);
            return sport ? flow.get_name() : "CAR_MAIN_OFFROAD." + flow.get_name();
        }

        void activate() {
            waitingForChoices = true;
            fallbackIndex = -1;
            prepareRestore(System.currentTimeMillis());
            mapping = flow.getController().getOutEventMapping("selectionChanged");
            flow.getController().setOutEventMapping("selectionChanged", -1);
            flow.getController().addOutEventListener(this);
            listening = true;
            PatchLogger.PARAMETERS.info("GAUGES TUBE " + flow.get_name() + " itemCount=" + flow.get_itemCount());
        }

        private void prepareRestore(long now) {
            if (!waitingForChoices || !choices.ready()) return;
            waitingForChoices = false;
            pendingChoice = choices.get(choiceKey());
            if (pendingChoice == null && !sport && !driveModeOffroad)
                pendingChoice = choices.get(owner.getName() + "." + flow.get_name());
            if (!sport) offroadChoice = pendingChoice;
            setRestoreWindow(now);
        }

        private void setRestoreWindow(long now) {
            restoreFrom = driveModeOffroad ? now : now + 500;
            restoreUntil = now + 2000;
            lastRestoreCheck = now;
        }

        void restoreChoice(long now) {
            prepareRestore(now);
            if (now < lastRestoreCheck) setRestoreWindow(now);
            lastRestoreCheck = now;
            if (pendingChoice == null || now < restoreFrom)
                return;
            // The active view can still be applying its stock selection or building the list LUT.
            int i = findChoice(pendingChoice);
            if (i >= 0) {
                int enabled = flow.getEnabledIndexByAbsIndex(i);
                flow.disableAnimations();
                try {
                    if (!sport)
                        flow.stopSnapAnimation();
                    flow.set_absSelectedIndex(i);
                    // A matching index does not mean the vertical list is already centred.
                    if (!sport || flow.getTargetSelectedIndex() != enabled)
                        flow.setTargetSelectedIndex(enabled, 0);
                } finally {
                    flow.enableAnimations();
                }
                if (flow.get_absSelectedIndex() == i && flow.getTargetSelectedIndex() == enabled) {
                    hmi.diag.Probe.debugEvent("GAUGES CHOICE_RESTORED " + choiceKey() + " " + pendingChoice);
                    pendingChoice = null;
                    return;
                }
            }
            if (now >= restoreUntil) {
                PatchLogger.PARAMETERS.warn("GAUGES CHOICE_UNAVAILABLE " + choiceKey() + " " + pendingChoice);
                pendingChoice = null;
            }
        }

        int findChoice(String name) {
            int enabledCount = flow.getEnabledItemCount();
            for (int enabled = 0; enabled < enabledCount; enabled++) {
                int index = flow.getAbsIndexByEnabledIndex(enabled);
                if (index < 0)
                    continue;
                ListItemModel item = flow.getItemMaster(index);
                if (item != null && name.equals(item.get_name()))
                    return index;
            }
            return -1;
        }

        void deactivate() {
            select(null);
            if (listening) {
                flow.getController().removeOutEventListener(this);
                flow.getController().setOutEventMapping("selectionChanged", mapping);
                listening = false;
            }
            pendingChoice = null;
            offroadChoice = null;
            waitingForChoices = false;
            fallbackIndex = -1;
        }

        void dispose(boolean alreadyDeinit) {
            if (!installed)
                return;
            deactivate();
            flow.setChildren(originalChildren);
            flow.setWidgetCloneFactory(factory);
            flow.setListItemTransfer(transfer);
            while (owned.size() > 0) {
                CloneData d = (CloneData) owned.lastElement();
                owned.removeElementAt(owned.size() - 1);
                displays.remove(d.widgets[0]);
                destroy(d, alreadyDeinit && masters.contains(d.widgets[0]));
            }
        }

        private void destroy(CloneData data, boolean alreadyDeinitialized) {
            if (sport) BuiltinInstrument.releaseSportStyle(data);
            owner.hmiInstrumentDestroy(data, alreadyDeinitialized);
        }

        void selected(String name, int index) {
            if (!listening || waitingForChoices || pendingChoice != null || !"selectionChanged".equals(name) || index < 0)
                return;
            // The vertical outline reports an absolute index. Other outlines report an enabled index.
            if (flow.get_outline() != FlowListModel.OUTLINE_VERTICAL) {
                index = index < flow.getEnabledItemCount() ? flow.getAbsIndexByEnabledIndex(index) : -1;
            } else {
                int enabled = 0;
                while (enabled < flow.getEnabledItemCount() && flow.getAbsIndexByEnabledIndex(enabled) != index)
                    enabled++;
                if (enabled == flow.getEnabledItemCount())
                    return;
            }
            if (index < 0)
                return;
            // A stock selection can fire while a saved add-on is absent.
            if (fallbackIndex == index && offroadChoice != null && findChoice(offroadChoice) < 0)
                return;
            ListItemModel m = flow.getItemMaster(index);
            if (m == null || m.get_name() == null)
                return;
            if (!sport)
                offroadChoice = m.get_name();
            choices.remember(choiceKey(), m.get_name());
        }

        public void outListItemEventFired(String n, int a, int b, int c, int d, String s, long id) {
            selected(n, a);
        }

        public void outIntegerEventFired(String n, int v) {
            selected(n, v);
        }

        public void outHMIEventFired(String n) {
        }

        public void outBooleanEventFired(String n, boolean v) {
        }

        public void outStringEventFired(String n, String v) {
        }

        public void outPointEventFired(String n, int a, int b, int c, int d) {
        }

        public void outSpellerEventFired(String n, String s, int a, int b, int c) {
        }
    }
}
