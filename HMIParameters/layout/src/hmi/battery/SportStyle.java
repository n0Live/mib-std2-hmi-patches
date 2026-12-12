package hmi.battery;

import de.vw.mib.graphics.Insets;
import de.vw.mib.graphics.font.FontAttribs;
import de.vw.mib.view.internal.CloneData;
import de.vw.mib.widgets.AbstractWidget;
import de.vw.mib.widgets.Container;
import de.vw.mib.widgets.ListItem;
import de.vw.mib.widgets.models.ContainerModel;
import de.vw.mib.widgets.models.ListItemModel;
import de.vw.mib.widgets.models.StaticImageModel;
import de.vw.mib.widgets.models.TextAreaModel;
import de.vw.mib.widgets.models.WidgetModel;
import java.util.Hashtable;
import java.util.Locale;
import java.util.WeakHashMap;

/**
 * Sport screen: the added gauges are cloned from the power tube, whose value label
 * uses the regular UI font. Copy the value box, font and icon position from a stock
 * temperature entry of the same tube so the added values look like the stock ones.
 * Leaves the clone unchanged when no usable stock entry is found.
 */
final class SportStyle {
    private static final Hashtable LOGGED = new Hashtable();

    private SportStyle() {
    }

    static void release(CloneData data) {
        TextAreaModel value = cloneValue(data);
        if (value == null) return;
        synchronized (SIZES) { SIZES.remove(value); }
        synchronized (SEGMENTS) { SEGMENTS.remove(value); }
    }

