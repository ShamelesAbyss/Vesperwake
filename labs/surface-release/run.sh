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
if ! timeout -k 2 35 adb shell am instrument -w -r -e isolatedApprovedCompactLayer true \
    "$p/com.shamelessabyss.vesperwake.eidolith.LayerReleaseInstrumentation" >"$raw" 2>&1; then
    echo EIDOLITH_APPROVED_COMPACT_LAYER: NONPASS_TRANSPORT_OR_TIMEOUT
    exit 1
fi
python3 -I - "$raw" <<'PY'
import pathlib,re,sys
out=pathlib.Path(sys.argv[1]).read_text(encoding="utf8",errors="replace")
mark=re.findall(r"^EIDOLITH_APPROVED_COMPACT_LAYER: ([A-Z0-9_]+)\r?$",out,re.M)
codes=re.findall(r"^INSTRUMENTATION_CODE: (-?\d+)\r?$",out,re.M)
allowed={
 'NONPASS_A0_COMPOSITE',
 'NONPASS_A1_COMPOSITE',
 'NONPASS_BACKGROUND_CONTROL',
 'NONPASS_B_COMPOSITE',
 'NONPASS_B_DURING_REPAINT',
 'NONPASS_B_RESTORED',
 'NONPASS_CAPABILITY',
 'NONPASS_CONSUMER_FENCE',
 'NONPASS_EARLY_CONSUMER_RELEASE',
 'NONPASS_FIXTURE_PIN',
 'NONPASS_FOREGROUND_CONTROL',
 'NONPASS_OPT_IN',
 'NONPASS_PANEL_ALIGNMENT',
 'NONPASS_PANEL_ROOT_ANCHOR',
 'NONPASS_PLATFORM_API',
 'NONPASS_PLATFORM_OR_TIMEOUT',
 'NONPASS_PRODUCER_FENCE',
 'NONPASS_RELEASE_ADMISSION',
 'NONPASS_ROOT_ATTACH',
 'NONPASS_ROOT_FOCUS_GEOMETRY',
 'NONPASS_SCOPE_CHANGED',
 'NONPASS_SINGLE_REUSE_ADMISSION',
 'NONPASS_SINGLE_REUSE_CONSUME',
 'NONPASS_SINGLE_REUSE_SEAL',
 'NONPASS_STAGE_ATOMIC_DRAW',
 'NONPASS_STAGE_BUFFER',
 'NONPASS_STALE_RELEASE',
 'NONPASS_UI_UNAVAILABLE',
 'PASS_APPROVED_COMPACT_LAYER_REUSE',
}
if len(mark)!=1 or mark[0] not in allowed or len(codes)!=1:
 print('EIDOLITH_APPROVED_COMPACT_LAYER: NONPASS_MALFORMED_RESULT')
 sys.exit(1)
print(f'EIDOLITH_APPROVED_COMPACT_LAYER: {mark[0]}')
prefix='EIDOLITH_APPROVED_PANEL_DIAGNOSTIC: '
lines=[l for l in out.splitlines() if l.startswith(prefix)]
if mark==['NONPASS_PANEL_ALIGNMENT']:
    shape=(r"samples=NONE alpha=NOT_TESTED pixels=NOT_TESTED"
           r"|samples=POLL ever=[0-3][0-9a-f]{3} always=[0-3][0-9a-f]{3} "
           r"last=[0-3][0-9a-f]{3} hints=000[0-9a-f] alpha=NOT_TESTED pixels=NOT_TESTED")
    if len(lines)!=1 or not re.fullmatch(shape,lines[0][len(prefix):]):
        print(prefix+'MALFORMED_OR_MISSING')
        sys.exit(1)
    print(lines[0])
elif lines:
    print(prefix+'UNEXPECTED_DIAGNOSTIC')
    sys.exit(1)
sys.exit(0 if mark==['PASS_APPROVED_COMPACT_LAYER_REUSE'] and codes==['-1'] else 1)
PY
