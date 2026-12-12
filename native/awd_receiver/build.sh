#!/bin/sh
set -eu
task_here=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
task_root=$(CDPATH= cd -- "$task_here/../.." && pwd)
task_out="$task_root/.cache/awd-receiver"
mkdir -p "$task_out"
python3 -B "$task_root/tools/awd_native.py" "$task_out"
task_clang=$(command -v clang-18 || command -v clang)
"$task_clang" -DAWD_HOST -std=c99 -O1 -g -Wall -Wextra -Werror -fsanitize=undefined -fsanitize-trap=all -fstack-protector-strong \
    -I"$task_here" "$task_here/receiver_core.c" "$task_here/grade_sync.c" "$task_here/test_receiver.c" -o "$task_out/test_receiver"
"$task_out/test_receiver"
"$task_clang" -DAWD_HOST -DAWD_WATCHDOG_SECONDS=2 -DAR_LOG_LIMIT=1024 -std=c99 -O1 -g -Wall -Wextra -Werror -fsanitize=undefined -fsanitize-trap=all -fstack-protector-strong \
    -I"$task_here" "$task_here/receiver_core.c" "$task_here/grade_sync.c" "$task_here/receiver_main.c" -o "$task_out/awd-receiver-host"
python3 -B "$task_here/test_process.py"
if [ -n "${AWD_REPLAY_CAPTURE:-}" ]; then
    python3 -B "$task_here/replay_capture.py" "$AWD_REPLAY_CAPTURE"
fi
