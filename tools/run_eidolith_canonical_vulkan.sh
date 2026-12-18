#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Run on a host with the independently compiled EDTP software Vulkan harness.
set -euo pipefail
[[ $# == 4 ]]
witness=$(realpath "$1")
shader=$(realpath "$2")
capture=$(realpath "$3")
templates=$(realpath "$4")
python3 "$(dirname "$0")/check_eidolith_canonical_calibration.py" "$capture" "$templates"
adapter=$(mktemp -d)
trap 'rm -rf "$adapter"' EXIT
# The executable predates canonical calibration; this is only its legacy input
# filename. The digest-verified bytes and provenance remain canonical.
ln -s "$capture/canonical-finished-srgb-bank.rgba" "$adapter/synthetic-finished-srgb-bank.rgba"
for file in compact.edtp compact.expected.rgba fold-size.edtp fold-size.expected.rgba; do
  ln -s "$capture/$file" "$adapter/$file"
done
timeout 15s "$witness" "$shader" "$adapter"
printf '%s\n' 'EIDOLITH_CANONICAL_SOFTWARE_VULKAN_PASS: approved finished bank and complete original Android Canvas raster; no Android Vulkan or FPS'
