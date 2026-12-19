#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
[[ ${GITHUB_ACTIONS:-} == true && ${RUNNER_ENVIRONMENT:-} == github-hosted &&
   ${GITHUB_REPOSITORY:-} == ShamelesAbyss/Vesperwake &&
   ${GITHUB_REF:-} == refs/heads/qa/eidolith-vulkan-angle-fold-package &&
   "$(git rev-parse HEAD)" == "$GITHUB_SHA" ]]
: "${ANDROID_HOME:?}" "${RUNNER_TEMP:?}"
export ANDROID_USER_HOME="$RUNNER_TEMP/eidolith-strict-android"
mkdir -m 700 "$ANDROID_USER_HOME"
gradle --no-daemon --max-workers=2 -Dorg.gradle.jvmargs=-Xmx3g -Pkotlin.compiler.execution.strategy=in-process -Pandroid.builder.sdkDownload=false \
  -PvesperEidolithHostedOwnerToolchain=ubuntu2404-ndk27.3-cmake3.31.5 \
  -PvesperEidolithProductionCandidate=true -PvesperEidolithCandidateAbi=arm64-v8a \
  -PvesperEidolithCandidateAngleRuntime=true -PvesperEidolithStrictDualQa=true -PvesperEidolithExpeditionQa=true \
  -PvesperEidolithFoldSource="$GITHUB_SHA" :app:lintDebug :app:assembleDebug
apk=app/build/outputs/apk/debug/app-debug.apk
cert=$(keytool -exportcert -keystore "$ANDROID_USER_HOME/debug.keystore" -storepass android -alias androiddebugkey | sha256sum | cut -d ' ' -f 1)
python3 -B tools/verify_eidolith_candidate_preview.py --strict-dual --expedition \
  --build-tools "$ANDROID_HOME/build-tools/35.0.0" --abi arm64-v8a \
  --expected-source "$GITHUB_SHA" --expected-debug-certificate-sha256 "$cert" "$apk"
work="$(mktemp -d "$RUNNER_TEMP/eidolith-strict-libs.XXXXXX")"
reader="$ANDROID_HOME/ndk/27.3.13750724/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
for lib in libvesper_wsi.so libeidolith_angle.so; do
  unzip -p "$apk" "lib/arm64-v8a/$lib" > "$work/$lib"
  "$reader" -h -d --dyn-syms --wide "$work/$lib" > "$work/$lib.elf"
  grep -F 'AArch64' "$work/$lib.elf"
done
vk="$work/libvesper_wsi.so.elf"; angle="$work/libeidolith_angle.so.elf"
grep -F '[libvulkan.so]' "$vk"
for dep in libEGL.so libGLESv3.so libandroid.so; do grep -F "[$dep]" "$angle"; done
prefix=Java_com_shamelessabyss_vesperwake_eidolith_
diff -u <(printf '%s\n' "${prefix}EidolithVulkanSceneSession_native"{Acknowledge,Close,DiscardUnobserved,Open,OpenExpedition,Present,PresentExpedition,Trace}) \
        <(grep -oE 'Java_[A-Za-z0-9_]+' "$vk" | sort -u)
diff -u <(printf '%s\n' "${prefix}EidolithAngleNative_native"{Close,Open,OpenExpedition,Submit,SubmitExpedition}) \
        <(grep -oE 'Java_[A-Za-z0-9_]+' "$angle" | sort -u)
sha256sum "$work/libvesper_wsi.so" "$work/libeidolith_angle.so" "$apk"
git diff --quiet HEAD -- .
echo "EIDOLITH_STRICT_DUAL_ARM64_APK_PASS internal_package_only=true runtime=false physical=false source=$GITHUB_SHA"
