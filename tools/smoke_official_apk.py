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

def enter_hero_name(adb, wait, name):
    # First IME attachment can interrupt an input stream (observed "Lar").
    # Wait for app-owned focus, then complete only a stable, exact prefix.
    def current():
        field = wait("Hero name")
        need(field.get("class") == "android.widget.EditText" and field.get("focused") == "true",
             "New Hero field lost focus")
        value = field.get("text", "")
        return "" if value == "Hero name" else value  # Android exposes the empty hint as text

    need(current() == "", "Expected a fresh Hero editor")
    adb("shell", "input", "text", name)
    have = current()
    if have != name:
        time.sleep(.5)
        value = current()
        if value != name:
            need(have == value and name.startswith(value), "Unexpected Hero entry")
            adb("shell", "input", "keyevent", "KEYCODE_MOVE_END")
            adb("shell", "input", "text", name[len(value):])
    wait(name)
    need(current() == name, "Incorrect Hero name")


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


def close_keyboard(adb):
    """Send Back only if Android currently reports a visible keyboard.

    A numeric key can cover the submit button's previous coordinates. A
    hardware keyboard or already hidden IME must never close the dialog.
    """
    def visible():
        state=adb("shell","dumpsys","input_method")
        visibility=re.search(r"\bmImeWindowVis=(0x[0-9a-fA-F]+|\d+)\b",state)
        if visibility:
            return bool(int(visibility[1],0) & 2)  # InputMethodService.IME_VISIBLE
        shown=re.search(r"\bmInputShown=(true|false)\b",state)
        need(shown is not None,"Cannot verify input method visibility")
        return shown[1]=="true"

    if visible():
        adb("shell","input","keyevent","KEYCODE_BACK")
        for _ in range(12):
            time.sleep(.2)
            if not visible():
                return
        raise RuntimeError("Keyboard still covers the confirmation sheet")


def verified_discovery_row(wait, prefix, affliction=None):
    row=wait(prefix,prefix=True,enabled=False).get("text","")
    suffix="" if affliction is None else " · "+affliction
    count=re.fullmatch(re.escape(prefix)+r" · ([0-9])/9 discovered"+re.escape(suffix),row)
    need(count is not None,f"Missing verified discovery count: {row!r}")
    return int(count[1])


def launcher_wait(tree, *, count=0, elapsed=0.0):
    """Recognize only the stock English Pixel Launcher stall on an isolated AVD."""
    # A second stock launcher dialog can cover the baseline even after
    # its first Wait. Do not double-tap the same frame or extend a deadline.
    if count not in (0, 1) or (count == 1 and elapsed < 5.0):
        return None
    items = list(tree.iter("node"))
    if not items or any(n.get("package") != "android" for n in items):
        return None
    titles = [n for n in items if n.get("resource-id") == "android:id/alertTitle"]
    waits = [n for n in items if n.get("resource-id") == "android:id/aerr_wait"]
    if (len(titles) == len(waits) == 1 and
            titles[0].get("text") == "Pixel Launcher isn't responding" and
            waits[0].get("text") == "Wait" and waits[0].get("enabled") == "true" and
            waits[0].get("clickable") == "true"):
        return waits[0]
    return None


def wait_for_world_editor(nodes, label, deadline):
    """Observe the empty planner editor twice after Android attaches its keyboard."""
    previous = None
    while time.monotonic() < deadline:
        try:
            matches = [n for n in nodes() if n.get("content-desc") == label and
                       n.get("package") == PKG and n.get("class") == "android.widget.EditText" and
                       n.get("focused") == n.get("enabled") == "true"]
        except (RuntimeError, ET.ParseError, subprocess.TimeoutExpired):
            matches = []
        if len(matches) == 1:
            field = matches[0]
            value = field.get("text", "")
            # UIAutomator can expose the slot hint as text. Never erase an
            # existing entry, accept an anagram or send a second name.
            need(value in ("", label) or re.fullmatch(r"World [1-9][0-9]*", value),
                 "Unexpected initial world name")
            current = (xy(field), value)
            if current == previous and time.monotonic() < deadline:
                return
            previous = current
        else:
            previous = None
        time.sleep(.2)
    raise RuntimeError("No stable focus in the world name editor")


