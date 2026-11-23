# SpeedWarnFix

On affected MST2 units with Virtual Cockpit, the cluster can report `speedWarningFIS=false` after waking or switching driver profiles and hide the speed warning menu item. For each valid configuration with the flag disabled, the patch requests an update to the corresponding menu and preserves its other settings. It sends up to three requests per menu, at least five seconds apart within a retry series. Confirmation or 30 seconds without a valid disabled update lets the next disabled update start a new series.

Build from the [project root](../README.md#build-with-docker) using the `speed-warning` option. Add `dist/SpeedWarnFix.jar` to the HMI's `-Xbootclasspath/p` and restart the HMI.

The patch replaces `ASLCarBordComputerHsmTarget`. Search `sloginfo` for `[SpeedWarnFix]` to see requests, confirmation, and errors. The Java source already contains the corrected numeric constants.
