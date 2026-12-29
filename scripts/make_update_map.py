#!/usr/bin/env python3
"""Writes the update map for an APK: which 64 KiB blocks it consists of.

The app compares the map with its own installed APK and downloads only the blocks it lacks.
Format (gzip, big endian): b"CSU1", u64 size, sha256 of the APK, u32 count, then per piece
  0, u32 length, bytes      literal bytes (ZIP headers, padding, signature)
  1, u32 length, 16 bytes   block of entry data, first half of its SHA-256
Blocks start at the beginning of every entry's data; utils/ApkDelta.kt splits the same way.
"""
import gzip, hashlib, struct, sys, zipfile

BLOCK = 64 * 1024


def pieces(path):
    with zipfile.ZipFile(path) as archive, open(path, "rb") as f:
        f.seek(0, 2)
        size = f.tell()
        position = 0
        for entry in sorted(archive.infolist(), key=lambda e: e.header_offset):
            f.seek(entry.header_offset)
            header = f.read(30)
            if header[:4] != b"PK\3\4":
                raise SystemExit("bad local header: " + entry.filename)
            data = entry.header_offset + 30 + sum(struct.unpack("<HH", header[26:30]))
            f.seek(position)
            yield 0, f.read(data - position)
            left = entry.compress_size
            while left:
                block = f.read(min(BLOCK, left))
                yield 1, block
                left -= len(block)
            position = data + entry.compress_size
        f.seek(position)
        yield 0, f.read(size - position)


def main(apk, target):
    whole, size, out, count = hashlib.sha256(), 0, bytearray(), 0
    for kind, data in pieces(apk):
        if not data:
            continue
        whole.update(data)
        size += len(data)
        count += 1
        out += struct.pack(">BI", kind, len(data)) + (data if kind == 0 else hashlib.sha256(data).digest()[:16])
    with open(target, "wb") as f:
        f.write(gzip.compress(b"CSU1" + struct.pack(">Q", size) + whole.digest() + struct.pack(">I", count) + bytes(out), 9, mtime=0))


if __name__ == "__main__":
    main(*sys.argv[1:3])
