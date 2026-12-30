#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Rebuild and verify Vesperwake's Surveyor strip with Prometheus 0.7.0.

python3 tools/mycelith_sheet.py --engine ../EIDOLITH --check
Add --export DIR to retain inputs for inspection. --write replaces the generated
Kotlin and asset only after checking the reference rig, contacts and all pixels.
For a split artist/build workflow, --import-dir DIR reads a previous export.
Only raw RGBA and the generated index belong to the Android build.
"""
import argparse
import gzip
import hashlib
import json
import math
import os
from pathlib import Path
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
ASSET = Path("app/src/main/assets/prisma/mycelith.rgba.gz")
INDEX = Path("app/src/main/java/com/shamelessabyss/vesperwake/MycelithSheet.kt")
W, H, D, G = 1956, 52, 56, 2
CLIPS = (("idle", 8, 140), ("walk", 8, 100), ("curious", 6, 150),
         ("forage_interact", 6, 140), ("defend_spore_burst", 6, 110))
SOCKETS = ("cap_light", "head_socket", "hand_l", "hand_r", "foot_l", "foot_r")
# Sealed against EIDOLITH 6851ad796e3737eb67159230f6e91e65a071a9bf.
# Keep the renderer inputs independent of Cargo output paths or PNG compressors.
REFERENCES = {
    "mycelith.json": "0461d0a28b0718d928ff3ae2441e94aa529331773993963f780597e694ec9237",
    "contacts.json": "64f027a355957376ab4bc21fb531b11381cb6b678afdbb8fdc7f0157f7b8be7d",
    "mycelith.rgba": "1e3d65f7483f65b173df6d2b436dae3030fdb3d36ea32934c9a8801caec4c192",
    "mycelith-dim.rgba": "1b75af5847ec1507beb8dceb20eff1f8b53f2a3ec826d4ae5a895606c1416de2",
    "eyes.txt": "42c2029cb655738d0c2374016a1cbbc38b1122db4e207216da8a85530a72b1f7",
    "fungi.rgba": "5fca5c2be5ba600664dad3fe534c6b7f8e4acfa7c4b2f7d1e0e64c4507e14b4e",
}


def require(ok, why):
    if not ok:
        raise ValueError(why)


def sha(data):
    return hashlib.sha256(data).hexdigest()


def rectangle(data, stride, x, y, w, h):
    return b"".join(data[4*(row*stride+x):4*(row*stride+x+w)] for row in range(y, y+h))


def walk(samples):
    require(len(samples) == 8, "Expected eight walk samples")
    fixed = {}
    for i, s in enumerate(samples):
        c, = s["contacts"]
        foot = "foot_l" if i < 4 else "foot_r"
        require(s["time_ms"] == i*100 and c["limb"] == foot, "Invalid contact phase")
        planted = tuple(a+b for a, b in zip(s["root_px"], c["local_px"]))
        require(math.dist(planted, fixed.setdefault(foot, planted)) <= 0.001, "Sliding authored contact")


def pack(folder):
    entries = {n: (folder/n).read_bytes() for n in REFERENCES}
    for name, expected in REFERENCES.items():
        require(sha(entries[name]) == expected, "Unreviewed Prometheus export " + name)
    manifest = json.loads(entries["mycelith.json"])
    require((manifest["alpha_mode"], manifest["origin"], manifest["gutter_px"], manifest["atlas_size"]) ==
            ("straight", "top_left", G, [480, 300]), "Unexpected atlas format")
    contacts = json.loads(entries["contacts.json"])["samples"]
    walk(contacts)
    eyes = entries["eyes.txt"].decode("ascii").splitlines()
    require(len(eyes) == len(manifest["frames"]) == 34, "Wrong pose count")
    # Preserve the original frame's unscaled coordinates before trimming.
    images, rects, sockets, roots, openness = [], [], [], [], []
    blob = entries["mycelith.rgba"]
    for clip, count, ms in CLIPS:
        for fi in range(count):
            i = len(images)
            m = manifest["frames"][i]
            require((m["clip"], m["frame_index"], m["duration_ms"], m["facing"], m["pivot_px"]) ==
                    (clip, fi, ms, "east", [28, 49]), "Wrong pose metadata")
            x, y, w, h = m["rect"]
            require(w == h == D and x == 60*(i % 8)+G and y == 60*(i//8)+G, "Mixed frame coordinates")
            image = rectangle(blob, 480, x, y, D, D)
            dim = entries["mycelith-dim.rgba"][i*D*D*4:(i+1)*D*D*4]
            require(image[3::4] == dim[3::4] and image != dim, "Missing glow-off reference")
            label, index, root, blink, lx, ly, rx, ry = eyes[i].split()
            require((label, int(index)) == (clip, fi), "Swapped gaze frames")
            expected = contacts[fi]["root_px"][0]-16 if clip == "walk" else 0
            require(abs(float(root)-expected) < 0.0001 and 0 <= float(blink) < 2, "Root or gaze mismatch")
            anchors = [m["anchors"][name] for name in SOCKETS] + [(float(lx), float(ly)), (float(rx), float(ry))]
            require(all(0 <= a <= D for point in anchors for a in point), "Off-sheet attachment")
            roots.append(float(root))
            openness.append(float(blink))
            images.append((image, anchors))
    plants = entries["fungi.rgba"]
    for i in range(3):
        images.append((plants[i*D*D*4:(i+1)*D*D*4], []))
    row = bytearray(W*H*4)
    cursor = 0
    for image, anchors in images:
        alpha = image[3::4]
        require(len(image) == D*D*4 and set(alpha) == {0, 255}, "Missing or ambiguous sprite coverage")
        visible = [i for i, a in enumerate(alpha) if a]
        left, right = min(i % D for i in visible), max(i % D for i in visible)+1
        top, bottom = visible[0]//D, visible[-1]//D+1
        w, h = right-left, bottom-top
        require(cursor+w+2*G <= W and h+2*G <= H, "Exceeded reserved Surveyor row")
        # Clamp both axes so the four corners are extruded as well.
        for y in range(-G, h+G):
            v = min(bottom-1, max(top, top+y))
            for x in range(-G, w+G):
                u = min(right-1, max(left, left+x))
                src = (v*D+u)*4
                dst = ((y+G)*W+cursor+G+x)*4
                row[dst:dst+4] = image[src:src+4]
        rects.append((cursor+G, G, w, h, 28-left, (49 if anchors else bottom)-top))
        if anchors:
            sockets.append([n for x, y in anchors for n in (x-left, y-top)])
        require(rectangle(row, W, cursor+G, G, w, h) == rectangle(image, D, left, top, w, h), "Pixel mismatch")
        cursor += w+2*G
    return bytes(row), kotlin(row, rects, sockets, roots, openness)


def kotlin(row, rects, sockets, roots, openness):
    def values(a):
        return ", ".join(str(round(n, 6))+"f" if isinstance(n, float) else str(n) for n in a)
    def lines(entries):
        return ",\n".join("        "+values(a) for a in entries)
    checksum = [b if b < 128 else b-256 for b in hashlib.sha256(row).digest()]
    return f"""// SPDX-License-Identifier: Apache-2.0
