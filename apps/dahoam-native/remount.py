#!/usr/bin/env python3
"""Assemble the freestanding ARM helper with the existing clang; no NDK needed."""
from pathlib import Path
import struct
import subprocess

ROOT = Path(__file__).resolve().parents[2]


def build():
    output = ROOT / '.local/dahoam/build'
    output.mkdir(parents=True, exist_ok=True)
    obj = output / 'remount-system.o'
    binary = output / 'remount-system'
    subprocess.run(['clang', '--target=armv7a-linux-androideabi', '-c', '-o', str(obj),
                    str(ROOT / 'apps/dahoam-native/deployment/remount-system.S')], check=True)
    # Every reference in the assembly is PC-relative. Extract the relocation-free
    # text and wrap it in a static ELF load segment; modern SDKs ship a dummy ld.
    raw = obj.read_bytes()
    header = struct.unpack_from('<16sHHIIIIIHHHHHH', raw)
    assert header[0][:7] == b'\x7fELF\x01\x01\x01' and header[2] == 40
    sections = [struct.unpack_from('<IIIIIIIIII', raw, header[6] + i * header[11]) for i in range(header[12])]
    strings = sections[header[13]]
    names = raw[strings[4]:strings[4] + strings[5]]
    code = None
    for section in sections:
        name = names[section[0]:].split(b'\0', 1)[0]
        assert section[1] not in (4, 9) or section[5] == 0, 'Unexpected relocation'
        if name == b'.text':
            code = raw[section[4]:section[4] + section[5]]
        elif section[2] & 2:
            assert section[5] == 0, 'Unexpected allocated data'
    assert code
    ident = b'\x7fELF\x01\x01\x01' + bytes(9)
    length = 4096 + len(code)
    elf = struct.pack('<16sHHIIIIIHHHHHH', ident, 2, 40, 1, 0x11000, 52, 0, header[7], 52, 32, 2, 0, 0, 0)
    load = struct.pack('<IIIIIIII', 1, 0, 0x10000, 0x10000, length, length, 5, 4096)
    stack = struct.pack('<IIIIIIII', 0x6474e551, 0, 0, 0, 0, 0, 6, 16)
    binary.write_bytes((elf + load + stack).ljust(4096, b'\0') + code)
    assert binary.read_bytes()[:5] == b'\x7fELF\x01', 'Expected a 32-bit ELF helper'
    return binary


if __name__ == '__main__':
    print(build())
