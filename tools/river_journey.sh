#!/usr/bin/env bash
# Run only in a disposable Android emulator. Uses the player package and a separate driver.
set -euo pipefail
app=com.shamelessabyss.vesperwake.qa.river
if [[ ${1:-} == horizon ]]; then app=com.shamelessabyss.vesperwake.qa.horizon; fi
ns=com.shamelessabyss.vesperwake
serial="$(adb get-serialno)"
[[ "$serial" =~ ^emulator-[0-9]+$ && "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
export ANDROID_SERIAL="$serial"
# Disposable AVD only. The one-time Android fullscreen tutorial owns touch
# input even when the field underneath it reports a live Vulkan frame.
adb shell settings put secure immersive_mode_confirmations confirmed
mkdir -p river-evidence
git log -1 --format='%H %T %P' >river-evidence/source.txt
if git rev-parse --verify --quiet 'HEAD^2^{tree}' >>river-evidence/source.txt; then echo 'PR head tree recorded'; fi
adb shell getprop ro.build.fingerprint >>river-evidence/source.txt
cd river-evidence
test -z "$(adb shell pm path "$app")"
current=../app/build/outputs/apk/debug/app-debug.apk
if [[ ${1:-} == upgrade ]]; then
  previous=../qa08/app/build/outputs/apk/debug/app-debug.apk
  sha256sum "$previous" "$current" >packages.sha256
  adb install "$previous"
else
  adb install "$current"
fi
adb install -t ../app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell wm dismiss-keyguard
# The slim ATD image omits both Settings and the stock launcher.
if [[ ${1:-} != displays ]]; then
  adb shell am start -W -a android.settings.SETTINGS
  adb shell am force-stop com.android.launcher3
fi
adb logcat -v threadtime -s AndroidRuntime:E WaterJourney:I HorizonView:I RiverStrip:I RiverOwners:I RiverAlloc:I Vulkan:E libc:F >guest.log &
logpid=$!
mode=${1:-35}
previous_animator_scale=
check_sightline() {
  [[ $mode == bells ]] || return 0
  python3 - <<'PY'
from pathlib import Path
root = Path("files/journey")
trace, = [t for t in root.glob("*.tsv") if "SIGHTLINE_DRAW_PASS " in t.read_text()]
events = [row.split("\t", 5)[-1] for row in trace.read_text().splitlines() if "\tnightfall\t" in row]
frames = [f"{trace.stem}-nightfall-sightline-{name}.png" for name in ("before", "open", "restored")]
if [e[6:] for e in events if e.startswith("image ")] != frames or any(not (root / f).is_file() for f in frames):
    raise ValueError("Missing ordered Sightline guest captures")
if [e.split()[1] for e in events if e.startswith("SIGHTLINE_VISIBLE ")] != ["slots=8", "slots=4", "slots=8"]:
    raise ValueError("Missing both standard and docked crown checks")
feed, = [t for t in root.glob("*.tsv") if "GILL_FEED_TOUCH_PASS " in t.read_text()]
rows = [row.split("\t", 5)[-1] for row in feed.read_text().splitlines() if "\tnightfall\t" in row]
frames = [f"{feed.stem}-nightfall-gills-{name}.png" for name in ("paid", "settled")]
expected = "GILL_FEED_TOUCH_PASS seed=142 receiver=-22,44 moss=3,2 lumen=1 axe=23 lamp=-18,43 saved=1 taps=1 pearls="
if (trace == feed or len(rows) != 8 or not rows[0].startswith("tap Feed 1 moss ") or rows[1] != "paid moss=2" or
        not rows[2].startswith("capture paid ticks=") or not rows[4].startswith("capture settled ticks=") or
        [rows[3], rows[5]] != ["image " + f for f in frames] or not rows[6].startswith("shoot x=") or
        rows[7] not in (expected + "visible", expected + "unobserved") or
        Path("winged.log").read_text().splitlines().count(rows[7]) != 1 or
        any(not (root / f).is_file() or not (root / f).stat().st_size for f in frames)):
    raise ValueError("Missing the paid shoot, settled view or matching single tap")
PY
}
finish() {
  local result=$? archive capture
  local -a pack=(run-as "$app" tar -cf - files)
  if [[ $mode == bells ]]; then
    # Expand only capture names inside the guest, including on failure.
    # Neither the nine slots nor their branch checkpoints leave Android.
    capture='set --; for f in files/create-*.png files/journey/*.png files/journey/*.json files/journey/*.tsv; do
      if [ -f "$f" ]; then set -- "$@" "$f"; fi
    done; [ "$#" -gt 0 ] && exec tar -cf - "$@"'
    pack=(run-as "$app" sh -c "'$capture'")
  fi
  trap - EXIT
  set +e
  if (( result != 0 )); then mode=failure; fi
  kill "$logpid" 2>/dev/null
  timeout 10s adb exec-out screencap -p >end.png
  timeout 8s adb shell dumpsys SurfaceFlinger --list >layers.txt
  timeout 8s adb shell dumpsys window windows >focus.txt
  timeout 8s adb shell dumpsys activity exit-info "$app" >exit-info.txt
  if [[ $previous_animator_scale == null ]]; then
    timeout 8s adb shell settings delete global animator_duration_scale
  elif [[ -n $previous_animator_scale ]]; then
    timeout 8s adb shell settings put global animator_duration_scale "$previous_animator_scale"
  fi
  archive=$(mktemp "${RUNNER_TEMP:-/tmp}/river.XXXXXXXX") || exit 1
  # shell v2 reports the remote exit code and keeps stderr out of the tar.
  # A short transfer must not silently turn a green run into missing evidence.
  for attempt in 1 2 3; do
    if timeout 45s adb shell -T "${pack[@]}" >"$archive" &&
      python3 ../tools/river_captures.py "$archive" "$mode" &&
      [[ $mode != bells || ( -s files/journey/undertow.tsv && -s files/journey/nightUndertow.json ) ]] &&
      check_sightline; then
      rm -f -- "$archive"
      exit "$result"
    fi
    sleep "$attempt"
  done
  rm -f -- "$archive"
  echo 'Missing or invalid River capture after three tries' >&2
  exit 1
}
trap finish EXIT
size() { adb shell wm size "$1"; adb shell wm density "$2"; sleep 3; }
step() {
  local name=$1 scenario=$2 expected=$3
  shift 3
  timeout 10s adb shell am force-stop "$app"
  local deadline=210
  if [[ $scenario == nightFishing || $scenario == nightCoast-* || $scenario == nightBells ]]; then deadline=320; fi
  if [[ $scenario == nightAscend* ]]; then deadline=640; fi
  if [[ $scenario == riverSoak || $scenario == riverControl ]]; then deadline=330; fi
  echo "River phase $scenario" >>phases.log
  timeout "$deadline" adb shell am instrument -w -r -e scenario "$scenario" "$@" "$app.test/$ns.GenesisSmoke" | tee "$name.log"
  grep -Fq "$expected" "$name.log"
  grep -Fq "INSTRUMENTATION_CODE: -1" "$name.log"
  if [[ $scenario == riverSlots || $scenario == riverSoak ]]; then
    mkdir "$name-frames"
    adb exec-out run-as "$app" tar -cf - files | tar -xf - -C "$name-frames" --wildcards 'files/switch-*'
  fi
}
enable_motion() {
  # CI disables Android animators by default. The game respects that
  # accessibility setting and intentionally skips the live gait and sail.
  # Enable only the animator clock on this disposable guest for this leg.
  previous_animator_scale=$(adb shell settings get global animator_duration_scale | tr -d '\r')
  [[ $previous_animator_scale == null || $previous_animator_scale =~ ^[0-9]+([.][0-9]+)?$ ]]
  adb shell settings put global animator_duration_scale 1
}
restore_motion() {
  if [[ $previous_animator_scale == null ]]; then
    adb shell settings delete global animator_duration_scale
  elif [[ -n $previous_animator_scale ]]; then
    adb shell settings put global animator_duration_scale "$previous_animator_scale"
  fi
  previous_animator_scale=
}
if [[ $mode == bloom || $mode == rot ]]; then
  # Bloom exercises the fitted reversal. Keep Rot on the default
  # reduced-motion path and preserve the guest setting on every exit.
  if [[ $mode == bloom ]]; then enable_motion; fi
  size 1040x850 160
  # Disposable emulator only. Capture encoder support varies by image.
  # Keep successful PNG witnesses mandatory even when MediaCodec is absent.
  timeout 98s adb shell screenrecord --size 832x680 --bit-rate 2400000 --time-limit 90 /sdcard/ascension.mp4 >record.log 2>&1 &
  recorder=$!
  step ascend "nightAscend-$mode" NIGHT_ROUTE_PASS
  step reopen "nightReopen-$mode" NIGHT_ROUTE_PASS
  if [[ $mode == bloom ]]; then
    grep -Fq 'HUSHBELL_JNI_PASS seed=1963716225 staff=28 entry=41 release=58 mask=1,2,3 focus=118,58 fan=3 rec=14 hp=100,99 reopen=1' ascend.log
    [[ $(grep -Fc 'FIELDNOTES_PASS worn=15 lesson=Snare steps=1,2,3 captions=3 closed=1 paused=1 gear=unchanged stock=unchanged' reopen.log) == 1 ]]
    [[ $(grep -Fc 'INK_FIELDNOTES_PASS worn=15 pattern=16 lessons=Heelstrike,Bellvault,Heelstrike steps=1,2,3 reset=1 snare=restored paused=1 gear=unchanged stock=unchanged' reopen.log) == 1 ]]
    grep -Eq 'BRIDLE_DRAW_PASS tick=[0-9]+ slot=(278|279|280|281) dismount=1 stock=unchanged' reopen.log
    grep -Fq 'BRIDLE_JNI_PASS seed=142 arena=98,7 stone=4,1,0 moss=3 warnings=3 counters=3 gate=3 poses=16 speed=155,110 jumps=35,29 dismount=1 cold=1' reopen.log
    grep -Fq 'COURSER_JNI_PASS seed=142 spear=1 wood=12,11 stone=1,0 warning=20 hp=40,17 recoil=10 sides=1010,-1010 swing=1030 poses=5 controls=9 clears=2 cold=2' reopen.log
  fi
  if wait "$recorder" && adb pull /sdcard/ascension.mp4 recording.tmp &&
      grep -aq moov recording.tmp && grep -aq mdat recording.tmp; then
    mv recording.tmp "ascension-$mode.mp4"
  else
    echo "Emulator video unavailable. Check the PNG sequence." >>record.log
  fi
  if [[ $mode == bloom ]]; then restore_motion; fi
  exit 0
fi
if [[ $mode == flight ]]; then
  enable_motion
  size 540x1200 216
  step ascent nightReliquary NIGHT_RELIQUARY_PASS
  grep -Fq 'CHN1_JNI_PASS seed=142 pendant=300,72 stage=1 variant=1 ore=0 reopen=1' ascent.log
  size 988x1024 216
  step reopen nightReliquaryReturn NIGHT_RELIQUARY_RETURN_PASS
  step roost nightNightjar NIGHTJAR_FLIGHT_PASS
  grep -Fq 'CLOUDBREAK_JNI_PASS seed=21 foot=-64,-16 ledge=-65,-20 cold=1' roost.log
  grep -Fq 'KESTREL_JNI_PASS seed=21 natural=west built=east cold=2 fold=2 redeploy=2' roost.log
  grep -Fq 'SWOOP_JNI_PASS seed=21 stone=1 timber=1 warning=7 recovery=9 replay=0 cold=2' roost.log
  grep -Fq 'KILNWING_JNI_PASS seed=21 lumen=1 stone=4 foot=37,-3 ledge=38,-6 cold=2' roost.log
  size 540x1200 216
  step wing nightNightjarReturn NIGHTJAR_RETURN_PASS
  grep -Fq 'SWOOP_REOPEN_PASS seed=21 spear=1 timber=23 glide=1 free_dive=0' wing.log
  size 988x1024 216
  step kiln nightKilnwing 'KILNWING_FLIGHT_PASS seed=21 ledge=38,-6 lumen=0 stone=0 slots_one_two_unchanged=1'
  grep -Eq 'KESTREL_DRAW_PASS seed=21 column=37 lift=31[6-9] sail=4[2-5]' kiln.log
  size 540x1200 216
  step kiln-return nightKilnwingReturn 'KILNWING_RETURN_PASS seed=21 ledge=38,-6 lumen=0 stone=0 slots_one_two_unchanged=1'
  exit 0
fi
if [[ $mode == bells ]]; then
  size 540x1200 216
  step ascent nightBells NIGHT_BELLS_PASS
  size 988x1024 216
  step reopen nightBellReturn NIGHT_BELLS_PASS
  enable_motion
  step orrery nightHollowSun 'SUN1_DRAW_PASS seed=142 crystal=28,53 lamp=30,52 stage=2 siblings=unchanged'
  # Timestamp the existing screenrecord on the Android elapsed clock.
  # Without procfs or an encoder the per-tick Vulkan trace stays mandatory.
  clock=$(adb shell cat /proc/uptime 2>/dev/null | awk 'NR==1 {print $1}' || true)
  timeout 53s adb shell screenrecord --size 736x768 --bit-rate 2600000 --time-limit 45 /sdcard/fletching.mp4 >record.log 2>&1 &
  recorder=$!
  step archer nightBow FLETCHING_DRAW_PASS
  grep -Fq 'SUNSHOT_JNI_PASS seed=142 crystal=28,53 arrows=6,5,4 locked=0 rebound=1 repeat=0 cold=2' archer.log
  grep -Fq 'FIELD_TIMING_JNI_PASS buffered=2,4,6 rejected=7 guard=65 hp=98,100' archer.log
  grep -Eq 'ARCFALL_DRAW_PASS seed=142 jump=[123] rise=8[456] fall=(8[89]|90) land=9[123] settled=1' archer.log
  grep -Eq 'BUCKLER_DRAW_PASS seed=142 (first=94 next=9[56]|first=95 next=96) idle=1' archer.log
  grep -Eq 'WINDRUN_DRAW_PASS seed=142 floor=2 west=1 walk=(1[89]|2[0-9]) sprint=(299|30[0-9]|310),(299|30[0-9]|310) ease=(1[89]|2[0-9]) stop=1[2-7] stock=unchanged' archer.log
  grep -Eq 'FLETCHING_DRAW_PASS seed=142 heroSlot=(6[6-9]|7[0-9]|8[0-3]) settled=1 siblings=unchanged' archer.log
  if wait "$recorder" && adb pull /sdcard/fletching.mp4 recording.tmp &&
     grep -aq moov recording.tmp && grep -aq mdat recording.tmp; then
    mv recording.tmp fletching.mp4
    if [[ $clock =~ ^[0-9]+([.][0-9]+)?$ ]] && command -v ffmpeg >/dev/null; then
      # Leave one second at both ends for encoder startup and presentation.
      read -r seek span < <(awk -v clock="$clock" '/ARCFALL_DRAW_PASS/ {
        for (i=1; i<=NF; i++) {
          if ($i ~ /^start_ms=/) a=substr($i,10)/1000
          if ($i ~ /^end_ms=/) b=substr($i,8)/1000
        }
        if (a>=clock && b>a) print (a-clock>1 ? a-clock-1 : 0), b-a+2
        exit
      }' archer.log) || true
      if [[ -n ${seek:-} && -n ${span:-} ]] &&
         timeout 12s ffmpeg -nostdin -v error -ss "$seek" -i fletching.mp4 -t "$span" -an \
           -c:v libx264 -preset veryfast -crf 15 -threads 2 -f mp4 arcfall.tmp >>record.log 2>&1 &&
         grep -aq avc1 arcfall.tmp && grep -aq mdat arcfall.tmp; then
        mv arcfall.tmp arcfall.mp4
      else
        echo 'Jump excerpt unavailable. Full recording retained.' >>record.log
      fi
    fi
  else
    echo "Guest recording unavailable. Check both Vulkan witnesses." >>record.log
  fi
  step fossil nightWhalefall 'WHL1_DRAW_PASS seed=142 skull=-10,44 lamp=-8,43 stage=2 siblings=unchanged'
  grep -Fq 'SPORELIGHT_JNI_PASS seed=142 bellcap=-19,44 lamp=-18,43 moss=2 lumen=1 chop=8 replay=0 restore=1' fossil.log
  grep -Fq 'VELVETDEEP_JNI_PASS seed=142 host=-19,44 lamps=-18,-20 span=6 sides=2 focus=20,30,40 jump=1 prune=1 regrow=1 cold=3 restore=1' fossil.log
  grep -Fq 'LOOMWOOD_JNI_PASS seed=142 host=-19,44 sides=2 window=7,16 kick=10 rise=5.310,2.352 held=0 early=0 late=0 third=0 dark=0 pruned=0 cold=4' fossil.log
  grep -Fq 'TALLOW_DRAW_PASS seed=142 floor=44' fossil.log
  grep -Fq 'LOWSTEP_DRAW_PASS seed=142 floor=44' fossil.log
  grep -Fq 'LOWSTEP_JNI_PASS seed=142 floor=44 crouch=2 spans=2 drop=40,42,44 held=1 timber=8 stale=0 cold=1' fossil.log
  grep -Fq 'CROSSCUT_JNI_PASS seed=142 knives=14 copper=2 sides=2 hits=2 hp=4 ordinary=16 recovery=6 stale=0 cold=1' fossil.log
  grep -Fq 'REPRISE_JNI_PASS seed=142 knives=14 sides=2 hp=4,0 window=6,12 late=13 aim=0,9,10 recovery=3,6 next=3' fossil.log
  grep -Fq 'SILKCUT_JNI_PASS seed=142 sword=13 reflect=58 window=5 riposte=90 recovery=9 hurt=2 stale=0 cold=1' fossil.log
  grep -Fq 'CROWNCUT_JNI_PASS seed=142 sword=13 sides=2 aim=85,-52 reflect=58,50 miss=80,-60 casts=1,2,1 riposte=90' fossil.log
  grep -Fq 'LACEWING_JNI_PASS seed=142 donor=-19,44 receiver=-22,44 lanes=2 lamps=2 blocked=2 moss=2 lumen=1 replay=0 restore=1' fossil.log
  grep -Fq 'WHALEFALL_JNI_PASS seed=142 skull=-10,44 lamp=-8,43' fossil.log
  step pan nightSiltbell 'SIL1_DRAW_PASS seed=38 bank=-131,1 stage=5 siblings=unchanged'
  grep -Fq 'FORD_JNI_PASS seed=38' pan.log
  grep -Fq 'UNDERTOW_JNI_PASS seed=38 floor=5 cuts=3,6 deep=32 west=14 east=14 poses=12 wake=4 land=3 restore=1' pan.log
  grep -Fq 'GLASSFIN_JNI_PASS seed=38 bank=-133,1 float=-132,0 early=2 late=3 moss=1 lumen=1 stale=0 cold=1' pan.log
  grep -Fq 'WELLRISE_JNI_PASS seed=38 lamp=-132,-3 ticks=50 rims=-134,-132 free=0 lumen=1,0 flint=3 cold=1' pan.log
  grep -Fq 'SILTBELL_JNI_PASS seed=38 bank=-131,1' pan.log
  # Keep the cave and the subsequent harvest in a single real-time take.
  timeout 63s adb shell screenrecord --size 736x768 --bit-rate 2700000 --time-limit 55 /sdcard/velvetdeep.mp4 >cave-record.log 2>&1 &
  recorder=$!
  step winged nightLacewing 'LACEWING_DRAW_PASS seed=142 hosts=-22,-19 lamp=-18,43 siblings=unchanged'
  grep -Fq 'VELVETDEEP_DRAW_PASS seed=142 host=-19,44 lamp=-18,43' winged.log
  grep -Fq 'MYCELITH_DRAW_PASS seed=142 host=-19,44 lamp=-18,43' winged.log
  grep -Fq 'MYCELITH_VISIBLE seed=142 cap=' winged.log
  grep -Fq 'SHEARLIGHT_HARVEST_PASS seed=142 receiver=-22,44 moss=1,3 lumen=0,1 axe=24,23' winged.log
  grep -Fq 'SIGHTLINE_DRAW_PASS seed=142 receiver=-22,44 slots=8,4,8 eye=clear restored=1' winged.log
  if wait "$recorder" && adb pull /sdcard/velvetdeep.mp4 cave.tmp &&
     grep -aq moov cave.tmp && grep -aq mdat cave.tmp; then
    mv cave.tmp velvetdeep.mp4
  else
    echo "No cave film. Consult the Vulkan capture series." >>cave-record.log
  fi
  step undertow nightUndertow 'UNDERTOW_DRAW_PASS seed=38 floor=5'
  grep -Eq 'UNDERTOW_DRAW_PASS seed=38 floor=5 jump=[123] rise=(26[6-9]|27[01]) fall=27[2-7] settled=1 siblings=unchanged' undertow.log
  step choir nightChorusglass 'CHR1_DRAW_PASS seed=142 iron=220,52 lamps=218,222 stage=3 siblings=unchanged'
  # Film the real control sequence on the same guest. The three frames,
  # native stock, HUD and draw records remain independently mandatory.
  timeout 73s adb shell screenrecord --size 736x768 --bit-rate 2700000 --time-limit 65 /sdcard/understory.mp4 >garden-record.log 2>&1 &
  recorder=$!
  step garden nightUnderstory 'UND1_DRAW_PASS seed=142 floor=42,17 lamp=44,16 cut=43,17 stone=12,13 lumen=1,0 siblings=unchanged'
  grep -Fq 'ENAMEL_DRAW_PASS seed=142 build=Lumen pick=Mine stone=12,13 choicesInJournal=0' garden.log
  if wait "$recorder" && adb pull /sdcard/understory.mp4 garden.tmp &&
     grep -aq moov garden.tmp && grep -aq mdat garden.tmp; then
    mv garden.tmp understory.mp4
  else
    echo "Garden capture unavailable. Check the three original frames." >>garden-record.log
  fi
  restore_motion
  exit 0
fi
if [[ $mode == aurora || $mode == salvage ]]; then
  size 540x1200 216
  step coast "nightCoast-$mode" NIGHT_COAST_PASS
  size 988x1024 216
  step reopen "nightCoastReturn-$mode" NIGHT_COAST_PASS
  exit 0
fi
if [[ $mode == supper ]]; then
  size 540x1200 216
  # A moving bite requires the animator clock. Reopen on the default
  # reduced-motion path, restoring the guest on failure via the EXIT trap.
  enable_motion
  step cast nightFishing NIGHT_FISH_PASS
  restore_motion
  size 988x1024 216
  step reopen nightFishReopen NIGHT_FISH_PASS
  step net nightBankwatch 'BANKWATCH_TOUCH_PASS seed=54 bank=46 home=42 flag=1 moss=1,0 lumen=0,1 siblings=unchanged'
  exit 0
fi
if [[ $mode == classic ]]; then
  size 988x1024 216
  # Record the actual held-thumb pan, including load time and any stalls.
  # Keep the primary save and pixel assertions independent of codec support.
  timeout 70s adb shell screenrecord --size 736x768 --bit-rate 2700000 --time-limit 60 /sdcard/longwatch.mp4 >record.log 2>&1 &
  recorder=$!
  for leg in fenwalk fenreturn; do
    step "$leg" waterJourney WATER_JOURNEY_PASS -e from "$leg" -e until "$leg" -e seed 237019
    adb exec-out run-as "$app" cat files/journey/backend.json >"$leg.json"
  done
  if wait "$recorder" && adb pull /sdcard/longwatch.mp4 recording.tmp &&
      grep -aq moov recording.tmp && grep -aq mdat recording.tmp; then
    mv recording.tmp longwatch.mp4
  else
    echo "No playable Classic recording. Keep the independent PNG witnesses." >>record.log
  fi
  step thumbs nightThumbs NIGHT_THUMBS_PASS
  grep -Fq 'RECURVE_JNI_PASS seed=142' thumbs.log
  grep -Fq 'OVERTONES_JNI_PASS seed=142 lamp=45,14 iron=46,15 sockets=3 chime=3 offset=-8 ordinary=1,0 tuned=1,1 replay=0 cold=4 fresh=1' thumbs.log
  grep -Fq 'VERDIGRIS_JNI_PASS seed=142 moss=37,16 lamp=45,14 iron=46,15 chime=0 offset=-8 yield=1,1 replay=0 cold=4' thumbs.log
  grep -Fq 'SQUALL_JNI_PASS seed=142 perch=42,-1 rain=1800 boss=4 call=1 withdraw=1 chime=0 stone=1 lumen=1 cold=1' thumbs.log
  grep -Fq 'HEDGEROW_JNI_PASS seed=13 firs=56,63 foot=59,4 bear=29 ward=12 nick=8 lunge=9 hp=100 cold=2' thumbs.log
  grep -Fq 'WINDFALL_JNI_PASS seed=-121 roots=205,207 seeds=0,1,0 moss=+2 cold=2' thumbs.log
  grep -Fq 'PIVOT_JNI_PASS seed=142' thumbs.log
  grep -Fq 'FOOTFALL_JNI_PASS seed=142 launch=10 turn=10 facing=held' thumbs.log
  grep -Fq 'DOWNSTEP_JNI_PASS seed=142 east=163,181 west=226 frames=2,4 support=172,190,235 jump=162,163 reverse=166 cold=165' thumbs.log
  grep -Fq 'SAILSTEP_JNI_PASS seed=142 sides=2 frames=7 peak=2.352 slow=0 vertical=0 reverse=0 stop=0 ledge=163 reopen=1' thumbs.log
  grep -Fq 'HIGHSTEP_JNI_PASS seed=142 east=203 west=113,122 frames=8,8 jump=125 cold=124 wall=38' thumbs.log
  grep -Fq 'SKIRL_JNI_PASS seed=142 arrow=6,5,4 dodge=64 crossing=2 window=7,8,9,10 vx64=1946,-1946 impact=2 recovery=11 flank=40 negatives=6 cold=2' thumbs.log
  grep -Fq 'FLETCHING_JNI_PASS seed=142 left=1 high=1 arrow=6,5 recovery=11,0 poses=6 replay=0 cold=1' thumbs.log
  grep -Fq 'HOLLOW_SUN_JNI_PASS seed=142 floor=28,53 lamp=30,52 cut=27,53 stone=7 lumen=1 refill=0 cold=3' thumbs.log
  grep -Fq 'SUNSHOT_JNI_PASS seed=142 crystal=28,53 arrows=6,5,4 locked=0 rebound=1 repeat=0 cold=2' thumbs.log
  grep -Fq 'BACKDRAW_JNI_PASS arrow=6,5,4 counter=90,70,0 impact=13 hp=100,100,98' thumbs.log
  grep -Fq 'GLASSREEF_JNI_PASS seed=142 lamp=39,14 shelf=43,15 copper=1 moss=2 refill=0 cold=4' thumbs.log
  grep -Fq 'HEELSTRIKE_JNI_PASS seed=142 strike=105 counter=50,0 hunters=2 contacts=0 recovery=20 wave=14 gaps=2 late_bolts=2 reopen=3' thumbs.log
  grep -Fq 'ANVIL_JNI_PASS seed=142 maul=16 stone=12,8,0 strike=105 east=1 west=1 recovery=20 gap=0 early=95 late=125 hp=100,98 reopen=2' thumbs.log
  grep -Fq 'BELLVAULT_JNI_PASS seed=142 maul=16 warning=24 steps=8,9 sides=1120,-1120 recovery=20 jump=382,282 last=19 expired=20 steer=1 cold=3' thumbs.log
  grep -Fq 'STORMGLASS_JNI_PASS seed=142 iron=3,2 arrows=6,4 bank=104,6 impact=105,107 hunter=106,5 age=9 flash=12 hp=40 contacts=0 sides=2 quads=14 cue=1 negatives=6 cold=2' thumbs.log
  grep -Fq 'CINDERCOMB_JNI_PASS seed=142 lamp=47,16 apron=45 stages=1,2,3,4 quads=24 iron=3,0 arrows=12,24,30 normal=6 stale=3 cap=spent cold=6' thumbs.log
  grep -Fq 'ECHOHOVER_JNI_PASS seed=142 lamps=40,44 plug=42,13 landing=17 ledges=44,40 cold=4' thumbs.log
  grep -Fq 'ZENITH_JNI_PASS seed=142 roof=40,10,41,10 ticks=22,15 slots=320..325 stone=15,16 lumen=1,2,1 lamp=40,12 cold=3' thumbs.log
  grep -Fq 'GOLDROOT_JNI_PASS seed=142 coins=60,50 lamps=40,44 beds=41,43 stages=1,2,3 strokes=8,22,1 earth=2,1 moss=0,1 offcenter=2 cold=6' thumbs.log
  grep -Fq 'THIMBLEWICK_JNI_PASS seed=142 beds=41,43 axe=1 seeds=1,1,2 earth=2,0 lumen=1 moss=1 standing=43,41 replay=0 cold=6' thumbs.log
  grep -Fq 'THIRD_BOWL_JNI_PASS seed=142 east=93 beds=41,43 hp=60 rest=75 stew=100 wood=11,10 moss=1,0 copper=50 stale=2 cold=2' thumbs.log
  grep -Fq 'BELFRY_JNI_PASS seed=142 lamps=40,44 lip=13 floor=17 lift=402 jump=282 exits=41,43 stone=22 lumen=1 cold=8' thumbs.log
  grep -Fq 'SOUNDING_JNI_PASS seed=142 plug=42,13 quarry=42,17 diagonal=41,43 ticks=15 poses=6 stone=11,12,13 cold=3' thumbs.log
  grep -Fq 'UNDERSTORY_JNI_PASS seed=142 floor=42,17 lamps=40,44 cuts=41,43 lit=8 dark=15 opposite=15 reclaim=22 cold=6' thumbs.log
  grep -Fq 'CHORUSGLASS_JNI_PASS seed=142 echo=42,13 iron=220,52 lamps=218,222 stages=1,2,3,4 first=2 refill=0 neighbor=1 polearm=15 exit=214 cold=4' thumbs.log
  grep -Fq 'WINGOVER_JNI_PASS seed=142 moonfir=211,6 hook=15 east=1215 west=-1247 hp=22 ticks=15 neutral=1 spent=1 cold=2' thumbs.log
  grep -Fq 'SNARE_JNI_PASS seed=142 hook=15 iron=2,0 strike=20 side=915,-947 pull64=105,26 hit=40,24 recovery=15 break=4 poses=5 links=21,18,0 flank_bolt=1 late_bolts=2 negatives=6 reopen=2' thumbs.log
  grep -Fq 'RAINPIN_JNI_PASS seed=142 windlass=26 sides=2 ammo=6,4,1,0 window=12,21 angle=15,85 speed=31,25.6 spread=0.02,0.10 recovery=18 cold=2' thumbs.log
  grep -Fq 'BUCKLER_JNI_PASS seed=142 worn=33 guard=24 rest=48,36 hit=65 hp=98,100,100 riposte=90,1,0 hurt=138' thumbs.log
  grep -Fq 'HIGHLINE_JNI_PASS seed=142 anchors=50,54 row=-3 paid=2 reel=2 payout=10 release=2 reopen=2 stale=0' thumbs.log
  grep -Fq 'SHORTHAFT_JNI_PASS seed=142 side=10,-10 hit=40,20 recovery=10 bolts=0,30,42 hp=100,98 reopen=1' thumbs.log
  grep -Fq 'SLIPWAKE_JNI_PASS seed=142 side=810,-810' thumbs.log
  grep -Fq 'LONGPOINT_JNI_PASS seed=142 counter=65,0 hits=1 patrol=2,1 recovery=10 replay=0 misses=5 priority=1 reopen=1' thumbs.log
  grep -Fq 'BOWER_JNI_PASS seed=541 boards=2 dx=-2,2 ivy=12,0,12 moss=1,0 copper=70 stale=2 reopen=1' thumbs.log
  grep -Fq 'GABLE_JNI_PASS seed=541 loft=3 step=69,-19 roof=67,-21 wings=1 cold=1 lamp=away' thumbs.log
  grep -Fq 'MINNOW_JNI_PASS seed=54 bank=46,6 plant=0,1 tick=421 moss=1,0 lumen=0,1 reopen=2' thumbs.log
  grep -Fq 'WAYSIDE_JNI_PASS seed=541 sites=84,89 lamps=2 remedies=97,98 reserve=2,1 chime=0 trophies=0' thumbs.log
  grep -Fq 'FREEHOLD_TOUCH_PASS seed=541 x=85 boss=7 stone=6 drawer=1 call=1 withdraw=1 chime=0' thumbs.log
  grep -Eq 'TRACES_TOUCH_PASS seed=541 chime=0 boss=7 stone=6 dx=([4-9]|[1-9][0-9]+)' thumbs.log
  grep -Fq 'TRACES_JNI_PASS seed=541 bearings=0,20,16 calls=7,8 retreat=2 chime=0' thumbs.log
  grep -Fq 'SHUTTLE_JNI_PASS seed=142 perch=41,2 actor=27 first=98,100 later=96,98 strength=15,1 stone=1 chime=0' thumbs.log
  grep -Fq 'POLLENVEIL_JNI_PASS seed=541 vine=89,-20 actor=27 open=18 low=30 late=18 shots=3 chime=0' thumbs.log
  grep -Fq 'FALSE_SCENT_JNI_PASS seed=541 vine=89,-20 paid=1 actor=27 warning=30 fire=47 leap=44 cold=98 still=98 live=100 chime=0' thumbs.log
  grep -Fq 'BUTTONWOOD_JNI_PASS seed=541 nest=88,-20 cut=89 early=0 trail=1 pick=1 dig=1 poses=6 replay=0 cold=4 chime=0' thumbs.log
  grep -Fq 'FREEHOLD_JNI_PASS seed=541 first=7,8 masks=64,128 retreat reopen' thumbs.log
  grep -Fq 'SALTWIND_JNI_PASS seed=29 bank=-288,6 moss=2,1,0 timber=0 axe=0 copper=0,25,50,10 lamp=1 cold=2' thumbs.log
  grep -Fq 'TIDEHAND_JNI_PASS seed=29 bank=-288,6 float=-287,6 bite=60 moss=1 lumen=1 walk=2 stale=0 cold=2' thumbs.log
  grep -Fq 'BRINEGLASS_JNI_PASS seed=51 bank=384,8 cast=919 late=1129 deep=1189 moss=1 lumen=2 copper=2 stale=0 cold=2' thumbs.log
  grep -Fq 'NIGHTJAR_JNI_PASS seed=21 held=1 glide=1 reopen=1 steer=west fold=1 landing=1' thumbs.log
  grep -Fq 'CLOUDBREAK_JNI_PASS seed=21 foot=-64,-16 ledge=-65,-20 cold=1' thumbs.log
  grep -Fq 'KESTREL_JNI_PASS seed=21 natural=west built=east cold=2 fold=2 redeploy=2' thumbs.log
  grep -Fq 'SWOOP_JNI_PASS seed=21 stone=1 timber=1 warning=7 recovery=9 replay=0 cold=2' thumbs.log
  grep -Fq 'KILNWING_JNI_PASS seed=21 lumen=1 stone=4 foot=37,-3 ledge=38,-6 cold=2' thumbs.log
  grep -Fq 'HORIZON_JNI_PASS seed=541 landing=' thumbs.log
  grep -Fq 'PLATFORM_JNI_PASS seed=541 debit=1 refund=1 captured=9' thumbs.log
  exit 0
fi
if [[ $mode == lodge ]]; then
  # First slot and same-seed sibling are both new C4. Slot 3 remains Classic.
  # Each leg force-stops, reopens and records its own verified manual save.
  size 988x1024 216
  step create riverLodge RIVER_CREATE_PASS -e geometry wide
  grep -Fq 'title-to-vulkan-overdrive-2047400137' create.log
  grep -Fq 'independent-overdrive-starts' create.log
  size 1040x850 160
  sibling() { adb exec-out run-as "$app" cat files/vesperwake-world-slot-2.bin | sha256sum; }
  sibling >untouched.sha256
  for leg in grove camp homecheck; do
    step "$leg" waterJourney WATER_JOURNEY_PASS -e from "$leg" -e until "$leg" -e seed 2047400137 -e terrain 4 -e campColumn 294
    adb exec-out run-as "$app" cat files/journey/backend.json >"$leg.json"
    sibling >"$leg.sha256"
    cmp untouched.sha256 "$leg.sha256"
  done
  exit 0
fi
if [[ $mode == pool ]]; then
  size 1040x850 160
  step pool basin WATERSHED_PASS -e geometry wide
  step cold basinCold WATERSHED_PASS -e geometry wide
  grep -Fq 'verified-qa-report-counter-changes' pool.log
  grep -Fq 'pool-mass-' cold.log
  grep -E 'RiverStrip.*light=[1-9].*nodes=[1-9]' guest.log >spring.log
  mode=watershed
  exit 0
fi
if [[ $mode == overdrive ]]; then
  size 1040x850 160
  step empty riverNoWindow RIVER_EMPTY_PASS
  step overdrive cosmo WATERSHED_PASS -e geometry wide
  step cold cosmoCold WATERSHED_PASS -e geometry wide
  grep -Fq 'overdrive-persisted-' cold.log
  grep -E 'RiverStrip.*v7 requests=.* reused=[1-9]' guest.log >strip.log
  grep -Eq 'classified=[1-9]' strip.log
  grep -Eq 'RiverOwners: .*strata-contacts [0-9]+ [1-9]' guest.log
  mode=watershed
  exit 0
fi
if [[ $mode == reeds ]]; then
  size 1040x850 160
  step reeds reedBanks WATERSHED_PASS -e geometry wide
  step cold reedCold WATERSHED_PASS -e geometry wide
  exit 0
fi
if [[ $mode == watershed || $mode == horizon ]]; then
  size 1040x850 160
  step watershed watershed WATERSHED_PASS -e geometry wide
  step cold watershedCold WATERSHED_PASS -e geometry wide
  if [[ $mode == horizon ]]; then
    grep -E 'HorizonView.*v1 frame=.* reused=[1-9]' guest.log >horizon.log
    mode=watershed
  fi
  exit 0
fi
if [[ ${1:-} == upgrade ]]; then
  # This new driver uses the old player for creation and normal inputs. It
  # cannot write any save. Require a real axe, harvest and sale before replace.
  size 1040x850 160
  adb shell dumpsys package "$app" | grep -F 'versionCode=30013 ' >prior-version.txt
  step create riverCreate RIVER_CREATE_PASS
  step prior-grove waterJourney WATER_JOURNEY_PASS -e fromBuild 30013 -e from grove -e until grove -e tree 5 -e seed 40101 -e terrain 2
  adb exec-out run-as "$app" cat files/journey/backend.json >prior.json
  adb shell am force-stop "$app"
  slots() {
    for n in 1 2 3; do
      adb exec-out run-as "$app" cat "files/vesperwake-world-slot-$n.bin" | sha256sum
    done
  }
  slots >prior.sha256
  test "$(sort -u prior.sha256 | wc -l)" -eq 3
  if grep -q '^e3b0c44298fc1c149afbf4c8996fb924' prior.sha256; then exit 1; fi
  adb install -r "$current"
  adb shell dumpsys package "$app" | grep -F 'versionCode=' >new-version.txt
  if cmp -s prior-version.txt new-version.txt; then exit 1; fi
  slots >retained.sha256
  cmp prior.sha256 retained.sha256
  step migrated riverSlots RIVER_SWITCH_PASS
  for leg in camp homecheck; do
    step "$leg" waterJourney WATER_JOURNEY_PASS -e from "$leg" -e until "$leg" -e seed 40101 -e terrain 2
    adb exec-out run-as "$app" cat files/journey/backend.json >"$leg.json"
  done
  slots >continued.sha256
  test "$(head -1 continued.sha256)" != "$(head -1 prior.sha256)"
  exit 0
fi
if [[ ${1:-} == outpost ]]; then
  # Held out from the original expedition routes. Here the forest and sand
  # lie west of home. Both the early quarry and the regulator lie east.
  size 1040x850 160
  step create riverOutpost RIVER_CREATE_PASS
  for leg in grove quarry regent wheel shaft recover returnhome; do
    step "$leg" waterJourney WATER_JOURNEY_PASS -e from "$leg" -e until "$leg" -e seed -71432969 -e tree -5 -e ore 6 -e span 10 -e column -7 -e terrain 2
    adb exec-out run-as "$app" cat files/journey/backend.json >"$leg.json"
  done
  exit 0
fi
size 540x1200 210
step create riverCreate RIVER_CREATE_PASS
step compact riverSlots RIVER_SWITCH_PASS
size 1040x850 160
step wide riverSlots RIVER_SWITCH_PASS
if [[ ${1:-} == displays || ${1:-} == full37 ]]; then
  size 541x1199 210
  if [[ ${1:-} == full37 ]]; then
    step odd riverSoak RIVER_SWITCH_PASS
    step empty riverNoWindow RIVER_EMPTY_PASS
    step reference riverReference RIVER_REFERENCE_PASS
    step controls riverControl RIVER_SWITCH_PASS
    for leg in grove camp homecheck; do
      step "$leg" waterJourney WATER_JOURNEY_PASS -e from "$leg" -e until "$leg" -e seed 40101 -e terrain 2 -e tree 5
      adb exec-out run-as "$app" cat files/journey/backend.json >"$leg.json"
    done
  else
    step odd riverSlots RIVER_SWITCH_PASS
  fi
  exit 0
fi
for leg in grove quarry regent wheel shaft recover returnhome relight bore bed compact-bed; do
  if [[ $leg == compact-bed ]]; then size 540x1200 210; fi
  # Record a real held pick. Keep all other legs on the runner default.
  if [[ $leg == quarry ]]; then
    enable_motion
    # Same 1040x850 wide surface, with a bounded guest encoder. The
    # mining, inventory and pose witnesses remain mandatory without a codec.
    timeout 66s adb shell screenrecord --size 832x680 --bit-rate 2400000 --time-limit 55 /sdcard/flint-quarry.mp4 >quarry-record.log 2>&1 &
    quarry_recorder=$!
  fi
  action=${leg#compact-}
  step "$leg" waterJourney WATER_JOURNEY_PASS -e from "$action" -e until "$action" -e column 8 -e seed 40101 -e tree 5 -e terrain 2 -e kit on -e bow on -e index on
  if [[ $leg == quarry ]]; then
    restore_motion
    grep -Fq 'FLINT_WORK_PASS seed=40101 ' quarry.log
    if wait "$quarry_recorder" && adb pull /sdcard/flint-quarry.mp4 quarry.tmp &&
        grep -aq moov quarry.tmp && grep -aq mdat quarry.tmp; then
      mv quarry.tmp flint-quarry.mp4
    else
      echo 'Guest recording unavailable. Review the transaction log and PNGs.' >>quarry-record.log
    fi
  fi
  adb exec-out run-as "$app" cat files/journey/backend.json >"$leg.json"
  adb exec-out run-as "$app" cat files/vesperwake-world-slot-1.bin | sha256sum >"$leg.sha256"
done
step return riverSlots RIVER_SWITCH_PASS

# Keep a second settlement on the same seed. Compare the original before
# returning so a write to the wrong world cannot get hidden by reactivation.
step cabin-switch riverCabin RIVER_SWITCH_PASS
first=$(adb exec-out run-as "$app" cat files/vesperwake-world-slot-1.bin | sha256sum)
for leg in grove camp homecheck; do
  step "second-$leg" waterJourney WATER_JOURNEY_PASS -e from "$leg" -e until "$leg" -e slot 2 -e tree 5 -e seed 40101 -e terrain 2
  test "$first" = "$(adb exec-out run-as "$app" cat files/vesperwake-world-slot-1.bin | sha256sum)"
done
step back riverBack RIVER_SWITCH_PASS
size 1040x850 160
for leg in echo tongue; do
  step "$leg" waterJourney WATER_JOURNEY_PASS -e from "$leg" -e until "$leg" -e seed 40101 -e terrain 2 -e column -12
  adb exec-out run-as "$app" cat files/journey/backend.json >"$leg.json"
done
