#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
[[ ${RUNNER_ENVIRONMENT:-} == github-hosted && ${GITHUB_ACTIONS:-} == true &&
   ${VESPER_DISPOSABLE_EMULATOR:-} == 1 && ${GITHUB_EVENT_NAME:-} == push &&
   ${GITHUB_REPOSITORY:-} == ShamelesAbyss/Vesperwake &&
   ${GITHUB_REF:-} == refs/heads/engine/eidolith-candidate-consent-qa ]] || exit 2
: "${RUNNER_TEMP:?}" "${ANDROID_HOME:?}" "${EID_CANDIDATE_EXACT:?}"
[[ "$EID_CANDIDATE_EXACT" == 3a9fe01e548b19e93461b7e64b77a9c801b55f5c &&
   "${EID_CANDIDATE_TREE:-}" == fda1c13c1424dc052291731c410d31d6cad56760 ]] || exit 2
source tools/smoke_emulator_target.sh
adb() { command timeout --kill-after=2s 8s adb "$@"; }
pin_disposable_emulator
unset -f adb
device() { local limit=$1; shift; timeout --kill-after=2s "$limit" adb -s "$ANDROID_SERIAL" "$@"; }
pkg=com.shamelessabyss.vesperwake.preview.eidolithcandidate
stock=com.shamelessabyss.vesperwake
activity=com.shamelessabyss.vesperwake.AwakeningActivity
tmp="$RUNNER_TEMP/eidolith-candidate-consent-evidence"
apk="$RUNNER_TEMP/eidolith-candidate-build/candidate.apk"
[[ -f "$apk" && ! -L "$apk" && ! -e "$tmp" ]] || exit 2
mkdir -m 700 "$tmp"
scratch=$(mktemp -d "$RUNNER_TEMP/eidolith-candidate-private.XXXXXX")
stage() { printf '%s\n' "$1" |tee -a "$tmp/STAGES.txt"; }
fail() { printf '%s\n' "NONPASS $1" |tee "$tmp/RESULT.txt" >&2; exit 1; }
[[ "$(device 8s shell getprop ro.product.cpu.abi |tr -d '\r')" == x86_64 ]] || fail guest_abi
(cd "$(dirname "$apk")" && sha256sum --strict -c SHA256SUMS.txt) || fail apk_sha
[[ "$(cat "$(dirname "$apk")/GIT-SOURCE.txt")" == "$EID_CANDIDATE_EXACT" &&
   "$(cat "$(dirname "$apk")/GIT-TREE.txt")" == "$EID_CANDIDATE_TREE" ]] || fail candidate_provenance
tools="$ANDROID_HOME/build-tools/35.0.0"
"$tools/apksigner" verify --print-certs "$apk" > "$scratch/apksigner" || fail signer
signer=$(sed -n 's/^Signer #1 certificate SHA-256 digest: //p' "$scratch/apksigner")
[[ "$signer" =~ ^[0-9a-f]{64}$ && "$signer" == "$(cat "$(dirname "$apk")/DEBUG-CERT-SHA256.txt")" ]] || fail signer_fingerprint
apk_sha=$(sha256sum "$apk" | cut -d ' ' -f1)
printf 'scenario=normal_title_decline_opt_in_visible_copy_end_no_save
source=%s
tree=%s
apk_sha256=%s
disposable_debug_cert_sha256=%s
'     "$EID_CANDIDATE_EXACT" "$EID_CANDIDATE_TREE" "$apk_sha" "$signer" > "$tmp/PROVENANCE.txt"
python3 -B exact-candidate/tools/verify_eidolith_candidate_preview.py \
    --build-tools "$tools" --abi x86_64 --expected-source "$EID_CANDIDATE_EXACT" \
    --expected-debug-certificate-sha256 "$signer" "$apk" >"$scratch/package.json" || fail exact_candidate_package
