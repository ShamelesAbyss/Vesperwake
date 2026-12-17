#!/usr/bin/env python3
"""Strict transport/format check for Android test screenshots; not a scene oracle."""
import argparse
from pathlib import Path
import re
import struct
import zlib

SIGNATURE = b"\x89PNG\r\n\x1a\n"
MAX_FILE = 32 * 1024 * 1024
MAX_PIXELS = 8_000_000
MAX_CHUNKS = 4096


def need(ok, message):
    if not ok:
        raise ValueError(message)


def verify(path):
    need(path.is_file() and not path.is_symlink(), "expected a regular screenshot file")
    with path.open("rb") as file:
        return verify_bytes(file.read(MAX_FILE + 1))


def verify_bytes(data):
    need(len(data) <= MAX_FILE and data.startswith(SIGNATURE), "wrong size or PNG signature")
    view = memoryview(data)
    offset, ihdr, chunks, ended = len(SIGNATURE), None, [], False
    after_idat = palette = False
    count = 0
    while offset < len(data):
        count += 1
        need(count <= MAX_CHUNKS, "too many PNG chunks")
        need(offset + 12 <= len(data), "truncated chunk header")
        length, kind = struct.unpack_from(">I4s", view, offset)
        end = offset + 8 + length
        need(end + 4 <= len(data), "truncated chunk")
        block = view[offset+8:end]
        stored = struct.unpack_from(">I", view, end)[0]
        need(zlib.crc32(block,zlib.crc32(kind)) == stored, "chunk checksum mismatch")
        need(re.fullmatch(rb"[A-Za-z]{4}",kind) is not None, "invalid chunk tag")
        offset = end + 4
        if ihdr is None:
            need(kind == b"IHDR" and length == 13, "invalid first PNG chunk")
            ihdr = struct.unpack(">IIBBBBB",block)
            width,height,bits,colors,compression,filters,interlace=ihdr
            need(1 <= width <= 8192 and 1 <= height <= 8192 and width*height <= MAX_PIXELS and
                 bits==8 and colors in (2,6) and compression==filters==interlace==0,
                 "expected bounded noninterlaced 8-bit Android RGB or RGBA")
        elif kind == b"IDAT":
            need(not after_idat, "noncontiguous image data")
            chunks.append(block)
        elif kind == b"IEND":
            need(length==0 and chunks and offset==len(data), "invalid end or trailing bytes")
            ended=True
            break
        elif kind == b"PLTE":
            need(not palette and not chunks and 3 <= length <= 768 and length % 3 == 0,
                 "invalid or misplaced PNG palette")
            palette = True
        else:
            need(kind[0] & 32, "unexpected critical PNG chunk")
            if chunks:
                after_idat=True
    need(ended and ihdr is not None, "missing complete image data/end")
    width,height,_,colors,*_=ihdr
    row = 1 + (3 if colors==2 else 4)*width
    total = row * height
    codec = zlib.decompressobj()
    pixels = codec.decompress(b"".join(chunks),total+1)
    need(len(pixels)==total and codec.eof and not codec.unconsumed_tail and not codec.unused_data,
         "incomplete, trailing, or overexpanded pixel data")
    need(all(value<=4 for value in pixels[::row]), "invalid scanline filter")
    return width,height


def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("png",type=Path)
    args=parser.parse_args()
    try:
        width,height=verify(args.png)
        print(f"ANDROID_CAPTURE_PNG_VALID: {width}x{height}")
    except (ValueError,OSError,zlib.error) as error:
        parser.exit(1,f"Android capture rejected: {error}\n")


if __name__ == "__main__":
    main()
