#!/usr/bin/env python3
"""生成简单的启动器图标（无外部依赖）"""
import struct, zlib, os

def png(path, size, fg=(98, 0, 238)):
    raw = b""
    r, g, b = fg
    cx = cy = (size - 1) / 2
    rad = size * 0.42
    inner = size * 0.30
    for y in range(size):
        raw += b"\x00"
        for x in range(size):
            d = ((x - cx) ** 2 + (y - cy) ** 2) ** 0.5
            if d <= inner:
                raw += bytes((255, 255, 255, 255))
            elif d <= rad:
                raw += bytes((r, g, b, 255))
            else:
                raw += b"\x00\x00\x00\x00"

    def chunk(t, data):
        c = struct.pack(">I", len(data)) + t + data
        return c + struct.pack(">I", zlib.crc32(t + data) & 0xFFFFFFFF)
    hdr = b"\x89PNG\r\n\x1a\n"
    ihdr = struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0)
    with open(path, "wb") as f:
        f.write(hdr + chunk(b"IHDR", ihdr) + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))

base = os.path.dirname(os.path.abspath(__file__))
sizes = {"mipmap-mdpi": 48, "mipmap-hdpi": 72, "mipmap-xhdpi": 96, "mipmap-xxhdpi": 144, "mipmap-xxxhdpi": 192}
for m in ("app-mobile", "app-tv"):
    for d, s in sizes.items():
        p = os.path.join(base, "..", m, "src", "main", "res", d)
        os.makedirs(p, exist_ok=True)
        png(os.path.join(p, "ic_launcher.png"), s)
        png(os.path.join(p, "ic_launcher_round.png"), s, fg=(0, 150, 136))
print("icons ok")
