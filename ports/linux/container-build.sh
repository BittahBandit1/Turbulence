#!/usr/bin/env bash
# Shared Flatpak build steps for native Linux and the Fedora build container.
set -euo pipefail
arch=$1
source_root=$2
output=$3
state=$4
app=io.github.bittahbandit1.Turbulence
flathub=https://dl.flathub.org/repo/flathub.flatpakrepo

# Keep the builder work and state directories on the same writable filesystem.
work=$state/$arch
mkdir -p "$work"
sed "s|@ROOT@|$source_root|g" "$source_root/ports/linux/manifest.yml.in" > "$work/$app.yml"
flatpak remote-add --user --if-not-exists flathub "$flathub"
cd "$work"
flatpak-builder --user --arch="$arch" --disable-rofiles-fuse --force-clean \
  --install-deps-from=flathub --repo=repo app "$app.yml"

bundle=Turbulence-Linux-$arch-Preview.flatpak
rm -f "$bundle"
flatpak build-bundle --arch="$arch" --runtime-repo="$flathub" repo "$bundle" "$app"
install -m644 "$bundle" "$output/$bundle"
sha256sum "$output/$bundle"
