#!/usr/bin/env bash
# Build the desktop preview as a Flatpak by default. Use --portable for the native tarball.
set -euo pipefail
cd "$(dirname "$0")/.."
if [ "${1:-}" != --portable ]; then
  exec bash scripts/flatpak.sh "$@"
fi
shift
if [ "$#" -ne 0 ]; then
  echo 'Usage: scripts/build-linux-launcher.sh [x86_64|aarch64|--portable]' >&2
  exit 2
fi

arch=$(uname -m)
case "$arch" in
  x86_64|aarch64) ;;
  *) echo "Unsupported Linux architecture: $arch" >&2; exit 1 ;;
esac
if [ "$(uname -s)" != Linux ]; then
  echo "Run this script on Linux or in the documented Linux container." >&2
  exit 1
fi

build=${TURBULENCE_LINUX_BUILD:-build/linux-launcher-$arch}
output=${TURBULENCE_RELEASE_DIR:-build/release}
mkdir -p "$build" "$output"
stage=$(mktemp -d)
trap 'rm -rf "$stage"' EXIT
package=$stage/Turbulence

cmake -S lib/ModernGekko -B "$build" -G Ninja -DCMAKE_BUILD_TYPE=Release \
  -DBUILD_TESTING=OFF -DUSE_SYSTEM_LIBS=OFF -DDOLRECOMP_ENABLE_LLVM=OFF \
  "-DTURBULENCE_OPTIONS_SOURCE_DIR=$PWD/src"
cmake --build "$build" --target moderngekko-run dolrecomp --parallel "${JOBS:-4}"

bash ports/linux/stage-launcher.sh "$build" "$package" lib/ModernGekko/vendor/dolphin \
  ports/linux ports/linux/README.txt ports/desktop/setup-game.py \
  ports/extract-sonic-riders.py config/GCPadNew.ini LICENSE

archive=Turbulence-Linux-$arch-Preview.tar.gz
tar -C "$stage" -czf "$stage/$archive" Turbulence
tar -tzf "$stage/$archive" >/dev/null
mv "$stage/$archive" "$output/$archive"
sha256sum "$output/$archive"
