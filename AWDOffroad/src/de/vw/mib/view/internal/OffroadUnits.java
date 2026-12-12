package de.vw.mib.view.internal;

import de.vw.mib.asl.api.system.ASLSystemFactory;
import de.vw.mib.asl.api.system.ASLSystemAPI;

/** Uses the same unit enum and translated pair as the stock speed selectors. */
public final class OffroadUnits {
    private OffroadUnits() { }

    public static int speedUnit() {
        ASLSystemAPI system = ASLSystemFactory.getSystemApi();
        return system == null ? -1 : system.getSpeedUnit();
    }

    public static String label(AbstractViewHandler view, int unit) {
        String[] labels = view.services.getI18nDatapool().getStrings(73);
        return labels != null && unit >= 0 && unit < labels.length && labels[unit]!=null ? labels[unit] : "";
    }
}
