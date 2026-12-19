#!/usr/bin/env python3
"""Reject incomplete Music payloads before updating the Store."""
from hashlib import sha256
from io import BytesIO
from pathlib import Path
import json
import struct
import sys
from zipfile import ZipFile

def check_elf(data, name):
    if data[:6] != b'\x7fELF\x02\x01' or struct.unpack_from('<H', data, 18)[0] != 183:
        raise ValueError(f'{name}: expected little-endian AArch64 ELF64')
    offset = struct.unpack_from('<Q', data, 32)[0]
    size, count = struct.unpack_from('<HH', data, 54)
    loads = 0
    for i in range(count):
        kind, _, start, address, _, _, _, alignment = struct.unpack_from('<IIQQQQQQ', data, offset + i * size)
        if kind == 1:
            loads += 1
            if alignment < 16384 or (address - start) % 16384 != 0:
                raise ValueError(f'{name}: invalid 16 KiB PT_LOAD')
    if not loads:
        raise ValueError(f'{name}: no loadable segment')

with ZipFile(sys.argv[1]) as mpk:
    meta = json.loads(mpk.read('manifest.json'))
    if 'classes.dex' not in mpk.namelist():
        raise ValueError('Missing Meridian Music classes.dex from javac and D8')
    if meta['id'] != 'meridian_music' or sha256(mpk.read('classes.dex')).hexdigest() != meta['dexSha256']:
        raise ValueError('Unexpected Music DEX or identity')
    payload = mpk.read('classes.dex')
    if b"meridian-spatial/v1:5581135300e51288fa08d23e49cbeb5a81fcc13184f53008a9dfda7453260254" not in payload or b"spatialContract" not in payload:
        raise ValueError('Missing exact spatial contract')
    for marker in (b"transportVersion", b"music.spatial.global", b"spatial_music_transport", b"prepareSpatialSource"):
        if marker not in payload:
            raise ValueError("Missing global Music contract: " + marker.decode())
    for path, digest in meta['files'].items():
        if sha256(mpk.read(path)).hexdigest() != digest:
            raise ValueError(f'Invalid payload: {path}')
    root = "assets/metrolist/"
    for entry in ("runtime.apk", "LICENSE", "README.md", "MeridianEngine.kt", "build.sh"):
        if root + entry not in meta["files"]:
            raise ValueError("Missing Metrolist payload " + entry)
    with ZipFile(BytesIO(mpk.read(root + "runtime.apk"))) as runtime:
        dex = [n for n in runtime.namelist() if n.startswith("classes") and n.endswith(".dex")]
        if not any(b"Lcom/metrolist/android/playback/MeridianEngine;" in runtime.read(n) for n in dex):
            raise ValueError("Missing Metrolist bridge after R8")
        print(f"Verified embedded Metrolist engine in {len(dex)} DEX files")
    libs = {Path(n).name: n for n in mpk.namelist() if n.startswith('lib/arm64-v8a/') and n.endswith('.so')}
    for name in ('libphonon.so', 'libmeridian_spatial.so', 'libonnxruntime.so', 'libonnxruntime4j_jni.so',
                 'libSDL2.so', 'libffmpeg_mediaplayer_jni.so', 'libavcodec.so', 'libavformat.so',
                 'libavutil.so', 'libswresample.so', 'libswscale.so', 'libcrypto.so', 'libssl.so'):
        if name not in libs:
            raise ValueError(f'Music missing {name}')
    for name, path in libs.items():
        check_elf(mpk.read(path), name)
    print(f'Checked payload hashes and {len(libs)} ARM64 libraries')
