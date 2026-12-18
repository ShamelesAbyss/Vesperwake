#!/usr/bin/env bash
set -euo pipefail
ns=com.shamelessabyss.vesperwake
pkg="$ns.preview.prisma"
# A disconnected emulator must fail diagnostics, not wait indefinitely for a
# replacement device. Instrumentation retains its explicit 200-second budget.
adb_command=$(command -v adb)
adb() { timeout --kill-after=5s 45s "$adb_command" "$@"; }
diagnostic_adb() { timeout --kill-after=2s 8s "$adb_command" "$@"; }
lane=${VESPER_PRISMA_LANE:-gameplay}
case "$lane" in gameplay|field-pack|optional-input|fold-resize) ;; *) echo 'Unknown PRISMA lane' >&2; exit 2 ;; esac
# Never clear/install into a physical or user-owned handset. This script is for
# a fresh, disposable hosted emulator and the explicitly isolated debug package.
[[ "${VESPER_DISPOSABLE_EMULATOR:-}" == 1 ]] || { echo 'Disposable emulator opt-in required' >&2; exit 1; }
[[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]] || { echo 'Not a qemu test emulator' >&2; exit 1; }
if [[ "$lane" == fold-resize && "${VESPER_TEST_GEOMETRY:-compact}" != compact ]]; then
  echo 'Display resize proof must start compact' >&2
  exit 2
fi
# A failed `pm path` and an absent package can both produce empty output. Require
# one completed, valid inventory before interpreting absence as install authority.
if ! package_inventory=$(adb shell pm list packages); then
  echo 'Package inventory failed; refusing to install or reset data' >&2; exit 1
fi
package_inventory=${package_inventory//$'\r'/}
[[ -n "$package_inventory" ]] || { echo 'Package inventory empty; refusing to install or reset data' >&2; exit 1; }
while IFS= read -r entry; do
  [[ "$entry" =~ ^package:[a-zA-Z0-9_.]+$ ]] || { echo 'Package inventory malformed; refusing to install or reset data' >&2; exit 1; }
done <<< "$package_inventory"
if grep -Fxq "package:$ns" <<< "$package_inventory"; then
  echo 'Standard package already exists; refusing to replace it' >&2; exit 1
fi
if grep -Fxq "package:$pkg" <<< "$package_inventory"; then
  echo 'Prisma package already exists; refusing to replace it' >&2; exit 1
fi
(cd evidence; sha256sum --strict -c SHA256SUMS.txt)
restore_viewport() { diagnostic_adb shell wm size reset || true; diagnostic_adb shell wm density reset || true; }
trap restore_viewport EXIT
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
case "${VESPER_TEST_GEOMETRY:-compact}" in
  compact)
    adb shell wm size 540x1200
    if [[ "$lane" == fold-resize ]]; then adb shell wm density 160; else adb shell wm density 210; fi
    ;;
  wide) adb shell wm size 1000x820; adb shell wm density 160 ;;
  *) echo 'Unknown layout' >&2; exit 1 ;;
esac
if [[ "$lane" == gameplay ]]; then
  adb shell am start -W -a android.settings.SETTINGS
  adb shell am force-stop com.android.launcher3
else
  # The isolated fixture launches its own task. Observe the geometry instead
  # of switching launcher/settings while Android remaps its first window.
  adb shell wm size > evidence/prisma-layout-size.txt
  adb shell wm density > evidence/prisma-layout-density.txt
fi
# The attached game itself changes display size and restores its original size.
# Set density before installing/launching so it cannot recreate the Activity.
if [[ "$lane" == fold-resize ]]; then
  adb install evidence/Vesperwake-debug.apk
  adb install -t evidence/Vesperwake-instrumentation.apk
  set +e
  timeout --kill-after=5s 180s "$adb_command" shell am instrument -w -r -e scenario eidolithFoldResize "$pkg.test/$ns.GenesisSmoke" 2>&1 | tee evidence/eidolith-fold-resize-instrumentation.txt
  status=${PIPESTATUS[0]}
  set -e
  diagnostic_adb logcat -b crash -d > evidence/eidolith-fold-resize-crash.txt || true
  diagnostic_adb shell wm size > evidence/eidolith-fold-resize-size-after.txt || true
  if [[ $status != 0 ]] ||
     ! grep -Fxq 'EIDOLITH_FOLD_RESIZE_PASS' < <(tr -d '\r' < evidence/eidolith-fold-resize-instrumentation.txt) ||
     ! grep -Fxq 'INSTRUMENTATION_CODE: -1' < <(tr -d '\r' < evidence/eidolith-fold-resize-instrumentation.txt) ||
     ! grep -Fxq 'Override size: 540x1200' < <(tr -d '\r' < evidence/eidolith-fold-resize-size-after.txt); then
    diagnostic_adb exec-out screencap -p > evidence/eidolith-fold-resize-failure.png || true
    echo 'Disposable Android resize proof failed; see instrumentation and display evidence' >&2
    exit 1
  fi
  printf 'EIDOLITH_ISOLATED_FOLD_RESIZE_PASS\n'
  exit 0
