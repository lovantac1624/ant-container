#!/usr/bin/env python3
"""Inspect ARM64 ELF PT_LOAD alignment for 16 KB page-size compatibility (Android 15+)."""

import argparse
import struct
import sys
import zipfile
from pathlib import Path

PAGE_16K = 0x4000


def read_elf64_load_alignments(data: bytes):
    if len(data) < 64 or data[:4] != b'\x7fELF' or data[4] != 2:
        return None
    e_phoff = struct.unpack_from('<Q', data, 32)[0]
    e_phentsize, e_phnum = struct.unpack_from('<HH', data, 54)
    aligns = []
    for i in range(e_phnum):
        off = e_phoff + i * e_phentsize
        if off + 56 > len(data):
            break
        p_type = struct.unpack_from('<I', data, off)[0]
        if p_type == 1:  # PT_LOAD
            p_align = struct.unpack_from('<Q', data, off + 48)[0]
            aligns.append(p_align)
    return aligns


def check_apk(apk_path: Path, allow_4k_names=()):
    results = []
    with zipfile.ZipFile(apk_path) as zf:
        for name in sorted(zf.namelist()):
            if not (name.startswith('lib/arm64-v8a/') and name.endswith('.so')):
                continue
            aligns = read_elf64_load_alignments(zf.read(name))
            base = Path(name).name
            ok = bool(aligns) and all(a >= PAGE_16K for a in aligns)
            allowed_legacy = base in allow_4k_names
            results.append((name, aligns, ok, allowed_legacy))
    return results


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apk', type=Path, help='Path to APK to inspect')
    parser.add_argument('--allow-4k', action='append', default=[],
                        help='Basename of known third-party prebuilt .so allowed to remain 4 KB aligned')
    args = parser.parse_args(argv)
    if not args.apk.is_file():
        print(f'[FAIL] APK not found: {args.apk}', file=sys.stderr)
        return 1
    results = check_apk(args.apk, set(args.allow_4k))
    if not results:
        print(f'[FAIL] No arm64-v8a .so files found in {args.apk}', file=sys.stderr)
        return 1
    failed = 0
    for name, aligns, ok, allowed in results:
        hex_aligns = [hex(a) for a in (aligns or [])]
        if ok:
            print(f'[PASS] 16KB aligned: {name} -> {hex_aligns}')
        elif allowed:
            print(f'[WARN] Known 4KB prebuilt (needs upstream 16KB rebuild): {name} -> {hex_aligns}')
        else:
            print(f'[FAIL] Not 16KB aligned: {name} -> {hex_aligns}', file=sys.stderr)
            failed += 1
    return 1 if failed else 0


if __name__ == '__main__':
    sys.exit(main())
