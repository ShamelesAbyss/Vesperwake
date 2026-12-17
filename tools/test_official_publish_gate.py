#!/usr/bin/env python3
"""Exercise the official publication gate with fake Git/gh; never contacts a remote."""
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile

ASSETS = ("Vesperwake-v0.0.1-android.apk", "APK-QUALIFICATION.json", "SOURCE-COMMIT.txt",
          "signed-runtime.json", "signed-gameplay.png", "signed-restored-slot.png")
REPO = "ShamelesAbyss/Vesperwake"
SOURCE = "b" * 40
MOCK = r"""#!/usr/bin/env python3
import json,os,pathlib,shutil,sys
args=sys.argv[1:]
mode=os.environ["MODE"]
tag=os.environ["TEST_TAG"]
sha=os.environ["GITHUB_SHA"]
p=pathlib.Path("ready")
with open("calls","a") as log: print(json.dumps(args),file=log)
if args[:2]==["repo","view"]:
 print("PUBLIC" if mode!="private" else "PRIVATE")
elif args[:2]==["release","view"]:
 if "--jq" in args:
  print("https://example.invalid/private-release" if args[-1]==".url" else "false")
 elif mode=="existing":
  print('{"isDraft":true,"isPrerelease":false}')
 else:
  print("Forbidden" if mode=="unknown-absence" else "release not found",file=sys.stderr);sys.exit(1)
elif args[:2]==["api","--method"]:
 assert args[2]=="POST"; print(sha)
elif args[:1]==["api"]:
 if mode=="no-tag" and args[-1]!=".object.sha":
  print("(HTTP 404)",file=sys.stderr);sys.exit(1)
 print(sha if args[-1]==".object.sha" else "commit "+(("c"*40) if mode=="wrong-tag" else sha))
elif args[:2]==["release","create"]:
 assert "--draft" in args and "--verify-tag" in args
elif args[:2]==["release","edit"]:
 assert "--draft=false" in args and "--prerelease=false" in args
elif args[:2]==["release","download"]:
 d=pathlib.Path(args[args.index("--dir")+1])
 if d.name=="draft" and mode=="download-fails": sys.exit(12)
 for f in p.iterdir(): shutil.copyfile(f,d/f.name)
 if (d.name,mode) in (("draft","bad-draft-digest"),("published","bad-published-digest")):
  with open(d/f"Vesperwake-{tag}-android.apk","ab") as f: f.write(b"changed")
else: raise AssertionError(args)
"""

def run(script, mode, tag="v0.0.1"):
    assets = ASSETS if tag=="v0.0.1" else (
        "Vesperwake-v0.0.2-android.apk", *ASSETS[1:], "awakening-runtime.json", "signed-opening.png")
    if mode=="v2-missing-opening":
        assets = assets[:-1]
    with tempfile.TemporaryDirectory() as t:
        p = Path(t)
        bins = p / "mockbin"; bins.mkdir()
        gh = bins / "gh"; gh.write_text(MOCK); gh.chmod(0o700)
        git = bins / "git"
        git.write_text('#!/bin/sh\n[ "$*" = "rev-parse HEAD" ] || exit 9\nprintf "%s\\n" "$GITHUB_SHA"\n')
        git.chmod(0o700)
        ready = p / "ready"; ready.mkdir()
        for name in assets:
            (ready / name).write_bytes((SOURCE + "\n").encode() if name == "SOURCE-COMMIT.txt"
                                      else ("mock bytes only: " + name).encode())
        (ready / "SHA256SUMS.txt").write_text("".join(
            hashlib.sha256((ready / n).read_bytes()).hexdigest() + "  " + n + "\n" for n in assets))
        (p / "READY-RELEASE-NOTES.md").write_text("Mock release notes\n")
        # Deliberately exclude all inherited GitHub credentials and proxy state.
        env = {"PATH": str(bins) + ":/usr/bin:/bin", "HOME": t, "LANG": "C.UTF-8",
               "GITHUB_REPOSITORY": REPO, "GITHUB_REF": "refs/heads/main",
               "GITHUB_SHA": SOURCE, "GITHUB_WORKSPACE": t, "RUNNER_TEMP": t, "MODE": mode,"TEST_TAG":tag}
        q = subprocess.run(["bash", str(script),tag], env=env, cwd=p,
                           capture_output=True, text=True, timeout=10)
        calls = [json.loads(line) for line in (p / "calls").read_text().splitlines()] if (p / "calls").exists() else []
        mutations = [a[:2] for a in calls if a[:2] in
                     (["api", "--method"], ["release", "create"], ["release", "edit"])]
        expected = {
            "private": [], "v2-missing-opening": [], "existing": [], "unknown-absence": [], "wrong-tag": [],
            "download-fails": [["release", "create"]],
            "bad-draft-digest": [["release", "create"]],
            "bad-published-digest": [["release", "create"], ["release", "edit"]],
            "good": [["release", "create"], ["release", "edit"]],
            "no-tag": [["api", "--method"], ["release", "create"], ["release", "edit"]],
        }[mode]
        assert mutations == expected, (mode, mutations, expected, q.stdout, q.stderr)
        assert (q.returncode == 0) == (mode in ("good", "no-tag")), (mode, q)
        assert ("https://example.invalid/private-release" in q.stdout) == (q.returncode == 0), (mode, q)

if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Usage: python3 test_official_publish_gate.py PATH_TO_PUBLISH_SCRIPT")
    script = Path(sys.argv[1]).resolve(strict=True)
    cases = ("private", "existing", "unknown-absence", "wrong-tag", "download-fails",
             "bad-draft-digest", "bad-published-digest", "good", "no-tag")
    for case in cases:
        run(script, case)
    for case in ("good","bad-draft-digest","v2-missing-opening"):
        run(script,case,"v0.0.2")
    print(f"Official publication gate: {len(cases)+3} mock cases passed; no remote operations.")
