#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# From repo root after :core:jar. Requires Kotlin CLI, Android 35, Python vulkan + Pillow.
set -euo pipefail
out=$(mktemp -d)
echo "Readbacks in $out"
d=app/src/main/java/com/shamelessabyss/vesperwake
lib="core/build/libs/core.jar:${ANDROID_HOME:?}/platforms/android-35/android.jar"
rustc --crate-name eidolith --edition 2021 --crate-type rlib engine/eidolith/src/lib.rs -o "$out/libeidolith.rlib"
rustc --edition 2021 -O --extern eidolith="$out/libeidolith.rlib" tests/host/lanternfen_world.rs -o "$out/world"
VESPER_ROAD_CAPTURE="$out" cargo test --manifest-path engine/eidolith/Cargo.toml --test water_road harvest_to_mill
VESPER_ROAD_CAPTURE="$out" cargo test --manifest-path engine/eidolith/Cargo.toml --test water_road western_journey
"$out/world" "$out"
kotlinc -cp "$lib" "$d"/{LumenSceneEncoder,DeckWindow,LumenUiAtlas,EidolithNativeRuntime,FenArt,WaterRoad,Lanternfen}.kt tests/host/LanternfenRoute.kt -include-runtime -d "$out/route.jar"
java -cp "$out/route.jar:$lib" com.shamelessabyss.vesperwake.LanternfenRouteKt "$out"
python3 tests/host/lanternfen_instances.py "$out/instances.cpp"
"${CXX:-c++}" -std=c++17 -Iapp/src/main/cpp -O2 "$out/instances.cpp" -o "$out/instances"
"$out/instances" "$out"/*.stream
python3 tests/host/lumen_readback.py "$out"
