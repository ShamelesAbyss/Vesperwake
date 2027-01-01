"""Black-box signed upgrades on a clean verified emulator, including v93 or v115 directly to v116, v116 to v117, v117 to v118, v118 to v119, v119 to v120, v120 to v121, v121 to v122, v122 to v123, v123 to v124, v124 to v125, v125 to v126, v126 to v127, v127 to v128, v128 to v129, v129 to v130, v130 to v131 and v131 to v132."""
import hashlib
import json
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from smoke_official_apk import PKG, find, enter_hero_name, need, stage, verified_discovery_row, xy

from verify_nightfall_upgrade import CONVERGENCE as BASELINE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING, HEELSTRIKE, VELVETDEEP, WINGOVER, WAYSIDE, BOWER, SORREL, SQUALL, HEDGEROW, HOMEWARD, WINDFALL, DIPTYCH, THIMBLEWICK, GABLE, FOXGLOVE, BUTTONWOOD, GILLSONG, SPINDRIFT, SILKSTEP, MARQUETRY, SHUTTLE, PASTERN, upgrade_target, version_name_for_code


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def installed_version(package, code):
    """Read complete dumpsys fields so 0.0.111-qa cannot match 0.0.111."""
    package = "\n".join(line.strip() for line in package.splitlines())
    return (re.findall(r"(?m)^versionCode=(\S+)", package) == [str(code)]
            and re.findall(r"(?m)^versionName=(.*)$", package) == [version_name_for_code(code)])


def install_official(adb, path, code, *, replacing=False):
    options = ["-r"] if replacing else []
    need("Success" in adb("install",*options,path,limit=150), "Install failed")
    package = adb("shell","dumpsys","package",PKG)
    need(installed_version(package, code), "Wrong installed game version")
    uid = adb("shell","pm","list","packages","-U",PKG).strip()
    need(uid.startswith(f"package:{PKG} uid:"), "Package UID unavailable")
    stage(f"installed code {code} {uid}")
    return uid


def mine_behind(baseline, adb, wait, stock, radial=False):
    # Mine a block behind the planned eastward walk. Empty hotbars cannot
    # establish whether inventory was preserved or reset to its defaults.
    l,t,r,b = xy(wait("Vesperwake world",prefix=True))
    _,dock,_,_ = xy(wait("Jump" if baseline in (OVERDRIVE,WAYFARER,RAINLINE,HEARTSTRIKE,AURELIA,PARALLAX,SPELLFLIGHT,AFTERCURRENT,RAINFORGE,MOONREACH,SKYSTEP,COUNTERLIGHT,WAYFIRE,KILNFALL,STARWEAVE,DRYSTONE,SEEDKIN,PATHLIGHT,RAINWARD,COUNTERMARK,WATERSIGN,STARDRIFT,TWINROOT,GLASSWAKE,HEARTH,KINROOT,HORIZON,WAYKEEPER,BEDROCK,CROSSROADS,VELLUM,RELIQUARY,NIGHTJAR,SWOOP,KILNWING,BRINEGLASS,ARCFALL,WHALEFALL,LACEWING,HEELSTRIKE,VELVETDEEP,WINGOVER,WAYSIDE,BOWER,SORREL,SQUALL,HEDGEROW,HOMEWARD,WINDFALL,DIPTYCH,THIMBLEWICK,GABLE,FOXGLOVE,BUTTONWOOD,GILLSONG,SPINDRIFT,SILKSTEP,MARQUETRY,SHUTTLE,PASTERN) else "Vesperwake inventory hotbar"))
    width,height = r-l, min(dock,b)-t
    initial = sum(stock().values())
    if radial:
        x0,y0,x1,y1=xy(wait("Use"))
        cx,cy=(x0+x1)//2,(y0+y1)//2
        for slope in (.55,.85,1.3):
            adb("shell","input","touchscreen","swipe",cx,cy,cx-(x1-x0),min(b-1,cy+int((x1-x0)*slope)),1850,limit=20)
            time.sleep(1)
            if sum(stock().values())>initial:
                return
        raise RuntimeError("No material gained with the Aurelia attack stick")
    for slope in (.12,.17,.09):
        adb("shell","input","touchscreen","swipe",l+int(width*.88),t+int(height*.68),
            l+int(width*.63),t+int(height*(.68+slope)),1680,limit=20)
        time.sleep(1)
        if sum(stock().values()) > initial:
            return
    raise RuntimeError("No stock mined on the official baseline")


def survey_summary(wait):
    node = wait("Surface preview.",prefix=True,seconds=45)
    return node.get("content-desc", "")


