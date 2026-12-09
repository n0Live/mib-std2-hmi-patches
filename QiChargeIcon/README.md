# QiChargeIcon

Restores the `Cl_5.4_WirelessCharging` icon in the MST2 status bar. The patch uses feature flag 435 (`isWirelessCharger`) to determine visibility and restores full opacity when the skin supplies zero alpha. The skin still selects the charging status image.

Build from the [project root](../README.md#build-with-docker) using the `qi-charge` option. Add `dist/QiChargeIcon.jar` to the HMI's `-Xbootclasspath/p` and restart the HMI. If another patch also replaces `de.vw.mib.widgets.AbstractWidget`, merge that change before installing both.

The build adds calls to the stock `AbstractWidget` initializer and visibility setter. Search `sloginfo` for `[QiChargeIcon]` to see the requested visibility and the coding flag.
