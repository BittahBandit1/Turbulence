#!/usr/bin/env bash
# Copy the runtime and first-run toolchain into a Linux launcher package.
set -euo pipefail
build=$1
package=$2
dolphin=$3
launcher=$4
readme=$5
shift 5
mkdir -p "$package/toolchain/Source/Core/Core/PowerPC" "$package/toolchain/GXRuntime/src"
install -m755 "$launcher/launch.sh" "$package/Turbulence"
install -m755 "$build/moderngekko-run" "$build/vendor/dolphin/DolRecomp/dolrecomp" "$package/"
cp -R "$build/Sys" "$package/Sys"
cp -R "$dolphin/module-template" "$package/toolchain/module-template"
cp -R "$dolphin/GXRuntime/include" "$package/toolchain/GXRuntime/include"
cp -R "$dolphin/GXRuntime/src/core" "$package/toolchain/GXRuntime/src/core"
cp -R "$dolphin/Source/Core/Core/PowerPC/StaticRecomp" "$package/toolchain/Source/Core/Core/PowerPC/"
cp "$launcher/launcher.py" "$@" "$package/"
install -m644 "$readme" "$package/README.txt"
find "$package" -name .DS_Store -type f -delete
build_id=$(
  cd "$package"
  find . -type f -print0 | LC_ALL=C sort -z | xargs -0 sha256sum | sha256sum | cut -d ' ' -f 1
)
echo "$build_id" > "$package/build-id.txt"
