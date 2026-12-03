# Android builder APK

`Turbulence-Android-arm64.apk` contains **no Sonic Riders code**. It ships the
open-source runtime (ModernGekko/Dolphin), DolRecomp built for Android with its
LLVM backend, and an Android-native Clang/LLD/LLVM toolchain (Termux packages,
pinned by SHA-256 in `ports/android/compiler-packages.json`). The game is
recompiled from **your own disc on your own device**, the same way ReFare's
Android builder works.

## Using it

1. Install the APK (Android 8.0+, ARM64, Vulkan).
2. Choose your Sonic Riders USA (revision 0, `GXEE8P`) ISO or CISO. The disc is
   verified and its files are copied into the app's folder (see *Where files go*).
3. Press **Play**. The first time, the app recompiles `main.dol` and `_Main.rel`
   on the phone, compiles the runtime glue and links a private game module.
   **Keep the app open with the screen on** while it prepares: Android moves
   apps behind the lock screen onto the slow cores. *Cancel preparation* or Back
   stops it; the preparation log is available from the home screen.
   On a Motorola Edge 2024 (Snapdragon 7s Gen 2) the first preparation takes
   about 19 minutes (main.dol ~5.5, _Main.rel ~13.5, glue and link seconds).
4. Later launches reuse the module. Updating the APK to a version with a new
   toolchain, or importing a different disc, recompiles once.

## Where files go

Your files are in the app's shared folder,
`Android/data/io.github.bittahbandit1.turbulence/files/`:

| Folder | Contents |
|---|---|
| `Game/` | Files imported from your disc (`sys/main.dol`, `files/_Main.rel`, …) |
| `User/` | Saves, `Config/` (graphics, controls), `gameplay.log`, `preparation.log` |

Open it with **Browse game files** on the home screen, or pick **Turbulence**
in the system Files app's menu; on Android 11 and newer most third-party file
managers can't open `Android/data`, but the Files app and a PC over USB can.
Replacing `Game/sys/main.dol` or `Game/files/_Main.rel` makes the next Play
recompile.

The compiler and the compiled module stay in app-private storage because
Android only runs code from there. Uninstalling the app deletes both folders.
None of these files may be shared: they are derived from your disc.

## What runs on the device

| Step | Tool |
|---|---|
| Recompile `main.dol` (analysing `_Main.rel` alongside it) | `libturbulence-dolrecomp.so` (DolRecomp, LLVM backend) |
| Recompile `_Main.rel` at `0x803FBD00` (analysing `main.dol` alongside it) | same |
| Module tables (code ranges, SMC ranges, chunk hashes, REL layout) | `ModuleTables.java` (port of `gen_module_tables.py`) |
| Runtime glue (`cpu*.c`, `module_export.c`, `rel_dispatch.c`) | `libturbulence-clang.so` |
| Link `module.so` | `libturbulence-lld.so` |

The DolRecomp settings are the ones behind the locked 60 FPS Android build:
game semantics, direct main.dol↔REL calls, state in memory and
function-aligned chunks (see `scripts/mobile_common.py` and `GameCompiler.java`).

## Building the APK (macOS)

Requirements are the same as the developer APK (JDK, Android SDK platform and
build-tools 35, NDK 27.3.13750724), plus network access for the pinned Termux
packages on first build:

```sh
python3 scripts/android.py --builder --sdk "$ANDROID_HOME"
```

Output: `build/release/Turbulence-Android-arm64.apk`. The script refuses to
package if `libturbulence.so` contains a recompiled game module. Without
`--builder`, `scripts/android.py` still makes the personal developer APK with
this Mac's generated module linked in; never distribute that one.

## Validation (December 2, 2026)

Motorola Edge 2024, Android with SELinux enforcing, 1x internal resolution:
the APK compiled the module from the user's own disc in 19.2 minutes with the
screen on, and the module loaded through the runtime's dynamic module path.
Two attract-mode demo races measured with SurfaceFlinger presentation
timestamps had 3,757 of 3,761 and 3,805 of 3,808 frames on time (59.8–60.1
FPS in every 5-second window). A build behind the lock screen ran on the
efficiency cores and took 58 minutes.
