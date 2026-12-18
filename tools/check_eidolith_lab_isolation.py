#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Read-only standard/production APK gate; not an APK signing or launch check."""
import argparse
from collections import Counter
import re
import subprocess
from zipfile import ZipFile

PACKAGE = "com.shamelessabyss.vesperwake"
LAB_STRINGS = (
    b"EidolithWideViewportActivity", b"EidolithWideViewportReplay",
    b"EidolithStrataFixtureActivity", b"EidolithStrataFixtureSmoke",
    b"nativePresentWide", b"EIDOLITH_ANDROID_CANVAS_CAPTURE_REPLAY_PASS",
)
LAB_ASSETS = {
    "viewport.spv", "eidolith_strata.spv", "case-0.words", "case-0.rgba",
    "case-1.words", "case-1.rgba", "live-0.words", "live-0.rgba",
    "live-1.words", "live-1.rgba", "before.edl1", "after.edl1",
}
LAB_LIBS = {"libvesper_wsi.so", "libvesper_eidolith_lab.so"}


def check(aapt, apk):
    with ZipFile(apk) as archive:
        members = archive.infolist()
        duplicate = next((name for name, count in Counter(i.filename for i in members).items()
                          if count != 1), None)
        if duplicate:
            raise ValueError(f"ambiguous ZIP member: {duplicate}")
        for member in members:
            name = member.filename
            base = name.rsplit("/", 1)[-1]
            if name.startswith("assets/eidolith-wide/") or (
                name.startswith("assets/") and base in LAB_ASSETS
            ):
                raise ValueError(f"lab asset in standard APK: {name}")
            if name.startswith("lib/") and base in LAB_LIBS:
                raise ValueError(f"lab library in standard APK: {name}")
            if name == "AndroidManifest.xml" or re.fullmatch(r"classes(?:[0-9]+)?\.dex", name) or (
                name.startswith("lib/") and base.endswith(".so")
            ):
                if member.file_size > 64 << 20:
                    raise ValueError(f"refuse oversized executable member: {name}")
                binary = archive.read(member)
                for marker in LAB_STRINGS:
                    if marker in binary or (
                        name == "AndroidManifest.xml" and marker.decode().encode("utf-16-le") in binary
                    ):
                        raise ValueError(f"lab symbol {marker.decode()} in standard APK: {name}")
    badging = subprocess.run(
        [aapt, "dump", "badging", apk], check=True, timeout=15,
        stdout=subprocess.PIPE, text=True,
    ).stdout
    ids = re.findall(r"^package: name='([^']+)'", badging, re.MULTILINE)
    if ids != [PACKAGE]:
        raise ValueError(f"expected standard package {PACKAGE}, got {ids}")
    print(f"EIDOLITH_STANDARD_APK_ISOLATION_PASS: {PACKAGE}; no lab assets or code markers")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("aapt", help="Android SDK build-tools aapt binary")
    parser.add_argument("apk", help="standard (non-preview) app APK")
    args = parser.parse_args()
    try:
        check(args.aapt, args.apk)
    except (ValueError, OSError, subprocess.SubprocessError) as error:
        parser.exit(1, f"EIDOLITH_STANDARD_APK_ISOLATION_FAIL: {error}\n")


if __name__ == "__main__":
    main()