// Generated by tools/mycelith_sheet.py from EIDOLITH Prometheus 0.7.0.
package com.shamelessabyss.vesperwake

import java.security.MessageDigest

/** Trimmed east-facing source cells. Apply facing and scale about the pivot once. */
internal object MycelithSheet {{
    const val WIDTH = {W}
    const val HEIGHT = {H}
    const val ASSET = "prisma/mycelith.rgba.gz"
    const val IDLE = 0
    const val WALK = 1
    const val CURIOUS = 2
    const val FORAGE = 3
    const val DEFEND = 4
    const val CAP = 0
    const val HEAD = 1
    const val HAND_L = 2
    const val HAND_R = 3
    const val FOOT_L = 4
    const val FOOT_R = 5
    const val EYE_L = 6
    const val EYE_R = 7
    const val WALK_STRIDE_PX = 12.061538f
    const val WALK_PROJECTED_PX = 11.686574f
    private val expected = byteArrayOf({values(checksum)})
    private val start = intArrayOf(0, 8, 16, 22, 28, 34)
    private val period = intArrayOf({values([d for _, _, d in CLIPS])})
    private val rect = intArrayOf(
{lines(rects)}
    )
    private val sockets = floatArrayOf(
{lines(sockets)}
    )
    private val root = floatArrayOf({values(roots[8:16])})
    private val aperture = floatArrayOf(
{lines([openness[i:i+8] for i in range(0,34,8)])}
    )

