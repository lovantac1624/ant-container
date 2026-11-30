"""Tests for ARM64 16 KB ELF page alignment verification."""
import importlib.util
import struct
import unittest
import zipfile
from pathlib import Path
from tempfile import TemporaryDirectory

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location('check_elf_alignment', ROOT / 'tools/check_elf_alignment.py')
elf_mod = importlib.util.module_from_spec(spec)
spec.loader.exec_module(elf_mod)


def build_synthetic_elf64(p_align: int) -> bytes:
    header = bytearray(64)
    header[0:4] = b'\x7fELF'
    header[4] = 2  # ELFCLASS64
    header[5] = 1  # ELFDATA2LSB
    struct.pack_into('<Q', header, 32, 64)  # e_phoff
    struct.pack_into('<HH', header, 54, 56, 1)  # e_phentsize=56, e_phnum=1
    phdr = bytearray(56)
    struct.pack_into('<I', phdr, 0, 1)  # PT_LOAD
    struct.pack_into('<Q', phdr, 48, p_align)
    return bytes(header + phdr)


class ElfAlignmentTests(unittest.TestCase):
    def test_accepts_16kb_aligned_elf(self):
        with TemporaryDirectory() as td:
            apk = Path(td) / 'app.apk'
            with zipfile.ZipFile(apk, 'w') as zf:
                zf.writestr('lib/arm64-v8a/libblackbox.so', build_synthetic_elf64(0x4000))
            self.assertEqual(0, elf_mod.main([str(apk)]))

    def test_rejects_unallowed_4kb_elf_and_warns_when_allowlisted(self):
        with TemporaryDirectory() as td:
            apk = Path(td) / 'app.apk'
            with zipfile.ZipFile(apk, 'w') as zf:
                zf.writestr('lib/arm64-v8a/libblackbox.so', build_synthetic_elf64(0x4000))
                zf.writestr('lib/arm64-v8a/libadb.so', build_synthetic_elf64(0x1000))
            self.assertEqual(1, elf_mod.main([str(apk)]))
            self.assertEqual(0, elf_mod.main([str(apk), '--allow-4k', 'libadb.so']))


if __name__ == '__main__':
    unittest.main()
