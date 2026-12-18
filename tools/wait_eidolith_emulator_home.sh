#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Sourced only by the disposable emulator lab. Never admits renderer evidence.
eidolith_emulator_focus_snapshot() {
  local serial=$1 prefix=$2
  [[ ${GITHUB_ACTIONS:-} == true && ${VESPER_DISPOSABLE_EMULATOR:-} == 1 ]] || return 0
  timeout 4s adb -s "$serial" shell dumpsys window displays | tr -d '\r' > "$prefix-window-displays.txt" || true
  timeout 4s adb -s "$serial" shell dumpsys window policy | tr -d '\r' > "$prefix-window-policy.txt" || true
  timeout 4s adb -s "$serial" shell dumpsys activity activities | tr -d '\r' > "$prefix-activities.txt" || true
}

eidolith_wait_emulator_home() {
  local serial=$1 dir=$2 deadline sample stable=0
  [[ "$serial" =~ ^emulator-[0-9]+$ ]] || return 2
  [[ $(timeout 4s adb -s "$serial" shell getprop ro.kernel.qemu | tr -d '\r') == 1 ||
     $(timeout 4s adb -s "$serial" shell getprop ro.boot.qemu | tr -d '\r') == 1 ]] || return 2
  [[ $(timeout 4s adb -s "$serial" shell am get-current-user | tr -d '\r') == 0 ]] || return 2
  mkdir -p -- "$dir" || return 2

  # Exactly one idempotent wake/unlock preparation; never synthesize clicks,
  # suppress system dialogs, or launch alternative HOME packages.
  if [[ ${EIDOLITH_EMULATOR_HOME_READ_ONLY:-} != 1 && ${GITHUB_ACTIONS:-} == true && ${VESPER_DISPOSABLE_EMULATOR:-} == 1 ]]; then
    timeout 4s adb -s "$serial" shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1 || true
    timeout 4s adb -s "$serial" shell wm dismiss-keyguard >/dev/null 2>&1 || true
  fi

  deadline=$((SECONDS + 35))
  while ((SECONDS < deadline)); do
    # SDK Setup may temporarily resolve as HOME before stock Launcher draws.
    if timeout 3s adb -s "$serial" shell cmd package resolve-activity --brief --user 0 \
         -a android.intent.action.MAIN -c android.intent.category.HOME | tr -d '\r' > "$dir/home.txt" &&
       ((SECONDS < deadline)) &&
       timeout 3s adb -s "$serial" shell dumpsys power | tr -d '\r' > "$dir/power.txt" &&
       ((SECONDS < deadline)) &&
       timeout 3s adb -s "$serial" shell dumpsys window displays | tr -d '\r' > "$dir/windows.txt" &&
       ((SECONDS < deadline)) &&
       python3 tools/check_eidolith_home_focus.py "$dir/home.txt" "$dir/power.txt" "$dir/windows.txt"; then
      stable=$((stable + 1))
      if ((stable == 2)); then
        for sample in home power windows; do
          cp -- "$dir/$sample.txt" "$dir/accepted-$sample.txt" || return 2
        done
        printf 'EIDOLITH_EMULATOR_HOME_READY: two consecutive awake, resolved HOME focus samples (not rendering evidence)\n'
        return 0
      fi
    else
      stable=0
    fi
    ((SECONDS < deadline)) && sleep 1
  done
  return 1
}
