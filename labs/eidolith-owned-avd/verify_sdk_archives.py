# SPDX-License-Identifier: Apache-2.0
"""Static, no-exec verification of three official disposable QA archives."""
from hashlib import file_digest
from pathlib import Path
from zipfile import ZipFile

BASE = Path(__file__).resolve().parent
ARCHIVES = (
    ("official-commandlinetools-linux-15859902.zip", 181833628, "040d3996a65543d22ec4bf73e4c37aa37a8d4af4",
     "4e4c464f145a7512b57d088ac6c278c03c9eea610886b35a5e0804e74eedf583",
     (("cmdline-tools/bin/avdmanager", 5760), ("cmdline-tools/source.properties", 86))),
    ("official-platform-tools_r37.0.3-linux.zip", 9571024, "e1579b288a7ae4e9bc28dedec6a154d78b3c04ed",
     "214548146cadb2ca3508143d8a1d4be4c59de5bb837253e3ede89ed74cf450d1",
     (("platform-tools/adb", 11114880), ("platform-tools/source.properties", 38))),
    ("official-emulator-linux_x64-16970787.zip", 350068887, "5f7314368fc6c05c937f6991bb4106214dc389e7",
     "a4405349d8a9c52136ab7861e5331dc40e85574bd91cb8889a298a2ff4c52e26",
     (("emulator/emulator", 10144992), ("emulator/source.properties", 103),
      ("emulator/qemu/linux-x86_64/qemu-system-x86_64", 32597056),
      ("emulator/qemu/linux-x86_64/qemu-system-x86_64-headless", 24400504))),
    ("official-api35-default-x86_64-r02.zip", 782404023, "2d857d170c0d1b827149565da34b3383e5306f7f",
     "6dd7de33e63ef105cf2fabea6badda1dbe7665c96d8908e5f6e1407e63ff4556",
     (("x86_64/source.properties", 320), ("x86_64/build.prop", 4757),
      ("x86_64/advancedFeatures.ini", 758), ("x86_64/kernel-ranchu", 19137536),
      ("x86_64/ramdisk.img", 2141835), ("x86_64/system.img", 1622147072),
      ("x86_64/vendor.img", 110100480))),
)


def verify():
    for name, size, sha1, sha256, members in ARCHIVES:
        path = BASE / name
        if path.stat().st_size != size:
            raise ValueError(f"archive size: {name}")
        for algorithm, expected in (("sha1", sha1), ("sha256", sha256)):
            with path.open("rb") as file:
                actual = file_digest(file, algorithm).hexdigest()
            if actual != expected:
                raise ValueError(f"archive {algorithm}: {name}")
        print(f"ARCHIVE {name} {size} {sha256}")
        with ZipFile(path) as archive:
            entries = archive.infolist()
            for member, count in members:
                matches = [e for e in entries if e.orig_filename == member and e.filename == member]
                if len(matches) != 1 or matches[0].file_size != count:
                    raise ValueError(f"member name/size: {member}")
                with archive.open(matches[0]) as file:
                    prefix = file.read(20)
                    if member.rsplit("/", 1)[-1] in {"adb", "emulator", "qemu-system-x86_64", "qemu-system-x86_64-headless"}:
                        if not (prefix.startswith(b"\x7fELF\x02\x01\x01") and prefix[18:20] == b"\x3e\x00"):
                            raise ValueError(f"ELF x86_64: {member}")
                    file.seek(0)
                    digest = file_digest(file, "sha256").hexdigest()
                print(f"MEMBER {member} {count} {digest}")


if __name__ == "__main__":
    verify()