    fun frame(clip: Int, elapsedMs: Long): Int {{
        val first = start[clip]
        return first + ((elapsedMs.coerceAtLeast(0L) / period[clip]) % (start[clip+1] - first)).toInt()
    }}

    /** Unscaled distance along the screen in source pixels. Never add the root to a world position. */
    fun walkFrame(travelPx: Float): Int {{
        if (!travelPx.isFinite()) return start[WALK]
        // Stabilize exact Float step crossings before wrapping the clip.
        val step = kotlin.math.abs(travelPx.toDouble()) * 8.0 / WALK_PROJECTED_PX
        return start[WALK] + ((step + 0.0001) % 8.0).toInt()
    }}
    fun fungus(variant: Int): Int = 34 + variant.coerceIn(0, 2)
    fun x(i: Int) = rect[i*6]
    fun y(i: Int) = rect[i*6+1]
    fun w(i: Int) = rect[i*6+2]
    fun h(i: Int) = rect[i*6+3]
    fun pivotX(i: Int) = rect[i*6+4].toFloat()
    fun pivotY(i: Int) = rect[i*6+5].toFloat()
    fun anchorX(i: Int, socket: Int) = sockets[i*16+socket*2]
    fun anchorY(i: Int, socket: Int) = sockets[i*16+socket*2+1]
    fun eyeOpen(i: Int) = aperture[i]
    fun rootX(i: Int) = if (i in 8..15) root[i-8] else 0f
    fun planted(i: Int) = when (i) {{ in 8..11 -> FOOT_L; in 12..15 -> FOOT_R; else -> -1 }}
    fun durationMs(i: Int) = when (i) {{
        in 0..7 -> period[IDLE]
        in 8..15 -> period[WALK]
        in 16..21 -> period[CURIOUS]
        in 22..27 -> period[FORAGE]
        in 28..33 -> period[DEFEND]
        else -> 0
    }}