    static void apply(WidgetModel[] stock, CloneData data, Gauge gauge) {
        try {
            ListItem list = (ListItem) data.widgets[0];
            TextAreaModel value = cloneValue(data);
            ListItemModel donor = donor(stock);
            if (value == null || donor == null) {
                once("STYLE_NO_DONOR " + gauge.name, "GAUGES STYLE_NO_DONOR gauge=" + gauge.name
                        + " value=" + (value != null));
                return;
            }
            TextAreaModel stockValue = findValue(donor);
            if (stockValue == null || stockValue.get_width() < 10 || stockValue.get_height() < 10) {
                once("STYLE_NO_VALUE " + donor.get_name(), "GAUGES STYLE_NO_VALUE donor=" + donor.get_name());
                return;
            }
            StaticImageModel stockIcon = findIcon(donor, stockValue);
            TextAreaModel unit = cloneUnit(data);

            // Both entries live in the same tube; centre the donor geometry if sizes differ.
            int offsetX = (list.get_width() - donor.get_width()) / 2;
            int offsetY = (list.get_height() - donor.get_height()) / 2;

            int width = stockValue.get_width();
            int height = stockValue.get_height();
            int centerX = xIn(stockValue, donor) + offsetX + width / 2;
            int top = yIn(stockValue, donor) + offsetY;
            // Stock values have three digits; give longer readings room on both sides.
            int boxWidth = Math.min(Math.max(list.get_width(), width), width * 3 / 2);
            value.set_x(centerX - boxWidth / 2 - xIn(value.getParent(), list));
            value.set_y(top - yIn(value.getParent(), list));
            value.set_width(boxWidth);
            value.set_height(height);
            value.set_alignmentHorizontal(TextAreaModel.ALIGNMENTHORIZONTAL_CENTER);
            value.set_alignmentVertical(stockValue.get_alignmentVertical());
            value.set_baselineOffset(stockValue.get_baselineOffset());
            Insets padding = stockValue.get_padding();
            int side = padding == null ? 0 : Math.min(padding.left, padding.right);
            if (padding != null)
                value.set_padding(new Insets(padding.top, side, padding.bottom, side));
            value.set_shorten(false);
            if (stockValue.get_colorForeground() != null)
                value.set_colorForeground(stockValue.get_colorForeground());
            FontAttribs font = stockValue.get_font() == null ? null : new FontAttribs(stockValue.get_font());
            if (font != null) {
                // Start at the stock size and shrink only a text that does not fit the value box.
                // Seven-segment digits are narrow (the unit's font: 541/1000 em, point 159/1000):
                // 12.10 and four RPM digits fit at the stock size. On some skins the stock labels
                // are still empty here and fill in later, so fit() checks the size again for
                // every text that is shown.
                int stockSize = font.getSize();
                int room = boxWidth - 2 * side;
                if (segmentLook(stockValue))
                    font.setSize(SevenSegment.fittingSize(gauge, stockSize, room));
                value.set_font(font);
                synchronized (SIZES) {
                    SIZES.put(value, new int[] {stockSize, room});
                }
            }
            segments(data, list, value, stockValue);

            // Icon (and the unit text of gauges without an icon) go centred under the value, at
            // the height of the stock icon, or just below the value when no stock icon fits.
            // The stock icons sit centred under their value on every tube; an image elsewhere
            // in the entry (small side tubes) is not the icon.
            int markCenterX = centerX;
            int markCenterY;
            if (stockIcon != null)
                markCenterY = yIn(stockIcon, donor) + offsetY + stockIcon.get_height() / 2;
            else
                markCenterY = top + height + 2 + 27;
            // The stock icon is a child of the gauge (Instruments), like the value. The gauge paints
            // its children scaled to its size (AbstractInstrumentsUI: own width / skin background
            // width), so on the smaller side tubes an icon left on the list item is drawn unscaled,
            // too big and off centre. Put the icon into the value's container, as the stock one is.
            WidgetModel icon = ownIcon(list);
            if (icon != null) {
                ContainerModel parent = value.getParent() instanceof ContainerModel
                        ? (ContainerModel) value.getParent() : null;
                if (parent != null && parent != list && parent instanceof Container
                        && icon instanceof AbstractWidget)
                    moveInto(list, (AbstractWidget) icon, (Container) parent);
                int iconX = Math.max(0, markCenterX - icon.get_width() / 2);
                int iconY = stockIcon != null ? Math.max(0, markCenterY - icon.get_height() / 2)
                        : clamp(markCenterY - icon.get_height() / 2, 0, list.get_height() - icon.get_height());
                WidgetModel iconParent = icon.getParent();
                icon.set_x(iconX - xIn(iconParent, list));
                icon.set_y(iconY - yIn(iconParent, list));
            }
            if (unit != null && gauge.icon == null) {
                int unitWidth = Math.max(unit.get_width(), boxWidth);
                unit.set_width(unitWidth);
                unit.set_x(markCenterX - unitWidth / 2 - xIn(unit.getParent(), list));
                int unitTop = clamp(markCenterY - unit.get_height() / 2, top + height, list.get_height() - unit.get_height());
                unit.set_y(unitTop - yIn(unit.getParent(), list));
                unit.set_alignmentHorizontal(TextAreaModel.ALIGNMENTHORIZONTAL_CENTER);
            }

        } catch (RuntimeException e) {
            once("STYLE_FAILED " + gauge.name, "GAUGES STYLE_FAILED gauge=" + gauge.name + " " + e);
        } catch (LinkageError e) {
            once("STYLE_FAILED " + gauge.name, "GAUGES STYLE_FAILED gauge=" + gauge.name + " " + e);
        }
    }

    // Stock font size and text room of each styled value label: {size, room}.
    private static final WeakHashMap SIZES = new WeakHashMap();

    /**
     * Font size for a Sport text of a styled value: the stock size, smaller only when the text
     * would not fit the value box. The "888" background keeps the size of the value.
     */
    static void fit(TextAreaModel value, String text) {
        int[] size;
        synchronized (SIZES) {
            size = (int[]) SIZES.get(value);
        }
        if (size == null || text == null || value.get_font() == null) return;
        int wanted = SevenSegment.fittingSize(text, size[0], size[1]);
        if (value.get_font().getSize() != wanted) {
            value.set_font(resized(value.get_font(), wanted));
        }
        TextAreaModel[] labels;
        synchronized (SEGMENTS) {
            labels = (TextAreaModel[]) SEGMENTS.get(value);
        }
        TextAreaModel back = labels == null ? null : labels[0];
        if (back != null && back.get_font() != null && back.get_font().getSize() != wanted)
            back.set_font(resized(back.get_font(), wanted));
    }

