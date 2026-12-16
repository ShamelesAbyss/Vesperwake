#!/usr/bin/env bash
set -Eeuo pipefail
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
avd=vesper-pixel-fold
serial=emulator-5554
cfg="$ANDROID_AVD_HOME/$avd.avd/config.ini"
adb="$ANDROID_HOME/platform-tools/adb"
emulator="$ANDROID_HOME/emulator/emulator"
mkdir -p evidence/fold
pid=
capture_and_stop() {
  local rc=$?
  trap - EXIT
  set +e
  {
    printf 'fold-step-exit=%s\n' "$rc"
    timeout 5s "$adb" devices -l
    timeout 5s "$adb" -s "$serial" shell getprop sys.boot_completed
    timeout 5s "$adb" -s "$serial" shell cmd device_state state
  } > evidence/fold/boot-tail-state.txt 2>&1
  timeout 8s "$adb" -s "$serial" logcat -d -t 1500 > evidence/fold/emulator-logcat.txt 2>&1
  if [[ -n "$pid" ]]; then
    timeout 5s "$adb" -s "$serial" emu kill >/dev/null 2>&1
    kill "$pid" 2>/dev/null
    for _ in {1..10}; do
      kill -0 "$pid" 2>/dev/null || break
      sleep .2
    done
    if kill -0 "$pid" 2>/dev/null; then kill -KILL "$pid" 2>/dev/null; fi
    wait "$pid" 2>/dev/null
  fi
  exit "$rc"
}
trap capture_and_stop EXIT
{
  printf 'avd=%s\nANDROID_AVD_HOME=%s\n' "$avd" "$ANDROID_AVD_HOME"
  df -Pk "$ANDROID_AVD_HOME"
  "$emulator" -version
  "$adb" version
} > evidence/fold/direct-launch.txt 2>&1
"$emulator" -list-avds | tee evidence/fold/available-avds.txt
grep -Fxq "$avd" evidence/fold/available-avds.txt
grep -Eiq '^hw\.device\.name[[:space:]]*=[[:space:]]*(pixel_fold|Pixel Fold)$' "$cfg"
cp "$cfg" evidence/fold/launch-avd-config.txt
timeout 15s "$adb" start-server
connected=$(timeout 10s "$adb" devices)
if grep -Eq "^$serial[[:space:]]" <<< "$connected"; then
  echo 'Refusing to overwrite an existing emulator connection.' >&2
  exit 1
fi
"$emulator" -port 5554 -avd "$avd" -no-window -partition-size 2048 \
  -gpu swiftshader_indirect -noaudio -no-boot-anim -camera-back none -no-snapshot \
  > evidence/fold/emulator-boot.txt 2>&1 &
pid=$!
deadline=$((SECONDS + 360))
ready=false
while ((SECONDS < deadline)); do
  kill -0 "$pid" 2>/dev/null || { echo 'Verified Pixel Fold AVD exited before boot' >&2; exit 1; }
  boot=$(timeout 5s "$adb" -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || :)
  if [[ "$boot" == 1 ]] && timeout 5s "$adb" -s "$serial" shell pm path android | grep -q '^package:'; then
    ready=true
    break
  fi
  sleep 2
done
[[ "$ready" == true ]] || { echo 'Verified Pixel Fold AVD did not boot within 360s' >&2; exit 1; }
printf 'verified-pixel-fold-guest-boot-complete\n' | tee -a evidence/fold/direct-launch.txt
export ANDROID_SERIAL="$serial"
for key in window_animation_scale transition_animation_scale animator_duration_scale; do
  timeout 5s "$adb" -s "$serial" shell settings put global "$key" 0
done
bash tools/smoke_fold_console.sh