"$tools/aapt2" dump badging "$apk" > "$scratch/badging" || fail manifest
grep -q "^package: name='$pkg' " "$scratch/badging" || fail candidate_package
grep -q "^launchable-activity: name='$activity' " "$scratch/badging" || fail candidate_launcher
grep -Eq "^native-code: 'x86_64'[[:space:]]*$" "$scratch/badging" || fail packaged_abi
packages() { device 10s shell pm list packages -u --user 0 |tr -d '\r'; }
installed=$(packages) || fail package_prerequisite
for p in "$pkg" "$pkg.test" "$stock"; do
    if grep -Fxq "package:$p" <<<"$installed"; then fail isolated_namespace_not_empty; fi
done
device 70s install "$apk" |grep -Fx Success || fail install
stage APK_INSTALLED_X86_DEBUG_ONLY
resolver=$(device 8s shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER "$pkg" |tr -d '\r' |tail -1)
[[ "$resolver" == "$pkg/$activity" || "$resolver" == "$pkg/.AwakeningActivity" ]] || fail resolved_launcher
device 22s shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$resolver" >"$scratch/start" || fail launch
grep -Eq '^Status: ok\r?$' "$scratch/start" || fail launch_status
stage NORMAL_LAUNCHER_STARTED
foreground() {
    device 5s shell dumpsys activity activities |tr -d '\r' |
        awk -v component="$pkg/$activity" -v short="$pkg/.AwakeningActivity" '
          /topResumedActivity/ && (index($0,component)||index($0,short)) {hit=1}
          END {exit !hit}'
}
dump() {
    foreground || return 1
    device 5s shell rm -f /data/local/tmp/eid-consent-qa.xml || return 1
    device 7s shell uiautomator dump /data/local/tmp/eid-consent-qa.xml >"$scratch/dump.log" || return 1
    grep -Eq "^UI (hierchary|hierarchy) dumped to:" "$scratch/dump.log" || return 1
    ! grep -Eq '^ERROR:' "$scratch/dump.log" || return 1
    device 4s exec-out cat /data/local/tmp/eid-consent-qa.xml >"$scratch/window.xml" || return 1
}
point() { python3 -I tools/eidolith_candidate_consent_ui.py "$scratch/window.xml" "$1"; }
await_point() {
    local selector=$1 until=$((SECONDS+$2)) p
    while ((SECONDS < until)); do
      if dump && p=$(point "$selector"); then printf '%s\n' "$p"; return 0; fi
      sleep .4
    done
    return 1
}
require_absent() {
    local c rc
    for c in "$@"; do
      if point "$c" >/dev/null; then fail "unexpected_$c"; else rc=$?; fi
      [[ "$rc" == 1 ]] || fail unreadable_hierarchy
    done
}
tap() {
    local pt x y
    pt=$(await_point "$1" "$2") || fail "missing_$1"
    read -r x y <<<"$pt"
    [[ "$x" =~ ^[0-9]+$ && "$y" =~ ^[0-9]+$ ]] || fail click_bounds
    device 6s shell input tap "$x" "$y" || fail tap
}
snapshot() {
    # Read only our fresh candidate's private files/preferences. No access to
    # stock, external storage, screen captures, or user paths. Omit only known
    # AndroidX runtime bookkeeping; compare all remaining names and bytes.
    device 7s shell run-as "$pkg" sh -c \
      "'for d in files shared_prefs; do if [ -d \$d ]; then find \$d -type f; fi; done | LC_ALL=C sort | while IFS= read -r f; do case \$f in files/profileInstalled|files/profileinstaller_profileWrittenFor_lastUpdateTime.dat) continue;; esac; sha256sum \"\$f\" || exit; done'" |
      tr -d '\r' >"$scratch/$1" || return 1
    ! grep -Ev '^[0-9a-f]{64}  (files|shared_prefs)/[A-Za-z0-9._/-]+$' "$scratch/$1" || return 1
    ! grep -Ei 'vesper_worlds_v1|vesperwake-world-slot|eidolith-owner-field-v1-fixture' "$scratch/$1"
}
route() {
    device 8s logcat -d -v raw -s EidolithFieldNative:I |tr -d '\r' |
      awk 'n<8 && /^EIDOLITH_FIELD_NATIVE_ROUTE:/ {
        if ($0 ~ /^EIDOLITH_FIELD_NATIVE_ROUTE: vulkan_owned_ahb_export (candidate_ready|first_queued|first_fence_completed)$/) print
        else print "EIDOLITH_FIELD_NATIVE_ROUTE: unrecognized"
        ++n
      }'
}
await_point entry 60 >/dev/null || fail title_missing
require_absent world end dialog copy copy_disabled copied
snapshot before || fail baseline_candidate_saves_or_storage
route >"$scratch/before.route" || fail route_read
[[ ! -s "$scratch/before.route" ]] || fail native_before_consent
stage NORMAL_TITLE_NO_WORLD
tap entry 10
await_point dialog 12 >/dev/null || fail consent_dialog_missing
require_absent world end copy copy_disabled copied
tap cancel 10
await_point entry 12 >/dev/null || fail title_after_cancel
require_absent world end dialog copy copy_disabled copied
snapshot decline || fail unexpected_save_after_decline
cmp -s "$scratch/before" "$scratch/decline" || fail private_data_changed_after_decline
route >"$scratch/decline.route" || fail route_read
[[ ! -s "$scratch/decline.route" ]] || fail native_after_decline
stage DECLINED_NO_WORLD_NO_NATIVE
tap entry 10
await_point dialog 12 >/dev/null || fail consent_dialog_reopen
require_absent world end copy copy_disabled copied
tap approve 10
await_point world 20 >/dev/null || fail temporary_world_missing
point end >/dev/null || fail temporary_exit_missing
require_absent entry dialog
snapshot active || fail unexpected_save_while_active
cmp -s "$scratch/before" "$scratch/active" || fail private_data_changed_while_active
stage EXPLICIT_CONSENT_OPENED_TEMPORARY_WORLD
# Observe an enabled, clickable trial-only button. A startup snapshot may
# have observed its disabled state, but never click until it is enabled.
if point copy_disabled >/dev/null; then
    require_absent copy
    stage COPY_DISABLED_WHILE_TRIAL_STARTS
