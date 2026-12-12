# HMIParameters

Adds gauges to the MIB2 STD2 Sport and Off-road screens.

![Sport screen with engine speed, torque, and battery voltage](../docs/screenshots/Sport.png)

| Gauge | Screen | Scale |
| --- | --- | --- |
| Battery voltage | Sport and Off-road | 8–16 V |
| Transmission oil temperature | Sport and Off-road | 50–150 °C / 120–310 °F |
| Engine torque | Sport and Off-road | 0–600 Nm |
| Engine speed | Sport | 0-6000 RPM (diesel) or 0-8000 RPM (petrol and other fuel types) |

Valid transmission temperature readings below the scale minimum remain visible. The needle stays at the start of the scale. An unavailable reading shows `- - -`.

Battery voltage and transmission oil temperature keep the last valid reading
for 30 seconds and allow up to 3 seconds of invalid or unavailable status.
Torque and engine speed use a five-second freshness limit. External
instruments can use the shared five-second hold per field measured from the
original sample time. When the clock moves behind a stored timestamp, the
corresponding built-in gauge waits for a new valid sample.

Each tube keeps its selected gauge independently. The patch saves the selection to `/tsd/var/hmi-parameters.selection` after scrolling settles and restores it when Sport or Off-road opens, including when the HMI starts on that screen.

The Off-road popup opened by the drive mode selector offers the same gauges.

### External instruments

Implement [InstrumentProvider](src/hmi/parameters/InstrumentProvider.java)
with a public no-argument constructor. In the add-on JAR, create
`META-INF/services/hmi.parameters.InstrumentProvider` and list the fully
qualified provider class names, one per line. The file uses UTF-8 and accepts
`#` comments. Add the JAR to the HMI's `-Xbootclasspath/p:` alongside
`HMIParameters.jar`.

The panel calls `instrumentsFor(screen)` with `SPORT`, `OFFROAD` for the
menu screen, or `DRIVE_MODE_OFFROAD` for the drive mode popup. A provider can
return a different set of instruments on each screen. Return an empty array
or `null` for screens where the add-on offers no instruments. Several JARs
can register providers at the same time.

Each add-on supplies its own data and rendering. Give each instrument a
stable, unique ID beginning with `ListItem_`. Built-in IDs take precedence
over conflicting external IDs. The panel appends the available entries and
saves their IDs with the built-in choices. If an add-on is removed, the
panel shows an available gauge and retains the saved choice until the
driver selects another one.

Battery and gearbox icons align with the stock image widget where available. The Off-road gearbox reading is centered and includes a degree sign. Sport shows the gearbox temperature as three digits with leading zeroes.

Sport gauges use the corresponding stock text box, icon position and font.
Values keep the stock font size when the displayed text fits. When the
stock widget indicates seven-segment formatting, the patch uses the
firmware's digit glyphs over an unlit background. VW uses four digits for
engine speed, including leading zeroes. Amundsen uses as many digits as needed.

The needle and value turn red from 5000 RPM for diesel engines or 6000 RPM for petrol engines. Battery voltage turns red at or below 11.5 V (11.8 V with fresh, positive engine RPM) or at or above 15.2 V. The gearbox oil, coolant, and engine oil temperature limits are 135 °C, 115 °C, and 125 °C respectively, with red shown above the limit.

The build embeds the PNG assets from `artwork/` and verifies the gauge layout and thresholds.

Sport layout comparisons for [battery voltage](docs/sport-battery-before-after.jpg) and [transmission oil temperature](docs/sport-gearbox-before-after.jpg).

Build from the [project root](../README.md#build-with-docker) using the `parameters` option. Add `dist/HMIParameters.jar` to the HMI's `-Xbootclasspath/p` and restart the HMI.

Search `sloginfo` for `[HMIParameters]`. Enable `-Dhmi.log.level=DEBUG` to capture DSI details, signal hold transitions, Sport widget geometry and gauge selection restores in the [shared log](../README.md#logging).
