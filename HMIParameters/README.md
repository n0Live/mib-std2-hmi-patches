# HMIParameters

Adds gauges to the MIB2 STD2 Sport and Off-road screens.

| Gauge | Screen | Scale |
| --- | --- | --- |
| Battery voltage | Sport and Off-road | 8–16 V |
| Transmission oil temperature | Sport and Off-road | 50–150 °C / 120–310 °F |
| Engine torque | Sport and Off-road | 0–600 Nm |
| Engine speed | Sport | 0-6000 RPM (diesel) or 0-8000 RPM (petrol and other fuel types) |

Valid transmission temperature readings below the scale minimum remain visible. The needle stays at the start of the scale. An unavailable reading shows `- - -`.

Battery voltage and transmission oil temperature come with the mid-frequency vehicle data, 7.5–11.9 s apart on a P0480T unit. The last valid reading stays visible for 30 s, and invalid or unavailable states shorter than 3 s are ignored, so these gauges do not drop to `- - -` between samples. Torque and engine speed keep the 5 s limit. When the clock moves behind a stored timestamp, the corresponding gauge waits for a new valid sample.

Each tube keeps its selected gauge independently. The patch saves the selection to `/tsd/var/hmi-battery.selection` after scrolling settles and restores it when Sport or Off-road opens, including when the HMI starts on that screen.

The Off-road popup opened by the drive mode selector offers the same gauges.

Battery and gearbox icons align with the stock image widget where available. The Off-road gearbox reading is centered and includes a degree sign. Sport shows the gearbox temperature as three digits with leading zeroes.

On Sport, each gauge copies the value box, font and icon position of a stock temperature entry in its tube (engine oil first, then coolant). The icon moves into the gauge widget like the stock icon, so the 234 px side tubes scale it the same way as the 300 px middle tube. Where the stock entry uses the seven-segment look, the reading uses the firmware's seven-segment characters (U+F810–U+F819, point U+F81B, hyphen U+F81C) over an unlit background. Gearbox oil and torque use three digits and battery voltage uses `dd.dd`. VW shows engine speed with four digits, including leading zeroes. On Amundsen the engine speed uses as many digits as needed. Hyphens indicate unavailable readings.

Sport screen before and after these changes, with the added gauge in the left tube and the stock engine oil and coolant temperatures in the middle and right tubes:

![Gearbox oil temperature in the left Sport tube, before and after](docs/sport-gearbox-before-after.jpg)

![Battery voltage in the left Sport tube, before and after](docs/sport-battery-before-after.jpg)

The needle and value turn red from 5000 RPM for diesel engines or 6000 RPM for petrol engines. Battery voltage turns red at or below 11.5 V (11.8 V with fresh, positive engine RPM) or at or above 15.2 V. The gearbox oil, coolant, and engine oil temperature limits are 135 °C, 115 °C, and 125 °C respectively, with red shown above the limit.

The build embeds the PNG assets from `resources/hmi/gauges` and verifies the gauge layout and thresholds.

Build from the [project root](../README.md#build-with-docker) using the `parameters` option. Add `dist/HMIParameters.jar` to the HMI's `-Xbootclasspath/p` and restart the HMI.

Search `sloginfo` for `[HMIParameters]`. Gauge diagnostics (sample gaps, shown and hidden changes with their reason, the stock Sport widget tree) are also written to `/dev/shmem/hmiparameters-gauges.log` (at most 600 lines), because `slog` wraps within minutes. The file lives in RAM, so copy it before the unit shuts down. Enable `-Dhmi.log.level=DEBUG` to capture DSI details and gauge selection restores in the [shared log](../README.md#logging).
