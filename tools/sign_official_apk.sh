#!/usr/bin/env bash
# Only the trusted workflow supplies signing material. Never run this with shell tracing.
set +x
set -euo pipefail
umask 077

readonly PIN=4a7206a2417cbe0369b512351d5523f12bd4766003e2646587770a4438b3b47f
readonly EXPECTED_ALIAS=vesperwake-release
[[ $# == 2 || $# == 3 ]] || { echo 'Usage: sign_official_apk.sh UNSIGNED_APK OUTPUT_DIR [VERSION]' >&2; exit 64; }
readonly VERSION=${3:-0.0.1}
case "$VERSION" in
  0.0.1) readonly CODE=1 ;;
  0.0.2) readonly CODE=2 ;;
  0.0.3) readonly CODE=3 ;;
  0.0.4) readonly CODE=4 ;;
  0.0.5) readonly CODE=5 ;;
  0.0.6) readonly CODE=6 ;;
  0.0.7) readonly CODE=7 ;;
  0.0.8) readonly CODE=8 ;;
  0.0.9) readonly CODE=9 ;;
  0.0.10) readonly CODE=10 ;;
  0.0.11) readonly CODE=11 ;;
  0.0.12) readonly CODE=12 ;;
  0.0.13) readonly CODE=13 ;;
  0.0.14) readonly CODE=14 ;;
  0.0.15) readonly CODE=15 ;;
  0.0.16) readonly CODE=16 ;;
  0.0.17) readonly CODE=17 ;;
  0.0.18) readonly CODE=18 ;;
  0.0.19) readonly CODE=19 ;;
  0.0.20) readonly CODE=20 ;;
  0.0.21) readonly CODE=21 ;;
  0.0.22) readonly CODE=22 ;;
  0.0.23) readonly CODE=23 ;;
  0.0.24) readonly CODE=24 ;;
  0.0.25) readonly CODE=25 ;;
  0.0.26) readonly CODE=26 ;;
  0.0.27) readonly CODE=27 ;;
  0.0.28) readonly CODE=28 ;;
  0.0.29) readonly CODE=29 ;;
  0.0.30) readonly CODE=30 ;;
  0.0.31) readonly CODE=31 ;;
  0.0.32) readonly CODE=32 ;;
  0.0.33) readonly CODE=33 ;;
  0.0.34) readonly CODE=34 ;;
  0.0.35) readonly CODE=35 ;;
  0.0.36) readonly CODE=36 ;;
  0.0.37) readonly CODE=37 ;;
  0.0.38) readonly CODE=38 ;;
  0.0.39) readonly CODE=39 ;;
  0.0.40) readonly CODE=40 ;;
  0.0.41) readonly CODE=41 ;;
  0.0.42) readonly CODE=42 ;;
  0.0.43) readonly CODE=43 ;;
  0.0.44) readonly CODE=44 ;;
  0.0.45) readonly CODE=45 ;;
  0.0.46) readonly CODE=46 ;;
  0.0.47) readonly CODE=47 ;;
  0.0.50) readonly CODE=50 ;;
  0.0.53) readonly CODE=53 ;;
  0.0.62) readonly CODE=62 ;;
  0.0.72) readonly CODE=72 ;;
  0.0.84) readonly CODE=84 ;;
  0.0.93) readonly CODE=93 ;;
  0.0.111) readonly CODE=111 ;;
  0.0.115) readonly CODE=115 ;;
  0.0.116) readonly CODE=116 ;;
  0.0.117) readonly CODE=117 ;;
  0.0.118) readonly CODE=118 ;;
  0.0.119) readonly CODE=119 ;;
  0.0.120) readonly CODE=120 ;;
  0.0.121) readonly CODE=121 ;;
  0.0.122) readonly CODE=122 ;;
  0.0.123) readonly CODE=123 ;;
  0.0.124) readonly CODE=124 ;;
  0.0.125) readonly CODE=125 ;;
  0.0.126) readonly CODE=126 ;;
  0.0.127) readonly CODE=127 ;;
  0.0.128) readonly CODE=128 ;;
  0.0.129) readonly CODE=129 ;;
  0.0.130) readonly CODE=130 ;;
  0.0.131) readonly CODE=131 ;;
  0.0.132) readonly CODE=132 ;;
  0.1.0) readonly CODE=133 ;;
  *) echo 'Unrecognized official signing version' >&2; exit 64 ;;
