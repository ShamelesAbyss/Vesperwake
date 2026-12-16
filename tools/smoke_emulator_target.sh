#!/usr/bin/env bash
# Source this before any Settings, launcher, package, install, or viewport operation.
pin_disposable_emulator() {
  local serial actual kernel boot
  if [[ -n "${ANDROID_SERIAL:-}" ]]; then
    serial=$ANDROID_SERIAL
  elif ! serial=$(adb -e get-serialno | tr -d '\r'); then
    serial=
  fi
  if [[ ! "$serial" =~ ^emulator-[0-9]+$ ]] ||
     ! actual=$(adb -s "$serial" get-serialno | tr -d '\r') ||
     [[ "$actual" != "$serial" ]]; then
    echo 'A verified disposable Android emulator is required; no package data was cleared' >&2
    return 2
  fi
  # A matching transport name is not sufficient: check actual QEMU evidence read-only.
  kernel=$(adb -s "$serial" shell getprop ro.kernel.qemu | tr -d '\r') || kernel=
  if [[ "$kernel" != 1 ]]; then
    boot=$(adb -s "$serial" shell getprop ro.boot.qemu | tr -d '\r') || boot=
    if [[ "$boot" != 1 ]]; then
      echo 'A verified disposable Android emulator is required; no package data was cleared' >&2
      return 2
    fi
  fi
  # Child smoke scripts that use plain adb inherit the same verified serial.
  export ANDROID_SERIAL="$serial"
}
