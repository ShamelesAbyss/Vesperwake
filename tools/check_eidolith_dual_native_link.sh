#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
[[ ${GITHUB_ACTIONS:-} == true && ${RUNNER_ENVIRONMENT:-} == github-hosted &&
   ${GITHUB_REPOSITORY:-} == ShamelesAbyss/Vesperwake &&
   ${GITHUB_REF:-} == refs/heads/qa/eidolith-dual-native-link &&
   "$(git rev-parse HEAD)" == "$GITHUB_SHA" ]]
: "${ANDROID_HOME:?}" "${RUNNER_TEMP:?}"
c++ -std=c++17 -Wall -Wextra -Werror -pedantic -fsyntax-only tests/eidolith_ews1.cpp
c++ -std=c++17 -Wall -Wextra -Werror -pedantic -fsyntax-only tests/eidolith_vulkan_scene.cpp
python3 -B - <<'PY'
from pathlib import Path
r = Path("app/src/main/cpp/eidolith_angle_runtime.hpp").read_text()
for filename in ("eidolith_angle_scene.vert", "eidolith_angle_scene.frag"):
    s = (Path("shaders") / filename).read_text().rstrip()
    assert 'R"glsl(' + s + ')glsl"' in r, filename
PY
cmake="$ANDROID_HOME/cmake/3.31.5/bin/cmake"
ninja="$ANDROID_HOME/cmake/3.31.5/bin/ninja"
ndk="$ANDROID_HOME/ndk/27.3.13750724"
tools="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
work="$(mktemp -d "$RUNNER_TEMP/eidolith-dual-link.XXXXXX")"
args=(-G Ninja "-DCMAKE_MAKE_PROGRAM=$ninja" "-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake"
      -DCMAKE_BUILD_TYPE=Debug -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-29
      -DCMAKE_SHARED_LINKER_FLAGS=-Wl,--no-undefined)
src=app/src/main/cpp
"$cmake" -S "$src" -B "$work/stock" "${args[@]}"
"$cmake" --build "$work/stock" --target help > "$work/stock-targets.txt"
if grep -Eq 'eidolith_angle|vesper_wsi' "$work/stock-targets.txt"; then
    echo "Stock build unexpectedly selects a native preview owner." >&2
    exit 1
fi

"$cmake" -S "$src" -B "$work/angle" "${args[@]}" \
    -DVESPER_EIDOLITH_PRODUCTION_CANDIDATE=ON -DVESPER_EIDOLITH_ANDROID_ANGLE=ON
"$cmake" --build "$work/angle" --target eidolith_angle
angle="$work/angle/libeidolith_angle.so"
"$tools/llvm-readelf" -h -d --dyn-syms --wide "$angle" > "$work/angle.txt"
grep -F 'AArch64' "$work/angle.txt"
for dep in libEGL.so libGLESv3.so libandroid.so; do grep -F "[$dep]" "$work/angle.txt"; done
for fn in nativeOpen nativeSubmit nativeClose; do
    grep -F "Java_com_shamelessabyss_vesperwake_eidolith_EidolithAngleNative_$fn" "$work/angle.txt"
done

# Keep the existing debug laboratory boundary and real linked Rust archive.
rustup toolchain install 1.100.1 --profile minimal --target aarch64-linux-android
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$tools/aarch64-linux-android29-clang"
export CARGO_TARGET_DIR="$work/rust"
cargo +1.100.1 build --offline --locked --release --target aarch64-linux-android \
    --manifest-path engine/eidolith-ffi/Cargo.toml
install -D -m 600 "$work/rust/aarch64-linux-android/release/libeidolith_ffi.a" \
    "$work/archives/arm64-v8a/libeidolith_ffi.a"
"$cmake" -S "$src" -B "$work/vulkan" "${args[@]}" -DVESPER_WSI=ON \
    -DVESPER_EIDOLITH_WIDE_PROOF=ON -DVESPER_EIDOLITH_CANONICAL_ATLAS_WSI=ON \
    -DVESPER_EIDOLITH_JNI_LAB=ON -DVESPER_EIDOLITH_VULKAN_SCENE=ON \
    "-DEIDOLITH_RUST_ARCHIVES=$work/archives"
"$cmake" --build "$work/vulkan" --target vesper_wsi
vk="$work/vulkan/libvesper_wsi.so"
"$tools/llvm-readelf" -h -d --dyn-syms --wide "$vk" > "$work/vulkan.txt"
grep -F 'AArch64' "$work/vulkan.txt"
grep -F '[libvulkan.so]' "$work/vulkan.txt"
for fn in nativeOpen nativePresent nativeAcknowledge nativeClose; do
    grep -F "Java_com_shamelessabyss_vesperwake_eidolith_EidolithVulkanSceneSession_$fn" "$work/vulkan.txt"
done
sha256sum "$angle" "$vk"
git diff --quiet HEAD -- .
echo "EIDOLITH_DUAL_ARM64_LINK_PASS profiles=separate no_apk=true no_runtime=true source=$GITHUB_SHA"
