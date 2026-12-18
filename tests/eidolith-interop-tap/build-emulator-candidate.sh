#!/usr/bin/env bash
set -euo pipefail
: "${RUNNER_TEMP:?Hosted CI only}"
: "${ANDROID_HOME:?Android SDK missing}"
work="$RUNNER_TEMP/eidolith-emulator-ui"
fixture=tests/eidolith-interop-tap
proof=app/src/eidolithStrataLab/assets
archive="$work/archives"
mkdir -p "$archive/x86_64" "$proof" "$work/classes" "$work/dex" "$work/evidence"
printf 'built_checkout=%s\nscope=hosted-x86_64-emulator-ui-only\n' "$(git rev-parse HEAD)" > "$work/evidence/SOURCE.txt"
sdkmanager "platforms;android-35" "platform-tools" "build-tools;35.0.0" "ndk;27.2.12479018" "cmake;3.22.1" "emulator" \
  "system-images;android-28;google_apis;x86_64" "system-images;android-35;google_apis;x86_64"
sudo apt-get update -qq
sudo apt-get install -y --no-install-recommends glslang-tools spirv-tools
rustup toolchain install 1.100.1 --profile minimal --target x86_64-linux-android
bin="$ANDROID_HOME/ndk/27.2.12479018/toolchains/llvm/prebuilt/linux-x86_64/bin"
export CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER="$bin/x86_64-linux-android26-clang"
export CARGO_TARGET_DIR="$work/cargo-target"
cargo +1.100.1 build --offline --locked --release --target x86_64-linux-android --manifest-path engine/eidolith-ffi/Cargo.toml
cp "$CARGO_TARGET_DIR/x86_64-linux-android/release/libeidolith_ffi.a" "$archive/x86_64/"
glslangValidator -V --target-env vulkan1.0 shaders/eidolith_strata.comp -o "$proof/eidolith_strata.spv"
spirv-val --target-env vulkan1.0 "$proof/eidolith_strata.spv"
RUSTUP_TOOLCHAIN=1.100.1 bash tools/stage_eidolith_wide_viewport.sh "$proof/eidolith-wide"
gradle --no-daemon -PvesperEidolithInteropPreview=true -PvesperEidolithJniAbi=x86_64 \
  "-PvesperEidolithJniArchives=$archive" "-PvesperBuildSha=$(git rev-parse HEAD)" :app:assembleDebug
cp app/build/outputs/apk/debug/app-debug.apk "$work/interop-debug.apk"
sdk="$ANDROID_HOME/platforms/android-35/android.jar"
bt="$ANDROID_HOME/build-tools/35.0.0"
debug_key="$HOME/.android/debug.keystore"
test -f "$debug_key" # created specifically by AGP on this disposable runner
javac --release 8 -cp "$sdk" -d "$work/classes" "$fixture/InteropTapSmoke.java"
"$bt/d8" --lib "$sdk" --min-api 28 --output "$work/dex" \
  "$work/classes/com/shamelessabyss/vesperwake/eidolith/InteropTapSmoke.class"
"$bt/aapt2" link -I "$sdk" --manifest "$fixture/AndroidManifest.xml" -o "$work/fixture-unsigned.apk"
(cd "$work/dex"; zip -q -j "$work/fixture-unsigned.apk" classes.dex)
"$bt/zipalign" -f 4 "$work/fixture-unsigned.apk" "$work/fixture-aligned.apk"
"$bt/apksigner" sign --ks "$debug_key" --ks-key-alias androiddebugkey \
  --ks-pass pass:android --key-pass pass:android --out "$work/interop-tap-test.apk" "$work/fixture-aligned.apk"
for apk in "$work/interop-debug.apk" "$work/interop-tap-test.apk"; do
  "$bt/apksigner" verify --print-certs "$apk" | grep '^Signer #1 certificate SHA-256 digest:' | tee "$apk.cert"
done
cmp "$work/interop-debug.apk.cert" "$work/interop-tap-test.apk.cert"
apkanalyzer manifest application-id "$work/interop-debug.apk" |
  grep -Fx 'com.shamelessabyss.vesperwake.preview.interop'
