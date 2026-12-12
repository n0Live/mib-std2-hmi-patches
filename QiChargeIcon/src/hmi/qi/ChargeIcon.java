package hmi.qi;

import de.vw.mib.widgets.internal.ServiceManager;
import hmi.patches.log.PatchLogger;

/** Corrects the visibility and initial opacity of the Qi status widget. */
public final class ChargeIcon {
    private static final String WIDGET = "Cl_5.4_WirelessCharging";
    private static final int WIRELESS_CHARGER = 435;
    private static int lastLogged = -1;

    private ChargeIcon() { }

    public static int alpha(int requested, String widget) {
        if (requested == 0 && WIDGET.equals(widget)) {
            PatchLogger.QI_CHARGE.info(WIDGET + ": skin alpha=0 -> 255");
            return 255;
        }
        return requested;
    }

    public static boolean visible(boolean requested, String widget) {
        try {
            if (WIDGET.equals(widget) && ServiceManager.configurationManager != null) {
                boolean coded = ServiceManager.configurationManager.isFeatureFlagSet(WIRELESS_CHARGER);
                int state = (requested ? 2 : 0) + (coded ? 1 : 0);
                if (state != lastLogged) {
                    lastLogged = state;
                    PatchLogger.QI_CHARGE.info(WIDGET + ": requested visible=" + requested + ", coded=" + coded);
                }
                return coded;
            }
        } catch (Throwable unavailable) {
            // Fall back to the skin value if coding is unavailable.
        }
        return requested;
    }
}