    /** Reject damaged or occupied space before changing even one texel. */
    fun install(rgba: ByteArray, atlas: ByteArray, top: Int): Boolean {{
        if (rgba.size != WIDTH * HEIGHT * 4 || top < 0 || atlas.size % (WIDTH*4) != 0 ||
            top > atlas.size / (WIDTH*4) - HEIGHT) return false
        val offset = top * WIDTH * 4
        if (!MessageDigest.getInstance("SHA-256").digest(rgba).contentEquals(expected)) return false
        for (i in offset until offset+rgba.size) if (atlas[i].toInt() != 0) return false
        rgba.copyInto(atlas, offset)
        return true
    }}
}}
"""



def export(engine, folder, target):
    """Build only the offline host crate; Cargo chooses its own rlib and dependency paths."""
    engine = engine.resolve()
    package = engine/"engine/eidolith-prometheus"
    if not package.is_dir():
        package = engine/"eidolith-prometheus"
    manifest = package/"Cargo.toml"
    contents = hashlib.sha256()
    for file in sorted([manifest, package/"Cargo.lock", *package.glob("src/*.rs")]):
        contents.update(file.relative_to(package).as_posix().encode()+b"\0"+
                        file.read_text(encoding="utf-8").encode("utf-8")+b"\0")
    require(contents.hexdigest() == "c37453631ae8a4ad340691ad4c56013a608b9e38f47f3b6dda0babc08e4947d0",
            "Supply the original Prometheus crate from EIDOLITH v0.7.0")
    target = target.resolve()
    target.mkdir(parents=True, exist_ok=True)
    result = subprocess.run(["cargo", "build", "--locked", "--offline", "--release", "--jobs", "1",
                             "--manifest-path", str(manifest), "--target-dir", str(target),
                             "--message-format=json"], check=True, capture_output=True, text=True)
    artifacts = (json.loads(line) for line in result.stdout.splitlines())
    libraries = {row["target"]["name"]: Path(f) for row in artifacts if row["reason"] == "compiler-artifact"
                 for f in row["filenames"] if f.endswith(".rlib")}
    exe = target/("prometheus_bake.exe" if os.name == "nt" else "prometheus_bake")
    subprocess.run(["rustc", "--edition=2021", "-Dwarnings", "-C", "opt-level=3", "-C", "codegen-units=1",
                    "--extern", "eidolith_prometheus="+str(libraries["eidolith_prometheus"]),
                    "-L", "dependency="+str(libraries["eidolith"].parent),
                    str(Path(__file__).with_name("prometheus_bake.rs")), "-o", str(exe)], check=True)
    subprocess.run([str(exe), str(folder)], check=True)


def verify_apk(apk, row):
    # AAPT2 may expand the gzip stream and strip the .gz extension.
    key = "assets/prisma/mycelith.rgba"
    with zipfile.ZipFile(apk) as z:
        matches = [name for name in z.namelist() if name in (key, key+".gz")]
        require(len(matches) == 1, "Missing or ambiguous Mycelith asset")
        name = matches[0]
        require(z.getinfo(name).file_size <= W*H*4, "Oversized Mycelith payload")
        with z.open(name) as asset:
            if name == key:
                actual = asset.read()
            else:
                with gzip.GzipFile(fileobj=asset) as decoded:
                    actual = decoded.read(len(row)+1)
        require(actual == row, "Changed Mycelith pixels inside APK")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    src = parser.add_mutually_exclusive_group()
    src.add_argument("--engine", type=Path, help="EIDOLITH source or engine directory")
    src.add_argument("--import-dir", type=Path, help="Independent six-file host export")
    parser.add_argument("--export", type=Path, help="New or empty host staging directory")
    parser.add_argument("--apk", type=Path, help="Check the packaged payload")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--check", action="store_true", help="Compare without rewriting (default)")
    mode.add_argument("--write", action="store_true", help="Write the two generated files")
    args = parser.parse_args()
    require(not args.import_dir or not args.export, "Cannot export while importing a prior bake")
    with tempfile.TemporaryDirectory(prefix="eden-sheet-") as work:
        folder = args.import_dir or args.export or Path(work)/"export"
        if not args.import_dir:
            require(not folder.exists() or not any(folder.iterdir()), "Export directory must be empty")
            target = Path(os.environ.get("CARGO_TARGET_DIR", str(Path(work)/"cargo")))
            export(args.engine or ROOT, folder, target)
        row, code = pack(folder)
    if args.apk:
        verify_apk(args.apk, row)
    asset, index = ROOT/ASSET, ROOT/INDEX
    if args.write:
        asset.parent.mkdir(parents=True, exist_ok=True)
        index.parent.mkdir(parents=True, exist_ok=True)
        asset.write_bytes(gzip.compress(row, compresslevel=9, mtime=0))
        index.write_bytes(code.encode("utf-8"))
    require(gzip.decompress(asset.read_bytes()) == row, "Generated sprite pixels are stale")
    require(index.read_text(encoding="utf-8") == code, "Stale Mycelith timing, attachments or geometry")
    print("MYCELITH_SHEET_PASS 34 frames 3 fungi 1956x52 RGBA8", sha(row))


if __name__ == "__main__":
    main()
