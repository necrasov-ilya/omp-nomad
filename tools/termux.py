"""Android x86_64 PRoot and its libraries, from the Termux stable repository."""
from __future__ import annotations

import hashlib
import tarfile
from pathlib import Path
from tempfile import TemporaryDirectory

_POOL = 'https://packages.termux.dev/apt/termux-main/pool/main'
_PROOT = 'proot_5.1.107.106_x86_64.deb'
_TALLOC = 'libtalloc_2.6.0_x86_64.deb'
_SHMEM = 'libandroid-shmem_0.7_x86_64.deb'

# SHA-256 from dists/stable/main/binary-x86_64/Packages, 2026-12-29.
PACKAGES = {
    _PROOT: (f'{_POOL}/p/proot/{_PROOT}',
             'e7d830fac451b3af5de9b86fb1aa593d6b63cd3c31794b794342f80347e60dfc'),
    _TALLOC: (f'{_POOL}/libt/libtalloc/{_TALLOC}',
              '55769ac31bb6ff4ac4ef3df9e12d4d78a48ac788047d3b45581bdcf577c93fff'),
    _SHMEM: (f'{_POOL}/liba/libandroid-shmem/{_SHMEM}',
             'ffa9e4c87467b158b148d0ff92dda796aa038276c2075af3269cdcdb06f25797'),
}
SOURCES = {
    'proot-5.1.107.106-source.zip': (
        'https://github.com/termux/proot/archive/v5.1.107.106.zip',
        'e2c0731f03a8b8812217dd51a08e3cb88586ce96d461d1fd2789050509403cda'),
    'talloc-2.6.0.tar.gz': (
        'https://www.samba.org/ftp/talloc/talloc-2.6.0.tar.gz',
        '26e4cfaaf37ef924b453079fcc08ef5deb612caf6579b11fe29ebedd6f60d93d'),
    'libandroid-shmem-0.7.tar.gz': (
        'https://github.com/termux/libandroid-shmem/archive/refs/tags/v0.7.tar.gz',
        '1e5ff8459bc0a8c229dd8a94b27d119987e09ef3414331c2b5ebfff20b98e867'),
}

_MEMBERS = {
    _PROOT: {'bin/proot': 'libproot.so', 'libexec/proot/loader': 'libproot-loader.so'},
    _TALLOC: {'lib/libtalloc.so.2.6.0': 'libtalloc.so'},
    _SHMEM: {'lib/libandroid-shmem.so': 'libandroid-shmem.so'},
}

# Original and packaged hashes. In each pinned ELF the string occurs exactly once
# in .dynstr: DT_NEEDED in proot, DT_SONAME in talloc. Android extracts only *.so.
_TALLOC_LINKS = {
    'libproot.so': (
        '2c3cdc9e713ac778cedbfaa2f0157160380409f89e12077ffac8981f2fcbf1dc',
        '7b50ad5ec4a639baa3da3d0a3378c580102537d35e586bfdc515c759a3c4af7c'),
    'libtalloc.so': (
        '55a7bca674cb1dc0ed5630d777684fab7a66831ad4550af5d11ddce242c4ff42',
        '96364d6c0a3a6db4a5aa9c47fc4794e05672df4f6ed5cb3a9328905cda1e9c97'),
}


def _rename_talloc(name, data):
    before, after = _TALLOC_LINKS[name]
    if hashlib.sha256(data).hexdigest() != before:
        raise ValueError(f'Unexpected Termux ELF: {name}')
    data = data.replace(b'\0libtalloc.so.2\0', b'\0libtalloc.so\0\0\0', 1)
    if hashlib.sha256(data).hexdigest() != after:
        raise ValueError(f'Failed to set libtalloc.so in {name}')
    return data


def _data_tar(deb):
    # Debian packages are ar archives with 60-byte headers and even member offsets.
    if deb.read(8) != b'!<arch>\n':
        raise ValueError(f'Invalid Debian package: {deb.name}')
    while header := deb.read(60):
        if header[58:] != b'`\n':
            raise ValueError(f'Invalid ar header: {deb.name}')
        if header.startswith(b'data.tar.'):
            return tarfile.open(fileobj=deb, mode='r|*')
        size = int(header[48:58])
        deb.seek(size + size % 2, 1)
    raise ValueError(f'Missing data archive: {deb.name}')


def extract(inputs: dict[str, Path], dest: Path):
    """Install just the four Android libraries from SHA-256-verified packages."""
    with TemporaryDirectory(dir=dest) as temp:
        for package, files in _MEMBERS.items():
            wanted = {f'./data/data/com.termux/files/usr/{src}': name for src, name in files.items()}
            with inputs[package].open('rb') as deb, _data_tar(deb) as tar:
                for entry in tar:
                    if not entry.isfile() or entry.name not in wanted:
                        continue
                    name = wanted.pop(entry.name)
                    data = tar.extractfile(entry).read()
                    if name in _TALLOC_LINKS:
                        data = _rename_talloc(name, data)
                    (Path(temp) / name).write_bytes(data)
                    if not wanted:
                        break
            if wanted:
                raise ValueError(f'Missing libraries in {package}: {", ".join(wanted.values())}')
        for library in Path(temp).iterdir():
            library.replace(dest / library.name)
