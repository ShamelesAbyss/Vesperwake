"""Check Vesperwake's packaged score without playing audio or changing the signed APK."""
import hashlib
import json
from pathlib import Path
import struct
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[1]
SCORE = ROOT / "soundtrack"
FILM = "vesperwake-opening-cinematic.mp4"
MASTER = "2506bc2bc9c202dee66a95c18b0c582dc3e3458d0711b413ca983c427e158000"


def require(ok, why):
    if not ok:
        raise ValueError(why)


def check_track(raw, track):
    require(hashlib.sha256(raw).hexdigest() == track["sha256"], "Compressed music bytes changed")
    require(raw[28:35] == b"\x01vorbis", "Not a single Vorbis stream")
    require(raw[39] == 2 and struct.unpack_from("<I", raw, 40)[0] == 48000, "Expected stereo 48 kHz")
    offset = sequence = 0
    while offset < len(raw):
        page = raw[offset:]
        require(page[:5] == b"OggS\0", "Page boundary missing")
        require(struct.unpack_from("<I", page, 18)[0] == sequence, "Page discontinuity")
        count = page[26]
        offset += 27 + count + sum(page[27:27+count])
        sequence += 1
    require(offset == len(raw) and page[5] & 4, "Truncated ending")
    require(struct.unpack_from("<Q", page, 6)[0] == track["samples"], "Duration mismatch")


def verify(apk=None):
    plan = json.loads((SCORE / "manifest.json").read_text(encoding="utf8"))
    tracks = plan["recordings"]
    require({x["file"] for x in tracks} == {p.name for p in (SCORE/"runtime").glob("*.ogg")}, "Unmapped music")
    require(len(tracks)==2 and tracks[0]["samples"]*25 == 754*48000, "Film length drift")
    require([t["id"] for t in plan["regional_parts"]] == list(range(1,24)), "Missing environment")
    for track in tracks:
        check_track((SCORE / "runtime" / track["file"]).read_bytes(), track)
    if apk is None:
        return
    with zipfile.ZipFile(apk) as package:
        for name in [FILM] + [t["file"] for t in tracks]:
            path = "assets/" + name
            require(package.namelist().count(path) == 1, "Missing or duplicate " + path)
            require(package.getinfo(path).compress_type == zipfile.ZIP_STORED, "Not seekable " + path)
            if name == FILM:
                with package.open(path) as stream:
                    require(hashlib.file_digest(stream, "sha256").hexdigest() == MASTER, "Film changed")
            else:
                check_track(package.read(path), next(t for t in tracks if t["file"] == name))


if __name__ == "__main__":
    verify(*sys.argv[1:])
    print("RESONANCE_TRACKS_PASS", "packaged" if len(sys.argv) > 1 else "sources")
