#!/usr/bin/env python3
"""Check the actual APK's ABI coverage, Rust symbols, ELF alignment and ZIP alignment."""
import pathlib,struct,sys,zipfile,hashlib
path=pathlib.Path(sys.argv[1]);root=pathlib.Path(__file__).resolve().parents[1]
machines={'arm64-v8a':183,'armeabi-v7a':40,'x86_64':62}
with zipfile.ZipFile(path) as apk, path.open('rb') as raw:
    for abi,machine in machines.items():
        name=f'lib/{abi}/libcinejoy_core.so';entry=apk.getinfo(name);data=apk.read(name)
        assert data[:4]==b'\x7fELF' and data[5]==1,name
        assert struct.unpack_from('<H',data,18)[0]==machine,name
        assert b'Java_pk_cinejoy_app_RustCore_nativeCall' in data,name
        assert b'Java_pk_cinejoy_app_RustCore_nativeBytes' in data,name
        assert b'3.0.0' in data,name
        is64=data[4]==2
        offset=struct.unpack_from('<Q' if is64 else '<I',data,32 if is64 else 28)[0]
        size,count=struct.unpack_from('<HH',data,54 if is64 else 42)
        loads=0
        for i in range(count):
            at=offset+i*size
            if struct.unpack_from('<I',data,at)[0]==1:
                alignment=struct.unpack_from('<Q' if is64 else '<I',data,at+(48 if is64 else 28))[0]
                assert alignment>=16384,(name,alignment);loads+=1
        assert loads>0
        assert entry.compress_type==zipfile.ZIP_STORED,'Native library must support direct mapped loading'
        raw.seek(entry.header_offset+26);filename,extra=struct.unpack('<HH',raw.read(4))
        assert (entry.header_offset+30+filename+extra)%16384==0,'Unaligned native library in APK'
        built=root/'app/build/generated/rustJniLibs'/abi/'libcinejoy_core.so'
        if built.exists(): assert hashlib.sha256(data).digest()==hashlib.sha256(built.read_bytes()).digest(), 'Stale native core'
        print(f'PASS: {abi}, Rust JNI exports, 16 KB ELF and APK alignment ({len(data):,} bytes)')