    private static FontAttribs resized(FontAttribs font, int size) {
        FontAttribs copy = new FontAttribs(font);
        copy.setSize(size);
        return copy;
    }

    // Seven-segment look: the value label of each styled clone, with its "888" background label
    // (or null) and the stock value / background labels that show whether the skin uses the
    // seven-segment characters.
    private static final WeakHashMap SEGMENTS = new WeakHashMap();

    private static void segments(CloneData data, ListItem list, TextAreaModel value, TextAreaModel stockValue) {
        TextAreaModel stockBackground = background(stockValue);
        TextAreaModel back = cloneBackground(data, value);
        if (back != null && !paintsBefore(back, value)) back = null;
        if (back != null) {
            back.set_x(xIn(value, list) - xIn(back.getParent(), list));
            back.set_y(yIn(value, list) - yIn(back.getParent(), list));
            back.set_width(value.get_width());
            back.set_height(value.get_height());
            back.set_alignmentHorizontal(value.get_alignmentHorizontal());
            back.set_alignmentVertical(value.get_alignmentVertical());
            back.set_baselineOffset(value.get_baselineOffset());
            back.set_padding(value.get_padding());
            back.set_shorten(false);
            if (value.get_font() != null) back.set_font(new FontAttribs(value.get_font()));
            if (stockBackground != null && stockBackground.get_colorForeground() != null)
                back.set_colorForeground(stockBackground.get_colorForeground());
            back.set_text("");
        }
        synchronized (SEGMENTS) {
            SEGMENTS.put(value, new TextAreaModel[] {back, stockValue, stockBackground});
        }
    }

    /**
     * Sport text of an added value in the stock seven-segment look, or null to keep the plain
     * text: the value was not styled from a stock entry, or neither the stock entry's texts
     * nor its font show the seven-segment characters.
     */
    static String sevenSegment(Gauge gauge, int raw, boolean fahrenheit, TextAreaModel value) {
        TextAreaModel[] labels;
        synchronized (SEGMENTS) {
            labels = (TextAreaModel[]) SEGMENTS.get(value);
        }
        if (labels == null) return null;
        TextAreaModel back = labels[0];
        TextAreaModel stockValue = labels[1];
        TextAreaModel stockBackground = labels[2];
        boolean segmented = usesSegments(stockValue, stockBackground);
        if (!segmented) {
            if (back != null && back.get_text() != null && back.get_text().length() > 0) back.set_text("");
            return null;
        }
        String digits = gauge == Gauge.RPM && raw >= 0 && amundsenFont(stockValue.get_font())
                ? SevenSegment.format(raw, 0, 0)
                : SevenSegment.text(gauge, raw, fahrenheit);
        if (back != null) {
            String unlit = SevenSegment.background(digits);
            if (!unlit.equals(back.get_text())) back.set_text(unlit);
        }
        return digits;
    }

    private static boolean usesSegments(TextAreaModel stockValue, TextAreaModel stockBackground) {
        return (stockBackground != null && SevenSegment.isSegments(stockBackground.get_text()))
                || SevenSegment.isSegments(stockValue.get_text()) || vwFont(stockValue.get_font());
    }

    static boolean segmentLook(TextAreaModel stockValue) {
        return usesSegments(stockValue, background(stockValue));
    }
    private static boolean vwFont(FontAttribs font) {
        return font != null && font.getName() != null && font.getName().startsWith("VWThesis_MIB");
    }

    private static boolean amundsenFont(FontAttribs font) {
        return font != null && font.getName() != null && font.getName().startsWith("SkodaProScreen");
    }

    private static boolean isBackgroundName(String name) {
        return name != null && name.endsWith("_Value_Background");
    }

