#!/usr/bin/env bash
set -euo pipefail
serial=$(adb -e get-serialno | tr -d '\r')
[[ "$serial" =~ ^emulator-[0-9]+$ ]]
A=(adb -s "$serial")
pkg=com.shamelessabyss.vesperwake
mkdir -p evidence/fold
state(){ "${A[@]}" shell cmd device_state state | tr -d '\r' | sed -n '/[Cc]ommitted state:/p'; }
console(){ local result; result=$("${A[@]}" emu "$1" | tr -d '\r'); printf '%s\n' "$result"; grep -Fxq OK <<<"$result"; }
cleanup(){
    "${A[@]}" exec-out screencap -p > evidence/fold/final-screen.png || true
    "${A[@]}" logcat -d -t 1200 > evidence/fold/final-logcat.txt || true
    "${A[@]}" emu unfold >/dev/null 2>&1 || true
}
trap cleanup EXIT
"${A[@]}" emu avd name | tee evidence/fold/avd.txt
"${A[@]}" shell cmd device_state print-states | tr -d '\r' | tee evidence/fold/supported.txt
[[ $(grep -ci 'name=' evidence/fold/supported.txt) -ge 2 ]] || { echo 'NOT_EXERCISED: guest did not advertise fold states'; exit 77; }
console unfold | tee evidence/fold/unfold-initial.txt
[[ -n "$(state)" ]] || { echo 'NOT_EXERCISED: no committed guest state'; exit 77; }
"${A[@]}" install -r evidence/Vesperwake-debug.apk
"${A[@]}" install -r -t evidence/Vesperwake-instrumentation.apk
"${A[@]}" shell input keyevent KEYCODE_WAKEUP
"${A[@]}" shell wm dismiss-keyguard
"${A[@]}" shell am start -W -a android.settings.SETTINGS
"${A[@]}" shell am force-stop com.android.launcher3
bounded(){ local text=$1; for _ in {1..160}; do grep -Fq "$text" evidence/fold/instrumentation.txt && return 0; if ! kill -0 "$job" 2>/dev/null;then return 1;fi;sleep .25;done;return 1; }
changed(){ local previous=$1 actual;for _ in {1..60};do actual=$(state);if [[ -n "$actual" && "$actual" != "$previous" ]];then printf '%s\n' "$actual";return 0;fi;sleep .25;done;return 1; }
timeout 230s "${A[@]}" shell am instrument -w -r -e scenario fold -e geometry fold "$pkg.test/$pkg.GenesisSmoke" > evidence/fold/instrumentation.txt 2>&1 & job=$!
trap 'kill "$job" 2>/dev/null || true; cleanup' EXIT
bounded 'stage=fold-ready-open-state'
initial=$(state); echo "$initial" > evidence/fold/open-state.txt
console fold | tee evidence/fold/fold-console.txt
folded=$(changed "$initial");printf '%s\n' "$folded" > evidence/fold/fold-state.txt
"${A[@]}" shell input keyevent KEYCODE_WAKEUP
bounded 'stage=fold-app-geometry-changed'
console unfold | tee evidence/fold/unfold-console.txt
opened=$(changed "$folded");printf '%s\n' "$opened" > evidence/fold/reopened-state.txt
[[ "$opened" == "$initial" ]]
"${A[@]}" shell input keyevent KEYCODE_WAKEUP
bounded 'stage=fold-app-world-retained'
wait "$job"
grep -Fq 'FOLD_SMOKE_PASS' evidence/fold/instrumentation.txt
grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/fold/instrumentation.txt
for view in unfolded folded reopened; do
  "${A[@]}" exec-out run-as "$pkg" cat "files/fold-$view.png" > "evidence/fold/$view.png"
  file "evidence/fold/$view.png" | grep -q 'PNG image'
done
