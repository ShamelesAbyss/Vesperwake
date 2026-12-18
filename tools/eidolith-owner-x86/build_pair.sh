#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
: "${GITHUB_WORKSPACE:?}" "${RUNNER_TEMP:?}" "${OWNER_SOURCE:?}" "${OWNER_ROUTE_SHA256:?}" "${OWNER_TEST_OVERLAY_SHA256:?}" "${ANDROID_HOME:?}"
app="$GITHUB_WORKSPACE/exact-app"
test_source="$GITHUB_WORKSPACE/exact-test"
overlay="$GITHUB_WORKSPACE/harness/tools/eidolith-owner-x86/instrumentation-only-from-cb319.patch"
bundle="$RUNNER_TEMP/eidolith-owner-x86-pair"
archive="$RUNNER_TEMP/eidolith-owner-x86-archives"
export ANDROID_USER_HOME="$RUNNER_TEMP/eidolith-owner-x86-android-user"
export CARGO_TARGET_DIR="$RUNNER_TEMP/eidolith-owner-x86-cargo"
llvm="$ANDROID_HOME/ndk/27.2.12479018/toolchains/llvm/prebuilt/linux-x86_64/bin"
export CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER="$llvm/x86_64-linux-android26-clang"
[[ "$OWNER_SOURCE" == cb319f5b59a59d026e87876f57c7151312601c97 ]]
[[ "$OWNER_ROUTE_SHA256" =~ ^[0-9a-f]{64}$ && "$OWNER_TEST_OVERLAY_SHA256" =~ ^[0-9a-f]{64}$ ]]
printf '%s  %s\n' "$OWNER_ROUTE_SHA256" "$RUNNER_TEMP/exact-app-OWNER-ROUTE.json" | sha256sum --strict -c -
cmp "$RUNNER_TEMP/exact-app-OWNER-ROUTE.json" "$RUNNER_TEMP/exact-test-OWNER-ROUTE.json"
printf '%s  %s\n' "$OWNER_TEST_OVERLAY_SHA256" "$overlay" | sha256sum --strict -c -
for tree in "$app" "$test_source"; do
  [[ "$(git -C "$tree" rev-parse HEAD)" == "$OWNER_SOURCE" ]]
  if git -C "$tree" symbolic-ref -q HEAD; then exit 1; fi
  [[ -z "$(git -C "$tree" status --porcelain=v1 --untracked-files=all --ignored=matching)" ]]
done
mkdir -m 700 "$bundle" "$ANDROID_USER_HOME" "$archive"
mkdir "$archive/x86_64"
rustup toolchain install 1.100.1 --profile minimal --target x86_64-linux-android
cargo +1.100.1 build --offline --locked --release --target x86_64-linux-android \
  --manifest-path "$app/engine/eidolith-ffi/Cargo.toml"
cp "$CARGO_TARGET_DIR/x86_64-linux-android/release/libeidolith_ffi.a" "$archive/x86_64/"
sudo apt-get update -qq
sudo apt-get install -y --no-install-recommends glslang-tools spirv-tools
props=(-PvesperEidolithJniLab=true -PvesperEidolithStrataLab=true -PvesperEidolithFieldTerrain=true
  -PvesperEidolithJniAbi=x86_64 "-PvesperEidolithJniArchives=$archive"
  "-PvesperOwnerRevision=$OWNER_SOURCE" "-PvesperOwnerRouteSha256=$OWNER_ROUTE_SHA256")
assets=app/src/eidolithStrataLab/assets
(
  cd "$app"
  mkdir -p "$assets"
  glslangValidator -V --target-env vulkan1.0 shaders/eidolith_strata.comp -o "$assets/eidolith_strata.spv"
  spirv-val --target-env vulkan1.0 "$assets/eidolith_strata.spv"
  RUSTUP_TOOLCHAIN=1.100.1 bash tools/stage_eidolith_wide_viewport.sh "$assets/eidolith-wide"
  git diff --quiet HEAD -- .
  gradle --no-daemon "${props[@]}" :app:lintDebug :app:assembleDebug
  git diff --quiet HEAD -- .
  install -m 400 app/build/outputs/apk/debug/app-debug.apk "$bundle/app-debug.apk"
)
(
  cd "$test_source"
  mkdir -p "$assets"
  cp -R "$app/$assets/eidolith-wide" "$app/$assets/eidolith_strata.spv" "$assets/"
  git apply --check "$overlay"
  git apply "$overlay"
  # App sources, build flags, and assets committed at the baseline stay unchanged.
  git diff --quiet HEAD -- . ':(exclude)app/src/eidolithStrataLabTest/'
  gradle --no-daemon "${props[@]}" :app:assembleDebugAndroidTest
  git diff --quiet HEAD -- . ':(exclude)app/src/eidolithStrataLabTest/'
  # The rewritten test checkout's rebuilt app APK is never installed.
  install -m 400 app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk "$bundle/app-debug-androidTest.apk"
)
test -f "$ANDROID_USER_HOME/debug.keystore"
keytool -exportcert -keystore "$ANDROID_USER_HOME/debug.keystore" -storepass android -alias androiddebugkey |
  sha256sum | cut -d ' ' -f 1 > "$bundle/CERT.txt"
grep -xE '[0-9a-f]{64}' "$bundle/CERT.txt"
(
  cd "$bundle"
  sha256sum app-debug.apk app-debug-androidTest.apk > SHA256SUMS.txt
  sha256sum --strict -c SHA256SUMS.txt
)
