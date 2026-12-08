"""Build MIB2 STD2 patch JARs using JDK 8."""

import argparse
from collections import deque
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory
from zipfile import BadZipFile, ZipFile
from tools.awd_inputs import native_source_hash
from tools.awd_native import build_receiver


ROOT = Path(__file__).resolve().parent
CACHE = ROOT / ".cache"
PROJECTS = {
    "parameters": "HMIParameters",
    "wheel-heat": "WheelHeatMemory",
    "speed-warning": "SpeedWarnFix",
    "qi-charge": "QiChargeIcon",
    "awd": "AWDOffroad",
}
SUPPORTED_JXE_SHA256 = "19b8d29b9bdd650ae02dbd077a749dea3bc355deea887c0e4fc8c216895aa63d"
SUPPORTED_JAR_CONTENT = {
    "8fefa1624aae4e17ada1819bc859e2e884e342024c2ac5aef4f8f6659850bec8",  # Reference JAR
    "126c3fcc9b56cc6f72d8f27675c988fe79963cb05902ae115e3e8e01db4a8af3",  # jxe2jar output
    "5eebe0669f2a883a700cdc672f56059725ae49a6b685195baaf75a3d4e06f5ad",  # P0480T JAR
}
CONVERTER = ROOT / "tools" / "jxe2jar" / "jxe2jar.py"
WHEEL_CLASSES = {
    "de/vw/mib/asl/internal/car/climate/ClimateMainController.class",
    "de/vw/mib/asl/internal/car/personal/ASLTargetPersonalisation.class",
    "hmi/wheelheat/WheelHeatMemory.class",
    "hmi/wheelheat/WheelHeatStore.class",
}
JAVA_13_HEADER = bytes.fromhex("cafebabe0000002f")
LOGGER_ENTRY = "hmi/patches/log/PatchLogger.class"


def choose_project():
    choices = ["all", *PROJECTS]
    print("0. All patches (individual JARs and one combined JAR)")
    for number, project in enumerate(PROJECTS.values(), start=1):
        print(f"{number}. {project}")
    answer = input("Choose a project, or press Enter for all: ").strip() or "0"
    if answer not in {str(number) for number in range(len(choices))}:
        raise ValueError(f"Invalid menu choice: {answer}")
    return choices[int(answer)]


def java_tool(name):
    jdk_home = os.environ.get("JAVA_HOME")
    return str(Path(jdk_home) / "bin" / name) if jdk_home else name


def run_java_tool(name, *args):
    subprocess.run([java_tool(name), *args], check=True)


def compile_sources(source_dir, output_dir, firmware):
    sources = sorted(source_dir.rglob("*.java"))
    if not sources:
        raise ValueError(f"No Java sources in {source_dir}")
    output_dir.mkdir(parents=True)
    # Keep the argument list short and use relative paths to avoid Windows path escaping.
    source_list = output_dir.parent / "sources.txt"
    source_list.write_text(
        "".join(f'"{path.relative_to(source_dir).as_posix()}"\n' for path in sources),
        encoding="utf-8",
    )
    subprocess.run(
        [
            java_tool("javac"), "-source", "1.3", "-target", "1.3",
            "-encoding", "UTF-8", "-nowarn", "-cp", firmware,
            "-d", output_dir, f"@{source_list}",
        ],
        cwd=source_dir,
        check=True,
    )