fi

# Optional Controls uses its own fresh debug preview. This prevents camera
# preference and world changes from contaminating gameplay or Field Pack proof.
if [[ "$lane" == optional-input ]]; then
  adb install evidence/Vesperwake-debug.apk
  adb install -t evidence/Vesperwake-instrumentation.apk
  set +e
  timeout --kill-after=5s 200s "$adb_command" shell am instrument -w -r -e scenario optionalInput -e geometry "${VESPER_TEST_GEOMETRY:-compact}" "$pkg.test/$ns.GenesisSmoke" 2>&1 | tee evidence/prisma-optional-input.txt
  status=${PIPESTATUS[0]}
  set -e
  diagnostic_adb logcat -b crash -d > evidence/prisma-optional-input-crash.txt || true
  if [[ $status != 0 ]] || ! grep -Fxq OPTIONAL_INPUT_SMOKE_PASS < <(tr -d '\r' < evidence/prisma-optional-input.txt) || ! grep -Fxq 'INSTRUMENTATION_CODE: -1' < <(tr -d '\r' < evidence/prisma-optional-input.txt); then
    diagnostic_adb exec-out run-as "$pkg" cat files/optional-input-failure.png > evidence/prisma-optional-input-failure.png || true
    exit 1
  fi
  for file_name in optional-camera-peek optional-pinch-zoom; do
    adb exec-out run-as "$pkg" cat "files/$file_name.png" > "evidence/$file_name.png"
    file "evidence/$file_name.png" | grep -Fq 'PNG image'
  done
  printf 'PRISMA_ISOLATED_OPTIONAL_INPUT_PASS\n'
  exit 0
fi

# Field Pack must still pass both compact and wide; start each on a fresh guest.
if [[ "$lane" == field-pack ]]; then
  adb install evidence/Vesperwake-debug.apk
  adb install -t evidence/Vesperwake-instrumentation.apk
  set +e
  timeout --kill-after=5s 200s "$adb_command" shell am instrument -w -r -e scenario fieldPack -e geometry "${VESPER_TEST_GEOMETRY:-compact}" "$pkg.test/$ns.GenesisSmoke" 2>&1 | tee evidence/prisma-field-pack-instrumentation.txt
  status=${PIPESTATUS[0]}
  set -e
  diagnostic_adb logcat -b crash -d > evidence/prisma-field-pack-crash.txt || true
  diagnostic_adb logcat -b all -d > evidence/prisma-field-pack-logcat.txt || true
  if [[ $status != 0 ]] || ! grep -Fxq FIELD_PACK_ANDROID_PASS < <(tr -d '\r' < evidence/prisma-field-pack-instrumentation.txt) || ! grep -Fxq 'INSTRUMENTATION_CODE: -1' < <(tr -d '\r' < evidence/prisma-field-pack-instrumentation.txt); then
    diagnostic_adb exec-out screencap -p > evidence/prisma-field-pack-failure.png || true
    echo 'Fresh native Field Pack gate failed; see instrumentation, crash and emulator logs' >&2
    exit 1
  fi
  for name in field-pack field-workshop; do
    adb exec-out run-as "$pkg" cat "files/genesis-$name.png" > "evidence/prisma-$name.png"
    file "evidence/prisma-$name.png" | grep -Fq 'PNG image'
  done
  printf 'PRISMA_ISOLATED_FIELD_PACK_PASS\n'
  exit 0
