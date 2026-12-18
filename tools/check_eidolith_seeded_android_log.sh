#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Compare the instrumentation's actual frame digests against a freshly built scalar oracle.
set -euo pipefail
[[ $# == 2 ]] || { printf 'usage: %s <scalar-oracle-program> <android-instrumentation-log>\n' "$0" >&2; exit 2; }
oracle=$1
log=$2
grids=(
  02020202020202020202020202020202
  02020201020202020202020202020202
  02020202020202020202020203030302
  02020202020202020202020203030303
  02020202020202020202020202020202
)
digests=()
for grid in "${grids[@]}"; do
  digests+=("$("$oracle" "$grid" | sha256sum | cut -d ' ' -f1)")
done
expected=$(IFS=,; printf '%s' "${digests[*]}")
marker="EIDOLITH_ANDROID_SEEDED_ROUTE_PASS: 5 frames; 17 RGB probes each; "
[[ $(grep -Fc "$marker" "$log") == 1 ]]
grep -Fxq "$marker$expected" "$log"
