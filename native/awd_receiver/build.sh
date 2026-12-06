#!/bin/sh
set -eu
task_here=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
task_root=$(CDPATH= cd -- "$task_here/../.." && pwd)
task_out="$task_root/.cache/awd-receiver"
mkdir -p "$task_out"
task_flags='--target=armv7a-none-eabi -marm -mcpu=cortex-a8 -mfloat-abi=soft -mfpu=none -O2 -ffreestanding -fno-builtin -fno-stack-protector -fno-unwind-tables -fno-asynchronous-unwind-tables -std=c99 -Wall -Wextra -Werror'
clang $task_flags -I"$task_here" -c "$task_here/receiver_core.c" -o "$task_out/core.o"
clang $task_flags -I"$task_here" -c "$task_here/grade_sync.c" -o "$task_out/grade.o"
clang $task_flags -I"$task_here" -c "$task_here/receiver_main.c" -o "$task_out/main.o"
clang --target=armv7a-none-eabi -marm -c "$task_here/start.S" -o "$task_out/start.o"
# The dumped libc has no section headers. LLD needs a symbol-only substitute;
# the QNX loader resolves DT_NEEDED libc.so.3 to the head unit's real library.
clang $task_flags -fPIC -c "$task_here/libc_link_stub.c" -o "$task_out/libc-stub.o"
ld.lld -shared --hash-style=sysv -soname libc.so.3 -o "$task_out/libc-link-only.so" "$task_out/libc-stub.o"
ld.lld -m armelf -e _start --export-dynamic --dynamic-linker /usr/lib/ldqnx.so.2 --hash-style=sysv \
    -z max-page-size=0x1000 -z norelro --no-rosegment --image-base=0x100000 \
    -o "$task_out/awd-receiver" "$task_out/start.o" "$task_out/main.o" "$task_out/core.o" "$task_out/grade.o" "$task_out/libc-link-only.so"
clang -DAWD_HOST -std=c99 -O1 -g -Wall -Wextra -Werror -fsanitize=undefined -fsanitize-trap=all -fstack-protector-strong \
    -I"$task_here" "$task_here/receiver_core.c" "$task_here/grade_sync.c" "$task_here/test_receiver.c" -o "$task_out/test_receiver"
"$task_out/test_receiver"
clang -DAWD_HOST -DAR_LOG_LIMIT=1024 -std=c99 -O1 -g -Wall -Wextra -Werror -fsanitize=undefined -fsanitize-trap=all -fstack-protector-strong \
    -I"$task_here" "$task_here/receiver_core.c" "$task_here/grade_sync.c" "$task_here/receiver_main.c" -o "$task_out/awd-receiver-host"
python3 -B "$task_here/test_process.py"
if [ -n "${AWD_REPLAY_CAPTURE:-}" ]; then
    python3 -B "$task_here/replay_capture.py" "$AWD_REPLAY_CAPTURE"
fi
