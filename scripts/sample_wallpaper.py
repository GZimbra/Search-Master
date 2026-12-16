"""Gera um PNG de teste (gradiente radial + anéis) sem dependências, para simular uma foto do usuário."""
import math
import struct
import sys
import zlib

W, H = 720, 1600


def pixel(x, y):
    dx, dy = (x - W * 0.7) / W, (y - H * 0.3) / W
    d = math.hypot(dx, dy)
    glow = max(0.0, 1.0 - d * 1.4)
    ring = 0.5 + 0.5 * math.sin(d * 40.0)
    r = int(min(255, 30 + 225 * glow + 40 * ring * glow))
    g = int(min(255, 10 + 60 * glow * ring))
    b = int(min(255, 20 + 90 * (1 - glow) * (y / H)))
    return bytes((r, g, b))


def main(path):
    raw = b"".join(b"\x00" + b"".join(pixel(x, y) for x in range(W)) for y in range(H))

    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", W, H, 8, 2, 0, 0, 0))
    png += chunk(b"IDAT", zlib.compress(raw, 6)) + chunk(b"IEND", b"")
    with open(path, "wb") as f:
        f.write(png)


if __name__ == "__main__":
    main(sys.argv[1])
