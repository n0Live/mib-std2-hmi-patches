AWDOffroad J5 receiver

The release JAR embeds the ARMv7 QNX executable in AWDOffroad/resources/hmi/awd/native.
The HMI starts it on J5 and reads the alternating state files. Read-only acquisition
uses the validated M30 profile and CAN0 IF2. The production process retains only data
required for the instruments and their freshness checks. The --run-debug mode keeps
bounded raw observation logs and extended counters. The HMI selects that mode using
the shared hmi.log.level property.

Run sh native/awd_receiver/build.sh on Linux with Clang, LLD and Python 3. The script
writes intermediate files and the executable to .cache/awd-receiver, then runs the
native core and host process tests. Set AWD_REPLAY_CAPTURE to the reference paired
IF2 capture (can-if2-pair-20261201-070606-774227-windows.txt.gz) to replay its
600,000 pairs through the production parser.

Use tools/verify_awd_elf.py with pyelftools and the known J5 libc.so.3 to validate the
loader, imports and relocations. To update the embedded executable, copy it and its
generated manifest to the resource directory and update SHA-256, size and CRC32 in
DiagnosticFiles.java. Run the Java build with --project all to check the startup hook,
release/debug launch, independent JARs and the combined JAR.
