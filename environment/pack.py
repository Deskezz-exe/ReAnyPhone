#!/usr/bin/env python3
"""Turns `docker export` output into one archive the app downloads, and describes it in a JSON file.

Usage: docker export CONTAINER | python3 pack.py --name NAME --version N --output DIR [--only PATH ...]

Without --only the whole file system is packed (the base part). With --only, just those paths and what is
below them (an agent or a tool, unpacked over the base).
"""

import argparse
import hashlib
import json
import subprocess
import sys
import tarfile
from pathlib import Path

# Provided by Android or written by the app on the device; Docker leaves placeholders there.
EMPTY_DIRECTORIES = ("dev", "proc", "sys", "run", "tmp")
DROPPED = {".dockerenv", "etc/resolv.conf", "etc/hosts", "etc/hostname", "etc/mtab"}


def name_of(member: tarfile.TarInfo) -> str:
    return member.name.removeprefix("./").strip("/")


def is_wanted(member: tarfile.TarInfo, only: list[str]) -> bool:
    name = name_of(member)
    if name in DROPPED or member.ischr() or member.isblk() or member.isfifo():
        return False
    if only:
        return any(name == path or name.startswith(f"{path}/") for path in only)
    return not any(name.startswith(f"{directory}/") for directory in EMPTY_DIRECTORIES)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--name", required=True)
    parser.add_argument("--version", type=int, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--only", action="append", default=[])
    options = parser.parse_args()
    only = [path.strip("/") for path in options.only]

    options.output.mkdir(parents=True, exist_ok=True)
    archive = options.output / f"{options.name}-{options.version}-arm64.tar.gz"
    sizes: dict[str, int] = {}
    entries = unpacked = 0

    with archive.open("wb") as output:
        gzip = subprocess.Popen(["pigz", "-9", "-n"], stdin=subprocess.PIPE, stdout=output)
        with (
            tarfile.open(fileobj=sys.stdin.buffer, mode="r|") as source,
            tarfile.open(fileobj=gzip.stdin, mode="w|", format=tarfile.PAX_FORMAT) as target,
        ):
            for member in source:
                if not is_wanted(member, only):
                    continue
                if member.islnk() and only and not is_wanted_name(member.linkname, only):
                    raise SystemExit(f"{member.name} is a hard link to {member.linkname}, outside the part")
                target.addfile(member, source.extractfile(member) if member.isreg() else None)
                entries += 1
                if member.isreg():
                    sizes[member.name] = member.size
                    unpacked += member.size
                elif member.islnk():
                    # App storage has no hard links, so the app stores a second copy.
                    sizes[member.name] = sizes.get(member.linkname, 0)
                    unpacked += sizes[member.name]
        gzip.stdin.close()
        if gzip.wait() != 0:
            raise SystemExit("pigz failed")
    if entries == 0:
        raise SystemExit(f"Nothing to pack for {options.name}")

    with archive.open("rb") as data:
        sha256 = hashlib.file_digest(data, "sha256").hexdigest()
    part = {
        "file": archive.name,
        "size": archive.stat().st_size,
        "sha256": sha256,
        "unpackedSize": unpacked,
        "entries": entries,
    }
    (options.output / f"{options.name}.json").write_text(json.dumps(part, indent=2) + "\n")
    print(f"{options.name}: {json.dumps(part)}")
    print("Largest files:")
    for name, size in sorted(sizes.items(), key=lambda item: -item[1])[:10]:
        print(f"  {size / 1e6:7.1f} MB  {name}")


def is_wanted_name(name: str, only: list[str]) -> bool:
    name = name.removeprefix("./").strip("/")
    return any(name == path or name.startswith(f"{path}/") for path in only)


if __name__ == "__main__":
    main()
