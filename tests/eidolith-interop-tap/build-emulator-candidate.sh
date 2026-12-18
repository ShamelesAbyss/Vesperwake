#!/usr/bin/env bash
set -Eeuo pipefail
trap 'echo "AVD artifact preparation failed at script line $LINENO (exit $?)" >&2' ERR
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
# Disposable instrumentation needs the same signer as its target. Do not guess AGP's
# default home or read any existing signing store. This key is never an output.
umask 077
export ANDROID_USER_HOME="$work/android-user-home"
mkdir -p "$ANDROID_USER_HOME"
debug_key="$ANDROID_USER_HOME/interop-fixture.jks"
if [[ -e "$debug_key" ]]; then
  echo "Unexpected existing CI-only fixture key" >&2
  exit 1
fi
echo "Generating isolated AVD-only candidate/fixture signer"
keytool -genkeypair -keystore "$debug_key" -storetype JKS -storepass android -keypass android \
  -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 3 -dname 'CN=EIDOLITH CI Fixture Only'
echo "Assembling x86_64 isolated debug candidate with explicit CI-only signer"
gradle --no-daemon "-Pandroid.injected.signing.store.file=$debug_key" \
  -Pandroid.injected.signing.store.password=android -Pandroid.injected.signing.key.alias=androiddebugkey \
  -Pandroid.injected.signing.key.password=android -PvesperEidolithInteropPreview=true -PvesperEidolithJniAbi=x86_64 \
  "-PvesperEidolithJniArchives=$archive" "-PvesperBuildSha=$(git rev-parse HEAD)" :app:assembleDebug
cp app/build/outputs/apk/debug/app-debug.apk "$work/interop-debug.apk"
sdk="$ANDROID_HOME/platforms/android-35/android.jar"
bt="$ANDROID_HOME/build-tools/35.0.0"
echo "Compiling and packaging instrumented AVD fixture"
javac --release 8 -cp "$sdk" -d "$work/classes" "$fixture/InteropTapSmoke.java"
mapfile -d '' -t classes < <(find "$work/classes" -type f -name '*.class' -print0)
if ((${#classes[@]} == 0)); then
  echo "Instrumentation compiled no class files" >&2
  exit 1
fi
"$bt/d8" --lib "$sdk" --min-api 28 --output "$work/dex" "${classes[@]}"
"$bt/aapt2" link -I "$sdk" --manifest "$fixture/AndroidManifest.xml" -o "$work/fixture-unsigned.apk"
(cd "$work/dex"; zip -q -j "$work/fixture-unsigned.apk" classes.dex)
"$bt/zipalign" -f 4 "$work/fixture-unsigned.apk" "$work/fixture-aligned.apk"
"$bt/apksigner" sign --ks "$debug_key" --ks-key-alias androiddebugkey \
  --ks-pass pass:android --key-pass pass:android --out "$work/interop-tap-test.apk" "$work/fixture-aligned.apk"
echo "Verifying isolated APK identities and application ID"
for apk in "$work/interop-debug.apk" "$work/interop-tap-test.apk"; do
  "$bt/apksigner" verify --print-certs "$apk" | grep '^Signer #1 certificate SHA-256 digest:' | tee "$apk.cert"
done
cmp "$work/interop-debug.apk.cert" "$work/interop-tap-test.apk.cert"
apkanalyzer manifest application-id "$work/interop-debug.apk" |
  grep -Fx 'com.shamelessabyss.vesperwake.preview.interop'
