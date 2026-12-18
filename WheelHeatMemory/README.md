# WheelHeatMemory

Remembers the confirmed steering wheel heating level for each driver profile. It restores the saved level when the HMI completes a profile change initiated from the head unit, instrument cluster, or key. At startup, it waits for the active user from the car to match the profile selected by the HMI. A profile reset clears the corresponding saved level.

A confirmed profile copy transfers the saved heating level to the destination. If the source has no saved level, the copy clears the destination's saved level. If storage is unavailable and the source level is unknown, the destination stays as it was.

Build from the [project root](../README.md#build-with-docker) using the `wheel-heat` option. Add `dist/WheelHeatMemory.jar` to the HMI's `-Xbootclasspath/p` and restart the HMI.

To check the patch, save different levels in two driver profiles and switch between them from the head unit and instrument cluster. Verify both levels are restored, then repeat with keys assigned to different profiles. Reset one profile and verify the other retains its level.

The patch stores settings in `/tsd/var/wheel-heat-memory.properties`. It keeps pending saves and resets in memory while storage is unavailable and merges them with the file when storage returns. Set `-Dhmi.wheelheat.memory.path=/path/to/wheel-heat-memory.properties` to use a different writable persistent directory. Search `sloginfo` for `[WheelHeatMemory]` to see `SAVE`, `RESTORE`, `RESET`, `COPY`, and storage errors.
