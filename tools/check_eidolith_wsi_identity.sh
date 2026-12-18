#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
cd "$(dirname "$0")/.."
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT
"${CXX:-c++}" -std=c++17 -Wall -Wextra -Werror -pedantic -O2 \
  -Iapp/src/eidolithStrataLab/cpp tests/eidolith_wsi_identity.cpp -o "$scratch/identity"
"$scratch/identity"
