#!/usr/bin/env python3
"""Fetches proot and the libraries it needs and prepares them for packaging into the APK.

Android lets an app execute binaries only from its native library directory, and the installer extracts
only files named lib*.so there. So the files are taken from pinned Termux packages, checked against their
SHA-256, renamed, and their dynamic section is adjusted in place:
  * libtalloc.so.2 -> libtalloc.so (the versioned name would not be extracted);
  * the Termux library path -> $ORIGIN (look for libraries next to the binary).

Needs only the Python standard library. Usage: python3 tools/fetch-proot.py [--from DIRECTORY]
With --from, the .deb files are taken from DIRECTORY instead of being downloaded.
"""

import argparse
import hashlib
import io
import struct
import sys
import tarfile
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUTPUT = ROOT / "app" / "src" / "main" / "jniLibs" / "arm64-v8a"

TERMUX = "https://packages.termux.dev/apt/termux-main/pool/main/"
# The Termux repository keeps only the latest build of a package; pinned ones stay available here.
MIRROR = "https://github.com/Deskezz-exe/ReAnyPhone/releases/download/proot-5.1.107.105/"

PREFIX = "./data/data/com.termux/files/usr/"
RENAMED_LIBRARIES = {b"libtalloc.so.2": b"libtalloc.so"}

# (path in the Termux pool, sha256 of the package, {path inside the package: output name})
PACKAGES = [
    (
        "p/proot/proot_5.1.107.105_aarch64.deb",
        "da329490a50b9708d3be17357013cb3cd1c20b84c1849b51d437cb19ea2b1439",
        {"bin/proot": "libproot.so", "libexec/proot/loader": "libproot-loader.so"},
    ),
    (
        "libt/libtalloc/libtalloc_2.5.0_aarch64.deb",
        "556591f43bb773ad8777e1a29522640866a55f95dab71914418b94a8c58ad5a7",
        {"lib/libtalloc.so.2.5.0": "libtalloc.so"},
    ),
    (
        "liba/libandroid-shmem/libandroid-shmem_0.7_aarch64.deb",
        "0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6",
        {"lib/libandroid-shmem.so": "libandroid-shmem.so"},
    ),
]

PT_LOAD, PT_DYNAMIC = 1, 2
DT_NEEDED, DT_STRTAB, DT_SONAME, DT_RPATH, DT_RUNPATH = 1, 5, 14, 15, 29


def download(path: str, sha256: str, local: Path | None) -> bytes:
    errors = []
    if local is not None:
        data = (local / path.rsplit("/", 1)[-1]).read_bytes()
        if hashlib.sha256(data).hexdigest() != sha256:
            raise SystemExit(f"{path}: SHA-256 does not match")
        return data
    for url in (TERMUX + path, MIRROR + path.rsplit("/", 1)[-1]):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": "fetch-proot"})
            with urllib.request.urlopen(request, timeout=60) as response:
                data = response.read()
        except OSError as error:
            errors.append(f"{url}: {error}")
            continue
        actual = hashlib.sha256(data).hexdigest()
        if actual == sha256:
            return data
        errors.append(f"{url}: SHA-256 is {actual}, expected {sha256}")
    raise SystemExit("Could not fetch a package:\n  " + "\n  ".join(errors))


def data_archive(deb: bytes) -> tarfile.TarFile:
    """Opens data.tar.* of a .deb, which is an `ar` archive."""
    if not deb.startswith(b"!<arch>\n"):
        raise SystemExit("Not a Debian package")
    offset = 8
    while offset < len(deb):
        name = deb[offset : offset + 16].decode("ascii").strip().rstrip("/")
        size = int(deb[offset + 48 : offset + 58])
        start = offset + 60
        if name.startswith("data.tar"):
            return tarfile.open(fileobj=io.BytesIO(deb[start : start + size]))
        offset = start + size + size % 2
    raise SystemExit("The package has no data archive")


def patch_elf(elf: bytes) -> bytes:
    """Rewrites library names and the run path in place; every new string is shorter than the old one."""
    if elf[:6] != b"\x7fELF\x02\x01":
        raise SystemExit("Not a 64-bit little-endian ELF file")
    program_headers = struct.unpack_from("<Q", elf, 32)[0]
    count = struct.unpack_from("<H", elf, 56)[0]
    segments, dynamic = [], None
    for index in range(count):
        kind, _, offset, address, _, size = struct.unpack_from("<IIQQQQ", elf, program_headers + 56 * index)
        if kind == PT_LOAD:
            segments.append((offset, address, size))
        elif kind == PT_DYNAMIC:
            dynamic = (offset, size)
    if dynamic is None:
        return elf  # statically linked

    entries = [struct.unpack_from("<qQ", elf, dynamic[0] + 16 * i) for i in range(dynamic[1] // 16)]
    strtab = next(value for tag, value in entries if tag == DT_STRTAB)
    strings = next(strtab - a + o for o, a, size in segments if a <= strtab < a + size)

    result = bytearray(elf)
    for tag, value in entries:
        if tag not in (DT_NEEDED, DT_SONAME, DT_RPATH, DT_RUNPATH):
            continue
        start = strings + value
        old = elf[start : elf.index(b"\0", start)]
        new = b"$ORIGIN" if tag in (DT_RPATH, DT_RUNPATH) else RENAMED_LIBRARIES.get(old, old)
        if len(new) > len(old):
            raise SystemExit(f"{new!r} does not fit in place of {old!r}")
        result[start : start + len(old)] = new.ljust(len(old), b"\0")
    return bytes(result)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--from", dest="local", type=Path)
    options = parser.parse_args()
    OUTPUT.mkdir(parents=True, exist_ok=True)
    for path, sha256, files in PACKAGES:
        archive = data_archive(download(path, sha256, options.local))
        for source, name in files.items():
            member = archive.extractfile(PREFIX + source)
            if member is None:
                raise SystemExit(f"{source} is not a regular file in {path}")
            data = patch_elf(member.read())
            (OUTPUT / name).write_bytes(data)
            print(f"{name}: {len(data)} bytes")


if __name__ == "__main__":
    sys.exit(main())
