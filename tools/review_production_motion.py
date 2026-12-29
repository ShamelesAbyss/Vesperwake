"""Offline: python tools/review_production_motion.py continuity review-directory

Review contact sheets beside the unmodified full-screen PNGs. The chronological
crops are nearest-neighbour magnifications, never inferred motion or game art.
"""
import argparse
import io
import json
from pathlib import Path
import re

from official_capture_metadata import describe_capture, matches_capture
from production_motion import parse_diagnostics
from smoke_official_apk import need


def review(continuity, output):
    from PIL import Image, ImageDraw
    folder = continuity/"motion"
    upgrade = json.loads((continuity/"upgrade.json").read_text(encoding="utf-8"))
    report = json.loads((folder/"motion.json").read_text(encoding="utf-8"))
    need(report["complete"] and report["physical_device"] is False and
         all(report[k] == upgrade[k] for k in ("source", "run", "candidate", "package", "abi")),
         "Motion and upgrade identities do not match")
    need([r["tag"] for r in report["displays"]] == ["reduced", "compact", "unfolded"], "Display sequence")
    need(any(s["stage"] == f"v{report['version']}-upgraded" for s in upgrade["snapshots"]), "Version")
    output.mkdir(parents=True, exist_ok=True)
    expected = set()

    def read(name, metadata):
        path = folder / name
        need(path.is_file() and not path.is_symlink() and name not in expected, f"Invalid file {name}")
        expected.add(name)
        data = path.read_bytes()
        want = {k: metadata[k] for k in ("width", "height", "sha256")}
        need(matches_capture(want, describe_capture(data)), f"Capture mismatch {name}")
        with Image.open(io.BytesIO(data)) as frame:
            return frame.convert("RGB")

    for display in report["displays"]:
        tag = display["tag"]
        need(float(display["settings"]["animator_duration_scale"]) == (0 if tag == "reduced" else 1) and
             display["east"][0] > max(display["west"][0], display["start"][0]), "Missing travel")
        need(len(display["atlas"]) == 2 and all(int(v) > 0 for v in display["atlas"]), "Vulkan")
        diagnostics = display["diagnostics"]
        lines = []
        for i, page in enumerate(diagnostics["pages"]):
            need(page["file"] == f"{tag}-report-{i}.png", "Wrong report order")
            read(page["file"], page)
            for text in page["labels"]:
                if text not in lines:
                    lines.append(text)
        observed = parse_diagnostics(lines, report["version"], report["source"], tag == "reduced")
        need(diagnostics["counters"] == observed, "Motion metrics differ from the visible report")
        print(tag, observed)
        l, t, r, b = display["field"]
        cx, cy = (l+r)//2, (t+b)//2
        extent = max(48, round(min(r-l, b-t)*.115))
        labels = []
        for burst in display["bursts"]:
            name = burst["name"]
            need(re.fullmatch(tag+r"-(?:walk|run|west|jump|strike|step-[23]|mine-[123])", name),
                 "Unexpected gesture")
            labels.append(name[len(tag)+1:])
            frames = burst["frames"]
            need(2 <= len(frames) <= 32 and len({f["sha256"] for f in frames}) >= 2, "Missing sequence")
            size = 176
            strip = Image.new("RGB", (size*6, ((len(frames)+5)//6)*(size+20)), "#181528")
            draw = ImageDraw.Draw(strip)
            live = set()
            last = -1
            for i, f in enumerate(frames):
                need(last <= f["begin"] <= f["end"] and f["file"] == f"{name}-{i:02d}.png",
                     "Out-of-order motion evidence")
                last = f["end"]
                image = read(f["file"], f)
                need(0 <= l < r <= image.width and 0 <= t < b <= image.height, "Bad viewport")
                crop = image.crop((cx-extent, cy-extent, cx+extent, cy+extent))
                x, y = i%6*size, i//6*(size+20)
                strip.paste(crop.resize((size, size), Image.Resampling.NEAREST), (x, y))
                down = burst["request_ms"] <= f["begin"] and f["end"] <= burst["completed_ms"]
                if down:
                    live.add(f["sha256"])
                draw.text((x+3, y+size+2), f"{i:02d}   {f['begin']}–{f['end']} ms",
                          fill="#a5f0dc" if down else "#eeb261")
            if labels[-1] in ("walk", "run", "west"):
                need(len(live) >= 2, "Missing in-gesture screenshots")
            strip.save(output/(name+".png"))
        need([n for n in labels if not n.startswith(("step-", "mine-"))] ==
             ["walk", "run", "west", "jump"] + (["strike"] if tag == "unfolded" else []), "Lost input")
        if tag == "unfolded":
            need("mine-1" in labels and sum(display["mined"].values()) > sum(display["inventory"].values()),
                 "No visible inventory gain")
            for tool in ("build", "pick"):
                read(f"{tag}-{tool}.png", display[tool])
    need(expected == {f.name for f in folder.glob("*.png")}, "Unexpected motion screenshots")
    print(f"Verified {len(expected)} signed-route captures. Review the strips for planted feet, turns and landings.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("continuity", type=Path)
    parser.add_argument("output", type=Path)
    options = parser.parse_args()
    review(options.continuity, options.output)