    // The stock "888" label: a sibling of the stock value.
    private static TextAreaModel background(TextAreaModel value) {
        WidgetModel parent = value.getParent();
        if (!(parent instanceof ContainerModel)) return null;
        WidgetModel[] siblings = ((ContainerModel) parent).getChildren();
        for (int i = 0; siblings != null && i < siblings.length; i++)
            if (siblings[i] != value && siblings[i] instanceof TextAreaModel && isBackgroundName(siblings[i].get_name()))
                return (TextAreaModel) siblings[i];
        return null;
    }

    private static TextAreaModel cloneBackground(CloneData data, TextAreaModel value) {
        for (int i = 1; i < data.widgets.length; i++)
            if (data.widgets[i] instanceof TextAreaModel && isBackgroundName(data.widgets[i].get_name()))
                return (TextAreaModel) data.widgets[i];
        return background(value);
    }

    // Children paint in array order: the background must come before the value in one container.
    private static boolean paintsBefore(WidgetModel first, WidgetModel second) {
        if (first.getParent() != second.getParent() || !(first.getParent() instanceof ContainerModel)) return false;
        WidgetModel[] children = ((ContainerModel) first.getParent()).getChildren();
        for (int i = 0; children != null && i < children.length; i++) {
            if (children[i] == first) return true;
            if (children[i] == second) return false;
        }
        return false;
    }

    static ListItemModel donor(WidgetModel[] stock) {
        ListItemModel best = null;
        int bestRank = Integer.MAX_VALUE;
        for (int i = 0; stock != null && i < stock.length; i++) {
            if (!(stock[i] instanceof ListItemModel)) continue;
            ListItemModel item = (ListItemModel) stock[i];
            int rank = rank(item.get_name());
            if (rank < bestRank && findValue(item) != null) {
                best = item;
                bestRank = rank;
            }
        }
        return best;
    }

    // Engine oil first, then coolant, then any other temperature entry.
    private static int rank(String name) {
        if (name == null) return Integer.MAX_VALUE;
        String lower = name.toLowerCase(Locale.ENGLISH);
        if (lower.startsWith("listitem_")) lower = lower.substring(9);
        if (lower.startsWith("oiltemp") || lower.startsWith("engineoiltemp")) return 0;
        if (lower.startsWith("coolant") || lower.startsWith("watertemp") || lower.startsWith("coolingwatertemp")) return 1;
        if (lower.indexOf("temp") >= 0) return 2;
        return Integer.MAX_VALUE;
    }

    private static boolean isValueName(String name) {
        return "TextLabel_Value".equals(name) || "TextArea_Value".equals(name);
    }

    private static boolean isUnitName(String name) {
        return "TextLabel_Unit".equals(name) || "TextArea_Unit".equals(name);
    }

    private static TextAreaModel cloneValue(CloneData data) {
        for (int i = 1; i < data.widgets.length; i++)
            if (data.widgets[i] instanceof TextAreaModel && isValueName(data.widgets[i].get_name()))
                return (TextAreaModel) data.widgets[i];
        return null;
    }

    private static TextAreaModel cloneUnit(CloneData data) {
        for (int i = 1; i < data.widgets.length; i++)
            if (data.widgets[i] instanceof TextAreaModel && isUnitName(data.widgets[i].get_name()))
                return (TextAreaModel) data.widgets[i];
        return null;
    }

