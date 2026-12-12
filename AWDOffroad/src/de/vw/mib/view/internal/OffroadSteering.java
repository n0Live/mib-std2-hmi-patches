package de.vw.mib.view.internal;

import de.vw.mib.datapool.ModelDatapool;

/** Steering input shared by the native offroad view and the DriveMode popup. */
public final class OffroadSteering {
    private OffroadSteering() { }

    public static float angle(AbstractViewHandler view) {
        ModelDatapool model=view.services.getModelDatapool();
        if (!model.getBoolean(59582)) return 0;
        int angle=model.getInteger(28783);
        // The stock steering script reverses the sign and clamps to ±49°.
        return -(float)Math.max(-49,Math.min(49,angle));
    }
}
