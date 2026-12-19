# MIB2 STD2 HMI patches

| Patch | What it does |
| --- | --- |
| [HMIParameters](HMIParameters/) | Adds battery voltage, transmission oil temperature, and engine torque to the Sport and Off-road screens, plus engine RPM in Sport. |
| [WheelHeatMemory](WheelHeatMemory/) | Saves and restores steering wheel heating levels per driver profile and handles profile resets and copies. |
| [SpeedWarnFix](SpeedWarnFix/) | Restores the instrument cluster's speed warning menu item when the cluster disables it after waking or switching driver profiles. |
| [QiChargeIcon](QiChargeIcon/) | Restores the wireless charging icon in the HMI status bar on vehicles coded for a Qi charger. |
| [AWDOffroad](AWDOffroad/) | Adds wheel speeds, the AWD clutch command, and a horizon with calculated grade and roll to both Off-road screens. The embedded J5 receiver starts automatically. |

## Screenshots

| Off-road with AWDOffroad | Sport with HMIParameters |
| --- | --- |
| ![Off-road screen with wheel speeds, clutch command, and artificial horizon](docs/screenshots/Offroad.png) | ![Sport screen with engine speed, torque, and battery voltage](docs/screenshots/Sport.png) |

## Build with Docker

Pass the path to the firmware's `MIBHMI.jxe` or a correctly converted `MIBHMI.jar`, or place it in the project root or `research/firmware/`. Without an explicit path, the build checks the project root first and then `research/firmware/`. In each location, it checks for the JAR before the JXE. The menu builds an individual patch or all five.

On Windows, open `build.bat` or run the commands below in PowerShell. The launcher starts Docker Desktop and waits for its engine. If Docker is missing, it offers to install Docker Desktop through WinGet or to open the download page if WinGet is unavailable.

```powershell
.\build.ps1
.\build.ps1 -Project all
.\build.ps1 -Firmware /path/to/MIBHMI.jar -Project qi-charge
```

On Linux, macOS, or Git Bash:

```bash
bash build.sh
bash build.sh --project all
bash build.sh /path/to/MIBHMI.jxe all
bash build.sh /path/to/MIBHMI.jar speed-warning
```

Project options are `parameters`, `wheel-heat`, `speed-warning`, `qi-charge`, `awd`, and `all`.

The build reads its Java utilities from the shared [`tools/`](tools/) directory.

## Build without Docker

Use JDK **8u512** and Python 3.10 or newer. Set `JAVA_HOME` or make the JDK tools available on `PATH`. For `awd` and `all`, put Clang and LLD 18.1.3 on `PATH` to rebuild and compare the embedded J5 executable. For JXE input, first install the converter dependency:

```sh
python -m pip install "bitstring>=4,<5"
```

```sh
python build.py --project all
python build.py /path/to/MIBHMI.jar qi-charge
```

In PowerShell, you can also specify the tool locations directly:

```powershell
.\build.ps1 -JdkHome /path/to/jdk8u512 -Python /path/to/python.exe -Project all
```

## Firmware compatibility and output

These patches target the reference MST2 firmware. Each selected patch runs its own compatibility checks against the supplied firmware. The build converts JXE input with the corrected [jxe2jar converter](tools/jxe2jar/NOTICE.md) from mib-std2-kombibridge. Existing JAR input must already contain correctly converted constants.

On the first JXE build, the console shows progress as the converter processes the firmware. The build checks the converted JAR for archive integrity and duplicate entries, then caches it in `.cache/firmware/` for the same JXE and converter. Git ignores the build cache and local `research/` folder.

The build checks for duplicate classes and resources, Java 1.3 class files (version 47.0), and archive integrity. All five patches run host checks with JVM verification enabled.

Output goes to `dist/`. The `all` option produces five individual JARs and `MIBStd2HMIPatches.jar`. Each JAR contains one copy of the logger compiled from [the shared source](common/src/hmi/patches/log/PatchLogger.java).

For an individual AWD installation, use `AWDOffroad.jar` and `HMIParameters.jar` from the same build. The combined JAR contains both. See the [AWDOffroad installation guide](AWDOffroad/README.md) when upgrading from the diagnostic patch.

## Installation

Choose `MIBStd2HMIPatches.jar` to install all patches together, or the individual JARs for the patches you want. Use individual JARs from the same build so they share the same logger version. When switching to the combined JAR, disable or remove the individual patch entries from the boot class path first.

### With MIB STD2 Toolbox

Use [mib-std2-pq-zr-toolbox](https://github.com/olli991/mib-std2-pq-zr-toolbox) on a supported MIB STD2 PQ/ZR unit. If your Toolbox version has an **HMI patches** menu entry for the patch, copy its JAR to `custom/java/` on the Toolbox SD card. Open **Green Engineering Menu → MIB STD2 Toolbox → Customization → HMI patches**, enable the patch, then restart the unit. Check the JAR name against the menu entry. Use the manual method for the combined JAR or for patches without a matching entry in your Toolbox version.

### Manual installation

1. Copy the selected JARs to `/tsd/hmi/HMI/jar/` with your usual file transfer method. Keep a copy of `/tsd/hmi/runHMI.sh` and any JARs you are replacing so you can roll back.
2. Open `/tsd/hmi/runHMI.sh` and locate the launch arguments that are passed to the HMI JVM. Put `-Xbootclasspath/p:` and its path list in the same argument before the Java main class. If the script already has a prepend list, merge your paths into it and preserve the entries for unrelated mods. Separate JAR paths with colons.
3. For example, if the script puts JVM options in `BOOTCLASSPATH`, add the following line after that variable is initialized and before the JVM starts. Use the example for your selected JARs.

```sh
# Combined JAR
BOOTCLASSPATH="$BOOTCLASSPATH -Xbootclasspath/p:$MIBJAR/MIBStd2HMIPatches.jar"

# Example with two individual patches
BOOTCLASSPATH="$BOOTCLASSPATH -Xbootclasspath/p:$MIBJAR/HMIParameters.jar:$MIBJAR/SpeedWarnFix.jar"
```

4. Save the script with Unix line endings and keep its executable permissions. Confirm the paths match the files you copied, then restart the HMI or reboot the unit. To roll back, remove the added boot class path entries or restore your saved script, then restart again.

## Logging

Each line has a project tag and level such as `[SpeedWarnFix][INFO]`. HMI stdout is forwarded to QNX slog. Use `sloginfo` to read it. The default level is `INFO`. Add `-Dhmi.log.level=DEBUG`, `INFO`, `WARN`, or `ERROR` as a JVM option in `runHMI.sh` and restart to change it.

In DEBUG, the logger also records a timestamped trace from all patches in `/dev/shmem/hmi-patches.log`. High-frequency DSI details go to the file only. The logger writes asynchronously and rotates at about 4 MiB, keeping one previous file with a `.1` suffix. The files are in RAM and are lost on reboot.

```sh
sloginfo | grep -E 'HMIParameters|WheelHeatMemory|SpeedWarnFix|QiChargeIcon|AWDOffroad'
tail -f /dev/shmem/hmi-patches.log
```

## Credits

Thanks to [luka-dev/jxe2jar](https://github.com/luka-dev/jxe2jar) and the earlier jxe2jar contributors for the JXE-to-JAR converter. See the [converter notice](tools/jxe2jar/NOTICE.md) for details about the bundled version.
