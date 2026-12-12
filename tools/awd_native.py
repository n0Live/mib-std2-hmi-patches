"""Build the ARMv7 QNX receiver, independent of the host simulator."""
import argparse
from pathlib import Path
import shutil
import subprocess


ROOT = Path(__file__).resolve().parents[1]
C_INPUTS = ("receiver_main", "receiver_core", "grade_sync")
NATIVE_INPUTS = ("qnx_abi.h", "receiver_core.h", "start.S", "libc_link_stub.c",
                 *(name + ".c" for name in C_INPUTS))


def tool(versioned, default):
    command = shutil.which(versioned) or shutil.which(default)
    if command is None:
        raise ValueError(f"{versioned} is required to rebuild the J5 receiver. Use the project Docker image.")
    return command


def build_receiver(root, output):
    source = Path(root).resolve() / "native" / "awd_receiver"
    output = Path(output).resolve()
    output.mkdir(parents=True, exist_ok=True)
    cc = tool("clang-18", "clang")
    ld = tool("ld.lld-18", "ld.lld")
    arm = ("--target=armv7a-none-eabi", "-marm")
    flags = (*arm, "-mcpu=cortex-a8", "-mfloat-abi=soft", "-mfpu=none",
             "-O2", "-ffreestanding", "-fno-builtin", "-fno-stack-protector",
             "-fno-unwind-tables", "-fno-asynchronous-unwind-tables",
             "-std=c99", "-Wall", "-Wextra", "-Werror")

    def run(*command):
        subprocess.run(command, cwd=source, check=True)

    objects = [output / (name + ".o") for name in C_INPUTS]
    for name, obj in zip(C_INPUTS, objects):
        run(cc, *flags, "-I", source, "-c", name + ".c", "-o", obj)
    start = output / "start.o"
    run(cc, *arm, "-c", "start.S", "-o", start)
    stub = output / "libc-stub.o"
    run(cc, *flags, "-fPIC", "-c", "libc_link_stub.c", "-o", stub)
    link_only = output / "libc-link-only.so"
    # The real libc from the dump has no section headers. Only the target
    # loader resolves libc.so.3 at runtime.
    run(ld, "-shared", "--hash-style=sysv", "-soname", "libc.so.3",
        "-o", link_only, stub)
    executable = output / "awd-receiver"
    run(ld, "-m", "armelf", "-e", "_start", "--export-dynamic", "--dynamic-linker", "/usr/lib/ldqnx.so.2",
        "--hash-style=sysv", "-z", "max-page-size=0x1000", "-z", "norelro", "--no-rosegment",
        "--image-base=0x100000", "-o", executable, start, *objects, link_only)
    return executable


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    build_receiver(ROOT, parser.parse_args().output)
