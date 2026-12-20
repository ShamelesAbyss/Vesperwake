#!/usr/bin/env python3
"""Black-box qualification of the exact official APK. Disposable emulator only."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET
import zlib

from official_capture_metadata import GAME, SAVE, describe_capture

PKG = "com.shamelessabyss.vesperwake"
BOUNDS = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\Z")
VULKAN_PROOF = re.compile(
    r"^EIDOLITH backend: DIRECT_VULKAN \(proven=true, epoch=[1-9]\d*, gen=[1-9]\d*, "
    r"genFrames=[1-9]\d*, totalFrames=[1-9]\d*, [^\r\n]*uncertain=false, reason=none\)$",
    re.M,
)
RECOVERY_NOTICE = "Display surface paused"

def need(ok, message):
    if not ok:
        raise RuntimeError(message)

def xy(node):
    m = BOUNDS.fullmatch(node.get("bounds", ""))
    need(m is not None, "UI element has no bounds")
    l,t,r,b = map(int,m.groups())
    need(l < r and t < b, "UI element is not visible")
    return l,t,r,b

def find(nodes, label, prefix=False, enabled=True):
    label = label.casefold()
    for n in nodes:
        for key in ("text", "content-desc"):
            got = n.get(key, "").casefold()
            if (got.startswith(label) if prefix else got == label) and (enabled is None or n.get("enabled") == str(enabled).lower()):
                return n
    return None

def trailmark_coordinate(label, index):
    match=re.fullmatch(fr"Trailmark {index}: (-?\d+), (-?\d+)(?: · following)?",label,re.I)
    need(match is not None,f"Unexpected trailmark row {label!r}")
    return tuple(map(int,match.groups()))

def stage(name):
    print("SIGNED_ANDROID_STAGE:",name,flush=True)

def save_capture(path, data):
    try:
        descriptor = describe_capture(data)
    except (ValueError, zlib.error) as error:
        raise RuntimeError(f"Invalid Android capture {path.name}: {error}") from error
    path.write_bytes(data)
    return descriptor


def run(args):
    need(re.fullmatch(r"[a-f0-9]{40}", args.source_commit) and re.fullmatch(r"[1-9][0-9]*", args.workflow_run),
         "Expected exact source revision and workflow ID")
    need(re.fullmatch(r"emulator-\d+",args.serial) and args.apk.is_file() and not args.apk.is_symlink(),
         "Expected named disposable emulator and regular APK")
    args.out.mkdir(parents=True,exist_ok=True)
    command = ["adb","-s",args.serial]
    def adb(*a,binary=False,limit=25,ok=True):
        p = subprocess.run(command+list(map(str,a)),capture_output=True,timeout=limit,text=not binary)
        if ok and p.returncode:
            raise RuntimeError(f"adb {a[:3]} failed: {p.stderr} {p.stdout if not binary else b''}")
        return p.stdout
    def nodes():
        remote = "/data/local/tmp/vesperwake-signed-ui.xml"
        # A failed dump can leave a previous XML file behind on Android. Never use it.
        adb("shell","rm","-f",remote)
        output=adb("shell","uiautomator","dump",remote,limit=15)
        need("ERROR:" not in output, "Android UI hierarchy did not settle")
        xml=adb("exec-out","cat",remote,binary=True)
        need(0 < len(xml) <= 2_000_000,"Bad hierarchy size")
        (args.out/"latest-hierarchy.xml").write_bytes(xml)
        return [n for n in ET.fromstring(xml).iter("node") if n.get("package")==PKG]
    def wait(label,prefix=False,enabled=True,seconds=38):
        end=time.monotonic()+seconds
        while time.monotonic()<end:
            try:
                node=find(nodes(),label,prefix,enabled)
                if node is not None: return node
            except (RuntimeError,ET.ParseError,subprocess.TimeoutExpired) as e:
                print(f"Hierarchy retry for {label}: {e}",flush=True)
            time.sleep(.25)
        raise RuntimeError(f"Missing visible app control: {label!r}")
    def tap(label,prefix=False):
        l,t,r,b=xy(wait(label,prefix))
        adb("shell","input","tap",(l+r)//2,(t+b)//2)
    def wait_id(resource, seconds=30):
        end=time.monotonic()+seconds
        expected=PKG+":id/"+resource
        while time.monotonic()<end:
            try:
                for node in nodes():
                    if node.get("resource-id")==expected:
                        return node
            except (RuntimeError,ET.ParseError,subprocess.TimeoutExpired):
                time.sleep(.25)
        raise RuntimeError("Missing visible app view: "+resource)
    def tap_id(resource):
        l,t,r,b=xy(wait_id(resource))
        adb("shell","input","tap",(l+r)//2,(t+b)//2)
    def back():
        adb("shell","input","keyevent","KEYCODE_BACK")
    def wait_for_playable_surface():
        if not args.require_vulkan:
            return
        last = "world has not settled"
        end = time.monotonic() + 45
        while time.monotonic() < end:
            try:
                tree = nodes()
                notice = find(tree, RECOVERY_NOTICE, prefix=True, enabled=None)
                if notice is not None:
                    last = notice.get("text", RECOVERY_NOTICE)
                elif (find(tree, "Vesperwake world", prefix=True) is not None and
                      find(tree, "Survey") is not None and find(tree, "Pause") is not None):
                    break
            except (RuntimeError, ET.ParseError, subprocess.TimeoutExpired) as error:
                last = str(error)
            time.sleep(.25)
        else:
            raise RuntimeError(f"No playable Vulkan world after launch: {last}")
    def wait_for_vulkan_gameplay():
        if not args.require_vulkan:
            return
        wait_for_playable_surface()
        tap("Pause"); wait("Expedition paused")
        tap("Field diagnostics")
        report = wait("Build:", prefix=True).get("text", "")
        need(VULKAN_PROOF.search(report), "No current-generation Direct Vulkan proof: " + report[:1500])
        stage("current-generation-direct-vulkan")
        # Compact diagnostics can put the Close action below the visible report.
        # Back dismisses the real modal; the next readiness check must see live controls.
        back()
        wait_for_playable_surface()
    game_launcher = None
    def launch():
        if game_launcher is not None:
            game_launcher()
            tap_id("awakening_enter")
        else:
            v=adb("shell","am","start","-W","-n",PKG+"/.MainActivity")
            need("Status: ok" in v and "Error:" not in v,v)
        wait("Survey")
        # A compact device can expose an early first layout before rotating.
        # Do not inject input until the world and its actual Survey control settle.
        wait("Vesperwake world",prefix=True)
        wait("Survey")
        wait_for_vulkan_gameplay()
        stage("native-gameplay-controls-visible")
    def world_menu():
        wait_for_playable_surface()
        tap("Survey"); wait("A Light to Come Back To")
        tap("Manage"); wait("Session trailmarks")
        tap("Worlds"); wait("Expeditions"); wait("Original world",prefix=True,enabled=None)
    def position(k):
        wait_for_playable_surface()
        tap("Survey"); tap("Mark footing"); wait("Survey")
        # Mark footing queues a world-tick operation. A paused list is a
        # snapshot; reopen it after free ticks, without creating another mark.
        for _ in range(3):
            time.sleep(.25)
            tap("Survey"); tap("Manage"); wait("Session trailmarks")
            try:
                row=wait(f"Trailmark {k}: ",prefix=True,seconds=6)
            except RuntimeError:
                back(); wait("Survey")
                continue
            coordinate=trailmark_coordinate(row.get("text",""),k)
            back(); wait("Survey")
            return coordinate
        raise RuntimeError(f"Fresh world never reported trailmark {k}")
    def stock():
        material = re.compile(r"^(Earth|Moss|Stone|Lumen), (\d+) available(?:, selected)?$")
        result = {}
        for node in nodes():
            match = material.fullmatch(node.get("content-desc",""))
            if match:
                result[match.group(1)] = int(match.group(2))
        need(len(result)==4,"Could not read the four live hotbar counts")
        return result
    def png(name):
        b=adb("exec-out","screencap","-p",binary=True)
        return save_capture(args.out/name, b)
    need(adb("get-state").strip()=="device","Emulator not ready")
    need(any(adb("shell","getprop",prop).strip()=="1" for prop in ("ro.kernel.qemu","ro.boot.qemu")),
         "Not a verified Android emulator")
    packages=adb("shell","pm","list","packages").splitlines()
    need(bool(packages) and all(re.fullmatch(r"package:[A-Za-z0-9_.]+",p.strip()) for p in packages),
         "Cannot establish clean emulator package inventory")
    need(f"package:{PKG}" not in {p.strip() for p in packages},"Refuse to replace installed app")
    need("Success" in adb("install",args.apk,limit=95),"APK did not install")
    stage("exact-signed-apk-installed")
    try:
        adb("shell","input","keyevent","KEYCODE_WAKEUP")
        adb("shell","wm","dismiss-keyguard")
        awakening = None
        if args.awakening or args.previous:
            from smoke_awakening import run as awaken
            awakening = awaken(dict(adb=adb, wait_id=wait_id, tap_id=tap_id, png=png, need=need))
            game_launcher = awakening.pop("launch")
            launch_upgrade = awakening.pop("launch_upgrade")
            if args.previous:
                # Clean slate before exercising a real same-signature v0.0.1 upgrade.
                need("Success" in adb("uninstall",PKG,limit=35),"Could not reset disposable emulator")
                need("Success" in adb("install",args.previous,limit=95),"Historical APK did not install")
                upgrade_launcher,game_launcher = game_launcher,None
        if args.awakening and not args.previous:
            tap_id("awakening_choose")
            tap("World 1 · empty · create world")
        else:
            launch()
            world_menu()
            tap("World 1 · empty")
        wait("Start World 1")
        tap("World seed, signed 64-bit integer")
        adb("shell","input","text","8")
        wait("8"); tap("Create")
        if args.awakening and not args.previous:
            wait("World 1 is ready")
            tap("Enter expedition")
            awakening["title_world_creation"]=True
            wait_for_vulkan_gameplay()
        active="World 1 · seed 8 · active"
        wait("Survey"); world_menu(); wait(active,enabled=False); tap("Close"); wait("Survey")
        stage("native-seed-8-slot-created")
        before=position(1)
        l,t,r,b=xy(wait("Vesperwake world",prefix=True))
        _,dock_y,_,_=xy(wait("Vesperwake inventory hotbar"))
        playable=min(b,dock_y)-t
        y=t+int(playable*.78); x=l+int((r-l)*.18); end_x=l+int((r-l)*.36)
        need(playable>0 and t+playable*.61<y<min(b,dock_y) and l<x<end_x<l+(r-l)*.42,
             "No usable movement grip above dock")
        adb("shell","input","touchscreen","swipe",x,y,end_x,y,850,limit=15)
        time.sleep(.65)
        moved=position(2)
        need(moved[0]>before[0],f"Right movement not observed: {before} -> {moved}")
        stage(f"native-movement-measured:{before}->{moved}")
        gameplay=png(GAME)
        if args.previous:
            old_inventory=stock()
        adb("shell","input","keyevent","KEYCODE_HOME"); time.sleep(2)
        adb("shell","am","force-stop",PKG)
        if args.previous:
            with args.previous.open("rb") as f:
                previous_digest=hashlib.file_digest(f,"sha256").hexdigest()
            need(previous_digest=="d4c5f9276337083c50d06c6ef0a072a6f2695038ee4944a42d8409b919ef980b",
                 "Historical APK differs from the official v0.0.1")
            need("Success" in adb("install","-r",args.apk,limit=95),"Production upgrade failed")
            launch_upgrade()
            game_launcher=upgrade_launcher
            awakening["previous_apk_sha256"]=previous_digest
            awakening["in_place_upgrade"]=True
            tap_id("awakening_enter")
            wait("Survey")
            wait_for_vulkan_gameplay()
            gameplay=png(GAME)
        else:
            launch()
        world_menu(); wait(active,enabled=False); restored_slot=png(SAVE); tap("Close")
        restored=position(1)
        if args.previous:
            new_inventory=stock()
            need(old_inventory==new_inventory,"World inventory changed after signed upgrade")
            awakening["inventory_before"]=old_inventory
            awakening["inventory_after"]=new_inventory
        need(restored==moved,f"Moved position not restored: {moved} -> {restored}")
        with args.apk.open("rb") as f:
            digest=hashlib.file_digest(f,"sha256").hexdigest()
        need(gameplay["sha256"]!=restored_slot["sha256"], "Expected two distinct role captures")
        data=dict(package=PKG,sha256=digest,seed=8,before=before,moved=moved,restored=restored,
                  instrumented=False,physical_device=False,
                  source_commit=args.source_commit,workflow_run=args.workflow_run,
                  captures={"gameplay":gameplay,"restored_slot":restored_slot})
        if awakening:
            media_logs=adb("logcat","-d","-s","VesperAwakening:I")
            decoded=re.findall(r"atlas decoded_bytes=([1-9]\d*) elapsed_ms=(\d+)",media_logs)
            claimed=re.findall(r"atlas claimed_bytes=([1-9]\d*)",media_logs)
            need(any(int(size)<=1_000_000 and size in claimed for size,_ in decoded),
                 "Startup did not hand a prepared atlas into gameplay")
            awakening["prewarm_bytes"]=int(claimed[-1])
            awakening.update(sha256=digest,source_commit=args.source_commit,workflow_run=args.workflow_run,
                             restored_world=True,physical_device=False)
            (args.out/"awakening-runtime.json").write_text(json.dumps(awakening,indent=2)+"\n")
        (args.out/"signed-runtime.json").write_text(json.dumps(data,indent=2)+"\n")
        stage("SIGNED_ANDROID_SMOKE_PASS")
    except (RuntimeError,subprocess.TimeoutExpired,ET.ParseError):
        try: png("signed-runtime-failure.png")
        except (RuntimeError, subprocess.TimeoutExpired): pass
        raise

if __name__=="__main__":
    p=argparse.ArgumentParser()
    p.add_argument("apk",type=Path);p.add_argument("--serial",required=True);p.add_argument("--out",type=Path,required=True)
    p.add_argument("--source-commit",required=True);p.add_argument("--workflow-run",required=True)
    p.add_argument("--awakening",action="store_true");p.add_argument("--previous",type=Path)
    p.add_argument("--require-vulkan", action="store_true")
    run(p.parse_args())
