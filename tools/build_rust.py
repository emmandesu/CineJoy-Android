#!/usr/bin/env python3
"""Build the mandatory Rust core for Android or host JVM tests. No downloaded binary substitutes."""
import argparse, os, pathlib, platform, shutil, subprocess

ROOT = pathlib.Path(__file__).resolve().parents[1]
MANIFEST = ROOT / 'native/Cargo.toml'
TARGET = ROOT / 'native/target'
ABIS = {'arm64-v8a': ('aarch64-linux-android', 'aarch64-linux-android'),
        'armeabi-v7a': ('armv7-linux-androideabi', 'armv7a-linux-androideabi'),
        'x86_64': ('x86_64-linux-android', 'x86_64-linux-android')}

def cargo():
    found = shutil.which('cargo')
    if found: return found
    candidate = pathlib.Path.home()/'.cargo/bin'/('cargo.exe' if os.name == 'nt' else 'cargo')
    if candidate.exists(): return str(candidate)
    raise SystemExit('Install Rust using rustup, then restart Android Studio or add cargo to PATH.')

def ndk():
    for key in ('ANDROID_NDK_HOME', 'NDK_HOME'):
        if os.environ.get(key): return pathlib.Path(os.environ[key])
    sdk = os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT')
    if not sdk and (ROOT/'local.properties').exists():
        for line in (ROOT/'local.properties').read_text().splitlines():
            if line.startswith('sdk.dir='): sdk = line.partition('=')[2].replace('\\:', ':').replace('\\\\', '\\')
    if sdk:
        candidate = pathlib.Path(sdk)/'ndk/29.0.14206865'
        if candidate.exists(): return candidate
    raise SystemExit('Install Android NDK 29.0.14206865 in SDK Manager or set ANDROID_NDK_HOME to NDK r29.')

def build(host=False, abis=None):
    command = [cargo(), 'build', '--locked', '--release', '--manifest-path', str(MANIFEST)]
    base_env = os.environ.copy()
    base_env['CARGO_TARGET_DIR'] = str(TARGET)
    base_env['CARGO_BUILD_JOBS'] = base_env.get('CARGO_BUILD_JOBS','2')
    if host:
        subprocess.run(command, cwd=ROOT, env=base_env, check=True)
        return
    ndk_root = ndk()
    host_tag = {'Linux':'linux-x86_64', 'Darwin':'darwin-x86_64', 'Windows':'windows-x86_64'}[platform.system()]
    bin_dir = ndk_root/'toolchains/llvm/prebuilt'/host_tag/'bin'
    for abi in abis or ABIS:
        target, clang = ABIS[abi]
        env = base_env.copy()
        env.pop('RUSTFLAGS',None)
        env.pop('CARGO_ENCODED_RUSTFLAGS',None)
        # Override inherited target flags to guarantee 16 KB ELF load-segment alignment.
        env['CARGO_TARGET_' + target.upper().replace('-', '_') + '_RUSTFLAGS'] = '-C link-arg=-Wl,-z,max-page-size=16384'
        env['CARGO_TARGET_' + target.upper().replace('-', '_') + '_LINKER'] = str(bin_dir/(clang+'26-clang'+('.cmd' if os.name=='nt' else '')))
        env['CC_' + target.replace('-', '_')] = env['CARGO_TARGET_' + target.upper().replace('-', '_') + '_LINKER']
        env['AR_' + target.replace('-', '_')] = str(bin_dir/('llvm-ar.exe' if os.name=='nt' else 'llvm-ar'))
        env['CARGO_BUILD_JOBS'] = env.get('CARGO_BUILD_JOBS','2')
        subprocess.run(command+['--target',target],cwd=ROOT,env=env,check=True)
        out = ROOT/'app/build/generated/rustJniLibs'/abi
        out.mkdir(parents=True,exist_ok=True)
        shutil.copy2(TARGET/target/'release/libcinejoy_core.so',out/'libcinejoy_core.so')
        print('Packaged Rust core:',abi,flush=True)

if __name__ == '__main__':
    parser=argparse.ArgumentParser();parser.add_argument('--host',action='store_true');parser.add_argument('--abi',action='append',choices=ABIS)
    args=parser.parse_args();build(args.host,args.abi)
