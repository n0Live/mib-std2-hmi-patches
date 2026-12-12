# AWDOffroad

Adds two gauges to the Off-road screen, accessible from both the main menu and Drive Mode.

- The wheels and clutch gauge displays individual wheel speeds in the selected units. The front wheels turn on screen with the factory steering angle reading. A wheel speed turns red when its difference from the ESP vehicle speed reaches the greater of 2 km/h or 20% of the ESP speed. The center shows the nominal clutch command as a percentage.
- The artificial horizon displays longitudinal grade in percent and lateral roll in degrees. The white horizon line moves smoothly. The factory grade signal is supplemented by an estimate based on ESP speed and acceleration. At a standstill, the grade estimate uses longitudinal acceleration. The roll estimate subtracts cornering acceleration from lateral acceleration. Each axis holds its last valid reading independently. Held values turn gray after five seconds and display a dash after one minute.

![Off-road screen with wheel speeds, clutch command, and artificial horizon](../docs/screenshots/Offroad.png)

## Installation

Use `MIBStd2HMIPatches.jar` or install `HMIParameters.jar` and `AWDOffroad.jar` from the same build. The combined `MIBStd2HMIPatches.jar` contains all five patches.

When upgrading from the diagnostic version, replace the `AWDDiagnostics.jar` entry in `-Xbootclasspath/p:`. If you use the combined JAR, keep a single entry for these five patches. After installation, reboot 5F fully to stop the previous version of the J5 process. [JAR installation](../README.md#installation)

The receiver is enabled by default. A low-priority JVM background thread extracts it from the JAR and launches it on J5. If startup fails temporarily, it retries with a delay of up to 30 seconds. The gauges consume two alternating `/tmp/awd-state-*.json` snapshots on 5F, where a PID marker is also kept. The receiver executable is unpacked into J5 RAM. Set the JVM option `-Dhmi.awd.enabled=false` to disable receiver startup the next time the HMI starts.

The J5 receiver restarts after a publication failure. Java pauses background reads when no AWD gauge is selected. CAN polling and J5 snapshot publication continue at the same rates regardless of gauge selection.

## Logging

At the default log level, startup errors go to the system log. The shared `-Dhmi.log.level=DEBUG` option also enables logs for receiver startup, grade and roll sources, HMI update gaps, and raw CAN observations under `/tmp/awd-*`. These files have bounded size and last until reboot. [Patch logging](../README.md#logging)

The receiver reads validated M30 and CAN0 IF2 regions. Polling and snapshot publication use the intervals verified with the diagnostic version. The receiver stops reading if the expected signatures are missing. [Receiver source and build instructions](../native/awd_receiver/README.txt)