fi
adb install evidence/Standard-debug.apk
adb shell am start -W -n "$ns/$ns.MainActivity"
sleep 5
adb shell am start -W -a android.settings.SETTINGS
sleep 2
adb exec-out run-as "$ns" cat files/vesperwake-world-v1.bin > evidence/standard-before.bin
[[ -s evidence/standard-before.bin ]]
adb shell am force-stop "$ns"
adb install evidence/Vesperwake-debug.apk
adb install -t evidence/Vesperwake-instrumentation.apk
# Only this opted-in disposable emulator: record and set a comfortable test media volume.
adb shell media volume --stream 3 --get > evidence/emulator-media-volume-before.txt || true
adb shell media volume --stream 3 --set 8 > evidence/emulator-media-volume-set.txt || true
video_pid=''; audio_pid=''
finish_capture() {
  local recorders
  recorders=$(diagnostic_adb shell pidof screenrecord 2>/dev/null | tr -d '\r' || true)
  if [[ -n "$recorders" ]]; then diagnostic_adb shell kill -2 $recorders || true; fi
  if [[ -n "$video_pid" ]]; then wait "$video_pid" || true; video_pid=''; fi
  if [[ -n "$audio_pid" ]]; then kill -INT "$audio_pid" 2>/dev/null || true; wait "$audio_pid" || true; audio_pid=''; fi
}
cleanup() { finish_capture; restore_viewport; }
trap cleanup EXIT
timeout --kill-after=5s 135s "$adb_command" shell screenrecord --bit-rate 1500000 --time-limit 120 /sdcard/prisma-gameplay.mp4 > evidence/screenrecord.log 2>&1 &
video_pid=$!
if command -v ffmpeg >/dev/null && pactl list short sinks | grep -q vesperwake; then
  timeout --kill-after=5s 135s ffmpeg -nostdin -y -f pulse -i vesperwake.monitor -ac 2 -ar 44100 -t 120 evidence/emulator-output.wav > evidence/audio-capture.log 2>&1 &
  audio_pid=$!
fi
live_canvas_args=()
if [[ "${VESPER_EIDOLITH_LIVE_CANVAS:-0}" == 1 ]]; then live_canvas_args=(-e eidolithLiveCanvas true); fi
set +e
timeout --kill-after=5s 200s "$adb_command" shell am instrument -w -r -e scenario prisma -e geometry "${VESPER_TEST_GEOMETRY:-compact}" "${live_canvas_args[@]}" "$pkg.test/$ns.GenesisSmoke" | tee evidence/prisma-instrumentation.txt
status=${PIPESTATUS[0]}
set -e
finish_capture
adb pull /sdcard/prisma-gameplay.mp4 evidence/prisma-gameplay.mp4 || true
adb logcat -d > evidence/prisma-logcat.txt
adb shell dumpsys meminfo "$pkg" > evidence/prisma-memory.txt
adb shell dumpsys gfxinfo "$pkg" framestats > evidence/prisma-frame-stats.txt
adb shell dumpsys media.audio_flinger > evidence/prisma-audio-flinger.txt
adb shell dumpsys audio > evidence/prisma-audio-routing.txt
for shot in surface cave lamp two-thumb reopen; do
  adb exec-out run-as "$pkg" cat "files/prisma-$shot.png" > "evidence/prisma-$shot.png" || true
done
adb exec-out run-as "$pkg" cat files/prisma-runtime.txt > evidence/prisma-runtime.txt || true
adb exec-out run-as "$pkg" cat files/prisma-render-stress.json > evidence/prisma-render-stress.json || true
adb exec-out run-as "$pkg" cat files/prisma-admitted-audio.txt > evidence/prisma-admitted-audio.txt || true
for name in frame-stats memory audio-flinger; do
  adb exec-out run-as "$pkg" cat "files/prisma-live-$name.txt" > "evidence/prisma-live-$name.txt" || true
done
if [[ $status != 0 ]] || ! grep -q PRISMA_NATIVE_SMOKE_PASS evidence/prisma-instrumentation.txt || ! grep -q 'INSTRUMENTATION_CODE: -1' evidence/prisma-instrumentation.txt; then
  adb exec-out screencap -p > evidence/prisma-failure.png || true
  echo 'Prisma native gameplay check failed' >&2; exit 1
fi
adb exec-out run-as "$ns" cat files/vesperwake-world-v1.bin > evidence/standard-after.bin
cmp evidence/standard-before.bin evidence/standard-after.bin
printf 'Standard and Prisma installed together; standard save byte-identical.\n' > evidence/prisma-coexistence.txt
adb shell pm path "$ns" >> evidence/prisma-coexistence.txt
adb shell pm path "$pkg" >> evidence/prisma-coexistence.txt
adb exec-out run-as "$pkg" cat files/vesperwake-world-v1.bin > evidence/prisma-save.bin
if [[ "${VESPER_EIDOLITH_LIVE_CANVAS:-0}" == 1 ]]; then
  RUSTUP_TOOLCHAIN=1.100.1 bash tools/check_eidolith_live_canvas.sh \
    "$(adb -e get-serialno | tr -d '\r')" evidence/eidolith-live-canvas