esac
[[ -n "${ANDROID_HOME:-}" && -n "${RUNNER_TEMP:-}" ]] || { echo 'Android SDK or trusted runner temp is unavailable' >&2; exit 64; }
[[ "${GITHUB_REPOSITORY:-}" == ShamelesAbyss/Vesperwake && "${GITHUB_REF:-}" == refs/heads/main ]] ||
  { echo 'Official signing requires the original repository and main ref' >&2; exit 64; }
[[ "${GITHUB_EVENT_NAME:-}" == push || "${GITHUB_EVENT_NAME:-}" == workflow_dispatch ]] ||
  { echo 'Official signing requires a trusted trigger' >&2; exit 64; }
for name in VESPERWAKE_KEYSTORE_BASE64 VESPERWAKE_STORE_PASSWORD VESPERWAKE_KEY_PASSWORD VESPERWAKE_KEY_ALIAS; do
  [[ -n "${!name:-}" ]] || { printf 'Signing configuration missing: %s\n' "$name" >&2; exit 64; }
done
[[ "$VESPERWAKE_KEY_ALIAS" == "$EXPECTED_ALIAS" ]] || { echo 'Signing alias differs from owner configuration' >&2; exit 64; }
[[ -f "$1" && ! -L "$1" && -d "$2" && ! -L "$2" ]] || { echo 'Unexpected signing input/output' >&2; exit 64; }
build_tools="$ANDROID_HOME/build-tools/35.0.0"
repo_root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
tmp=$(mktemp -d "$RUNNER_TEMP/vesperwake-sign.XXXXXX")
cleanup(){ rm -f -- "$tmp/owner.p12" "$tmp/aligned.apk"; rmdir -- "$tmp" || true; }
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
keystore="$tmp/owner.p12"
# Accept known clipboard/PowerShell transport bytes only, not arbitrary garbage.
# Strip the password variables from the decoding subprocess; never log input bytes.
env -u VESPERWAKE_STORE_PASSWORD -u VESPERWAKE_KEY_PASSWORD \
  python3 - "$keystore" <<'PY_DECODE'
import base64
import binascii
import os
from pathlib import Path
import sys

raw = os.environb[b"VESPERWAKE_KEYSTORE_BASE64"]
if len(raw) > 48 * 1024:
    raise SystemExit("Signing keystore input exceeds the GitHub secret size limit")
encoded = raw.translate(None, b" \t\r\n")
bom = b"\xef\xbb\xbf"
# A Windows text stream can place a BOM before or after otherwise valid bytes.
encoded = encoded.removeprefix(bom).removesuffix(bom)
try:
    decoded = base64.b64decode(encoded, validate=True)
except (binascii.Error, ValueError):
    raise SystemExit("Signing keystore input is not standard Base64 after transport normalization") from None
if not decoded or base64.b64encode(decoded) != encoded:
    raise SystemExit("Signing keystore input is empty or is not canonical Base64")
Path(sys.argv[1]).write_bytes(decoded)
print("Signing keystore input decoded; checking the original PKCS12 and APK certificate")
PY_DECODE
unset VESPERWAKE_KEYSTORE_BASE64
alignment=(-p)
if (( CODE >= 3 )); then alignment=(-P 16); fi
"$build_tools/zipalign" -f "${alignment[@]}" 4 "$1" "$tmp/aligned.apk"
apk="$2/Vesperwake-v$VERSION-android.apk"
"$build_tools/apksigner" sign --ks "$keystore" --ks-type PKCS12 --ks-key-alias "$EXPECTED_ALIAS" \
  --ks-pass env:VESPERWAKE_STORE_PASSWORD --key-pass env:VESPERWAKE_KEY_PASSWORD \
  --out "$apk" "$tmp/aligned.apk"
unset VESPERWAKE_STORE_PASSWORD VESPERWAKE_KEY_PASSWORD VESPERWAKE_KEY_ALIAS
rm -f -- "$keystore"
"$build_tools/zipalign" -c "${alignment[@]}" 4 "$apk"
python3 "$repo_root/tools/verify_apk.py" "$apk" --build-tools "$build_tools" --kind release \
  --owner-cert "$PIN" --result "$2/APK-QUALIFICATION.json"
python3 - "$2/APK-QUALIFICATION.json" "$VERSION" "$CODE" <<'PY'
import json
import sys
from pathlib import Path
j = json.loads(Path(sys.argv[1]).read_text())
if j["version_name"] != sys.argv[2] or j["version_code"] != int(sys.argv[3]):
    raise SystemExit("Owner-signed APK version does not match the release intent")
PY
(cd "$2"; sha256sum "Vesperwake-v$VERSION-android.apk" APK-QUALIFICATION.json > SHA256SUMS.txt)
