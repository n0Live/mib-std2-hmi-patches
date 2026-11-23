package hmi.battery;

import hmi.patches.log.PatchLogger;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Hashtable;
import de.vw.mib.graphics.Color;
import de.vw.mib.graphics.Insets;
import de.vw.mib.widgets.DynamicImage;
import de.vw.mib.widgets.ListItem;
import de.vw.mib.widgets.models.WidgetModel;
import de.vw.mib.widgets.ui.DynamicImageUI;
import org.dsi.ifc.global.ResourceLocator;

final class GaugeIcon {
    private static final Hashtable EXTRACTED = new Hashtable();

    private static final Hashtable REPORTED = new Hashtable();

    private GaugeIcon() {
    }

    private static void reportFailure(String name, Exception error) {
        if (REPORTED.put(name, Boolean.TRUE) == null) {
            PatchLogger.PARAMETERS.warn("GAUGES ICON_FAILED " + name + " " + error);
        }
    }

    static void attach(ListItem item, String name, boolean master) {
        try {
            ResourceLocator locator = resource(name);
            DynamicImage icon = new DynamicImage();
            icon.init(false, 255, false, Color.WHITE, 0, null, Color.WHITE, 0, new Insets(), Color.WHITE,
                Color.WHITE, true, Color.WHITE, Color.WHITE, null, true, 54, null, null, null, locator, false,
                "GaugeIcon", false, 0, null, 0, false, 0, false, new Insets(), 0, 0, false, true, 54,
                (item.get_width() - 54) / 2, 140, 0);
            icon.setUI(new DynamicImageUI());
            icon.set_visible(true);
            icon.set_alpha(255);
            WidgetModel[] children = item.getChildren();
            WidgetModel[] expanded = new WidgetModel[children.length + 1];
            System.arraycopy(children, 0, expanded, 0, children.length);
            expanded[children.length] = icon;
            item.setChildren(expanded);
            if (!master) {
                icon.init(item.getView());
                icon.activate();
            }
        } catch (Exception e) {
            reportFailure(name, e);
        }
    }

    static void update(ListItem item, String name) {
        WidgetModel[] children = item.getChildren();
        for (int i = 0; i < children.length; i++) {
            if (!(children[i] instanceof DynamicImage) || !"GaugeIcon".equals(children[i].get_name())) {
                continue;
            }
            DynamicImage icon = (DynamicImage) children[i];
            try {
                ResourceLocator locator = resource(name);
                if (icon.get_imageResource() != locator)
                    icon.set_imageResource(locator);
            } catch (IOException e) {
                reportFailure(name, e);
            }
            return;
        }
    }

    // The native image loader accepts a local file URL. Extract each PNG
    // once per HMI process, with the copies stored in RAM.
    private static ResourceLocator resource(String name) throws IOException {
        ResourceLocator cached = (ResourceLocator) EXTRACTED.get(name);
        if (cached != null)
            return cached;
        InputStream in = GaugeIcon.class.getResourceAsStream("/hmi/gauges/" + name);
        if (in == null)
            throw new IOException("Missing bundled icon " + name);
        File file = new File("/dev/shmem/hmi-gauge-" + name);
        try {
            FileOutputStream out = new FileOutputStream(file);
            try {
                byte[] buffer = new byte[512];
                int count;
                while ((count = in.read(buffer)) != -1)
                    out.write(buffer, 0, count);
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
        ResourceLocator locator = new ResourceLocator(file.toURL().toExternalForm());
        EXTRACTED.put(name, locator);
        return locator;
    }
}
