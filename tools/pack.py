"""Prepare native launchers, optional compressed release assets or a developer smoke image."""
import argparse
import gzip
import hashlib
import json
import os
import posixpath
import shutil
import struct
import subprocess
import tarfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from tempfile import TemporaryDirectory

PROJECT = Path(__file__).resolve().parents[1]
MAIN = PROJECT / 'app/src/main'
CACHE = Path(os.environ.get('OMP_CACHE', PROJECT / '.runtime-cache'))
RUNTIME = json.loads((PROJECT / 'tools/runtime.json').read_text(encoding='utf-8'))
ALPINE_VERSION = RUNTIME['alpine']['version']
ALPINE = 'https://dl-cdn.alpinelinux.org/alpine/v' + ALPINE_VERSION.rsplit('.', 1)[0]
NATIVE = ('https://raw.githubusercontent.com/JulianCodespoti/omp-pulse/'
          '3e5946d7f1851484f1d9928ee88c8efedb17a85f/mobile/android/vendor/proot/arm64-v8a')
LIBRARIES = {
    'libproot.so': '0df9240e08015aa7f5194c32b3fe5d9c8a8ea16dfb895ccafb65847a7f392c7d',
    'libproot-loader.so': 'cbdef0e652c2b78af25d867e1719fdebbb0915e25aae2dd35b3b5c1835f6b551',
    'libandroid-shmem.so': '84475798e07c8174dbbfaec70a827fdb02f19ffa69a589380c13e7507fd0e731',
    'libtalloc.so': '742b438c4d09e276985a61d44164c9de207b6d8cc268f3018cb3001961bcb309',
}
SOURCES = {
    'proot-5.1.107.96-source.zip': (
        'https://github.com/termux/proot/archive/v5.1.107.96.zip',
        '75f654fe60dea92dabff2bf083ae8bfe4f91baa6a1a374786a6bf391015eebaa'),
    'talloc-2.5.0.tar.gz': (
        'https://www.samba.org/ftp/talloc/talloc-2.5.0.tar.gz',
        '912afa237510ae542a7733998eb18a12bcda35ab6729c8e2ddb43e8d0ebab007'),
}


def sha256(path):
    digest = hashlib.sha256()
    with path.open('rb') as f:
        for block in iter(lambda: f.read(1024 * 1024), b''):
            digest.update(block)
    return digest.hexdigest()


def fetch(name, url, expected, offline):
    path = CACHE / expected / name
    if path.is_file() and sha256(path) == expected:
        return path
    if offline:
        raise SystemExit(f'Missing or corrupt {name} in {CACHE}. Run once without --offline.')
    path.parent.mkdir(parents=True, exist_ok=True)
    print(f'Downloading {name}', flush=True)
    # Concurrent checkouts can share OMP_CACHE. Only publish complete, checked files.
    with TemporaryDirectory(dir=path.parent) as temp:
        part = Path(temp) / name
        subprocess.run(['curl', '-q', '-fLsS', '--proto', '=https', '--retry', '4',
                        '--connect-timeout', '20', '--max-time', '420', '-o', str(part), url],
                       check=True)
        if sha256(part) != expected:
            raise SystemExit(f'SHA-256 mismatch for {name} from {url}')
        part.replace(path)
    return path


def fetch_all(files, offline):
    with ThreadPoolExecutor(max_workers=6) as pool:
        jobs = {name: pool.submit(fetch, name, url, digest, offline)
                for name, (url, digest) in files.items()}
        return {name: job.result() for name, job in jobs.items()}


def read_tree(archive, items):
    # Alpine packages contain concatenated tar streams. Keep links for the Android installer.
    with tarfile.open(archive, 'r:gz', ignore_zeros=True) as tar:
        for entry in tar:
            path = posixpath.normpath(entry.name)
            if path.startswith(('.', '/')):
                continue
            if entry.issym():
                items[path] = ('L', entry.linkname.encode())
            elif entry.islnk():
                target = posixpath.relpath(entry.linkname, posixpath.dirname(path))
                items[path] = ('L', target.encode())
            elif entry.isdir():
                items[path] = ('D', b'')
            elif entry.isfile():
                items[path] = ('X' if entry.mode & 0o111 else 'F', tar.extractfile(entry).read())


def header(stream, tag, path, length):
    name = path.encode()
    stream.write(struct.pack('>cHI', tag.encode(), len(name), length) + name)