fi
await_point copy 15 >/dev/null || fail copy_ready_missing
require_absent copied copy_disabled
tap copy 10
# Check only the fixed UI state set after ClipboardManager returns successfully.
# Do not read the clipboard, payload, logcat clipboard entries or clip history.
await_point copied 10 >/dev/null || fail visible_copy_confirmation_missing
require_absent copy copy_disabled
snapshot after_copy || fail unexpected_save_after_copy
cmp -s "$scratch/before" "$scratch/after_copy" || fail private_data_changed_after_copy
stage EXPLICIT_COPY_VISIBLE_CONFIRMATION_NO_CLIPBOARD_READ

tap end 15
await_point entry 15 >/dev/null || fail title_after_end
require_absent world end dialog copy copy_disabled copied
snapshot after || fail unexpected_save_after_exit
cmp -s "$scratch/before" "$scratch/after" || fail private_data_changed_after_exit
installed=$(packages) || fail stock_recheck
! grep -Fxq "package:$stock" <<<"$installed" || fail stock_present
stage RETURNED_TO_TITLE_NO_SAVE_NO_STOCK_ACCESS
route >"$scratch/final.route" || fail route_read
printf '%s\n' 'EIDOLITH_FIELD_NATIVE_ROUTE: vulkan_owned_ahb_export candidate_ready' \
               'EIDOLITH_FIELD_NATIVE_ROUTE: vulkan_owned_ahb_export first_queued' \
               'EIDOLITH_FIELD_NATIVE_ROUTE: vulkan_owned_ahb_export first_fence_completed' >"$scratch/expected.route"
if cmp -s "$scratch/final.route" "$scratch/expected.route"; then
    native=export_queued_exact_fence_observed_no_draw_claim
elif [[ ! -s "$scratch/final.route" ]]; then native=no_accepted_native_route_evidence
else native=incomplete_or_unrecognized_route_nonpass_for_native
fi
printf 'PASS hosted_x86_qemu_normal_title_consent source=%s native=%s physical_fold=unmeasured window_draw=unmeasured\n' "$EID_CANDIDATE_EXACT" "$native" |tee "$tmp/RESULT.txt"
