#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Read-only: collect the opted-in Android proof from the disposable PRISMA preview.
set -euo pipefail
[[ $# == 2 ]] || { printf 'usage: %s emulator-N evidence-directory\n' "$0" >&2; exit 2; }
serial=$1
dest=$(realpath -m -- "$2")
[[ "$serial" =~ ^emulator-[0-9]+$ && "${VESPER_DISPOSABLE_EMULATOR:-}" == 1 ]]
[[ $(timeout 10s adb -s "$serial" shell getprop ro.kernel.qemu | tr -d '\r') == 1 ]]
pkg=com.shamelessabyss.vesperwake.preview.prisma
mkdir -p -- "$dest"
for phase in before after; do
  for ext in edl1 canvas txt; do
    timeout 15s adb -s "$serial" exec-out run-as "$pkg" cat "cache/eidolith-live-canvas/$phase.$ext" > "$dest/$phase.$ext"
  done
done
cd "$(dirname "$0")/.."
cargo run --offline --locked --quiet --manifest-path engine/eidolith/Cargo.toml \
  --example viewport_live_canvas_check -- "$dest"