fi
# The initial package guard and qemu opt-in above establish ownership of this
# disposable preview. Preserve its primary evidence before this separate fixture.
auxiliary_failures=0
for scenario in prismaSwitchback clipboard fieldActorsCanvas; do
  case "$scenario" in
    prismaSwitchback) label=switchback; marker=PRISMA_SWITCHBACK_NATIVE_SMOKE_PASS ;;
    clipboard) label=clipboard; marker=CLIPBOARD_SMOKE_PASS ;;
    fieldActorsCanvas) label=field-actors-canvas; marker=FIELD_ACTORS_CANVAS_PASS ;;
  esac
  prefix="evidence/prisma-$label"
  adb shell am force-stop "$pkg"
  adb shell pm clear "$pkg" | grep -q Success
  adb logcat -b crash -c
  adb shell pm list instrumentation > "$prefix-registration.txt"
  set +e
  timeout --kill-after=5s 200s "$adb_command" shell am instrument -w -r -e scenario "$scenario" -e geometry "${VESPER_TEST_GEOMETRY:-compact}" "$pkg.test/$ns.GenesisSmoke" | tee "$prefix-instrumentation.txt"
  native_status=${PIPESTATUS[0]}
  set -e
  adb logcat -b crash -d > "$prefix-crash.txt"
  adb logcat -b all -d > "$prefix-logcat.txt"
  if [[ $native_status != 0 ]] || ! grep -q "$marker" "$prefix-instrumentation.txt" || ! grep -q 'INSTRUMENTATION_CODE: -1' "$prefix-instrumentation.txt"; then
    adb exec-out screencap -p > "$prefix-failure.png" || true
    echo "$scenario failed; fresh crash buffer and lifecycle log retained" >&2
    auxiliary_failures=$((auxiliary_failures+1))
  elif [[ "$scenario" == prismaSwitchback ]]; then
    for name in canonical.bin mined.bin runtime.txt held.png reacquired.png; do
      adb exec-out run-as "$pkg" cat "files/prisma-switchback-$name" > "evidence/prisma-switchback-$name"
    done
  fi
done
adb exec-out run-as "$ns" cat files/vesperwake-world-v1.bin > evidence/standard-after-switchback.bin
cmp evidence/standard-before.bin evidence/standard-after-switchback.bin
python3 - <<'PY'
from pathlib import Path
import json, math, struct, wave
for name in ['surface','cave','lamp','two-thumb','reopen']:
    p=Path(f'evidence/prisma-{name}.png')
    assert p.stat().st_size>10000 and p.read_bytes()[:8]==b'\x89PNG\r\n\x1a\n'
p=Path('evidence/emulator-output.wav')
r={'method':'PulseAudio null-sink monitor of running Android emulator; not physical handset evidence', 'captured':False}
if p.is_file():
    try:
        with wave.open(str(p),'rb') as w:
            r.update(frames=w.getnframes(),rate=w.getframerate(),channels=w.getnchannels())
            data=w.readframes(w.getnframes())
            samples=struct.unpack('<'+'h'*(len(data)//2),data)
            r.update(captured=True,peak=max(map(abs,samples),default=0),
                     rms=math.sqrt(sum(x*x for x in samples)/max(1,len(samples))),
                     clipping_samples=sum(abs(x)>=32767 for x in samples))
            r['non_silent']=r['peak']>100
    except (wave.Error,EOFError) as e: r['error']=str(e)
Path('evidence/prisma-audio-capture.json').write_text(json.dumps(r,indent=2)+'\n')
print(json.dumps(r,indent=2))
PY
pactl list short sink-inputs > evidence/host-audio-inputs-after.txt || true
if grep -E 'am_anr.*com[.]shamelessabyss[.]vesperwake|FATAL EXCEPTION' evidence/prisma-logcat.txt; then
  echo 'Application crash/ANR in isolated emulator' >&2; exit 1
fi
[[ $auxiliary_failures == 0 ]] || { echo "$auxiliary_failures strict native follow-up gates failed" >&2; exit 1; }
printf 'PRISMA_ISOLATED_EMULATOR_PASS\n'
