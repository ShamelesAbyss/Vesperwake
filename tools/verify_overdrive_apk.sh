#!/usr/bin/env bash
# Validate the exact side-by-side candidate. No production signing inputs.
set -euo pipefail
[[ $# == 4 ]] || { echo "usage: $0 APK SDK_BUILD_TOOLS EPHEMERAL_KEYSTORE EXPECTED_SHORT_COMMIT" >&2; exit 2; }
artifact="$1" build_tools="$2" dev_key="$3" commit="$4"
[[ "$commit" =~ ^[0-9a-f]{7,40}$ ]]
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
"$build_tools/aapt" dump badging "$artifact" > "$work/badging.txt"
"$build_tools/aapt" dump xmltree "$artifact" AndroidManifest.xml > "$work/manifest.txt"
"$build_tools/apksigner" verify --verbose --print-certs "$artifact" > "$work/signing.txt"
"$build_tools/zipalign" -c -P 16 4 "$artifact"
keytool -exportcert -storetype PKCS12 -keystore "$dev_key" -storepass android \
  -alias vesperwake-overdrive-development > "$work/development-cert.der"
expected_cert="$(sha256sum "$work/development-cert.der" | cut -d ' ' -f 1)"
python3 - "$artifact" "$work" "$commit" "$expected_cert" <<'PY'
from pathlib import Path
import re
import struct
import sys
import zipfile

apk, work = map(Path, sys.argv[1:3])
commit, expected_cert = sys.argv[3:5]
pkg = "com.shamelessabyss.vesperwake.overdrive"
namespace = "com.shamelessabyss.vesperwake"
label = "Vesperwake Overdrive"
badging = (work / "badging.txt").read_text()
manifest = (work / "manifest.txt").read_text()
signing = (work / "signing.txt").read_text()

def require(condition, error):
    if not condition:
        raise SystemExit(f"REJECTED: {error}")

require(
    badging.startswith(f"package: name='{pkg}' versionCode='30001' versionName='0.0.3-overdrive.{commit}'"),
    "package ID or expected version does not match",
)
require(f"application-label:'{label}'" in badging, "Overdrive display label missing")
launchers = re.findall(r"^launchable-activity: name='([^']+)'", badging, re.M)
require(launchers == [f"{namespace}.AwakeningActivity"], "wrong public launcher")
require(re.search(r"android:allowBackup\(0x[0-9a-f]+\)=\(type 0x12\)0x0(?:\s|$)", manifest), "allowBackup not false")
fields = []
lines = manifest.splitlines()
for i, line in enumerate(lines):
    activity = re.match(r"^( *)E: activity(?:\s|$)", line)
    if not activity:
        continue
    depth = len(activity[1])
    attrs = []
    for child in lines[i+1:]:
        actual_depth = len(child) - len(child.lstrip(" "))
        if child.strip() and actual_depth <= depth:
            break
        if actual_depth == depth + 2 and child.lstrip().startswith("A: android:"):
            attrs.append(child.lstrip())
    if any(re.match(rf'A: android:name(?:\(0x[0-9a-f]+\))?="{re.escape(namespace)}\.MainActivity"(?:\s|$)', a) for a in attrs):
        fields.append(attrs)
require(len(fields) == 1, "expected exactly one field activity")
exports = [a for a in fields[0] if a.startswith("A: android:exported")]
require(len(exports) == 1 and re.fullmatch(
    r"A: android:exported\(0x[0-9a-f]+\)=\(type 0x12\)0x0", exports[0]
), "field activity externally reachable")
certs = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})\s*$", signing, re.M)
require([c.lower() for c in certs] == [expected_cert], "signer differs from the generated development identity")
require(re.search(r"^Signer #1 certificate DN:.*CN=Vesperwake Overdrive Development(?:[,\s]|$)", signing, re.M), "wrong certificate subject")
require("Verified using v2 scheme (APK Signature Scheme v2): true" in signing, "v2 signature missing")
with zipfile.ZipFile(apk) as z:
    libs = [name for name in z.namelist() if name.startswith("lib/") and name.endswith(".so")]
    require(libs == ["lib/arm64-v8a/libvesper_eidolith.so"], f"native runtime/ABI mismatch: {libs}")
    lib = z.read(libs[0])
    require(lib.startswith(b"\x7fELF\x02\x01") and struct.unpack_from("<H", lib, 18)[0] == 183, "native library is not Arm64 ELF")
print(f"VERIFIED {pkg} {commit} ARM64; development signer {expected_cert}")
PY
sha256sum "$artifact"