def build_project(project, firmware, work, common):
    source = ROOT / project
    classes = work / project / "classes"
    print(f"Building {project}", flush=True)
    if project == "HMIParameters":
        build_parameters(source, classes, firmware, common)
    elif project == "AWDOffroad":
        build_awd_offroad(source, classes, firmware, common)
    elif project == "QiChargeIcon":
        # Keep per-class JAR reads and writes off Docker's project bind mount.
        with TemporaryDirectory(prefix="mib-qi-classpath-") as temporary:
            tools = Path(temporary)
            local_firmware = tools / "MIBHMI.jar"
            dependencies = tools / "dependencies.jar"
            print("Preparing QiChargeIcon compile classpath", flush=True)
            shutil.copyfile(firmware, local_firmware)
            run_java_tool("javac", "-encoding", "UTF-8", "-XDignore.symbol.file", "-d", tools,
                          source / "tools" / "PrepareClasspath.java")
            run_java_tool("java", "-cp", tools, "PrepareClasspath", local_firmware, dependencies)
            print("Compiling QiChargeIcon sources", flush=True)
            compile_sources(source / "src", classes, os.pathsep.join(map(str, (dependencies, common))))
    else:
        compile_sources(source / "src", classes, os.pathsep.join(map(str, (firmware, common))))

    if project == "WheelHeatMemory":
        tools = classes.parent / "tools"
        tools.mkdir()
        run_java_tool(
            "javac", "-encoding", "UTF-8", "-XDignore.symbol.file", "-d", tools,
            source / "tools" / "PatchWheelHeatMemory.java",
        )
        run_java_tool("java", "-cp", tools, "PatchWheelHeatMemory", firmware, classes)
        entries = {path.relative_to(classes).as_posix() for path in classes.rglob("*.class")}
        if entries != WHEEL_CLASSES:
            raise ValueError(f"Unexpected WheelHeatMemory classes: {sorted(entries ^ WHEEL_CLASSES)}")

    if project == "QiChargeIcon":
        print("Checking QiChargeIcon firmware constants", flush=True)
        subprocess.run(
            [sys.executable, "-B", source / "tools" / "prepare_constants.py", firmware, classes],
            check=True,
        )

    resources = source / "resources"
    if resources.is_dir():
        for resource in sorted(path for path in resources.rglob("*") if path.is_file()):
            destination = classes / resource.relative_to(resources)
            if destination.exists():
                raise ValueError(f"{project} resource collides with a build output: {resource}")
            destination.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(resource, destination)
    return classes


def build_parameters(source, classes, firmware, common):
    work = classes.parent
    tools = work / "tools"
    tools.mkdir(parents=True)
    run_java_tool("javac", "-encoding", "UTF-8", "-XDignore.symbol.file", "-d", tools,
                  source / "tools" / "EmbedIcons.java", source / "tools" / "PatchGaugeLayout.java")
    sources = work / "generated-src"
    shutil.copytree(source / "src", sources)
    shutil.copytree(source / "layout" / "src", sources, dirs_exist_ok=True)
    run_java_tool("java", "-Djava.awt.headless=true", "-cp", tools, "EmbedIcons",
                  source / "artwork", sources / "hmi" / "battery" / "EmbeddedIcons.java")
    compile_sources(sources, classes, os.pathsep.join(map(str, (firmware, common))))
    run_java_tool("java", "-cp", tools, "PatchGaugeLayout", firmware, classes)


def check_outputs(outputs):
    owners = {}
    conflicts = []
    for project, directory in outputs.items():
        for path in sorted(directory.rglob("*")):
            if not path.is_file():
                continue
            entry = path.relative_to(directory).as_posix()
            if entry in owners:
                kind = "class" if entry.endswith(".class") else "resource"
                conflicts.append(f"Duplicate {kind} {entry}: {owners[entry]} and {project}")
            else:
                owners[entry] = project
            if entry.endswith(".class"):
                with path.open("rb") as stream:
                    if stream.read(8) != JAVA_13_HEADER:
                        raise ValueError(f"{project}: {entry} must be a Java 1.3 (47.0) class")
    if conflicts:
        raise ValueError("\n".join(conflicts))


def run_jar_check(*args):
    result = subprocess.run([java_tool("java"), *args], stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT, text=True, errors="replace")
    if result.returncode:
        if result.stdout:
            print(result.stdout.rstrip(), file=sys.stderr, flush=True)
        result.check_returncode()
    return result.stdout


def verify_wheel_jar(jar, firmware, work):
    tests = work / (jar.stem + "-tests")
    tests.mkdir()
    classpath = os.pathsep.join(map(str, (jar, firmware)))
    run_java_tool(
        "javac", "-encoding", "UTF-8", "-XDignore.symbol.file", "-cp", classpath,
        "-d", tests, ROOT / "WheelHeatMemory" / "tests" / "VerifyWheelHeatMemory.java",
    )
    for args in ((), ("offline",)):
        run_jar_check("-Xverify:all", f"-Xbootclasspath/p:{classpath}",
                      "-cp", tests, "VerifyWheelHeatMemory", *args)
    print(f"{jar.name}: WheelHeatMemory checks passed", flush=True)


