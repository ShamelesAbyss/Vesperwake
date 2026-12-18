#!/usr/bin/env bash
set -euo pipefail
p=com.shamelessabyss.eidolith.syntheticlayer
apk="$1"
test -f "$apk"
[[ $(adb devices | awk 'NR>1 && $2=="device" {print $1}') =~ ^emulator-[0-9]+$ ]]
[[ $(adb shell getprop ro.build.version.sdk | tr -d '\r') == 35 ]]
[[ $(adb shell getprop ro.hardware | tr -d '\r') == ranchu ]]
raw=$(mktemp "$RUNNER_TEMP/layer-am.XXXXXXXX")
trap 'rm -f "$raw"; adb uninstall "$p" >/dev/null 2>&1 || true' EXIT
timeout -k 2 20 adb install "$apk" >/dev/null 2>&1 || { echo ISOLATED_APK_INSTALL_NONPASS; exit 1; }
if ! timeout -k 2 35 adb shell am instrument -w -r -e isolatedSyntheticLayerRelease true \
    "$p/com.shamelessabyss.vesperwake.eidolith.LayerReleaseInstrumentation" >"$raw" 2>&1; then
    echo EIDOLITH_SYNTHETIC_LAYER_RELEASE: NONPASS_TRANSPORT_OR_TIMEOUT
    exit 1
fi
python3 -I - "$raw" <<'PY'
import pathlib,re,sys
out=pathlib.Path(sys.argv[1]).read_text(encoding="utf8",errors="replace")
mark=re.findall(r"^EIDOLITH_SYNTHETIC_LAYER_RELEASE: ([A-Z0-9_]+)\r?$",out,re.M)
codes=re.findall(r"^INSTRUMENTATION_CODE: (-?\d+)\r?$",out,re.M)
allowed={
 'ISOLATED_EMULATOR_REQUIRED','ISOLATED_EXPLICIT_OPT_IN_REQUIRED','CAPABILITY_FIXTURE_REQUIRES_API34',
 'NONPASS_PLATFORM_OR_TIMEOUT','NONPASS_PLATFORM_API','NONPASS_MAIN_UNAVAILABLE',
 'NONPASS_IMMUTABLE_PRODUCER_FENCE','NONPASS_TARGET','NONPASS_SYNTHETIC_WINDOW_FOCUS',
 'NONPASS_GEOMETRY','NONPASS_CLEAN_BASELINE','NONPASS_NO_LAYER_PARENT','NONPASS_RELEASE_ADMISSION',
 'NONPASS_FOCUS_LOST','NONPASS_TRANSACTION_STAGE','NONPASS_FIRST_NOT_VISIBLE',
 'NONPASS_FIRST_RELEASED_BEFORE_REPLACEMENT','NONPASS_SECOND_NOT_VISIBLE',
 'NONPASS_EXACT_FIRST_FENCE_UNPROVED', 'NONPASS_SECOND_VISIBILITY_LOST',
 'NONPASS_REUSE_AUTHORIZATION', 'NONPASS_REUSE_PRODUCER_SEAL', 'NONPASS_SECOND_CHANGED_DURING_REPAINT',
 'NONPASS_REUSE_ALREADY_CONSUMED', 'NONPASS_STALE_FIRST_TICKET', 'NONPASS_FIRST_PRIME_NOT_VISIBLE',
 'PASS_EXACT_ONE_LAYER_REUSE',
}
if len(mark)!=1 or mark[0] not in allowed or len(codes)!=1:
 print('EIDOLITH_SYNTHETIC_LAYER_RELEASE: NONPASS_MALFORMED_RESULT')
 sys.exit(1)
print(f'EIDOLITH_SYNTHETIC_LAYER_RELEASE: {mark[0]}')
sys.exit(0 if mark==['PASS_EXACT_ONE_LAYER_REUSE'] and codes==['-1'] else 1)
PY