def select_setting(adb, nodes, label):
    # The world planner may scroll on compact screens and after rotation.
    # A layout pass while the advanced section expands can invalidate
    # a UIAutomator dump. Retry only the read, never a checkbox tap.
    deadline=time.monotonic()+65
    scrolls=0
    while time.monotonic()<deadline:
        try:
            visible=nodes()
        except (RuntimeError,ET.ParseError,subprocess.TimeoutExpired) as error:
            print(f"Hierarchy retry for setting {label}: {error}",flush=True)
            time.sleep(.35)
            continue
        target=find(visible,label)
        if target is not None:
            l,t,r,b=xy(target)
            if b-t>=36:
                adb("shell","input","tap",(l+r)//2,(t+b)//2)
                if label == "World name, optional":
                    wait_for_world_editor(nodes, label, deadline)
                return
        if scrolls>=5:
            break
        pane=next((n for n in visible if n.get("class")=="android.widget.ScrollView"
                   and n.get("scrollable")=="true"),None)
        if pane is not None:
            scrolls+=1
            l,t,r,b=xy(pane)
            adb("shell","input","swipe",(l+r)//2,b-(b-t)//6,(l+r)//2,t+(b-t)//4,400)
        time.sleep(.35)
    raise RuntimeError("Missing visible planner setting: "+label)

def read_stock(nodes):
    material = re.compile(r"^(Earth|Moss|Stone|Lumen), (\d+) available(?:, selected)?$")
    result = {}
    # Only a failed hierarchy read is repeatable. Never resubmit a mine
    # gesture or combine counts from separate frames to make a full set.
    for attempt in range(3):
        try:
            snapshot=nodes()
            break
        except (ET.ParseError,subprocess.TimeoutExpired):
            if attempt==2:
                raise
        except RuntimeError as error:
            if str(error)!="Android UI hierarchy did not settle" or attempt==2:
                raise
        time.sleep(.35)
    for node in snapshot:
        match = material.fullmatch(node.get("content-desc",""))
        if match:
            result[match.group(1)] = int(match.group(2))
    need(len(result)==4,"Could not read the four live hotbar counts")
    return result

def run(args):
    need(re.fullmatch(r"[a-f0-9]{40}", args.source_commit) and re.fullmatch(r"[1-9][0-9]*", args.workflow_run),
         "Expected exact source revision and workflow ID")
    need(re.fullmatch(r"emulator-\d+",args.serial) and args.apk.is_file() and not args.apk.is_symlink(),
         "Expected named disposable emulator and regular APK")
    nightfall = getattr(args,"nightfall",False)
    need(not nightfall or (args.awakening and not args.previous),
         "Nightfall smoke requires the standard launcher and a clean fixture")
    args.out.mkdir(parents=True,exist_ok=True)
    command = ["adb","-s",args.serial]
    def adb(*a,binary=False,limit=25,ok=True):
        p = subprocess.run(command+list(map(str,a)),capture_output=True,timeout=limit,text=not binary)
        if ok and p.returncode:
            raise RuntimeError(f"adb {a[:3]} failed: {p.stderr} {p.stdout if not binary else b''}")
        return p.stdout
    permission_events=0
    launcher_waits=0
    last_launcher_wait=0.0
    def nodes():
        nonlocal permission_events, launcher_waits, last_launcher_wait
        remote = "/data/local/tmp/vesperwake-signed-ui.xml"
        # A failed dump can leave a previous XML file behind on Android. Never use it.
        adb("shell","rm","-f",remote)
        output=adb("shell","uiautomator","dump",remote,limit=15)
        need("ERROR:" not in output, "Android UI hierarchy did not settle")
        xml=adb("exec-out","cat",remote,binary=True)
        need(0 < len(xml) <= 2_000_000,"Bad hierarchy size")
        (args.out/"latest-hierarchy.xml").write_bytes(xml)
        tree=ET.fromstring(xml)
        # Android's first immersive-mode explanation can temporarily own focus.
        # Dismiss this one system affordance on the verified disposable AVD only.
        if nightfall or getattr(args,"verify_upgrade",False):
            # The launcher can stall at emulator boot and cover the baseline.
            now=time.monotonic()
            action=launcher_wait(tree,count=launcher_waits,elapsed=now-last_launcher_wait)
            if action is not None:
                l,t,r,b=xy(action)
                launcher_waits+=1
                last_launcher_wait=now
                stage(f"Waiting for the emulator's Pixel Launcher ({launcher_waits}/2)")
                adb("shell","input","tap",(l+r)//2,(t+b)//2)
                return []
            # Some AOSP images ask for the keyboard's contacts permission
            # when a text field first receives focus. Keep the test offline
            # and deny only this specific IME request on the disposable AVD.
            permission="com.android.permissioncontroller"
            controls={n.get("resource-id"):n for n in tree.iter("node") if n.get("package")==permission}
            prompt=controls.get(permission+":id/permission_message")
            deny=controls.get(permission+":id/permission_deny_button")
            if (prompt is not None and deny is not None and
                    prompt.get("text")=="Allow Android Keyboard (AOSP) to access your contacts?"):
                permission_events+=1
                l,t,r,b=xy(deny)
                adb("shell","input","tap",(l+r)//2,(t+b)//2)
                return []
            system=[n for n in tree.iter("node") if n.get("package") in ("android","com.android.systemui")]
            if find(system,"Viewing full screen",prefix=True,enabled=None) is not None:
                ok=find(system,"Got it")
                if ok is not None:
                    l,t,r,b=xy(ok)
                    adb("shell","input","tap",(l+r)//2,(t+b)//2)
                    return []
        return [n for n in tree.iter("node") if n.get("package")==PKG]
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
        submit=label in ("Create","Create World","Save Hero") and (nightfall or getattr(args,"verify_upgrade",False))
        # Hero and the Continental planner use pinned positive buttons.
        # An IME visibility flag can outlive the keyboard permission sheet.
        # Back in that interval dismisses the editor, losing the typed name.
        # Use the two stationary app-owned button readings below instead.
        if submit and (label == "Create" or not getattr(args, "verify_upgrade", False)):
            close_keyboard(adb)
        action=wait(label,prefix)
        # The first keyboard contacts prompt may steal focus *between* a
        # hierarchy dump and an input event. Only submit after the same
        # positive button is stationary across two app-owned hierarchies.
        if submit:
            for _ in range(4):
                time.sleep(.55)
                current=wait(label,prefix)
                if xy(action)==xy(current):
                    action=current
                    break
                action=current
            else:
                raise RuntimeError("Unstable confirmation control: "+label)
        before=permission_events
        l,t,r,b=xy(action)
        adb("shell","input","tap",(l+r)//2,(t+b)//2)
        if submit:
            time.sleep(.7)
            try:
                nodes()
            except (RuntimeError, ET.ParseError, subprocess.TimeoutExpired):
                return
            if permission_events!=before:
                time.sleep(.7)
                still_open=find(nodes(),label)
                if still_open is not None:
                    l,t,r,b=xy(still_open)
                    adb("shell","input","tap",(l+r)//2,(t+b)//2)
    def tap_setting(label):
        select_setting(adb, nodes, label)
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
        stage("native-gameplay-controls-visible")
    def world_menu():
        tap("Survey"); wait("Mark footing" if nightfall else "A Light to Come Back To")
        tap("Manage"); wait("Session trailmarks")
        tap("Worlds"); wait("Expeditions"); wait("Original world",prefix=True,enabled=None)
    def position(k):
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
        return read_stock(nodes)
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
    if nightfall or getattr(args,"verify_upgrade",False):
        # The test emulator is configured with a hardware keyboard. Route
        # input through it so the AOSP software keyboard cannot steal taps.
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","0")
    if getattr(args,"verify_upgrade",False):
        from nightfall_upgrade import exercise
        try:
            return exercise(args, adb, wait, tap, tap_id, nodes, position, stock, png, tap_setting)
        except Exception:
            try: png("failure.png")
            except Exception: pass
            raise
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
            if nightfall:
                wait("New expedition")
                tap("Heroes")
                tap("Create Hero")
                tap_setting("Hero name")
                enter_hero_name(adb,wait,"Wren")
                tap("Save Hero")
                wait("Choose Wren for new worlds")
                tap("Done")
            tap_id("awakening_choose")
            tap("World 1 · empty · create world")
        else:
            launch()
            world_menu()
            tap("World 1 · empty")
        wait("Start World 1")
        if nightfall:
            wait("Continental · Nightfall")
            tap_setting("Advanced settings")
            tap_setting("Legacy Classic terrain")
            wait("Classic · original terrain")
        tap("World seed, signed 64-bit integer")
        adb("shell","input","text","8")
        wait("8"); tap("Create World" if nightfall else "Create")
        if args.awakening and not args.previous:
            wait("World 1 is ready")
            tap("Enter expedition")
            awakening["title_world_creation"]=True
        active="World 1 · Classic · seed 8 · active" if nightfall else "World 1 · seed 8 · active"
        wait("Survey"); world_menu(); wait(active,enabled=False); tap("Close"); wait("Survey")
        stage("native-seed-8-slot-created")
        before=position(1)
        l,t,r,b=xy(wait("Vesperwake world",prefix=True))
        _,dock_y,_,_=xy(wait("Jump" if nightfall else "Vesperwake inventory hotbar"))
        if nightfall:
            # The first radial row is above the old dock. Use the last row
            # for the lower movement strip, without touching the cluster.
            _,dock_y,_,_=xy(wait("Ward"))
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
        if nightfall:
            # Exercise the release variant itself. No exported Field, test runner,
            # QA intent, injected slot or grant can satisfy this journey.
            world_menu()
            tap("World 2 · empty")
            wait("Start World 2")
            wait("Continental · Nightfall")
            tap_setting("World name, optional")
            adb("shell","input","text","Starfall")
            wait("Starfall")
            close_keyboard(adb)
            tap_setting("World seed, signed 64-bit integer")
            adb("shell","input","text","142")
            wait("142")
            close_keyboard(adb)
            wait("142")
            png("signed-nightfall-planner.png")
            tap_setting("Advanced settings")
            tap_setting("Permanent Death for Wren")
            need(wait("Permanent Death for Wren").get("checked")=="true","Permanent Death was not selected")
            tap("Create World")
            wait("Permanent Death for Wren?")
            png("signed-oath-confirm.png")
            tap("Bind one life")
            wait("Vesperwake world",prefix=True)
            wait("Equipment · Wren")
            stage("nightfall-permanent-death-entered")
            wait("Pack"); wait("Survey"); wait("Jump")
            world_menu()
            # A fresh standard Forge draft now resolves Fatebound before
            # entry. A migrated, undecided slot is checked separately by
            # nightfall_upgrade. Do not allow a legacy or wrong fate here.
            discovered=verified_discovery_row(wait,"World 2 · Starfall · Continental · Nightfall · seed 142 · active","Nullbloom")
            wait("World 1 · Classic · seed 8")
            tap("Close"); wait("Survey")
            png("signed-nightfall-world.png")
            tap("Pause"); tap_setting("About"); wait("Save gameplay report")
            png("signed-nightfall-report.png")
            tap("Close"); tap("Close"); wait("Survey")
            awakening["nightfall_expedition"]=dict(seed=142,slot=2,profile="Nightfall",name="Starfall",
                                                  classic_slot_preserved=True,discovered=discovered,permanent_death="Wren")
            stage("nightfall-unified-world-and-report-visible")
        with args.apk.open("rb") as f:
            digest=hashlib.file_digest(f,"sha256").hexdigest()
        need(gameplay["sha256"]!=restored_slot["sha256"], "Expected two distinct role captures")
        data=dict(package=PKG,sha256=digest,seed=8,before=before,moved=moved,restored=restored,
                  instrumented=False,physical_device=False,
                  source_commit=args.source_commit,workflow_run=args.workflow_run,
                  captures={"gameplay":gameplay,"restored_slot":restored_slot})
        if awakening:
            media_logs=adb("logcat","-d","-s","VesperAwakening:I")
            if getattr(args,"vulkan_atlas_fixture",False):
                atlas_proof=re.findall(r"lumen_atlas_resident generation=([1-9][0-9]*) presents=([1-9][0-9]*)",media_logs)
                need(bool(atlas_proof),"No Direct Vulkan present with a resident gameplay atlas was witnessed")
                generation,presents=map(int,atlas_proof[-1])
                awakening["vulkan_atlas_proof"]=dict(generation=generation,accepted_presents=presents)
            else:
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
    p.add_argument("--verify-upgrade", action="store_true")
    p.add_argument("--vulkan-atlas-fixture",action="store_true")
    p.add_argument("--nightfall",action="store_true")
    run(p.parse_args())
