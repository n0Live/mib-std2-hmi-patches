# WheelHeatMemory v4

Remembers the confirmed steering wheel heating level for each driver profile. It restores the level after a confirmed manual profile switch and clears the relevant record when the profile is reset. Automatic key-based profile selection at startup is outside this patch's coverage.

A confirmed profile copy transfers the saved heating level to the destination. If the source has no saved level, the copy clears the destination's saved level. If storage is unavailable and the source level is unknown, the destination stays as it was.

Build from the [project root](../README.md#build-with-docker) using the `wheel-heat` option. Add `dist/WheelHeatMemory.jar` to the HMI's `-Xbootclasspath/p` and restart the HMI.

To check the patch, save different levels in two driver profiles, switch between them, and verify both levels are restored. Repeat after restarting the HMI, then reset one profile and verify the other retains its level.

The patch stores settings in `/tsd/var/wheel-heat-memory.properties`. It keeps pending saves and resets in memory while storage is unavailable and merges them with the file when storage returns. Set `-Dhmi.wheelheat.memory.path=/path/to/wheel-heat-memory.properties` to use a different writable persistent directory. Search `sloginfo` for `[WheelHeatMemory]` to see `SAVE`, `RESTORE`, `RESET`, `COPY`, and storage errors.