def verify_gauge_jar(jar, firmware, work):
    tests = work / (jar.stem + "-gauge-tests")
    tests.mkdir()
    classpath = os.pathsep.join(map(str, (jar, firmware)))
    run_java_tool("javac", "-encoding", "UTF-8", "-cp", classpath, "-d", tests,
                  ROOT / "HMIParameters" / "tests" / "VerifyGaugeLayout.java")
    test_classpath = os.pathsep.join((str(tests), classpath))
    run_jar_check("-ea", "-Xverify:all", "-Djava.awt.headless=true",
                  "-cp", test_classpath, "hmi.battery.VerifyGaugeLayout", jar, "", ROOT / "HMIParameters" / "artwork")
    descriptor = "META-INF/services/hmi.parameters.InstrumentProvider"
    provider = "hmi.battery.VerifyGaugeLayout$"
    sport = work / "test-sport-provider.jar"
    offroad = work / "test-offroad-provider.jar"
    with ZipFile(sport, "w") as fixture:
        fixture.writestr(descriptor, f"# Test providers\nmissing.Provider\n{provider}SportProvider # Sport\n")
    with ZipFile(offroad, "w") as fixture:
        fixture.writestr(descriptor, f"{provider}SportProvider\n{provider}OffroadProvider\n")
    boot_path = os.pathsep.join((str(tests), str(sport), str(offroad), classpath))
    run_jar_check("-ea", "-Xverify:all", "-Djava.awt.headless=true", f"-Xbootclasspath/p:{boot_path}",
                  "-cp", tests, "hmi.battery.VerifyGaugeLayout", jar, "with-providers")
    print(f"{jar.name}: HMIParameters checks passed", flush=True)


def verify_awd_integration(parameters, firmware, work, addon=None):
    tests = work / (parameters.stem + "-awd-integration-tests")
    tests.mkdir()
    test_source = ROOT / "HMIParameters" / "tests" / "VerifyGaugeLayout.java"
    jars = (addon, parameters, firmware) if addon else (parameters, firmware)
    classpath = os.pathsep.join(map(str, jars))
    run_java_tool("javac", "-encoding", "UTF-8", "-cp", classpath, "-d", tests, test_source)
    boot_path = os.pathsep.join((str(tests), classpath))
    run_jar_check("-ea", "-Xverify:all", "-Djava.awt.headless=true", f"-Xbootclasspath/p:{boot_path}",
                  "-cp", tests, "hmi.battery.VerifyGaugeLayout", parameters, "with-addon",
                  ROOT / "HMIParameters" / "artwork")
    print(f"{parameters.name}: AWD instruments and persisted selections checked", flush=True)


def hash_stream(stream):
    digest = hashlib.sha256()
    for block in iter(lambda: stream.read(1024 * 1024), b""):
        digest.update(block)
    return digest


def jar_content_hash(path):
    digest = hashlib.sha256()
    with ZipFile(path) as jar:
        names = sorted(entry.filename for entry in jar.infolist() if not entry.is_dir())
        if len(names) != len(set(names)):
            raise ValueError("MIBHMI.jar contains duplicate entries")
        for name in names:
            encoded_name = name.encode("utf-8")
            digest.update(len(encoded_name).to_bytes(4, "big"))
            digest.update(encoded_name)
            with jar.open(name) as stream:
                digest.update(hash_stream(stream).digest())
    return digest.hexdigest()


def validate_firmware_jar(firmware):
    fingerprint = jar_content_hash(firmware)
    if fingerprint not in SUPPORTED_JAR_CONTENT:
        raise ValueError(f"MIBHMI.jar contents do not match the supported firmware ({fingerprint})")


