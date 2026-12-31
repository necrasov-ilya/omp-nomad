"""Build only TinyASR's Rust sources + JNI. No language packs are shipped in the APK."""
import json
import os
import platform
import shutil
import subprocess
import sys
from pathlib import Path

from pack import fetch_all

ABIS = {'arm64-v8a': 'aarch64-linux-android', 'x86_64': 'x86_64-linux-android'}
SCRIPT = Path(__file__).resolve()
RUNTIME = 'https://github.com/dkaraush/tinyasr'
CARGO_HOME = Path(os.environ.get('CARGO_HOME', Path.home() / '.cargo'))
CARGO = shutil.which('cargo') or CARGO_HOME / 'bin' / ('cargo.exe' if os.name == 'nt' else 'cargo')


def sources(path, assets):
    # A full clone would include >1 GB of unused weights. Pin every source file instead.
    if not Path(CARGO).is_file():
        raise SystemExit('Install Rust via rustup, then run: rustup target add ' + ' '.join(ABIS.values()))
    manifest = json.loads(SCRIPT.with_suffix('.json').read_text(encoding='utf-8'))
    rev = manifest['rev']
    base = f'https://raw.githubusercontent.com/dkaraush/tinyasr/{rev}'
    files = {name.replace('/', '_'): (f'{base}/{name}', digest)
             for name, digest in manifest['files'].items()}
    cache = fetch_all(files, os.environ.get('OMP_POCKET_OFFLINE') == 'true')
    if path.exists():
        shutil.rmtree(path)
    for name in manifest['files']:
        dest = path / name
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(cache[name.replace('/', '_')], dest)
    subprocess.run([CARGO, 'generate-lockfile', '--offline'], cwd=path, check=True)
    models = '\n'.join(manifest['pack'][key]['url'].split('/resolve/')[0] for key in ('speech', 'vad'))
    notice = assets / 'notices/TinyASR.txt'
    notice.parent.mkdir(parents=True, exist_ok=True)
    notice.write_text(f'TinyASR\n{RUNTIME}/tree/{rev}\n{models}\n' +
                      (path / 'LICENSE').read_text(encoding='utf-8'), encoding='utf-8')


def build(ndk, abi, root, api):
    host = {'Windows': 'windows', 'Darwin': 'darwin', 'Linux': 'linux'}[platform.system()]
    exe = '.exe' if host == 'windows' else ''
    clang = ndk / f'toolchains/llvm/prebuilt/{host}-x86_64/bin/clang{exe}'
    if not clang.is_file():
        raise SystemExit('Install Android NDK 27.2.12479018 in the SDK or set ANDROID_NDK_HOME.')
    src = root / 'source'
    target_dir = root / abi / 'target'
    target = ABIS[abi]
    subprocess.run([CARGO, 'build', '--offline', '--locked', '--release', '--features', 'c-api',
                    '--target', target, '--target-dir', target_dir], cwd=src, check=True)
    dest = root / abi / 'jniLibs' / abi / 'libpocket_asr.so'
    dest.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run([clang, f'--target={target}{api}', '-O2', '-fPIC', '-shared', '-s',
                    '-Wl,-z,max-page-size=16384', '-Wl,-z,defs', '-Wl,--exclude-libs,ALL',
                    '-Wl,--gc-sections', '-Wl,-soname,libpocket_asr.so', '-I', src / 'include',
                    SCRIPT.with_suffix('.c'), target_dir / target / 'release/libtinyasr.a',
                    '-ldl', '-llog', '-lm', '-o', dest], check=True)


if __name__ == '__main__':
    root = Path(sys.argv[2]).resolve()
    if sys.argv[1] == 'sources':
        sources(root / 'source', root / 'assets')
    else:
        build(Path(sys.argv[3]), sys.argv[1], root, int(sys.argv[4]))