    static TextAreaModel findValue(ContainerModel container) {
        WidgetModel[] children = container.getChildren();
        for (int i = 0; children != null && i < children.length; i++) {
            WidgetModel child = children[i];
            if (child instanceof TextAreaModel && isValueName(child.get_name())) return (TextAreaModel) child;
            if (child instanceof ContainerModel) {
                TextAreaModel nested = findValue((ContainerModel) child);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    // Same filters as GaugeIcon.stockIcon, searched in the stock entry's widget tree, and only
    // images centred under the stock value (within a quarter of its width) count.
    static StaticImageModel findIcon(ContainerModel donor, TextAreaModel value) {
        StaticImageModel[] best = new StaticImageModel[1];
        int[] bestScore = {Integer.MIN_VALUE};
        int[] place = {
            xIn(value, donor) + value.get_width() / 2,
            Math.max(12, value.get_width() / 4),
            yIn(value, donor) + value.get_height() / 2,
        };
        findIcon(donor, donor, place, best, bestScore);
        return best[0];
    }

    private static void findIcon(ContainerModel donor, ContainerModel container, int[] place,
                                 StaticImageModel[] best, int[] bestScore) {
        WidgetModel[] children = container.getChildren();
        for (int i = 0; children != null && i < children.length; i++) {
            WidgetModel child = children[i];
            if (child instanceof StaticImageModel) {
                StaticImageModel image = (StaticImageModel) child;
                int width = image.get_width();
                int height = image.get_height();
                if (width < 12 || height < 12 || width > 108 || height > 108 || image.get_image() == null) continue;
                String lower = image.get_name() == null ? "" : image.get_name().toLowerCase(Locale.ENGLISH);
                if (lower.indexOf("background") >= 0 || lower.indexOf("shadow") >= 0
                        || lower.indexOf("needle") >= 0 || lower.indexOf("scale") >= 0) continue;
                int score = -Math.abs(width - 54) - Math.abs(height - 54);
                if (lower.indexOf("icon") >= 0 || lower.indexOf("symbol") >= 0
                        || lower.indexOf("unit") >= 0 || lower.indexOf("picto") >= 0) score += 200;
                if (score < -50) continue;
                if (Math.abs(xIn(image, donor) + width / 2 - place[0]) > place[1]
                        || yIn(image, donor) + height / 2 <= place[2]) continue;
                if (score > bestScore[0]) {
                    best[0] = image;
                    bestScore[0] = score;
                }
            } else if (child instanceof ContainerModel) {
                findIcon(donor, (ContainerModel) child, place, best, bestScore);
            }
        }
    }

    // Detach the icon from the list item first: setChildren clears the parent of every widget
    // of the previous array, so attaching to the new container must come last.
    static boolean moveInto(ListItem list, AbstractWidget icon, Container host) {
        WidgetModel[] children = list.getChildren();
        int index = -1;
        for (int i = 0; children != null && i < children.length; i++)
            if (children[i] == icon) index = i;
        if (index < 0) return false;
        WidgetModel[] rest = new WidgetModel[children.length - 1];
        System.arraycopy(children, 0, rest, 0, index);
        System.arraycopy(children, index + 1, rest, index, children.length - index - 1);
        list.setChildren(rest);
        WidgetModel[] hosted = host.getChildren();
        int count = hosted == null ? 0 : hosted.length;
        WidgetModel[] combined = new WidgetModel[count + 1];
        if (count > 0) System.arraycopy(hosted, 0, combined, 0, count);
        combined[count] = icon;
        host.setChildren(combined);
        return true;
    }

    private static WidgetModel ownIcon(ListItem list) {
        WidgetModel[] children = list.getChildren();
        for (int i = 0; children != null && i < children.length; i++)
            if (children[i] instanceof GaugeIcon) return children[i];
        return null;
    }

    // Position of a widget relative to an ancestor (0 for the ancestor itself or null).
    static int xIn(WidgetModel widget, WidgetModel root) {
        int x = 0;
        while (widget != null && widget != root) {
            x += widget.get_x();
            widget = widget.getParent();
        }
        return x;
    }

    static int yIn(WidgetModel widget, WidgetModel root) {
        int y = 0;
        while (widget != null && widget != root) {
            y += widget.get_y();
            widget = widget.getParent();
        }
        return y;
    }

    private static int clamp(int v, int min, int max) {
        if (max < min) max = min;
        return Math.max(min, Math.min(max, v));
    }

    private static synchronized void once(String key, String message) {
        if (LOGGED.put(key, Boolean.TRUE) == null) GaugeDecoration.log(message);
    }
}