def prepare_firmware(firmware, work, cache):
    if firmware.suffix.lower() == ".jar":
        validate_firmware_jar(firmware)
        return firmware

    print("Checking MIBHMI.jxe checksum", flush=True)
    with firmware.open("rb") as stream:
        source_digest = hash_stream(stream).digest()
    if source_digest.hex() != SUPPORTED_JXE_SHA256:
        raise ValueError("MIBHMI.jxe does not match the supported firmware")

    cache_key = hashlib.sha256(source_digest)
    for source in sorted(CONVERTER.parent.glob("*.py")):
        cache_key.update(source.name.encode("utf-8") + b"\0")
        with source.open("rb") as stream:
            cache_key.update(hash_stream(stream).digest())
    cached_jar = cache / cache_key.hexdigest() / "MIBHMI.jar"
    if cached_jar.is_file():
        print("Checking cached MIBHMI.jar", flush=True)
        try:
            validate_firmware_jar(cached_jar)
        except (BadZipFile, EOFError, FileNotFoundError, ValueError) as error:
            print(f"Rebuilding the firmware cache: {error}", flush=True)
        else:
            print("Using cached MIBHMI.jar", flush=True)
            return cached_jar

    if importlib.util.find_spec("bitstring") is None:
        raise ValueError('JXE conversion requires bitstring: python -m pip install "bitstring>=4,<5"')
    jar = work / "MIBHMI.jar"
    log = work / "jxe2jar.log"
    print("Converting MIBHMI.jxe to MIBHMI.jar", flush=True)
    with log.open("w", encoding="utf-8") as output:
        result = subprocess.run(
            [sys.executable, "-B", "-X", "utf8", CONVERTER, firmware, jar, "--progress"],
            cwd=work, stdout=output, check=False,
        )
    if result.returncode or not jar.is_file():
        with log.open(encoding="utf-8", errors="replace") as lines:
            tail = deque(lines, maxlen=15)
        raise ValueError("jxe2jar failed:\n" + "".join(tail).rstrip())
    print("Checking converted MIBHMI.jar", flush=True)
    validate_firmware_jar(jar)
    cached_jar.parent.mkdir(parents=True, exist_ok=True)
    try:
        jar.replace(cached_jar)
    except PermissionError:
        # A concurrent Windows build may already be reading a valid cache entry.
        if not cached_jar.is_file():
            raise
        validate_firmware_jar(cached_jar)
    print(f"MIBHMI.jar saved in {cache.relative_to(ROOT)}", flush=True)
    return cached_jar


def build(selection, firmware):
    projects = list(PROJECTS.values()) if selection == "all" else [PROJECTS[selection]]
    version = subprocess.check_output([java_tool("javac"), "-version"], stderr=subprocess.STDOUT)
    if version.strip() != b"javac 1.8.0_512":
        raise ValueError("Build requires JDK 8u512")

    dist = ROOT / "dist"
    dist.mkdir(exist_ok=True)
    CACHE.mkdir(exist_ok=True)
    with TemporaryDirectory(prefix=".build-", dir=CACHE) as temporary:
        work = Path(temporary)
        firmware = prepare_firmware(firmware, work, CACHE / "firmware")
        common = work / "common"
        compile_sources(ROOT / "common" / "src", common, "")
        entries = {p.relative_to(common).as_posix() for p in common.rglob("*.class")}
        if entries != {LOGGER_ENTRY}:
            raise ValueError(f"Unexpected shared logger outputs: {sorted(entries)}")
        outputs = {project: build_project(project, firmware, work, common) for project in projects}
        check_outputs({**outputs, "Shared logger": common})
        if selection == "all":
            combined = work / "combined"
            for directory in outputs.values():
                shutil.copytree(directory, combined, dirs_exist_ok=True)
            outputs["MIBStd2HMIPatches"] = combined

        for project, classes in outputs.items():
            jar = work / f"{project}.jar"
            run_java_tool("jar", "cf", jar, "-C", classes, ".", "-C", common, LOGGER_ENTRY)
            with ZipFile(jar) as archive:
                if archive.namelist().count(LOGGER_ENTRY) != 1:
                    raise ValueError(f"{jar.name} must contain exactly one shared logger")
                bad_entry = archive.testzip()
                if bad_entry is not None:
                    raise ValueError(f"{jar.name} contains a corrupt entry: {bad_entry}")
            if project in ("WheelHeatMemory", "MIBStd2HMIPatches"):
                verify_wheel_jar(jar, firmware, work)
            if project == "HMIParameters":
                verify_gauge_jar(jar, firmware, work)
            if project == "AWDOffroad":
                verify_awd_jar(jar, firmware, work)
            if project == "MIBStd2HMIPatches":
                verify_awd_integration(jar, firmware, work)

        if "HMIParameters" in outputs and "AWDOffroad" in outputs:
            verify_awd_integration(work / "HMIParameters.jar", firmware, work, work / "AWDOffroad.jar")

        for project in outputs:
            filename = f"{project}.jar"
            (work / filename).replace(dist / filename)
            print(f"dist/{filename}")