def read_field(nodes, adb, label, prefix=False):
    """Seek a report row without tapping a neighbouring action."""
    deadline = time.monotonic() + 45
    scrolls = 0
    while time.monotonic() < deadline:
        try:
            tree = nodes()
        except (RuntimeError, ET.ParseError, subprocess.TimeoutExpired):
            time.sleep(.35)
            continue
        target = find(tree, label, prefix)
        if target is not None:
            xy(target)
            return target
        if scrolls >= 5:
            break
        pane = next((n for n in tree if n.get("class") == "android.widget.ScrollView"
                     and n.get("scrollable") == "true"), None)
        if pane is not None:
            l,t,r,b = xy(pane)
            x = (l+r)//2
            adb("shell","input","swipe",x,b-(b-t)//5,x,t+(b-t)//3,400)
            scrolls += 1
        time.sleep(.35)
    raise RuntimeError("Missing report row " + label)


def journal_button(version):
    # Match the exact installed layout. Never accept the other build's label.
    return "The open trail" if version >= 115 else "First steps · The Chime"


def inspect_hearth(adb, wait, tap, tap_setting, nodes, checkpoint, version=27):
    """Read the upgraded world's commission guide and unopened Market."""
    # Lark has mined, but has never built a house or spent/earned copper.
    # Check the guidance specific to that situation. Never buy or bind a
    # service to obtain evidence, even when a trade happens to be in reach.
    tap_setting(journal_button(version))
    wait("Expedition Journal")
    tap_setting("Field guide")
    wait("Fell and replant", prefix=True)
    hint = read_field(nodes, adb, "Set home in a cabin, then open Market inside and enter Loft.",
                      prefix=True).get("text", "")
    need(all(part in hint for part in ("Stow timber to welcome Wick, Ivy and Bran.",
                                       "At home, open Pack → Shop for their commissions.",
                                       "Each takes a turn offering a better price.")),
         "Missing Lantern House commission guidance")
    checkpoint("v28-lantern-house", hero="Lark", guide=hint)
    # The Back button scrolls with the guide. The app's own Back handler
    # closes just this page and restores the Pack position.
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    wait(journal_button(version))
    tap_setting("Shop")
    wait("Market")
    coins = wait("0 copper", prefix=True)
    xy(coins)
    stall = coins.get("text", "")
    need(re.fullmatch(r"0 copper\s+·\s+(?:Visit the stall on solid ground to trade\.|"
                      r"In reach\s+·\s+[0-9]+ earth pairs\s+·\s+[0-9]+ lamps)", stall),
         "Unexpected Market reading " + stall)
    xy(wait("Open Market"))
    checkpoint("v28-shop", hero="Lark", stall=stall)
    tap("Back")
    wait(journal_button(version))


def require_hand(node):
    """Only the in-game hand button with a real hold action can satisfy this check."""
    label = node.get("content-desc", "")
    need(node.get("package") == PKG and node.get("class") == "android.widget.Button"
         and all(node.get(a) == "true" for a in ("enabled", "clickable", "long-clickable"))
         and re.fullmatch(r"Interact(?: · \S[^\r\n]*)?", label),
         "Incorrect contextual hand control")
    xy(node)


def hud_style(wait, tap, tap_setting, checkpoint, saved=None, version=30, *, upgraded=False):
    """Change the disposable emulator's layout once. Read before any tap after reboot."""
    tap("Pause")
    tap_setting("HUD style")
    if saved is None:
        initial = wait("Standard · ", prefix=True).get("text", "")
        need(initial in ("Standard · Compact layout", "Standard · Unfolded layout"),
             "Expected the default HUD on the upgraded expedition")
        saved_scope = initial.replace("Standard · ", "Expanded · ", 1)
        tap_setting("Expanded")
    else:
        saved_scope = saved
    heading = wait("Expanded · ", prefix=True).get("text", "")
    need(heading in ("Expanded · Compact layout", "Expanded · Unfolded layout"),
         "HUD display scope missing")
    need(heading == saved_scope, "HUD style or display scope changed")
    need(not upgraded or bool(saved), "Missing pre-upgrade HUD observation")
    checkpoint(f"v{version}-hud-return" if saved and not upgraded else f"v{version}-hud", profile=heading)
    tap("Cancel" if saved else "Apply")
    return heading


def inspect_house_plan(adb, wait, tap, tap_setting, nodes, checkpoint, version=29):
    """Check Lark's unbuilt site without spending materials or selecting a job."""
    tap_setting("House plan")
    here = wait("Here  ·  ", prefix=True)
    xy(here)
    address = here.get("text", "")
    need(re.fullmatch(r"Here\s+·\s+-?[0-9]+, -?[0-9]+", address),
         "Missing site address " + address)
    read_field(nodes, adb, "Plan   ·   Three dry bays, six back panels and a solid roof.")
    checkpoint(f"v{version}-cabin-plan", hero="Lark", site=address)
    tap("Back")
    wait(journal_button(version))


def exercise(args, adb, wait, tap, tap_id, nodes, position, stock, png, tap_setting):
    old = args.previous or args.apk
    baseline=digest(old)
    first = {BASELINE:3, OVERDRIVE:4, WAYFARER:5, RAINLINE:6, HEARTSTRIKE:7, AURELIA:8, PARALLAX:9, SPELLFLIGHT:10, AFTERCURRENT:11, RAINFORGE:12, MOONREACH:13, SKYSTEP:14, COUNTERLIGHT:15, WAYFIRE:16, KILNFALL:17, STARWEAVE:18, DRYSTONE:19, SEEDKIN:20, PATHLIGHT:21, RAINWARD:22, COUNTERMARK:23, WATERSIGN:24, STARDRIFT:25, TWINROOT:26, GLASSWAKE:27, HEARTH:28, KINROOT:29, HORIZON:30, WAYKEEPER:31, BEDROCK:32, CROSSROADS:33, VELLUM:42, RELIQUARY:43, NIGHTJAR:44, SWOOP:45, KILNWING:46, BRINEGLASS:47, ARCFALL:50, WHALEFALL:53, LACEWING:62, HEELSTRIKE:72, VELVETDEEP:84, WINGOVER:93, WAYSIDE:115, BOWER:116, SORREL:117, SQUALL:118, HEDGEROW:119, HOMEWARD:120, WINDFALL:121, DIPTYCH:122, THIMBLEWICK:123, GABLE:124, FOXGLOVE:125, BUTTONWOOD:126, GILLSONG:127, SPINDRIFT:128, SILKSTEP:129, MARQUETRY:130, SHUTTLE:131, PASTERN:132}.get(baseline)
    need(baseline in (BASELINE,OVERDRIVE,WAYFARER,RAINLINE,HEARTSTRIKE,AURELIA,PARALLAX,SPELLFLIGHT,AFTERCURRENT,RAINFORGE,MOONREACH,SKYSTEP,COUNTERLIGHT,WAYFIRE,KILNFALL,STARWEAVE,DRYSTONE,SEEDKIN,PATHLIGHT,RAINWARD,COUNTERMARK,WATERSIGN,STARDRIFT,TWINROOT,GLASSWAKE,HEARTH,KINROOT,HORIZON,WAYKEEPER,BEDROCK,CROSSROADS,VELLUM,RELIQUARY,NIGHTJAR,SWOOP,KILNWING,BRINEGLASS,ARCFALL,WHALEFALL,LACEWING,HEELSTRIKE,VELVETDEEP,WINGOVER,WAYSIDE,BOWER,SORREL,SQUALL,HEDGEROW,HOMEWARD,WINDFALL,DIPTYCH,THIMBLEWICK,GABLE,FOXGLOVE,BUTTONWOOD,GILLSONG,SPINDRIFT,SILKSTEP,MARQUETRY,SHUTTLE,PASTERN), "Unexpected official baseline artifact")
    target = upgrade_target(baseline, first)
    if args.previous and baseline == BASELINE:
        need(digest(args.apk) == OVERDRIVE, "Expected the exact published Overdrive update")
    abi = adb("shell", "getprop", "ro.product.cpu.abilist").strip()
    stage("supported-abis " + abi)
    need("arm64-v8a" in abi.split(","), "This image cannot execute the signed ARM64 packages")
    report = dict(source=args.source_commit, run=args.workflow_run, baseline=baseline,
                  abi=abi, physical_device=False, package=PKG, snapshots=[])

    def checkpoint(name, **data):
        image = png(name + ".png")
        report["snapshots"].append(dict(stage=name, capture=image, **data))
        (args.out / "upgrade.json").write_text(json.dumps(report, indent=2)+"\n")
        stage(f"{name} {data}")

    def open_title():
        out = adb("shell","am","start","-W","-n",PKG+"/.AwakeningActivity",limit=80)
        need("Status: ok" in out and "Error:" not in out, out)
        end = time.monotonic() + 75
        while time.monotonic() < end:
            try:
                visible = nodes()
            except (RuntimeError, subprocess.TimeoutExpired, ET.ParseError):
                time.sleep(.4)
                continue
            for entry in visible:
                resource = entry.get("resource-id","").split("/")[-1]
                if resource == "awakening_enter": return
                if resource == "awakening_skip":
                    left,top,right,bottom = xy(entry)
                    adb("shell","input","tap",(left+right)//2,(top+bottom)//2)
                    break
        raise RuntimeError("Title did not open")

    def settle():
        wait("Survey",seconds=90)
        wait("Vesperwake world",prefix=True)
        time.sleep(1)

    def move(number, before):
        left,top,right,bottom = xy(wait("Vesperwake world",prefix=True))
        _,dock,_,_ = xy(wait("Jump" if baseline in (OVERDRIVE,WAYFARER,RAINLINE,HEARTSTRIKE,AURELIA,PARALLAX,SPELLFLIGHT,AFTERCURRENT,RAINFORGE,MOONREACH,SKYSTEP,COUNTERLIGHT,WAYFIRE,KILNFALL,STARWEAVE,DRYSTONE,SEEDKIN,PATHLIGHT,RAINWARD,COUNTERMARK,WATERSIGN,STARDRIFT,TWINROOT,GLASSWAKE,HEARTH,KINROOT,HORIZON,WAYKEEPER,BEDROCK,CROSSROADS,VELLUM,RELIQUARY,NIGHTJAR,SWOOP,KILNWING,BRINEGLASS,ARCFALL,WHALEFALL,LACEWING,HEELSTRIKE,VELVETDEEP,WINGOVER,WAYSIDE,BOWER,SORREL,SQUALL,HEDGEROW,HOMEWARD,WINDFALL,DIPTYCH,THIMBLEWICK,GABLE,FOXGLOVE,BUTTONWOOD,GILLSONG,SPINDRIFT,SILKSTEP,MARQUETRY,SHUTTLE,PASTERN) or "candidate" in report else "Vesperwake inventory hotbar"))
        y = top + int((min(bottom,dock)-top)*.76)
        adb("shell","input","touchscreen","swipe",left+int((right-left)*.16),y,
            left+int((right-left)*.35),y,1150,limit=20)
        time.sleep(1.5)
        try:
            after = position(number)
        except RuntimeError as error:
            # Seed 142 has a ledge east of spawn. A player straddling its
            # edge has no markable footing. Take one more real step and
            # require the same missing mark, never infer a coordinate.
            if baseline not in (OVERDRIVE,WAYFARER,RAINLINE,HEARTSTRIKE,AURELIA,PARALLAX,SPELLFLIGHT,AFTERCURRENT,RAINFORGE,MOONREACH,SKYSTEP,COUNTERLIGHT,WAYFIRE,KILNFALL,STARWEAVE,DRYSTONE,SEEDKIN,PATHLIGHT,RAINWARD,COUNTERMARK,WATERSIGN,STARDRIFT,TWINROOT,GLASSWAKE,HEARTH,KINROOT,HORIZON,WAYKEEPER,BEDROCK,CROSSROADS,VELLUM,RELIQUARY,NIGHTJAR,SWOOP,KILNWING,BRINEGLASS,ARCFALL,WHALEFALL,LACEWING,HEELSTRIKE,VELVETDEEP,WINGOVER,WAYSIDE,BOWER,SORREL,SQUALL,HEDGEROW,HOMEWARD,WINDFALL,DIPTYCH,THIMBLEWICK,GABLE,FOXGLOVE,BUTTONWOOD,GILLSONG,SPINDRIFT,SILKSTEP,MARQUETRY,SHUTTLE,PASTERN) or str(error)!=f"Fresh world never reported trailmark {number}":
                raise
            png(f"v{first}-step.png")
            adb("shell","input","touchscreen","swipe",left+int((right-left)*.16),y,
                left+int((right-left)*.35),y,780,limit=20)
            time.sleep(2)
            after=position(number)
        need(after[0] > before[0], f"Expected eastward movement {before} -> {after}")
        return after

    def close():
        adb("shell","input","keyevent","KEYCODE_HOME")
        time.sleep(3)
        adb("shell","am","force-stop",PKG)

    def install(path, code):
        return install_official(adb, path, code, replacing=bool(args.previous and path==args.apk))

    def resume():
        open_title()
        tap_id("awakening_enter")
        settle()
        return position(1), stock()

    def select_hero(hero="Lark"):
        tap("Heroes")
        tap("Create Hero")
        tap_setting("Hero name")
        enter_hero_name(adb,wait,hero)
        tap("Save Hero")
        wait(f"Choose {hero} for new worlds")
        tap("Done")

    def create_continent(slot, name, profile, sworn=None):
        tap("New expedition")
        wait(f"Start World {slot}")
        wait("Continental · "+profile)
        tap_setting("World name, optional")
        adb("shell","input","text",name)
        wait(name)
        # Transfer focus directly. Back can dismiss the entire planner
        # after Android's first keyboard prompt has already been denied.
        tap_setting("World seed, signed 64-bit integer")
        adb("shell","input","text","142")
        wait("142")
        wait(name)
        if sworn:
            if first >= 17:
                # Leave the keyboard through the app. Back via adb could
                # accidentally dismiss the entire planner on a hardware IME.
                tap_setting("Advanced settings")
                wait("Permanent Death for "+sworn)
                tap("Back")
                wait("World Forge")
                survey=survey_summary(wait)
                need("25% water" in survey and "8 biomes" in survey, "Unexpected Continental geography "+survey)
                checkpoint(f"v{target}-forge-continental",seed=142,style="Continental",summary=survey)
                if first >= 22:
                    tap_setting("Pin landscape to compare")
                    wait("Pinned on this device",prefix=True)
                tap_setting("Style · Continental. A balanced Nightfall journey from shore to summit.")
                wait("World style")
                tap_setting("Archipelago. Longer sea crossings and scattered island landings.")
                wait("Archipelago · Nightfall")
                islands=survey_summary(wait)
                need("35% water" in islands and "9 biomes" in islands, "Unexpected Archipelago geography "+islands)
                wait("142")
                checkpoint(f"v{target}-forge-islands",seed=142,style="Archipelago",summary=islands)
                if first >= 22:
                    # Inspect the comparison before tapping the visible Swap.
                    # Both visits go through the stock packaged World Forge.
                    read_field(nodes,adb,"Swap")
                    pinned=wait("Pinned on this device",prefix=True).get("text","")
                    need("Continental" in pinned and "142" in pinned, "Lost the pinned Continental survey")
                    checkpoint(f"v{target}-forge-pin",seed=142,reference=pinned,current=islands)
                    tap_setting("Swap")
                    wait("Continental · Nightfall")
                    need(survey_summary(wait)==survey,"Swap did not restore the original survey")
                    wait(name)
                    wait("142")
                    read_field(nodes,adb,"Swap")
                    other=wait("Pinned on this device",prefix=True).get("text","")
                    need("Archipelago" in other and "142" in other, "Swap lost the island draft")
                    tap_setting("Swap")
                    wait("Archipelago · Nightfall")
                    need(survey_summary(wait)==islands,"Return swap changed island terrain")
                    wait(name)
                    wait("142")
                if first>=25:
                    tap_setting("World Affliction. Fatebound · Nullbloom")
                    wait("World Affliction")
                    option="Convergence. Advanced · Both spread in separate lands. Seek the boundary where they meet."
                    read_field(nodes,adb,option)
                    checkpoint(f"v{target}-afflictions",seed=142,fate="Nullbloom")
                    tap_setting(option)
                    wait("Archipelago · Nightfall")
                    read_field(nodes,adb,"World Affliction. Convergence · Both afflictions")
                    need(survey_summary(wait)==islands,"An affliction selection changed geography")
                    wait("142")
                    wait(name)
            tap_setting("Advanced settings")
            tap_setting("Permanent Death for "+sworn)
            need(wait("Permanent Death for "+sworn).get("checked")=="true","Oath checkbox was not set")
        else:
            checkpoint(f"v{first}-planner" if profile=="Nightfall" else "v4-planner")
        tap("Create World")
        if sworn:
            wait("Permanent Death for "+sworn+"?")
            checkpoint(f"v{target}-oath-confirm",hero=sworn)
            tap("Bind one life")
        wait(f"World {slot} is ready",seconds=90)
        if sworn:
            checkpoint(f"v{target}-oath-ready",hero=sworn)
        tap("Enter expedition")
        settle()
        wait("Equipment · "+(sworn or "Lark"))

    def list_worlds():
        tap("Survey")
        tap("Manage")
        wait("Session trailmarks")
        tap("Worlds")
        wait("Expeditions")

    def presentation():
        log = adb("logcat","-d","-s","VesperAwakening:I")
        presents = re.findall(r"lumen_atlas_resident generation=([1-9][0-9]*) presents=([1-9][0-9]*)",log)
        need(presents,"No direct Vulkan presentation with resident atlas")
        return presents[-1]

    def upgrade_nightfall():
        uid=install(old,first)
        open_title()
        select_hero()
        create_continent(1,"Starfall","Nightfall")
        checkpoint(f"v{first}-landing",hero="Lark",seed=142)
        mine_behind(baseline,adb,wait,stock,radial=first>=8)
        start=position(1)
        saved=move(2,start)
        inventory=stock()
        need(sum(inventory.values())>0,"Expected a mined inventory")
        checkpoint(f"v{first}-before",seed=142,hero="Lark",uid=uid,start=start,position=saved,inventory=inventory)
        prior_profile = None
        if first >= 30:
            # Change this on the installed baseline. Never reselect after
            # upgrade, even if the new APK comes up with the wrong default.
            prior_profile = hud_style(wait,tap,tap_setting,checkpoint,version=first)
            settle()
            need(stock()==inventory, "Changing the prior HUD changed the inventory")
        close()
        need(resume()==(saved,inventory),"Baseline failed to reopen")
        wait("Equipment · Lark")
        list_worlds()
        active="World 1 · Starfall · Continental · Nightfall · seed 142 · active"
        prior_omen="Nullbloom" if first>=26 else None
        saved_omen="Unawakened" if first==25 else prior_omen
        known=verified_discovery_row(wait,active,prior_omen)
        checkpoint(f"v{first}-reopened",position=saved,inventory=inventory,discovered=known)
        if not args.previous:
            if first in (93, 115, 116, 117, 118, 119, 120, 121, 122, 123, 124, 125, 126, 127, 128, 129, 130, 131):
                from production_motion import capture_preflight
                capture_preflight(args, adb, close, open_title, tap_id, settle, wait, stock, inventory,
                                  version=first)
            stage("BASELINE_ONLY_PASS")
            return
        close()
        adb("logcat","-c")
        need(install(args.apk,target)==uid,"Application UID changed")
        report["candidate"]=digest(args.apk)
        open_title()
        heard=adb("logcat","-d","-s","VesperScore:I")
        for _ in range(15):
            if "playing house-at-the-rainline.ogg" in heard:
                break
            time.sleep(.4)
            heard=adb("logcat","-d","-s","VesperScore:I")
        need("playing house-at-the-rainline.ogg" in heard,"No menu playback marker")
        checkpoint(f"v{target}-title",menu_playback=True)
        tap_id("awakening_enter")
        settle()
        wait("Equipment · Lark")
        need((position(1),stock())==(saved,inventory),"Update changed pose or inventory")
        checkpoint(f"v{target}-upgraded",hero="Lark",uid=uid,position=saved,inventory=inventory,presentation=presentation())
        list_worlds()
        need(verified_discovery_row(wait,active,saved_omen)==known,"Lost discoveries or changed prior affliction")
        checkpoint(f"v{target}-worlds",discovered=known)
        close()
        need(resume()==(saved,inventory),"Update failed to reopen after upgrade")
        wait("Equipment · Lark")
        if first>=7:
            for label in ("Jump","Guard","Ward","Hook","Mount","Interact","Auto select","Aim mode",
                          "Cycle profile","Smart Cursor","Target lock"):
                if label == "Interact" and first >= 29:
                    require_hand(wait("Interact",prefix=True))
                else:
                    wait(label)
            if first >= 9:
                tap("Pause")
                tap_setting("Combat effects")
                wait("Combat screen shake")
                for label in ("Off", "Light", "Full"):
                    wait(label)
                checkpoint(f"v{target}-effects")
                tap("Off")
                settle()
            if first >= 24:
                tap("Pause")
                tap_setting("Graphics & performance")
                wait("Aegis  ·  Power and scenery")
                tap_setting("Balanced")
                wait("✦  Balanced")
                tap_setting("Medium")
                wait("✦  Medium")
                checkpoint(f"v{target}-graphics",profile="Balanced",scenery="Medium")
                tap("Apply")
                settle()
            old_box=xy(wait("Use"))
            tap("Pause")
            tap_setting("Edit HUD layout")
            wait("Shrink selected control")
            checkpoint(f"v{target}-editor",original=old_box)
            tap("Shrink selected control")
            tap("Save")
            settle()
            resized=xy(wait("Use"))
            need(resized[2]-resized[0]<old_box[2]-old_box[0],"Attack control did not shrink")
            if first >= 29:
                profile=hud_style(wait,tap,tap_setting,checkpoint,prior_profile,
                                  version=target,upgraded=first>=30)
                settle()
                need(xy(wait("Use"))==resized and stock()==inventory,
                     "Changing HUD style changed control geometry or materials")
            before_aim=stock()
            if first>=14:
                def change_stance(armed):
                    key=wait("Target lock")
                    need(key.get("long-clickable")=="true","Weapon switch unavailable")
                    l,t,r,b=xy(key)
                    x,y=(l+r)//2,(t+b)//2
                    adb("shell","input","touchscreen","swipe",x,y,x,y,950,limit=20)
                    settle()
                    expected="true" if armed else "false"
                    need(wait("Target lock").get("selected")==expected,"Wrong weapon stance")
                    need(stock()==before_aim,"Weapon switch changed stock")
                change_stance(True)
                checkpoint(f"v{target}-drawn",armed=True,inventory=before_aim)
                change_stance(False)
            tap("Aim mode")
            x0,y0,x1,y1=xy(wait("Use"))
            cx,cy=(x0+x1)//2,(y0+y1)//2
            adb("shell","input","touchscreen","swipe",cx,cy,cx-(x1-x0),cy+(y1-y0)//2,1200,limit=20)
            time.sleep(.6)
            need(stock()==before_aim,"Aim Only consumed or mined a block")
            checkpoint(f"v{target}-aim-only",inventory=before_aim)
            tap("Aim mode")
        mine_behind(baseline,adb,wait,stock,radial=first>=7)
        more=stock()
        need(sum(more.values())>sum(inventory.values()),"No progress after upgrade")
        checkpoint(f"v{target}-play",inventory=more)
        close()
        need(resume()==(saved,more),"Further progress lost on cold reopen")
        wait("Equipment · Lark")
        checkpoint(f"v{target}-reopened",inventory=more,position=saved,hero="Lark")
        if first>=7:
            need(xy(wait("Use"))==resized,"Custom control bounds lost on cold reopen")
            checkpoint(f"v{target}-layout-return",control=resized)
            if first >= 29:
                hud_style(wait,tap,tap_setting,checkpoint,profile,version=target)
                settle()
                need(stock()==more,"Inventory changed during HUD inspection")
            if first >= 9:
                tap("Pause")
                tap_setting("Combat effects")
                need(wait("Off").get("checked") == "true", "Combat motion setting lost after reopen")
                checkpoint(f"v{target}-effects-return", shake="off")
                tap("Light")
                settle()
        # Exercise the same title path as a player who has just created a
        # new Hero. Never rebind the existing Hero to the test expedition.
        close()
        open_title()
        select_hero("Wren")
        create_continent(2,"Stillwater","Nightfall",sworn="Wren")
        oath_start=position(1),stock()
        checkpoint(f"v{target}-oath-entered",hero="Wren",position=oath_start[0],inventory=oath_start[1])
        close()
        need(resume()==oath_start,"Permanent Death slot did not survive a cold reopen")
        wait("Equipment · Wren")
        checkpoint(f"v{target}-oath-reopened",hero="Wren",position=oath_start[0],inventory=oath_start[1])
        list_worlds()
        world_style="Archipelago" if first>=17 else "Continental"
        verified_discovery_row(wait,f"World 2 · Stillwater · {world_style} · Nightfall · seed 142 · active",
                               "Convergence" if first>=25 else None)
        if first>=25:
            checkpoint(f"v{target}-convergence",seed=142,hero="Wren",affliction="Convergence")
        original="World 1 · Starfall · Continental · Nightfall · seed 142"
        wait(original,prefix=True)
        tap(original,prefix=True)
        settle()
        wait("Equipment · Lark")
        need((position(1),stock())==(saved,more),"Binding Wren affected Starfall")
        checkpoint(f"v{target}-original-return",hero="Lark",position=saved,inventory=more)
        if first>=17:
            tap("Pack")
            if first>=25:
                # The Chime is still silent. Follow the saved world’s own guidance,
                # then inspect the Codex without spending the preserved stock.
                tap_setting(journal_button(target))
                wait("Expedition Journal")
                wait("Around you" if target >= 115 else "Next step")
                wait("Field guide")
                checkpoint(f"v{target}-journal",hero="Lark")
                if first>=26:
                    # No Bestiary was opened on this clean install. The reader
                    # must learn how to record a sighting without being given one.
                    tap_setting("Discoveries")
                    tap_setting("Field album   ·   Wildlife")
                    wait("Close field album")
                    read_field(nodes,adb,"Spot an animal on Trail.",prefix=True)
                    checkpoint(f"v{target}-album",hero="Lark",species=0)
                    tap("Close field album")
                    wait("Field album   ·   Wildlife")
                tap("Back")
                wait(journal_button(target))
                if first==27:
                    inspect_hearth(adb,wait,tap,tap_setting,nodes,checkpoint,target)
                if first>=28:
                    inspect_house_plan(adb,wait,tap,tap_setting,nodes,checkpoint,target)
                if find(nodes(),"Craft") is None:
                    tap("More")
                tap("Craft")
                tap("Crafting Codex")
                wait("Craftable now")
                wait("All stations")
                checkpoint(f"v{target}-codex",hero="Lark")
                tap("Back")
                wait("Crafting Codex")
                if find(nodes(),"Pack") is None:
                    tap("More")
                tap("Pack")
                wait(journal_button(target))
            tap_setting("Field report")
            if first>=25:
                tap("Bestiary",prefix=True)
                wait("Close bestiary")
                checkpoint(f"v{target}-bestiary",hero="Lark")
                tap("Close bestiary")
            read_field(nodes,adb,"Wildlife nearby")
            read_field(nodes,adb,"Sky and shelter")
            terrain=read_field(nodes,adb,"Rebuilds",prefix=True).get("text","")
            need("parallel" in terrain and "Pans" in terrain,"Missing terrain reading "+terrain)
            checkpoint(f"v{target}-field-report",terrain=terrain)
            if first >= 18:
                read_field(nodes,adb,"Display and pacing")
                if first >= 21:
                    # The heading can be clipped into the last few pixels.
                    # Bring the explanation after the readings into view.
                    read_field(nodes,adb,"Each view counts",prefix=True)
                    measured=next((n.get("text","") for n in nodes()
                                   if "Thermal status" in n.get("text","")), "")
                    need(all(term in measured for term in ("Callbacks", "p95", "Terrain surveys")),
                         "Missing display callback readings "+measured)
                    checkpoint(f"v{target}-pacing",display=measured)
                    if first >= 23:
                        tap_setting("Show performance details")
                        totals=read_field(nodes,adb,"Latest  ·",prefix=True).get("text","")
                        need(all(item in totals for item in ("over 50 ms", "Peak heat", "Unchanged Vulkan counter",
                                                             "Heap now", "JVM", "Native")),
                             "Incomplete performance details "+totals)
                        if first >= 24:
                            need("Aegis  ·  Balanced" in totals and "Oracle  ·" in totals and
                                 "sampled steps" in totals, "Missing persisted AION readings "+totals)
                        checkpoint(f"v{target}-detail",history=totals)
                else:
                    checkpoint(f"v{target}-pacing")
        if target >= 111 and args.previous:
            from production_motion import exercise_motion
            exercise_motion(args, report, adb, wait, tap, tap_setting, stock, position, nodes, close,
                            open_title, select_hero, settle, resume, presentation,
                            lambda touch: mine_behind(baseline, touch, wait, stock, radial=True))
        stage("SIGNED_LAST_LANTERN_UPGRADE_PASS" if first==132 else "SIGNED_PASTERN_UPGRADE_PASS" if first==131 else "SIGNED_SHUTTLE_UPGRADE_PASS" if first==130 else "SIGNED_MARQUETRY_UPGRADE_PASS" if first==129 else "SIGNED_SILKSTEP_UPGRADE_PASS" if first==128 else "SIGNED_SPINDRIFT_UPGRADE_PASS" if first==127 else "SIGNED_GILLSONG_UPGRADE_PASS" if first==126 else "SIGNED_BUTTONWOOD_UPGRADE_PASS" if first==125 else "SIGNED_FOXGLOVE_UPGRADE_PASS" if first==124 else "SIGNED_GABLE_UPGRADE_PASS" if first==123 else "SIGNED_THIMBLEWICK_UPGRADE_PASS" if first==122 else "SIGNED_DIPTYCH_UPGRADE_PASS" if first==121 else "SIGNED_WINDFALL_UPGRADE_PASS" if first==120 else "SIGNED_HOMEWARD_UPGRADE_PASS" if first==119 else "SIGNED_HEDGEROW_UPGRADE_PASS" if first==118 else "SIGNED_SQUALL_UPGRADE_PASS" if first==117 else "SIGNED_SORREL_UPGRADE_PASS" if first==116 else "SIGNED_BOWER_UPGRADE_PASS" if first in (93, 115) else "SIGNED_WINGOVER_UPGRADE_PASS" if first==84 else "SIGNED_VELVETDEEP_UPGRADE_PASS" if first==72 else "SIGNED_HEELSTRIKE_UPGRADE_PASS" if first==62 else "SIGNED_LACEWING_UPGRADE_PASS" if first==53 else "SIGNED_WHALEFALL_UPGRADE_PASS" if first==50 else "SIGNED_ARCFALL_UPGRADE_PASS" if first==47 else "SIGNED_BRINEGLASS_UPGRADE_PASS" if first==46 else "SIGNED_KILNWING_UPGRADE_PASS" if first==45 else "SIGNED_SWOOP_UPGRADE_PASS" if first==44 else "SIGNED_NIGHTJAR_UPGRADE_PASS" if first==43 else "SIGNED_RELIQUARY_UPGRADE_PASS" if first==42 else "SIGNED_VELLUM_UPGRADE_PASS" if first==33 else "SIGNED_CROSSROADS_UPGRADE_PASS" if first==32 else "SIGNED_BEDROCK_UPGRADE_PASS" if first==31 else "SIGNED_WAYKEEPER_UPGRADE_PASS" if first==30 else "SIGNED_HORIZON_UPGRADE_PASS" if first==29 else "SIGNED_KINROOT_UPGRADE_PASS" if first==28 else "SIGNED_HEARTH_UPGRADE_PASS" if first==27 else "SIGNED_GLASSWAKE_UPGRADE_PASS" if first==26 else "SIGNED_TWINROOT_UPGRADE_PASS" if first==25 else "SIGNED_STARDRIFT_UPGRADE_PASS" if first==24 else "SIGNED_WATERSIGN_UPGRADE_PASS" if first==23 else "SIGNED_COUNTERMARK_UPGRADE_PASS" if first==22 else "SIGNED_RAINWARD_UPGRADE_PASS" if first==21 else "SIGNED_PATHLIGHT_UPGRADE_PASS" if first==20 else "SIGNED_SEEDKIN_UPGRADE_PASS" if first==19 else "SIGNED_DRYSTONE_UPGRADE_PASS" if first==18 else "SIGNED_STARWEAVE_UPGRADE_PASS" if first==17 else "SIGNED_KILNFALL_UPGRADE_PASS" if first==16 else "SIGNED_WAYFIRE_UPGRADE_PASS" if first==15 else "SIGNED_COUNTERLIGHT_UPGRADE_PASS" if first==14 else "SIGNED_SKYSTEP_UPGRADE_PASS" if first==13 else "SIGNED_MOONREACH_UPGRADE_PASS" if first==12 else "SIGNED_RAINFORGE_UPGRADE_PASS" if first==11 else "SIGNED_AFTERCURRENT_UPGRADE_PASS" if first==10 else "SIGNED_SPELLFLIGHT_UPGRADE_PASS" if first==9 else "SIGNED_PARALLAX_UPGRADE_PASS" if first==8 else "SIGNED_AURELIA_UPGRADE_PASS" if first==7 else "SIGNED_HEARTSTRIKE_UPGRADE_PASS" if first==6 else "SIGNED_RAINLINE_UPGRADE_PASS")

    def upgrade_overdrive():
        uid=install(old,4)
        open_title()
        select_hero()
        create_continent(1,"Starfall","Overdrive")
        mine_behind(baseline, adb, wait, stock)
        before=position(1)
        saved=move(2,before)
        inventory=stock()
        need(sum(inventory.values()) > 0, "Inventory empty before save")
        checkpoint("v4-hero-before",seed=142,start=before,position=saved,inventory=inventory,hero="Lark",uid=uid)
        close()
        need(resume()==(saved,inventory),"Overdrive save changed on baseline cold restart")
        wait("Equipment · Lark")
        checkpoint("v4-hero-reopened",position=saved,inventory=inventory)
        if not args.previous:
            stage("BASELINE_ONLY_PASS")
            return
        close()
        adb("logcat","-c")
        need(install(args.apk,5)==uid,"Application UID changed")
        report["candidate"]=digest(args.apk)
        need(resume()==(saved,inventory),"Overdrive pose or inventory changed during update")
        wait("Equipment · Lark")
        checkpoint("v5-hero-upgraded",hero="Lark",position=saved,inventory=inventory,uid=uid,
                   presentation=presentation())
        list_worlds()
        legacy="World 1 · Starfall · Continental · Overdrive · seed 142"
        wait(legacy+" · active",enabled=False)
        close()
        open_title()
        create_continent(2,"Wayfarer","Nightfall")
        arrival=position(1),stock()
        checkpoint("v5-unified",position=arrival[0],inventory=arrival[1],hero="Lark")
        close()
        need(resume()==arrival,"Unified world changed on cold restart")
        wait("Equipment · Lark")
        list_worlds()
        discovered=verified_discovery_row(wait,"World 2 · Wayfarer · Continental · Nightfall · seed 142 · active")
        wait(legacy)
        checkpoint("v5-both-worlds",discovered=discovered)
        tap(legacy)
        settle()
        wait("Equipment · Lark")
        need((position(1),stock())==(saved,inventory),"Visiting the new slot changed the previous world")
        checkpoint("v5-overdrive-return",position=saved,inventory=inventory,hero="Lark")
        stage("SIGNED_NIGHTFALL_UPGRADE_PASS")

    adb("shell","input","keyevent","KEYCODE_WAKEUP")
    adb("shell","wm","dismiss-keyguard")
    if baseline in (WAYFARER,RAINLINE,HEARTSTRIKE,AURELIA,PARALLAX,SPELLFLIGHT,AFTERCURRENT,RAINFORGE,MOONREACH,SKYSTEP,COUNTERLIGHT,WAYFIRE,KILNFALL,STARWEAVE,DRYSTONE,SEEDKIN,PATHLIGHT,RAINWARD,COUNTERMARK,WATERSIGN,STARDRIFT,TWINROOT,GLASSWAKE,HEARTH,KINROOT,HORIZON,WAYKEEPER,BEDROCK,CROSSROADS,VELLUM,RELIQUARY,NIGHTJAR,SWOOP,KILNWING,BRINEGLASS,ARCFALL,WHALEFALL,LACEWING,HEELSTRIKE,VELVETDEEP,WINGOVER,WAYSIDE,BOWER,SORREL,SQUALL,HEDGEROW,HOMEWARD,WINDFALL,DIPTYCH,THIMBLEWICK,GABLE,FOXGLOVE,BUTTONWOOD,GILLSONG,SPINDRIFT,SILKSTEP,MARQUETRY,SHUTTLE,PASTERN):
        return upgrade_nightfall()
    if baseline==OVERDRIVE:
        return upgrade_overdrive()
    uid = install(old,3)
    open_title()
    tap_id("awakening_choose")
    tap("World 1 · empty · create world")
    wait("Start World 1")
    tap("World seed, signed 64-bit integer")
    adb("shell","input","text","8")
    wait("8")
    tap("Create")
    wait("World 1 is ready")
    tap("Enter expedition")
    settle()
    mine_behind(baseline, adb, wait, stock)
    start = position(1)
    saved = move(2,start)
    inventory = stock()
    need(sum(inventory.values()) > 0, "Inventory empty before save")
    checkpoint("v3-world", seed=8, start=start, moved=saved, inventory=inventory, uid=uid)
    close()
    restored, items = resume()
    need(restored == saved and items == inventory, "Baseline save did not survive process exit")
    checkpoint("v3-reopened", position=restored, inventory=items)
    if not args.previous:
        stage("BASELINE_ONLY_PASS")
        return
    close()
    need(install(args.apk,4) == uid,"Application UID changed")
    report["candidate"] = digest(args.apk)
    restored, items = resume()
    need(restored == saved and items == inventory,"In-place update changed position or inventory")
    hero = wait("Equipment · ",prefix=True).get("content-desc")
    checkpoint("v4-upgraded",position=restored, inventory=items, hero=hero, uid=uid)
    moved = move(2,restored)
    final_items = stock()
    checkpoint("v4-gameplay",position=moved, inventory=final_items)
    close()
    again, items = resume()
    need(again == moved and items == final_items, "v4 save did not reopen intact")
    need(wait("Equipment · ",prefix=True).get("content-desc") == hero, "Hero changed")
    checkpoint("v4-reopened",position=again, inventory=items, hero=hero)
    tap("Survey")
    tap("Manage")
    wait("Session trailmarks")
    tap("Worlds")
    wait("Expeditions")
    rows = [n.get("text","") for n in nodes()]
    need(any("World 1" in x and "seed 8" in x and "active" in x for x in rows),
         f"World 1 seed 8 is not active: {rows}")
    checkpoint("v4-slot",seed=8)
    # Convergence predates named Heroes. Verify a newly assigned Hero in a
    # second world and retain the exact upgraded Classic world alongside it.
    close()
    open_title()
    select_hero()
    create_continent(2,"Starfall","Overdrive")
    spawn, initial = position(1), stock()
    checkpoint("v4-hero",hero="Lark",position=spawn,inventory=initial)
    close()
    resumed, owned = resume()
    wait("Equipment · Lark")
    need(resumed == spawn and owned == initial,"Hero world did not survive exit")
    checkpoint("v4-hero-restored",hero="Lark",position=resumed,inventory=owned,presentation=presentation())
    list_worlds()
    wait("World 2 · Starfall · Continental · Overdrive · seed 142 · active",enabled=False)
    wait("World 1 · Classic · seed 8")
    checkpoint("v4-both-worlds")
    stage("SIGNED_NIGHTFALL_UPGRADE_PASS")
