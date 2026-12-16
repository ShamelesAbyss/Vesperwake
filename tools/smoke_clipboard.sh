#!/usr/bin/env bash
set -euo pipefail
ns=com.shamelessabyss.vesperwake
serial=$(adb -e get-serialno | tr -d '\r')
[[ "$serial" =~ ^emulator-[0-9]+$ ]]
mkdir -p evidence
# Last scenario on this emulator: Android's own clipboard overlay can intercept later touches.
timeout 110s adb -s "$serial" shell am instrument -w -r -e scenario clipboard -e geometry compact "$ns.test/$ns.GenesisSmoke" | tee evidence/clipboard-smoke.txt
grep -Fxq CLIPBOARD_SMOKE_PASS evidence/clipboard-smoke.txt
grep -Fq 'INSTRUMENTATION_CODE: -1' evidence/clipboard-smoke.txt