def build_awd_offroad(source, classes, firmware, common):
    resource = source / "resources" / "hmi" / "awd" / "native" / "awd-receiver"
    manifest = ROOT / "native" / "awd_receiver" / "awd-receiver.manifest.json"
    audit = json.loads(manifest.read_text(encoding="utf-8"))
    binary = resource.read_bytes()
    if audit.get("source_sha256") != native_source_hash(ROOT):
        raise ValueError("J5 receiver sources changed. Rebuild and audit the embedded executable.")
    if len(binary) != audit["bytes"] or hashlib.sha256(binary).hexdigest() != audit["sha256"]:
        raise ValueError("Embedded native receiver differs from the audited build")
    print("Rebuilding and comparing the J5 executable", flush=True)
    rebuilt = build_receiver(ROOT, classes.parent / "receiver-build")
    if rebuilt.read_bytes() != binary:
        raise ValueError("Rebuilt J5 receiver differs from the embedded executable. Use the project Docker image.")
    api_sources = ROOT / "HMIParameters" / "src" / "hmi" / "parameters"
    api = classes.parent / "instrument-api"
    api.mkdir(parents=True)
    run_java_tool("javac", "-source", "1.3", "-target", "1.3", "-nowarn", "-cp", firmware,
                  "-d", api, api_sources / "Instrument.java", api_sources / "InstrumentProvider.java",
                  api_sources / "ReadingHold.java")
    compile_sources(source / "src", classes, os.pathsep.join(map(str, (api, firmware, common))))
    tools = classes.parent / "tools"
    tools.mkdir()
    run_java_tool("javac", "-encoding", "UTF-8", "-XDignore.symbol.file", "-d", tools,
                  ROOT / "tools" / "PatchAwdBoot.java", source / "tests" / "VerifyBoot.java",
                  ROOT / "tools" / "PrepareDrivetrain.java")
    run_java_tool("java", "-Djava.awt.headless=true", "-cp", tools, "PrepareDrivetrain",
                  source / "artwork" / "drivetrain-body.png", source / "artwork" / "front-wheel.png",
                  classes / "hmi" / "awd")
    run_java_tool("java", "-cp", tools, "PatchAwdBoot", firmware, classes)


def verify_awd_jar(jar, firmware, work):
    source = ROOT / "AWDOffroad"
    project_work = work / source.name
    tools = project_work / "tools"
    api = project_work / "instrument-api"
    with ZipFile(jar) as archive, ZipFile(firmware) as stock:
        entries = {name for name in archive.namelist() if name.endswith(".class")}
        overrides = entries.intersection(stock.namelist())
        if overrides != {"de/vw/mib/MIBMain.class"}:
            raise ValueError(f"Unexpected firmware overrides: {sorted(overrides)}")
    tests = work / "awd-tests"
    tests.mkdir()
    display_cp = os.pathsep.join(map(str, (jar, api, firmware)))
    run_java_tool("javac", "-encoding", "UTF-8", "-cp", display_cp, "-d", tests,
                  source / "tests" / "VerifyOffroad.java", source / "tests" / "VerifyReceiverService.java")
    run_jar_check("-Xverify:all", "-cp", os.pathsep.join((str(tests), display_cp)), "hmi.awd.VerifyOffroad")
    lifecycle_cp = os.pathsep.join(map(str, (tests, jar)))
    for level in ("INFO", "DEBUG"):
        run_jar_check("-Xverify:all", f"-Dhmi.log.level={level}", "-cp", lifecycle_cp,
                      "hmi.awd.VerifyReceiverService", work)
    run_jar_check("-Xverify:all", "-cp", os.pathsep.join(map(str, (tools, jar, firmware))),
                  "VerifyBoot", firmware, jar)
    print(f"{jar.name}: receiver startup, logging and instruments checked", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    choices = ["all", *PROJECTS]
    parser.add_argument("firmware", type=Path, nargs="?", help="MIBHMI.jar or MIBHMI.jxe")
    parser.add_argument("project", nargs="?", choices=choices, help="Skip the menu")
    parser.add_argument("--project", choices=choices, dest="selected_project", help="Skip the menu")
    args = parser.parse_args()
    if args.project and args.selected_project:
        parser.error("Select a project once")
    firmware = args.firmware
    if firmware is None:
        firmware = next((directory / name for directory in (ROOT, ROOT / "research" / "firmware")
                         for name in ("MIBHMI.jar", "MIBHMI.jxe") if (directory / name).is_file()), None)
        if firmware is None:
            parser.error("Place MIBHMI.jar or MIBHMI.jxe in the project root or research/firmware, or pass its path")
    firmware = firmware.resolve()
    if not firmware.is_file() or firmware.suffix.lower() not in (".jar", ".jxe"):
        parser.error(f"Expected an existing MIBHMI.jar or MIBHMI.jxe: {firmware}")
    try:
        build(args.selected_project or args.project or choose_project(), firmware)
    except (EOFError, OSError, ValueError, BadZipFile, subprocess.CalledProcessError) as error:
        parser.exit(1, f"Build failed: {error}\n")


if __name__ == "__main__":
    main()
