#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Independent fingerprint readback of the four rendered replay assets only.
set -euo pipefail
[[ $# == 2 && ( "$1" == --staged || "$1" == --lab-apk ) ]] || {
  echo "usage: $0 --staged EIDOLITH-WIDE-DIR | --lab-apk DEBUG-LAB.apk" >&2
  exit 2
}
mode=$1
source=$(realpath -- "$2")
prefix=assets/eidolith-wide/
if [[ "$mode" == --lab-apk ]]; then
  entries=$(unzip -Z1 "$source")
else
  [[ -d "$source" ]]
fi
while read -r hash bytes name; do
  if [[ "$mode" == --lab-apk ]]; then
    path=$prefix$name
    count=$(grep -Fxc -- "$path" <<<"$entries" || true)
    [[ "$count" == 1 ]] || { echo "$name: expected exactly one ZIP member, got $count" >&2; exit 1; }
    value=$(unzip -p "$source" "$path" | head -c "$((bytes + 1))" | sha256sum)
  else
    [[ -f "$source/$name" && ! -L "$source/$name" ]]
    value=$(head -c "$((bytes + 1))" "$source/$name" | sha256sum)
  fi
  [[ "${value%% *}" == "$hash" ]] || { echo "$name: capture fingerprint mismatch" >&2; exit 1; }
  printf '%s  %s\n' "$hash" "$name"
done <<'MANIFEST'
fd684ef1238d67f345c19cf1586f7681485bf8bc18b552ca8526abd3d1bbaf7b 4952 live-0.words
79c3826cf473ab70d75ccb4c4f249c297f541597fa666ddaedcefdc2f22dc5e0 40004 live-0.rgba
30165e519fcb011f6b09bf7fb8d197f3477aee6ba3c7b958f4104589c00be018 4952 live-1.words
3264d7417399d8cd50722c6d9753f4cbc8a186ad10817a5982b7f910a01a7924 40004 live-1.rgba
MANIFEST
printf 'EIDOLITH_CAPTURE_CAPSULE_BYTES_PASS (%s; not runtime evidence)\n' "$mode"
