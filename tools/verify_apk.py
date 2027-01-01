#!/usr/bin/env python3
"""Read-only qualification for standard Vesperwake APKs, not the preview renderer."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import struct
import zipfile

PKG = "com.shamelessabyss.vesperwake"
GENESIS_PREVIEW = PKG + ".preview.genesis"
PRISMA_PREVIEW = PKG + ".preview.prisma"
HEX = re.compile(r"[0-9a-fA-F]{64}\Z")
PACKAGE = re.compile(r"^package: name='([^']+)' versionCode='([1-9][0-9]*)' versionName='([^'\r\n]+)'", re.M)
SELF_PERMISSION = PKG + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
PERMISSION = re.compile(r"^uses-permission(?:-sdk-\d+)?: name='([^']+)'", re.M)
CERT = re.compile(r"^Signer #\d+ certificate SHA-256 digest:\s*([0-9a-fA-F]{64})\s*$", re.M)
OPTIONAL_BINARY = re.compile(r"\.(?:so(?:\.[0-9]+)*|spv)$", re.I)
PREPACKAGED_MEDIA = re.compile(r"(?:^res/raw(?:-[^/]+)?/|\.(?:aac|aiff?|flac|m4a|mp3|oga|ogg|opus|wav|mid|midi|mp4|m4v|mov|webm|3gp|mkv)$)", re.I)
MAX_APK_BYTES = 64 * 1024 * 1024
OPENING_ASSET = "assets/vesperwake-opening-cinematic.mp4"
# The older signed games contain only the film. Starting with Rainline,
# both seekable Vorbis masters must match the reviewed release bytes.
RAINLINE = {
    "assets/well-of-stars.ogg": (329350,"6122acd0807addb58b9fe98c58a39ee9a2f74cafe7a010a974e05e4c298c1685"),
    "assets/house-at-the-rainline.ogg": (2125914,"35e25f2c51a2f527df7dda2b530a83c8d27e40249a7a25b175b6dff34d61e7b1"),
}
OPENING_BYTES = 44_709_752
OPENING_SHA256 = "2506bc2bc9c202dee66a95c18b0c582dc3e3458d0711b413ca983c427e158000"

def enforce(condition, why):
    if not condition:
        raise ValueError(why)

def run(tool, *args):
    command = [str(tool)]
    if os.name == "nt" and Path(tool).name == "apksigner":
        # Invoke the SDK jar directly to keep APK paths out of cmd.exe.
        command = ["java", "-jar", str(Path(tool).parent / "lib" / "apksigner.jar")]
    result = subprocess.run([*command, *map(str, args)], check=False,
                            text=True, capture_output=True, timeout=45)
    enforce(result.returncode == 0, f"{Path(tool).name} rejected the APK (exit {result.returncode})")
    return result.stdout

def inspect_provider_surface(manifest, package):
    """Document picker is a client; no custom ContentProvider belongs in the app APK."""
    lines = manifest.splitlines()
    providers = [(i, len(match.group(1))) for i, line in enumerate(lines)
                 if (match := re.match(r"^( *)E: provider(?:\s|$)", line))]
    enforce(len(providers) <= 1, "unexpected APK content provider")
    for start, indentation in providers:
        body = []
        for line in lines[start+1:]:
            if line.strip() and len(line)-len(line.lstrip(" ")) <= indentation:
                break
            body.append(line)
        attrs = {}
        direct = " " * (indentation + 2)
        for line in body:
            if not line.startswith(direct + "A:"):
                continue
            match = re.fullmatch(r"A: android:(name|authorities|exported)(?:\(0x[0-9a-fA-F]+\))?=(.*)",
                                 line[len(direct):])
            enforce(match and match.group(1) not in attrs, "unexpected APK provider attribute")
            attrs[match.group(1)] = match.group(2)
        def declares(name, expected):
            value = re.escape(expected)
            return re.fullmatch(rf'"{value}"(?: \(Raw: "{value}"\))?', attrs.get(name, ""))
        enforce(declares("name", "androidx.startup.InitializationProvider") and
                declares("authorities", package + ".androidx-startup") and
                attrs.get("exported") == "(type 0x12)0x0",
                "unexpected or accessible APK content provider")
        enforce(not any(re.match(r"^ +E: (?:grant-uri-permission|path-permission)\b", line)
                        for line in body), "APK provider declares URI grants")


def inspect_component_surface(manifest, opening=False, debug=False):
    """Pin launcher and the observed, caller-guarded AndroidX tooling receiver."""
    lines = manifest.splitlines()

    def elements(start, stop, depth):
        for i in range(start, stop):
            match = re.match(r"^( *)E: ([\w-]+)(?:\s|$)", lines[i])
            if match and len(match[1]) == depth:
                end = i + 1
                while end < stop and (not lines[end].strip() or
                        len(lines[end]) - len(lines[end].lstrip(" ")) > depth):
                    end += 1
                yield match[2], i + 1, end

    def attrs(start, end, depth):
        result = {}
        for line in lines[start:end]:
            match = re.fullmatch(r" {%d}A: android:([\w-]+)(?:\(0x[0-9a-f]+\))?=(.*)" % depth, line)
            if match:
                enforce(match[1] not in result, "duplicate APK component attribute")
                result[match[1]] = match[2]
        return result

    def string(value, expected):
        value = value or ""
        escaped = re.escape(expected)
        return re.fullmatch(rf'"{escaped}"(?: \(Raw: "{escaped}"\))?', value) is not None

    tree = list(elements(0, len(lines), 2))
    enforce(len(tree) == 1 and tree[0][0] == "manifest", "unexpected APK manifest tree")
    apps = [(start, end) for name, start, end in elements(*tree[0][1:], 4) if name == "application"]
    enforce(len(apps) == 1, "expected exactly one APK application")
    launcher = receiver = field = False
    launcher_name = ".AwakeningActivity" if opening else ".MainActivity"
    for tag, start, end in elements(*apps[0], 6):
        if tag not in ("activity", "activity-alias", "receiver", "service"):
            continue  # Provider has an independent authority/grant check.
        entry = attrs(start, end, 8)
        name = entry.get("name")
        enforced_export = entry.get("exported") == "(type 0x12)0xffffffff"
        if tag == "activity" and string(name, PKG + launcher_name):
            enforce(not launcher and enforced_export and "permission" not in entry,
                    "unexpected APK launcher export or permission")
            launcher = True
            filters = [(("action", "android.intent.action.MAIN"),
                        ("category", "android.intent.category.LAUNCHER"))]
        elif opening and tag == "activity" and string(name, PKG + ".MainActivity"):
            enforce(not field and entry.get("exported") ==
                    ("(type 0x12)0xffffffff" if debug else "(type 0x12)0x0") and
                    "permission" not in entry, "unexpected expedition export or permission")
            field = True
            filters = []
        elif tag == "receiver" and string(name, "androidx.profileinstaller.ProfileInstallReceiver"):
            enforce(not receiver and enforced_export and string(entry.get("permission"), "android.permission.DUMP"),
                    "unexpected profile installer caller permission or export")
            receiver = True
            filters = [(("action", "androidx.profileinstaller.action." + action),) for action in
                       ("INSTALL_PROFILE", "SKIP_FILE", "SAVE_PROFILE", "BENCHMARK_OPERATION")]
        else:
            raise ValueError(f"unexpected APK {tag}")
        actual = [(child_start, child_end) for kind, child_start, child_end in elements(start, end, 8)
                  if kind == "intent-filter"]
        enforce(len(actual) == len(filters), f"unexpected APK {tag} filter count")
        for inner_start, inner_end in actual:
            values = list((kind, attrs(leaf_start, leaf_end, 12).get("name"))
                          for kind, leaf_start, leaf_end in elements(inner_start, inner_end, 10))
            matched = next((candidate for candidate in filters if len(candidate) == len(values)
                            and all(any(k == key and string(v, target) for k, v in values)
                                    for key, target in candidate)), None)
            enforce(matched is not None, f"unexpected APK {tag} intent filter")
            filters.remove(matched)
    enforce(launcher, "expected Vesperwake launcher activity")
    enforce(not opening or field, "expected Vesperwake expedition activity")


def inspect_text(badging, manifest, signature, kind, pinned=None):
    package = PACKAGE.search(badging)
    expected = {"preview":GENESIS_PREVIEW,"prisma":PRISMA_PREVIEW}.get(kind,PKG)
    enforce(package and package.group(1) == expected, "wrong Android package")
    if kind == "preview":
        enforce("application-label:'Vesperwake Genesis Preview'" in badging.splitlines(), "preview label is not distinct")
    if kind == "prisma":
        enforce("application-label:'Vesperwake Prisma Preview'" in badging.splitlines(), "Prisma label is not distinct")
    receiver_guard = expected + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
    requested = PERMISSION.findall(badging)
    enforce(all(name == receiver_guard for name in requested), "unexpected runtime or network permission")
    if requested:
        declared = re.findall(r"(?m)^    E: permission\b[^\n]*\n((?:      [^\n]+\n)+)", manifest)
        enforce(any(f'"{receiver_guard}"' in block and
                    re.search(r"android:protectionLevel[^\n]*\b0x2\s*$", block, re.M) for block in declared),
                "AndroidX self permission must be app-defined and signature-protected")
    enforce(not re.search(r"\b(?:WsiPreviewActivity|GenesisSmoke|WsiSmoke)\b", manifest), "experimental or test components bundled")
    enforce("E: instrumentation" not in manifest, "instrumentation bundled with the game")
    inspect_provider_surface(manifest, expected)
    inspect_component_surface(manifest, int(package.group(2)) >= 2, kind in ("debug", "preview", "prisma"))
    debuggable = "application-debuggable" in badging.splitlines()
    enforce(debuggable == (kind in ("debug", "preview", "prisma")), f"{kind} declaration conflicts with manifest debuggability")
    certificates = CERT.findall(signature)
    enforce(len(certificates) == 1, "expected exactly one verified signing certificate")
    certificate = certificates[0].lower()
    if kind == "release":
        enforce(pinned is not None and HEX.fullmatch(pinned), "release requires owner-pinned SHA-256 certificate")
        enforce(pinned.lower() == certificate, "release signing certificate differs from owner pin")
        enforce("Android Debug" not in signature, "debug signing identity cannot qualify as release")
        enforce(not package.group(3).endswith("-dev"), "development version cannot qualify as release")
    return {"package": package.group(1), "version_code": int(package.group(2)),
            "version_name": package.group(3), "debuggable": debuggable, "certificate_sha256": certificate,
            "requested_permissions": requested}

NATIVE_RELEASE_MEMBER = "lib/arm64-v8a/libvesper_eidolith.so"
DEBUG_X64_MEMBER = "lib/x86_64/libvesper_eidolith.so"

def uses_release_runtime(version_name, version_code):
    # Legacy 1 and 2 were Canvas-only. Reject mismatched or future tags
    # instead of qualifying an unknown build as an older Kotlin package.
    enforce((version_name, version_code) in (("0.0.1",1),("0.0.2",2),("0.0.3",3),("0.0.4",4),("0.0.5",5),("0.0.6",6),("0.0.7",7),("0.0.8",8),("0.0.9",9),("0.0.10",10),("0.0.11",11),("0.0.12",12),("0.0.13",13),("0.0.14",14),("0.0.15",15),("0.0.16",16),("0.0.17",17),("0.0.18",18),("0.0.19",19),("0.0.20",20),("0.0.21",21),("0.0.22",22),("0.0.23",23),("0.0.24",24),("0.0.25",25),("0.0.26",26),("0.0.27",27),("0.0.28",28),("0.0.29",29),("0.0.30",30),("0.0.31",31),("0.0.32",32),("0.0.33",33),("0.0.34",34),("0.0.35",35),("0.0.36",36),("0.0.37",37),("0.0.38",38),("0.0.39",39),("0.0.40",40),("0.0.41",41),("0.0.42",42),("0.0.43",43),("0.0.44",44),("0.0.45",45),("0.0.46",46),("0.0.47",47),("0.0.50",50),("0.0.53",53),("0.0.62",62),("0.0.72",72),("0.0.84",84),("0.0.93",93),("0.0.111",111),("0.0.115",115),("0.0.116",116),("0.0.117",117),("0.0.118",118),("0.0.119",119),("0.0.120",120),("0.0.121",121),("0.0.122",122),("0.0.123",123),("0.0.124",124),("0.0.125",125),("0.0.126",126),("0.0.127",127),("0.0.128",128),("0.0.129",129),("0.0.130",130),("0.0.131",131),("0.0.132",132),("0.1.0",133)),
            "unknown production version or code")
    return version_code >= 3


def inspect_native_library(archive, member, cpu):
    native = archive.getinfo(member)
    enforce(native.compress_type == zipfile.ZIP_STORED and 0 < native.file_size <= 16 * 1024 * 1024,
            "native library must be stored and within bounds")
    with archive.open(native) as source:
        image = source.read()
    enforce(len(image) >= 64 and image[:7] == b"\x7fELF\x02\x01\x01",
            "expected 64-bit little-endian ELF")
    kind, machine, ver = struct.unpack_from("<HHI", image, 16)
    enforce((kind, machine, ver) == (3, cpu, 1), f"expected matching shared ELF for {member}")
    offset, = struct.unpack_from("<Q", image, 32)
    size, count = struct.unpack_from("<HH", image, 54)
    enforce(size == 56 and 1 <= count <= 128 and 64 <= offset <= len(image) - size * count,
            "invalid ELF program header bounds")
    loads = 0
    for index in range(count):
        tag, _, start, va, _, filesz, memsz, align = struct.unpack_from("<IIQQQQQQ", image, offset + size * index)
        if tag == 1:
            loads += 1
            enforce(align >= 16384 and align & (align - 1) == 0 and (va - start) % align == 0
                    and filesz <= memsz and start + filesz <= len(image),
                    "native ELF LOAD segment lacks valid 16 KB alignment or bounds")
    enforce(loads > 0, "native ELF has no LOAD segments")


def inspect_archive(apk, opening=False, native_release=False, *, debug_x64=False, soundtrack=False):
    enforce(not (native_release and debug_x64), "debug runtime cannot qualify as release")
    enforce(apk.is_file() and not apk.is_symlink() and 0 < apk.stat().st_size <= MAX_APK_BYTES,
            "APK unavailable or outside the bounded size policy")
    with zipfile.ZipFile(apk) as archive:
        entries = archive.infolist()
        names = {entry.filename for entry in entries}
        enforce(len(names) == len(entries), "duplicate ZIP paths")
        enforce(len(entries) <= 20000 and sum(entry.file_size for entry in entries) <= 128 * 1024 * 1024,
                "APK expansion exceeds the bounded size policy")
        for name in names:
            enforce(not (name.startswith("/") or "\\" in name or ".." in name.split("/")), "unsafe ZIP path")
        enforce({"AndroidManifest.xml", "classes.dex"} <= names, "missing Android app payload")
        binaries = {name for name in names if OPTIONAL_BINARY.search(name)}
        required = {DEBUG_X64_MEMBER} if debug_x64 else ({NATIVE_RELEASE_MEMBER} if native_release else set())
        enforce(binaries == required,
                "unexpected or missing native libraries or SPIR-V in a standard APK")
        if native_release:
            inspect_native_library(archive, NATIVE_RELEASE_MEMBER, 183)
        if debug_x64:
            inspect_native_library(archive, DEBUG_X64_MEMBER, 62)
        bundled = {name for name in names if PREPACKAGED_MEDIA.search(name)}
        expected = {OPENING_ASSET} if opening else set()
        if soundtrack:
            enforce(opening, "score without opening")
            expected.update(RAINLINE)
        enforce(bundled == expected, "unexpected bundled media set")
        if soundtrack:
            for name, (length, digest) in RAINLINE.items():
                member = archive.getinfo(name)
                enforce(member.compress_type == zipfile.ZIP_STORED and member.file_size == length,
                        "soundtrack must be stored unchanged for direct offline playback")
                with archive.open(member) as stream:
                    enforce(hashlib.file_digest(stream,"sha256").hexdigest() == digest, "soundtrack SHA-256 mismatch")
        if opening:
            member = archive.getinfo(OPENING_ASSET)
            enforce(member.compress_type == zipfile.ZIP_STORED and member.file_size == OPENING_BYTES,
                    "opening master must be stored unchanged for direct offline playback")
            with archive.open(member) as film:
                enforce(hashlib.file_digest(film, "sha256").hexdigest() == OPENING_SHA256,
                        "opening master SHA-256 mismatch")
        enforce(archive.testzip() is None, "corrupt ZIP member")

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("apk", type=Path)
    parser.add_argument("--build-tools", required=True, type=Path)
    parser.add_argument("--kind", choices=["debug", "release", "preview", "prisma"], required=True)
    parser.add_argument("--debug-x86-64", action="store_true", dest="debug_x64")
    parser.add_argument("--owner-cert")
    parser.add_argument("--result", type=Path)
    params = parser.parse_args()
    if params.debug_x64 and params.kind == "release":
        parser.error("--debug-x86-64 requires a development package")
    try:
        full_path = params.apk.absolute()
        enforce(full_path.is_file() and not full_path.is_symlink() and
                0 < full_path.stat().st_size <= MAX_APK_BYTES, "APK unavailable or outside the bounded size policy")
        aapt = params.build_tools / "aapt"
        signer = params.build_tools / "apksigner"
        out = inspect_text(run(aapt, "dump", "badging", full_path),
                           run(aapt, "dump", "xmltree", full_path, "AndroidManifest.xml"),
                           run(signer, "verify", "--print-certs", full_path),
                           params.kind, params.owner_cert)
        opening = out["version_code"] >= 2
        native_release = params.kind == "release" and uses_release_runtime(out["version_name"], out["version_code"])
        inspect_archive(full_path, opening, native_release, debug_x64=params.debug_x64,
                        soundtrack=out["version_code"] >= 6)
        if out["version_code"] >= 6:
            out["soundtrack_sha256"] = {k:v[1] for k,v in RAINLINE.items()}
        if params.debug_x64:
            run(params.build_tools / "zipalign", "-c", "-P", "16", "4", full_path)
            out.update({"native_abis": ["x86_64"], "native_library": DEBUG_X64_MEMBER,
                        "native_load_alignment_min_bytes": 16384})
        if native_release:
            run(params.build_tools / "zipalign", "-c", "-P", "16", "4", full_path)
            out.update({"native_abis": ["arm64-v8a"], "native_library": NATIVE_RELEASE_MEMBER,
                        "native_load_alignment_min_bytes": 16384})
        if opening:
            out.update({"opening_cinematic_sha256": OPENING_SHA256, "opening_cinematic_bytes": OPENING_BYTES})
        with full_path.open("rb") as file:
            digest = hashlib.file_digest(file, "sha256").hexdigest()
        out.update({"file": full_path.name, "sha256": digest, "bytes": full_path.stat().st_size,
                    "distribution": params.kind, "installation_verified_by_this_check": False})
        record = json.dumps(out, indent=2, sort_keys=True) + "\n"
        if params.result is not None:
            params.result.write_text(record, encoding="utf-8")
        print(record, end="")
    except (ValueError, OSError, subprocess.SubprocessError, zipfile.BadZipFile) as error:
        parser.exit(1, f"APK rejected: {error}\n")

if __name__ == "__main__":
    main()
