Turbulence for Linux
====================

1. Extract the entire archive. Run ./Turbulence from the extracted folder.
2. Choose or drop your Sonic Riders USA revision 0 ISO, GCM or GameCube CISO.
3. Let Turbulence finish the first build, then click Play.

The preview is built for Ubuntu 24.04 or compatible distributions and uses
Vulkan by default. Install your distribution's Vulkan driver and GTK 3
Python bindings. First-time setup also needs a C compiler, CMake and Ninja.

On Ubuntu 24.04:
  sudo apt install python3-gi gir1.2-gtk-3.0 build-essential cmake ninja-build \
    libgl1 libasound2t64 libpulse0 libxrandr2 libxi6 libvulkan1

The first build can take several minutes. Use Open Log for progress or errors.
Future launches reuse the local build. A launcher update may ask you to
rebuild from the imported files, so keep the local library.

The game, compiled module, settings, saves and current log are in
$XDG_DATA_HOME/turbulence, or ~/.local/share/turbulence by default.
The archive contains no original disc image, game assets or compiled game module.
