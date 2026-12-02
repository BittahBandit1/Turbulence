#!/usr/bin/env python3
"""Build an ARM64 Android APK using Google's SDK/NDK tools.

--builder makes the distributable APK: generic runtime plus a bundled compiler
toolchain, no game code; each player's disc is recompiled on their device.
Without it, a personal developer APK with this Mac's generated module linked in."""
import argparse
from pathlib import Path
import os,shutil,subprocess,zipfile
from mobile_common import generated_sources, llvm_main, llvm_rel, find_rel_file
ROOT=Path(__file__).resolve().parents[1]
# libadrenotools hook libraries: loaded from the APK's native library directory
# when a custom GPU driver (e.g. Mesa Turnip) is selected.
HOOKS=('hook_impl','main_hook','file_redirect_hook','gsl_alloc_hook')
os.environ.setdefault("CCACHE_DIR",str(ROOT/"build/codex-ccache"))
def run(*args,**kwargs):subprocess.run([str(a) for a in args],cwd=ROOT,check=True,**kwargs)
def main():
 parser=argparse.ArgumentParser(description=__doc__)
 parser.add_argument('--generated',type=Path)
 parser.add_argument('--rel-generated',type=Path)
 parser.add_argument('--sdk',type=Path,default=Path(os.environ.get('ANDROID_HOME',ROOT/'build/android-sdk')))
 parser.add_argument('--jobs',type=int,default=6)
 parser.add_argument('--package-only',action='store_true')
 parser.add_argument('--c-backend',action='store_true',help='use the C backend for main.dol instead of LLVM')
 parser.add_argument('--llvm',action='store_true',help=argparse.SUPPRESS)  # now the default
 parser.add_argument('--builder',action='store_true',help='build the distributable on-device-compiler APK (no game code)')
 args=parser.parse_args()
 sdk=args.sdk.resolve();build=ROOT/('build/ports/android-arm64-builder' if args.builder else 'build/ports/android-arm64');tools=sdk/'build-tools/35.0.0';ndk=sdk/'ndk/27.3.13750724'
 java=Path(os.environ.get('JAVA_HOME') or subprocess.check_output(['/usr/libexec/java_home'],text=True).strip())
 env=dict(os.environ,JAVA_HOME=str(java))
 if args.builder and not args.package_only:
  run('cmake','-S',ROOT/'ports/android','-B',build,'-G','Ninja',
      '-DCMAKE_TOOLCHAIN_FILE='+str(ndk/'build/cmake/android.toolchain.cmake'),
      '-DANDROID_ABI=arm64-v8a','-DANDROID_PLATFORM=android-26','-DCMAKE_BUILD_TYPE=Release','-DTURBULENCE_ANDROID_BUILDER=ON')
  run('cmake','--build',build,'--target','turbulence',*HOOKS,'-j',args.jobs)
 elif not args.package_only:
  args.generated,args.rel_generated=generated_sources(ROOT,args.generated,args.rel_generated)
  if not args.c_backend:
   # Direct REL<->main.dol calls: both compiles analyze both modules, or neither.
   peer_rel=None if os.environ.get('TURBULENCE_NO_XMOD') else find_rel_file(ROOT)
   peer_dol=(args.generated/'main.dol').resolve() if peer_rel else None
   args.generated=llvm_main(ROOT,args.generated,'aarch64-unknown-linux-android26','android',peer_rel=peer_rel)
   args.rel_generated=llvm_rel(ROOT,args.rel_generated,'aarch64-unknown-linux-android26','android',peer_dol=peer_dol)
  run('cmake','-S',ROOT/'ports/android','-B',build,'-G','Ninja',
      '-DCMAKE_TOOLCHAIN_FILE='+str(ndk/'build/cmake/android.toolchain.cmake'),
      '-DANDROID_ABI=arm64-v8a','-DANDROID_PLATFORM=android-26','-DCMAKE_BUILD_TYPE=Release',
      '-DTURBULENCE_ANDROID_GENERATED_DIR='+str(args.generated.resolve()),
      '-DTURBULENCE_ANDROID_REL_GENERATED_DIR='+str(args.rel_generated.resolve()))
  run('cmake','--build',build,'--target','turbulence',*HOOKS,'-j',args.jobs)
 staging=build/'apk-stage'
 if staging.exists():shutil.rmtree(staging)
 assets=staging/'assets';assets.mkdir(parents=True)
 shutil.copytree(ROOT/'lib/ModernGekko/vendor/dolphin/Data/Sys',assets/'Sys')
 shutil.copy2(ROOT/'ports/COPYING',assets/'COPYING')
 (assets/'GFX.ini').write_text((ROOT/'config/GFX.ini').read_text().replace('InternalResolution = 3','InternalResolution = 1'))
 native=staging/'native'
 if args.builder:
  # Toolchain executables go in the native-library dir; compiler.zip and its
  # id are assets, so this must run before aapt2 packages the assets.
  from android_toolchain import prepare
  prepare(sdk,build,assets,native,args.jobs)
 classes=staging/'classes';classes.mkdir()
 sources=sorted((ROOT/'ports/android/java').rglob('*.java'))
 run(java/'bin/javac','-source','8','-target','8','-classpath',sdk/'platforms/android-35/android.jar','-d',classes,*sources)
 dex=staging/'dex';dex.mkdir()
 run(tools/'d8','--min-api','26','--lib',sdk/'platforms/android-35/android.jar','--output',dex,*sorted(classes.rglob('*.class')),env=env)
 unsigned=staging/'unsigned.apk'
 run(tools/'aapt2','link','--manifest',ROOT/'ports/android/AndroidManifest.xml','-I',sdk/'platforms/android-35/android.jar','-A',assets,'-o',unsigned)
 lib=staging/'libturbulence.so';shutil.copy2(build/'libturbulence.so',lib)
 llvm=ndk/'toolchains/llvm/prebuilt/darwin-x86_64'
 run(llvm/'bin/llvm-strip','--strip-unneeded',lib)
 if args.builder:
  # Never ship game code: the runtime must not contain a recompiled module.
  exported=subprocess.check_output([str(llvm/'bin/llvm-nm'),'--defined-only',str(build/'libturbulence.so')],text=True)
  if 'staticrecomp_get_module' in exported or ' func_8' in exported or 'turbulence_rel_call' in exported:
   raise SystemExit('Refusing to package: libturbulence.so contains a recompiled game module')
 with zipfile.ZipFile(unsigned,'a',zipfile.ZIP_DEFLATED) as archive:
  archive.write(dex/'classes.dex','classes.dex')
  archive.write(lib,'lib/arm64-v8a/libturbulence.so')
  if args.builder:
   for binary in sorted(native.glob('*.so')):archive.write(binary,'lib/arm64-v8a/'+binary.name)
  if not args.builder:  # the builder ships Termux's libc++_shared.so with its compilers
   archive.write(llvm/'sysroot/usr/lib/aarch64-linux-android/libc++_shared.so','lib/arm64-v8a/libc++_shared.so')
  for hook in HOOKS:
   built=build/'moderngekko/vendor/dolphin/Externals/libadrenotools/src/hook'/f'lib{hook}.so'
   staged=staging/built.name;shutil.copy2(built,staged);run(llvm/'bin/llvm-strip','--strip-unneeded',staged)
   archive.write(staged,f'lib/arm64-v8a/{built.name}')
 aligned=staging/'aligned.apk';run(tools/'zipalign','-f','-p','4',unsigned,aligned)
 key=ROOT/'build/android-tools/turbulence-debug.keystore'
 key.parent.mkdir(parents=True,exist_ok=True)
 if not key.exists():run(java/'bin/keytool','-genkeypair','-keystore',key,'-storepass','android','-keypass','android',
                         '-alias','androiddebugkey','-keyalg','RSA','-keysize','2048','-validity','10000','-dname','CN=Turbulence Local Test',env=env)
 output=ROOT/('build/release/Turbulence-Android-arm64.apk' if args.builder else 'build/release/Turbulence-Android-arm64-test.apk');output.parent.mkdir(parents=True,exist_ok=True)
 run(tools/'apksigner','sign','--ks',key,'--ks-key-alias','androiddebugkey','--ks-pass','pass:android',
     '--key-pass','pass:android','--out',output,aligned,env=env)
 run(tools/'apksigner','verify','--verbose',output,env=env)
 print('APK:',output)
if __name__=='__main__':main()
