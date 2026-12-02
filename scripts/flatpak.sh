#!/usr/bin/env bash
# Build a graphical Linux installer without a disc image or generated game code.
set -euo pipefail
cd "$(dirname "$0")/.."
host_arch=$(uname -m)
case $host_arch in arm64) host_arch=aarch64;; esac
arch=${1:-$host_arch}
case $arch in
  x86_64|aarch64) ;;
  *) echo 'Usage: scripts/flatpak.sh [x86_64|aarch64]' >&2; exit 2 ;;
esac
if [ "$#" -gt 1 ]; then
  echo 'Usage: scripts/flatpak.sh [x86_64|aarch64]' >&2
  exit 2
fi
output=${TURBULENCE_RELEASE_DIR:-build/release}
mkdir -p "$output"
output=$(cd "$output" && pwd)

if [ "$(uname -s)" = Linux ] && [ "$arch" = "$host_arch" ] &&
   command -v flatpak >/dev/null && command -v flatpak-builder >/dev/null; then
  state=${TURBULENCE_FLATPAK_STATE:-build/flatpak}
  mkdir -p "$state"
  exec bash ports/linux/container-build.sh "$arch" "$PWD" "$output" "$(cd "$state" && pwd)"
fi

# Run bwrap on the native kernel architecture, including under Colima/Rosetta.
case $host_arch in
  aarch64) platform=linux/arm64 ;;
  x86_64) platform=linux/amd64 ;;
  *) echo "Unsupported build host architecture: $host_arch" >&2; exit 1 ;;
esac
if ! command -v docker >/dev/null || ! docker info >/dev/null 2>&1; then
  echo 'Packaging requires Flatpak and Flatpak Builder on native Linux, or a running Docker engine.' >&2
  exit 1
fi
docker run --rm --privileged --platform "$platform" \
  -v "$PWD":/src:ro -v "$output":/out \
  -v "turbulence-flatpak-$arch":/state \
  fedora:44 bash -c '
    set -e
    dnf -y -q install flatpak flatpak-builder
    exec bash /src/ports/linux/container-build.sh "$1" /src /out /state
  ' _ "$arch"
