#!/usr/bin/env bash
set -euo pipefail

usage() {
    echo "Usage: bash build.sh [ /path/to/MIBHMI.jar | /path/to/MIBHMI.jxe ] [ --project PROJECT | PROJECT ]"
}

input=
container_args=()
if [[ ${1:-} == --help || ${1:-} == -h ]]; then
    usage
    exit 0
fi
if [[ $# -gt 0 && $1 != --project ]]; then
    case "$1" in
        *.[jJ][aA][rR]) container_file=/input/MIBHMI.jar ;;
        *.[jJ][xX][eE]) container_file=/input/MIBHMI.jxe ;;
        *) usage >&2; exit 2 ;;
    esac
    if [[ ! -f $1 ]]; then
        echo "Firmware file not found: $1" >&2
        exit 2
    fi
    input="$(cd -- "$(dirname -- "$1")" && pwd)/$(basename -- "$1")"
    container_args+=("$container_file")
    shift
fi
container_args+=("$@")
cd -- "$(dirname -- "$0")"
image=mib-std2-hmi-patches-build

command -v docker >/dev/null || { echo 'Docker is required.' >&2; exit 1; }
if ! docker_os=$(docker info --format '{{.OSType}}' 2>/dev/null); then
    echo 'The Docker engine is unavailable. Start it, then try again.' >&2
    exit 1
fi
if [[ $docker_os != linux ]]; then
    echo 'The Docker engine must use Linux containers.' >&2
    exit 1
fi

echo 'Preparing Docker build image...'
docker build -t "$image" -f docker/Dockerfile .
user=()
repo_path=$PWD
case "$(uname -s)" in
    Linux) user=(--user "$(id -u):$(id -g)") ;;
    MINGW*|MSYS*)
        repo_path="$(cygpath -am "$repo_path")"
        if [[ -n $input ]]; then input="$(cygpath -am "$input")"; fi
        ;;
esac
mounts=(-v "$repo_path:/work")
if [[ -n $input ]]; then mounts+=(-v "$input:$container_file:ro"); fi
MSYS_NO_PATHCONV=1 docker run --rm -i "${user[@]}" "${mounts[@]}" "$image" "${container_args[@]}"
