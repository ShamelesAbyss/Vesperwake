#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
[[ ${RUNNER_ENVIRONMENT:-} == github-hosted && ${GITHUB_ACTIONS:-} == true &&
   ${VESPER_DISPOSABLE_EMULATOR:-} == 1 && ${GITHUB_EVENT_NAME:-} == push &&
   ${GITHUB_REPOSITORY:-} == ShamelesAbyss/Vesperwake &&
   ${GITHUB_REF:-} == refs/heads/engine/eidolith-field-export-qa ]] || exit 2
source tools/smoke_emulator_target.sh
adb() { command timeout --kill-after=2s 8s adb "$@"; }
pin_disposable_emulator
unset -f adb
# The existing strict test independently pins its own target and APKs. No
# route telemetry can substitute for its exact visible-native/warm-fallback proof.
status=0
bash tools/smoke_eidolith_field_native.sh || status=$?
route=evidence/field-export-route.txt
# Keep only fixed-vocabulary local lab markers, never general device logs.
timeout --kill-after=2s 8s adb -s "$ANDROID_SERIAL" logcat -d -v raw -s EidolithFieldNative:I \
  | tr -d '\r' | awk 'n<8 && /^EIDOLITH_FIELD_NATIVE_ROUTE:/ {
      if ($0 ~ /^EIDOLITH_FIELD_NATIVE_ROUTE: vulkan_owned_ahb_export (candidate_ready|first_queued|first_fence_completed)$/) print
      else print "EIDOLITH_FIELD_NATIVE_ROUTE: unrecognized"
      ++n
    }' > "$route" || true
python3 -I tools/eidolith_field_export_runtime.py "$status" "$(git rev-parse HEAD)" \
  evidence/field-runtime-result.txt "$route" evidence/field-apks/SHA256SUMS.txt \
  | tee evidence/field-export-runtime.json
