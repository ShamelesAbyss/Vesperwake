#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
umask 077
[[ ${GITHUB_ACTIONS:-} == true && ${RUNNER_ENVIRONMENT:-} == github-hosted &&
   ${GITHUB_REPOSITORY:-} == ShamelesAbyss/Vesperwake &&
   ${GITHUB_REF:-} == refs/heads/qa/eidolith-vulkan-angle-fold-package &&
   "$(git rev-parse HEAD)" == "$GITHUB_SHA" ]]
: "${ANDROID_HOME:?}" "${RUNNER_TEMP:?}"
[[ "$GITHUB_SHA" =~ ^[a-f0-9]{40}$ ]]
apk=app/build/outputs/apk/debug/app-debug.apk
test -s "$apk"
sdk="$ANDROID_HOME/build-tools/35.0.0"
pem=.github/eidolith-transfer/recipient.pem
printf '%s  %s\n' '4e592111a2339e492672b18130c0484635bf18f94381e750da3574e491761137' "$pem" | sha256sum --strict -c -
cert=$(keytool -exportcert -keystore "$RUNNER_TEMP/eidolith-strict-android/debug.keystore" -storepass android -alias androiddebugkey | sha256sum | cut -d ' ' -f 1)
work=$(mktemp -d "$RUNNER_TEMP/eidolith-strict-seal.XXXXXX")
trap 'rm -rf -- "$work"' EXIT
sealed="$RUNNER_TEMP/eidolith-strict-fold-private-transfer"
mkdir -m 700 "$sealed"
"$sdk/aapt2" dump xmltree "$apk" --file AndroidManifest.xml > "$work/manifest.txt"
grep -F -A1 'com.android.graphics.driver.prefer_angle' "$work/manifest.txt" | grep -E 'android:value.*(true|0xffffffff)'
python3 -B tools/verify_eidolith_candidate_preview.py --strict-dual --expedition --build-tools "$sdk" --abi arm64-v8a \
    --expected-source "$GITHUB_SHA" --expected-debug-certificate-sha256 "$cert" "$apk" > "$work/qualification.json"
install -m 600 "$apk" "$work/candidate.apk"
(
  cd "$work"
  sha256sum candidate.apk qualification.json > SHA256SUMS
  sha256sum --strict -c SHA256SUMS
  tar -cf package.tar candidate.apk qualification.json SHA256SUMS
)
openssl cms -encrypt -binary -aes-256-gcm -outform DER \
    -in "$work/package.tar" -out "$sealed/candidate.cms" -recip "$pem" \
    -keyopt rsa_padding_mode:oaep -keyopt rsa_oaep_md:sha256 -keyopt rsa_mgf1_md:sha256
test -s "$sealed/candidate.cms"
(cd "$sealed" && sha256sum candidate.cms > SHA256SUMS)
