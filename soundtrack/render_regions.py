"""Render listening copies from EIDOLITH's real stereo callback, one region at a time."""
import argparse
import json
import os
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
from imageio_ffmpeg import get_ffmpeg_exe

ROOT = Path(__file__).resolve().parents[1]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("destination", type=Path)
    parser.add_argument("--region", type=int, choices=range(1,24))
    args = parser.parse_args()
    out = args.destination.resolve()
    out.mkdir(exist_ok=True, parents=True)
    sources = ROOT / 'soundtrack'
    parts = json.loads((sources/'manifest.json').read_text(encoding='utf-8'))["regional_parts"]
    for item in parts:
        idx=item["id"]
        if args.region and idx != args.region:
            continue
        with TemporaryDirectory(dir=out) as folder:
            pcm=Path(folder)/"callback.f32"
            env=dict(os.environ, VESPER_MUSIC_STEM=str(idx), VESPER_MUSIC_RECORD=str(pcm))
            subprocess.run(["cargo","test","--manifest-path","engine/eidolith/Cargo.toml","--release",
                "--locked","--offline","--lib","record_one_regional_form"], cwd=ROOT,env=env,check=True)
            secs=pcm.stat().st_size/(8*48000)
            if abs(secs-item['day_seconds'])>.002:
                raise ValueError(f"{secs} does not match the arrangement")
            title=item["title"]
            target=out/f"{idx:02d} - {title}.ogg"
            # The runtime keeps phases alive through the wrap. Fade the two
            # exposed edges of a standalone recording. No extra instruments.
            subprocess.run([get_ffmpeg_exe(),"-v","error","-n","-f","f32le","-ar","48000","-ac","2",
                "-i",str(pcm),"-af",f"volume=3.1,afade=t=in:d=0.36,afade=t=out:st={secs-2}:d=2",
                "-c:a","libvorbis","-q:a","4","-metadata",f"title={title}","-metadata","artist=Vesperwake",
                "-metadata","album=The Long Crossing","-metadata",f"track={idx}",
                "-metadata","comment="+item["environment"],str(target)],check=True)
            print(target.name, round(secs,3),flush=True)


if __name__=="__main__":
    main()
