#!/usr/bin/env bash
# Package a portable Linux launcher. No disc image or generated module is needed.
set -euo pipefail
cd "$(dirname "$0")/.."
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
mkdir -p "$package/toolchain/Source/Core/Core/PowerPC" "$package/toolchain/GXRuntime/src"
dolphin=lib/ModernGekko/vendor/dolphin

cmake -S lib/ModernGekko -B "$build" -G Ninja -DCMAKE_BUILD_TYPE=Release \
  -DBUILD_TESTING=OFF -DUSE_SYSTEM_LIBS=OFF -DDOLRECOMP_ENABLE_LLVM=OFF \
  "-DTURBULENCE_OPTIONS_SOURCE_DIR=$PWD/src"
cmake --build "$build" --target moderngekko-run dolrecomp --parallel "${JOBS:-4}"

install -m755 ports/linux/launch.sh "$package/Turbulence"
install -m755 "$build/moderngekko-run" "$build/vendor/dolphin/DolRecomp/dolrecomp" "$package/"
cp -R "$build/Sys" "$package/Sys"
cp -R "$dolphin/module-template" "$package/toolchain/module-template"
cp -R "$dolphin/GXRuntime/include" "$package/toolchain/GXRuntime/include"
cp -R "$dolphin/GXRuntime/src/core" "$package/toolchain/GXRuntime/src/core"
cp -R "$dolphin/Source/Core/Core/PowerPC/StaticRecomp" "$package/toolchain/Source/Core/Core/PowerPC/"
cp ports/linux/launcher.py ports/linux/README.txt ports/desktop/setup-game.py \
  ports/extract-sonic-riders.py config/GCPadNew.ini LICENSE "$package/"
find "$package" -name .DS_Store -type f -delete
(
  cd "$package"
  find . -type f -print0 | LC_ALL=C sort -z | xargs -0 sha256sum | sha256sum | cut -d ' ' -f 1
) > "$stage/build-id.txt"
mv "$stage/build-id.txt" "$package/"

archive=Turbulence-Linux-$arch-Preview.tar.gz
tar -C "$stage" -czf "$stage/$archive" Turbulence
tar -tzf "$stage/$archive" >/dev/null
mv "$stage/$archive" "$output/$archive"
sha256sum "$output/$archive"
