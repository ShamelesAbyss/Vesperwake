#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Bounded passive evidence only. Call from the authenticated disposable QEMU driver.
set -euo pipefail
[[ $# == 2 && "$1" =~ ^emulator-[0-9]+$ ]]
serial="$1"
out="$2"
here="$(cd "$(dirname "$0")" && pwd)"
adb_cmd=(adb -s "$serial")
# Repeat fail-closed admission; never attach/query another emulator or a physical serial.
qemu=$("${adb_cmd[@]}" shell getprop ro.kernel.qemu | tr -d '\r')
boot_qemu=$("${adb_cmd[@]}" shell getprop ro.boot.qemu | tr -d '\r')
abi=$("${adb_cmd[@]}" shell getprop ro.product.cpu.abi | tr -d '\r')
[[ "$qemu" == 1 || "$boot_qemu" == 1 ]]
[[ "$abi" == x86_64 ]]
# If a remote transport unexpectedly emits anything besides the single fixed
# category, convert it to UNAVAILABLE and never write the unexpected bytes.
SECONDS=0
n=0
printf 'elapsed_s\twindow_owner_category\n' > "$out"
while (( SECONDS < 70 && n < 70 )); do
    observed=$(timeout 2 "${adb_cmd[@]}" shell sh < "$here/window_owner_category.device.sh" 2>/dev/null | tr -d '\r') || observed=UNAVAILABLE
    case "$observed" in
        NONE|OWNER_LAUNCHER|OWNER_FIELD|OWNER_OTHER|SYSTEM_UI|PERMISSION_CONTROLLER|SYSTEM_LAUNCHER|ANDROID_SYSTEM|UNKNOWN|AMBIGUOUS|UNAVAILABLE) ;;
        *) observed=UNAVAILABLE ;;
    esac
    printf '%s\t%s\n' "$SECONDS" "$observed" >> "$out"
    n=$((n + 1))
    sleep 1
done
