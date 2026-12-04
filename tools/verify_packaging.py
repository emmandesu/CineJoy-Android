#!/usr/bin/env python3
"""Enforce Android R+ resource-table installation requirements on a signed APK."""
import pathlib
import struct
import sys
import zipfile


def verify_packaging(path):
    path = pathlib.Path(path)
    with zipfile.ZipFile(path) as apk, path.open('rb') as raw:
        entry = apk.getinfo('resources.arsc')
        if entry.compress_type != zipfile.ZIP_STORED:
            raise AssertionError('resources.arsc must be stored uncompressed (Android R+ installation requirement)')
        raw.seek(entry.header_offset)
        header = raw.read(30)
        if len(header) != 30 or header[:4] != b'PK\x03\x04':
            raise AssertionError('Invalid resource-table local ZIP header')
        if struct.unpack_from('<H', header, 8)[0] != zipfile.ZIP_STORED:
            raise AssertionError('resources.arsc local header declares compression')
        name_length, extra_length = struct.unpack_from('<HH', header, 26)
        data_offset = entry.header_offset + 30 + name_length + extra_length
        if data_offset % 4:
            raise AssertionError(f'resources.arsc data offset {data_offset} must be aligned to four bytes')
    print(f'PASS: resources.arsc uncompressed, 4-byte aligned (offset {data_offset})')
    return data_offset


if __name__ == '__main__':
    verify_packaging(sys.argv[1])