def pack_image(output, rootfs, packages, omp):
    items = {}
    read_tree(rootfs, items)
    for package in packages:
        read_tree(package, items)
    for directory in 'dev proc sys work tmp root home/pocket usr/local/bin'.split():
        items[directory] = ('D', b'')
    items.pop('etc/resolv.conf', None)
    items['etc/hosts'] = ('F', b'127.0.0.1 localhost pocket\n::1 localhost\n')
    items['etc/hostname'] = ('F', b'pocket\n')
    for path in ('bin/sh', 'bin/bash', 'bin/busybox', 'usr/bin/env', 'usr/bin/git',
                 'usr/bin/curl', 'usr/lib/libstdc++.so.6', 'etc/ssl/certs/ca-certificates.crt'):
        if path not in items:
            raise ValueError(f'Missing runtime file: {path}')
    for path in items:
        parent = posixpath.dirname(path)
        while parent:
            if parent in items and items[parent][0] != 'D':
                raise ValueError(f'Invalid directory {parent} for {path}')
            parent = posixpath.dirname(parent)

    omp_size = omp.stat().st_size
    size = omp_size + sum(len(data) for _, data in items.values())
    with output.open('wb') as raw, gzip.GzipFile(
            filename='', fileobj=raw, mode='wb', mtime=0, compresslevel=5) as stream:
        stream.write(struct.pack('>4sIQ', b'OMP1', len(items) + 1, size))
        for path in sorted(items, key=lambda p: (items[p][0] == 'L', p)):
            tag, data = items[path]
            header(stream, tag, path, len(data))
            stream.write(data)
        header(stream, 'X', 'usr/local/bin/omp', omp_size)
        with omp.open('rb') as f:
            shutil.copyfileobj(f, stream, 1024 * 1024)


def prepare_native(abi, offline):
    import termux
    x64 = abi == 'x86_64'
    files = termux.PACKAGES if x64 else {
        name: (f'{NATIVE}/{name}', digest) for name, digest in LIBRARIES.items()}
    inputs = fetch_all(files, offline)
    native = MAIN / 'jniLibs' / abi
    native.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=MAIN) as temp:
        if x64:
            termux.extract(inputs, Path(temp))
        for name in LIBRARIES:
            library = Path(temp) / name
            if not x64:
                shutil.copyfile(inputs[name], library)
            library.replace(native / name)


def release_asset(abi, offline):
    pin = RUNTIME['omp']
    name = 'omp-linux-musl-x64' if abi == 'x86_64' else 'omp-linux-musl-arm64'
    url = f"https://github.com/{pin['repo']}/releases/download/v{pin['version']}/{name}"
    binary = fetch(name, url, pin['sha256'][abi], offline)
    if binary.stat().st_size != pin['bytes'][abi]:
        raise SystemExit(f'Incorrect size pin for {name}')
    dest = PROJECT / 'app/build/runtime-assets'
    dest.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=dest) as temp:
        packed = Path(temp) / (name + '.gz')
        with packed.open('wb') as raw, gzip.GzipFile(filename='', fileobj=raw, mode='wb',
                           mtime=0, compresslevel=6) as out, binary.open('rb') as src:
            shutil.copyfileobj(src, out, 1024 * 1024)
        packed.replace(dest / packed.name)
    print(f'{name}.gz · {sha256(dest / packed.name)}')


def prepare_runtime(abi, offline):
    x64 = abi == 'x86_64'
    arch = 'x86_64' if x64 else 'aarch64'
    binary = 'omp-linux-musl-x64' if x64 else 'omp-linux-musl-arm64'
    rootfs = f'alpine-minirootfs-{ALPINE_VERSION}-{arch}.tar.gz'
    omp = RUNTIME['omp']
    files = {
        binary: (f"https://github.com/{omp['repo']}/releases/download/v{omp['version']}/{binary}",
                 omp['sha256'][abi]),
        rootfs: (f'{ALPINE}/releases/{arch}/{rootfs}', RUNTIME['alpine']['sha256'][abi]),
    }
    packages = {}
    for entry in json.loads((PROJECT / 'tools/packages.json').read_text(encoding='utf-8')):
        name = f"{entry['P']}-{entry['V']}.apk"
        packages[name] = (f'{ALPINE}/main/{arch}/{name}', entry['sha256_x86_64' if x64 else 'sha256'])
    files.update(packages)
    inputs = fetch_all(files, offline)

    suffix = '-x86_64' if x64 else ''
    assets = PROJECT / 'app/build/smoke'
    assets.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=MAIN) as temp:
        image = Path(temp) / f'alpine{suffix}.opm'
        checksum = Path(temp) / f'image{suffix}.sha256'
        pack_image(image, inputs[rootfs], (inputs[name] for name in packages), inputs[binary])
        digest = sha256(image)
        checksum.write_bytes((digest + '\n').encode())
        image.replace(assets / image.name)
        checksum.replace(assets / checksum.name)
        print(f'{image.name} SHA-256 {digest}')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--offline', action='store_true', help='Use verified cached files only',
                        default=os.environ.get('OMP_POCKET_OFFLINE') == 'true')
    action = parser.add_mutually_exclusive_group()
    action.add_argument('--native', action='store_true', help='Only prepare Android launchers')
    action.add_argument('--release-assets', action='store_true', help='Pack optional OMP release mirror')
    action.add_argument('--sources', action='store_true', help='Only prepare source archives for distribution')
    parser.add_argument('--abi', choices=['arm64-v8a', 'x86_64'], default='arm64-v8a')
    args = parser.parse_args()
    if args.native:
        prepare_native(args.abi, args.offline)
    elif args.release_assets:
        release_asset(args.abi, args.offline)
    elif args.sources:
        import termux
        archives = fetch_all({**SOURCES, **termux.SOURCES}, args.offline)
        dest = PROJECT / 'third-party'
        dest.mkdir(exist_ok=True)
        for name, path in archives.items():
            shutil.copyfile(path, dest / name)
    else:
        prepare_runtime(args.abi, args.offline)
