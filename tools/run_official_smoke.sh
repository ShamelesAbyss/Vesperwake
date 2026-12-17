#!/usr/bin/env bash
set -euo pipefail
serial=$(adb -e get-serialno | tr -d '\r')
[[ "$serial" =~ ^emulator-[0-9]+$ ]]
export ANDROID_SERIAL="$serial"
mkdir -p evidence
version=${1:-0.0.1}
options=()
captures=(signed-gameplay.png signed-restored-slot.png signed-runtime.json)
case "$version" in
  0.0.1) ;;
  0.0.2)
    [[ $# == 2 && -f "$2" ]]
    options=(--previous "$2")
    captures+=(signed-opening.png awakening-runtime.json)
    ;;
  *) exit 64 ;;
esac
if ! timeout 600s python3 tools/smoke_official_apk.py "signed/Vesperwake-v$version-android.apk" --serial "$serial" --out evidence \
    "${options[@]}" --source-commit "$GITHUB_SHA" --workflow-run "$GITHUB_RUN_ID" |
     tee evidence/official-smoke.log || ! grep -Fq SIGNED_ANDROID_SMOKE_PASS evidence/official-smoke.log; then
  adb -s "$serial" logcat -d -t 8000 > evidence/official-smoke-logcat.txt || true
  exit 1
fi
(cd evidence; sha256sum "${captures[@]}" > SHA256SUMS.txt)
