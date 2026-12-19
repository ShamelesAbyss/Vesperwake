# SPDX-License-Identifier: Apache-2.0
"""Player-path smoke. Only run inside a disposable Linux VM without USB passthrough.

Python 3.11+, Android SDK tools on PATH, API 35 Google APIs x86_64 image.
python tools/smoke_eidolith_preview.py candidate.apk qualification.json new-output
Requires a hardware GPU and the trusted qualification.json from Actions run 50450253501. Exit 0 native,
2 Canvas recovery, 1 failed/inconclusive. Never accepts a connected target.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import secrets
import subprocess as sp
import sys
import tempfile
import time
import xml.etree.ElementTree as ET

from verify_eidolith_candidate_preview import apk_payload
from verify_eidolith_fold_report import PACKAGE, pairs, verify

RUN_ID = "50450253501"
BASE = "3723e1ea76ca0242a03e2c698b46c8a4e25fcca5"
APK_SHA256 = "795a1a58250455c095a78b2f25641d06387181f876444c89e813914b01fe658d"
# Hash the entire sorted receipt, independent of indentation and line endings.
RECEIPT_SHA256 = "8479306958095ce37f64d200034d81bdcdcb49ee22af21eb00d34561f20df363"
IMAGE = "system-images;android-35;google_apis;x86_64"
FILE = "eidolith-gameplay-report.json"
DOWNLOAD = "/sdcard/Download/" + FILE
# Exact labels from the pinned candidate. Pacing buckets alone span both Fields.
RENDERERS = {
    "EIDOLITH Vulkan terrain · Canvas composition": "NATIVE_TERRAIN",
    "Canvas recovery: native endpoint unavailable": "NO_ENDPOINT",
    "Canvas recovery: no visible native terrain": "NO_NATIVE_DRAW",
    "Renderer unverified: current draw could not be attributed": "UNKNOWN",
    "Renderer not observed": "NOT_OBSERVED",
    "Test world unavailable · export report": "WORLD_UNAVAILABLE",
}
PICKERS = {"com.android.documentsui", "com.google.android.documentsui"}


def require(ok, why):
    if not ok:
        raise ValueError(why)


def qualify(apk, receipt):
    canonical = json.dumps(receipt, sort_keys=True, allow_nan=False).encode()
    require(hashlib.sha256(canonical).hexdigest() == RECEIPT_SHA256,
            f"unexpected qualification receipt for Actions run {RUN_ID}")
    with apk.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    require(receipt["package_contract"] == "passed" and receipt["abi"] == "x86_64"
            and receipt["checkout_sha"] == BASE and receipt["apk_sha256"] == digest == APK_SHA256,
            "APK differs from pinned x86 QA receipt")
    apk_payload(apk, "x86_64")
    return digest


def assess(raw, before, mined, reopened, observations):
    fmt = verify(raw, BASE)
    report = json.loads(raw)
    events = report["events"]
    require(report["android_api"] == 35 and not report["sampling_cap_reached"], "invalid session")
    require(events["OPEN_NEW"] == events["OPEN_EXACT"] == 1 and events["SAVE_VERIFIED"]
            and not (events["OPEN_COMMITTED"] or events["SAVE_FAILED"] or events["OPEN_FAILED"])
            and report["last_verified_write_ordinal"] == report["last_reopened_matching_write_ordinal"],
            "no exact reopen of latest isolated save")
    delta = [mined[k] - v for k, v in before.items()]
    require(min(delta) >= 0 and sum(delta) == events["MINE"] > 0 and reopened == mined,
            "mine count, stock delta or restored inventory mismatch")
    backend = fmt["latest_observed_backend"]
    status = "inconclusive"
    if backend == "NATIVE_TERRAIN" and fmt["native_sample_intervals"]:
        if all(observations.get(stage) == backend for stage in ("before", "mined", "reopened")):
            status = "native"
    elif backend in ("NO_ENDPOINT", "NO_NATIVE_DRAW") and fmt["canvas_sample_intervals"]:
        if observations.get("reopened") == backend:
            status = "canvas-recovery"
    else:
        raise ValueError("inconclusive renderer evidence")
    return dict(status=status, renderer_by_stage=observations, before=before, mined=mined, reopened=reopened,
                backend=backend, native_intervals=fmt["native_sample_intervals"],
                canvas_intervals=fmt["canvas_sample_intervals"], events=events,
                matching_write=report["last_reopened_matching_write_ordinal"])


def until(read, description, seconds=35):
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        result = read()
        if result:
            return result
        time.sleep(.4)
    raise TimeoutError(description)


def inventory(nodes):
    slots = {}
    for node in nodes:
        match = re.fullmatch(r"(Earth|Moss|Stone|Lumen), (\d+) available(?:, selected)?",
                             node.get("content-desc", ""))
        if match and node.get("package") == PACKAGE:
            require(match[1] not in slots, "ambiguous stock")
            slots[match[1]] = int(match[2])
    return slots if len(slots) == 4 else None


def play(adb, apk, out, name):
    def shell(*args):
        return adb("shell", *args).decode().strip()

    def prop(key):
        return shell("getprop", key)

    require(prop("ro.boot.qemu.avd_name") == name and "1" in (prop("ro.kernel.qemu"), prop("ro.boot.qemu"))
            and prop("ro.product.cpu.abi") == "x86_64" and prop("ro.build.version.sdk") == "35",
            "wrong guest")
    # A host GPU request can still resolve to a software renderer. This is a
    # guest preflight only. Native terrain still needs live and exported evidence.
    gles = re.findall(r"(?m)^[ \t]*GLES:[ \t]*(.+)$", shell("dumpsys", "SurfaceFlinger"))
    (out / "guest-gles.txt").write_text("\n".join(gles) + "\n", encoding="utf-8")
    require(len(gles) == 1 and "OpenGL ES" in gles[0]
            and re.search(r"nvidia|radeon|intel|amd |apple (?:m|a)\d|adreno|mali", gles[0], re.I)
            and not re.search(r"swiftshader|llvmpipe|softpipe|lavapipe|software|warp|basic render",
                              gles[0], re.I), "software or unrecognized guest GPU")
    packages = shell("pm", "list", "packages").splitlines()
    require("package:android" in packages and all(re.fullmatch(r"package:[\w.]+", p)
            and "vesperwake" not in p for p in packages), "unclean guest")
    require(shell("test", "!", "-e", DOWNLOAD, "&&", "echo", "absent") == "absent", "stale export")
    require(b"Success" in adb("install", str(apk)).splitlines(), "install failed")
    shell("wm", "dismiss-keyguard")
    result = shell("am", "start", "-W", "-a", "android.intent.action.MAIN",
                   "-c", "android.intent.category.LAUNCHER", "-p", PACKAGE)
    require("Status: ok" in result, "launcher failed")

    def nodes():
        path = "/data/local/tmp/smoke.xml"
        if "dumped to" not in shell("uiautomator", "dump", path):
            return []
        return list(ET.fromstring(adb("exec-out", "cat", path)).iter("node"))

    def tap(label, picker=False):
        def find():
            tree = nodes()
            if picker and not any(n.get("package") in PICKERS and n.get("text") == FILE for n in tree):
                return
            for n in tree:
                if n.get("package") not in (PICKERS if picker else {PACKAGE}):
                    continue
                if n.get("enabled") == "true" and label.lower() in (
                        n.get("text","").lower(), n.get("content-desc","").lower()):
                    return n.get("bounds")
            if not picker and any(n.get("package") == PACKAGE and n.get("scrollable") == "true"
                                  for n in tree):
                shell("input", "keyevent", "KEYCODE_PAGE_DOWN")
        l, t, r, b = map(int, re.findall(r"\d+", until(find, label)))
        shell("input", "tap", str((l+r)//2), str((t+b)//2))

    observations = {}

    def stock(stage, previous=None):
        def read():
            tree = nodes()
            value = inventory(tree)
            if not value or value == previous:
                return None
            labels = [RENDERERS[n.get("text")] for n in tree
                      if n.get("package") == PACKAGE and n.get("text") in RENDERERS]
            require(len(labels) <= 1, "ambiguous renderer label")
            observations[stage] = labels[0] if labels else "UNAVAILABLE"
            return value

        value = until(read, stage)
        (out / "renderer-by-stage.json").write_text(json.dumps(observations, indent=2) + "\n")
        (out / (stage + ".png")).write_bytes(adb("exec-out", "screencap", "-p"))
        return value

    # Let both the initial and reopened Field clear the five-second sampling warmup.
    until(lambda: inventory(nodes()), "initial Field")
    time.sleep(7)
    before = stock("before")
    shell("input", "keycombination", "-t", "180", "KEYCODE_K", "KEYCODE_E")
    mined = stock("mined", before)
    tap("Pause")
    tap("Save and reopen Fold test world")
    tap("Save and reopen")
    # Wait for the new Field, then allow the five-second pacing warmup to finish.
    until(lambda: inventory(nodes()), "recreated Field")
    time.sleep(7)
    reopened = stock("reopened")
    tap("Pause")
    tap("Export EIDOLITH gameplay report")
    tap("Save", picker=True)
    until(lambda: shell("test", "-s", DOWNLOAD, "&&", "echo", "ready", "||", "true") == "ready", "SAF export")
    raw = adb("exec-out", "cat", DOWNLOAD)
    (out / FILE).write_bytes(raw)
    return assess(raw, before, mined, reopened, observations)


def run(apk, receipt, out):
    require(sys.platform == "linux" and "microsoft" not in os.uname().release.lower(),
            "requires standalone disposable Linux VM")
    digest = qualify(apk, json.loads(receipt.read_bytes(), object_pairs_hook=pairs))
    out.mkdir()
    with tempfile.TemporaryDirectory() as tmp:
        name = "smoke" + secrets.token_hex(8)
        env = {k: v for k, v in os.environ.items() if not k.startswith(("ADB_", "ANDROID_ADB"))
               and k != "ANDROID_SERIAL"}
        env.update(ANDROID_AVD_HOME=tmp, ANDROID_USER_HOME=tmp, ANDROID_ADB_SERVER_PORT="15037")
        sp.run(["avdmanager", "create", "avd", "-n", name, "-k", IMAGE, "-d", "pixel_5"],
               env=env, input=b"no\n", check=True, timeout=90)
        server = ["adb", "-P", "15037"]
        with (out / "guest.log").open("wb") as log:
            bridge = sp.Popen(server + ["server", "nodaemon"], env=env, stdout=log, stderr=log)
            guest = None
            try:
                time.sleep(2)
                require(bridge.poll() is None, "private server unavailable")
                guest = sp.Popen(["emulator", "-avd", name, "-port", "5580", "-wipe-data",
                                  "-no-snapshot", "-no-window", "-no-audio", "-gpu", "host"],
                                 env=env, stdout=log, stderr=log)
                def command(*args):
                    require(guest.poll() is None and bridge.poll() is None, "guest or ADB exited")
                    return sp.check_output([*server, *args], env=env, timeout=120)

                def target():
                    rows = command("devices", "-l").decode().splitlines()[1:]
                    entries = [row for row in rows if row.strip()]
                    require(len(entries) <= 1, "ambiguous guest")
                    if entries:
                        return re.fullmatch(r"emulator-5580\s+device\s+.*transport_id:(\d+)\s*", entries[0])
                transport = until(target, "guest connection", 180)[1]

                def adb(*args):
                    return command("-t", transport, *args)
                until(lambda: adb("shell", "getprop", "sys.boot_completed").strip() == b"1",
                      "guest boot", 240)
                summary = play(adb, apk, out, name)
                summary.update(actions_run=RUN_ID, source=BASE, apk_sha256=digest, avd=name, transport=transport)
                (out / "result.json").write_text(json.dumps(summary, indent=2) + "\n")
                print(json.dumps(summary))
                return {"native": 0, "canvas-recovery": 2}.get(summary["status"], 1)
            finally:
                for child in (guest, bridge):
                    if child and child.poll() is None:
                        child.terminate()
                        try:
                            child.wait(15)
                        except sp.TimeoutExpired:
                            child.kill()
                            child.wait()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for arg in ("apk", "receipt", "out"):
        parser.add_argument(arg, type=Path)
    args = parser.parse_args()
    sys.exit(run(args.apk.resolve(), args.receipt, args.out))
