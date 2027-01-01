#!/usr/bin/env python3
"""Compare the actual production APK pair, independently of the signing job.

A successful check covers the APKs only. Installation, a moved world, inventory
and save reopening must be observed separately on a disposable Android target.
"""
import argparse
import json
from pathlib import Path
import subprocess
import sys

from verify_apk import PKG, NATIVE_RELEASE_MEMBER, enforce, run

OWNER_CERT = "4a7206a2417cbe0369b512351d5523f12bd4766003e2646587770a4438b3b47f"
NIGHTJAR = "53ece2a404611d71fa6c58cbde6a227221ecc13ee45fa6a159731426bd6f81b8"
SWOOP = "8f88cb89fcf37f40f1c4ca49552fae31889ee9d6ea36767915f0fa0fa8c01660"
KILNWING = "7dad7f0b113adb3805d84c5b637eb718c99a2440d50208e63a670ab33503409c"
WINGOVER = "64d54e2f02a8f8f5fdcee84372b082016690b62676a5893f4153888ca396a391"
WAYSIDE = "3a217b394cbb46107b8a7ac97dd566a4fb24962078e1c19ed8930746467cc73b"
BOWER = "9652127e7fbd0c0ff7b83b0e45a1119c10ebc818bf70cf00c19d8fbe190d5eb4"
SORREL = "e0ac410b693bfa51590d90b3f7a2064a276932f00dae164822f47f9d5d13e66a"
SQUALL = "48ed37e00b5d0d3ba4903efe5391b70e3024f98f4e337cf1d5ffa7668914e5a6"
HEDGEROW = "a1692ac0eae59ae00e4335a7288fe857b229570f9621aa712836edb739e7c2a3"
HOMEWARD = "1631d41def4ee5c3115f32c35aa239db57c5e8d587620e378a44f5f032a4bdb3"
WINDFALL = "dd2c70bfc3a4c7a73958314f7b092915e997de4a9d5ad7cf02f29eba02109dc1"
DIPTYCH = "29afc67d5dfe21442f8e91a212a7c8178acc05c7c6fe0bdbcba4aba48996bfbb"
THIMBLEWICK = "f8d2a0624d86c70bb00792715a8e6af0086a60029c8479e15b9b83f4d7e77df8"
GABLE = "98b540a33967ab600c4c4b8fe35f0d0d8f502db35a16db0f94be195338298d56"
FOXGLOVE = "e2719e09c3ff681e02e254e240122edc8be503b8853683f3fcb0cf1ea2ebd179"
BUTTONWOOD = "0d0ffe91feaf540153f5a42ce3af936e1a00231bd9aa3e9e81b8a126afaef240"
GILLSONG = "ffa1a38d9a55e0166adc553275d6e071f898b062985d159d8fc8cbe712107447"
SPINDRIFT = "5afc649971d8cbd24acad341264a9579af1245d0daa27ff39a986dbb71e44a07"
SILKSTEP = "0e2b2ce1278bfa8d8f2279e3da8405bac3c40484f89238cd9ee14eaaaf00ff59"
MARQUETRY = "c80c57fcb317d4c4b26a83e2554ec500542a63a3eff3f48aa5bca3677f3c4d1e"
SHUTTLE = "313d3ddab8185c1701f9c8b75e32bbab24c149c2d6c8ba0305de96a8a99859a7"
PASTERN = "6550c3d1a69c5a3964bc97c1d4bf8e21472be4b3870ebfce20e5f975b51255db"
VELVETDEEP = "13fba2cd15a75eab4be1f96ea43e9763b0b95ea1877766ad72dc2c3335fff4af"
HEELSTRIKE = "a78d1d815c15200bb78f96af97a579f28341cc603bfa490a2b5eca885a479523"
LACEWING = "693f83c155537f8ed28fa5619b5a75611d61c92042dea716b4b25c85a07f3c08"
WHALEFALL = "90a3432d71de2180273f860018dddf9d080402c600a917a1c87c3434c03770be"
ARCFALL = "e0d0a0481270cb898f4eb997bbd7b580c80bf1e5bdc56031216e44f415c87c18"
BRINEGLASS = "547cdf1a99203fba0be1f4d560c83dfd8bb5b0615b1f05ddcc9996996d70a9b6"
RELIQUARY = "34673ae8b2128f87540aeff7dbe3cff552db5aa8bbc320530445d3a910c9eb3b"
VELLUM = "7dbc8c033dd9be6820027794607d5f6196019f63247b92af871a04d264cd6e0b"
CROSSROADS = "29966e61cfab51f16b5dcfb821d3da776a05d3dccaed016d154f9c6041b477da"
BEDROCK = "b95a0936cb1ac0c1cdcd31f8872a06829ebd3bad44d6cc2a3dd6c1bf33099c4a"
WAYKEEPER = "c88794575721d138195d692ebcc8da060d72fdc2b2178aee5c642cf5c9738120"
HORIZON = "8bf4722cf545b99244a86d7c2fc380ace26d3c6795d92a2ac4eb79410db1a0bc"
KINROOT = "96288fc92852c1aa091c8892586af46af3cdff32f8b8f702d6b1826e16d28998"
HEARTH = "3c9ae14bfbc136d29e0f52868faf931a23ca67025013891a1105c4a6a6426e8e"
GLASSWAKE = "454129387a9967b6e9be6de6c31656589a54a99a2a74e561eb83e505d74c1335"
TWINROOT = "8c17754f4cffafbed6ddefa5eec4517ded1a189f7e9247cb46d8304b823ab1c8"
STARDRIFT = "52bbf8f108be8da0f9136255bae8bca8760a4daad764c5c6314c233b05e70c7a"
WATERSIGN = "963c1b556552f0c80299e00633ce2a558560ea5288e7263313c841fcc8af9aed"
COUNTERMARK = "5be480dcf56f2d98b401b98978f037959cae2f08daa1c768ff9a1e4c7d2fc339"
RAINWARD = "da72064e0c72c45279e09abe6c344f76a71331b51157ff8ae5308cb65457fa82"
PATHLIGHT = "603799c460d86f0d61e1186f5157bc6a7f6120b40bcaf832311224b9be5b409b"
SEEDKIN = "14e67fa78dcd53463eb2bfeba7731170d1330f8186dac68c970342d6014ab297"
DRYSTONE = "7d98ec40daee8d32f15ea0c6a0754211c2cc93a90127ab27c1bd73c7dc998d3a"
STARWEAVE = "17a2d79ce7f822b634adebfdcf99c867ba20250ba0b39a5e936e513f0aa56219"
KILNFALL = "06edda6ee639d34a900d3b62a9728207165ad578ce442e7094fb361471354411"
WAYFIRE = "819c99e5d1d1af3ee48e0fdb717e07f0dbf255f9822f82327a346c5e193fbdb1"
COUNTERLIGHT = "a9bd61091b69d994dc7edb9be5d8bb42d5c451519355e0ae821985de85982dee"
SKYSTEP = "e417cda66634f77e670080ce93efbfd1906d67b122f4f823402a6ce2b8318eba"
MOONREACH = "99f64bd320babb403a1718adb6feefe47f65632ce692a3e1df46062504d40cc8"
RAINFORGE = "b6b07d228114918a2ce396b739dad1739fe9e3b54cc30d12051c1c484d813ac3"
AFTERCURRENT = "943dc8eae61548d37e6414ac2cca09c24033b74b315be68ad6129fb12c92403b"
SPELLFLIGHT = "2142b832f4a6beaf7a134fc7aada5aec0960bb47e5e82ef9a90b3e0cc2c4d61f"
PARALLAX = "5ba347eeacab559d7db5724315ed8198df048676d36251de556defd28a20071d"
AURELIA = "07927a13d60dc70881e3f71dac8236fd49960c2dac55df6ba0261f869ebe4017"
HEARTSTRIKE = "6c3d754044bbe3300b234d27af4213d84862159aa7769a0b9fd2366a786e6e58"
RAINLINE = "414a960e013cd4ef5f9e06445ae97f0ba4e7485650f7df489e28fef70baf4766"
WAYFARER = "a811b9b9db385462a7fd52681f208ef32a10ca0c3599960048e90c6d1823cc1c"
OVERDRIVE = "fde6ae130c9497450f1652291515178c3b2546b8e827997d1990045f5b7d638b"
CONVERGENCE = "a40afa4c919dd7f2d0f739fd138bfbaa5629bad30c2f220001f7c90671bc63e9"


def verified(apk, tools):
    # Use the same movie, manifest, ELF, signer and alignment verifier as release.
    result = subprocess.run([sys.executable, Path(__file__).with_name("verify_apk.py"),
                             apk, "--build-tools", tools, "--kind", "release", "--owner-cert", OWNER_CERT],
                            text=True, capture_output=True, timeout=180)
    enforce(result.returncode == 0, f"{apk.name}: {result.stderr.strip()[:240]}")
    record = json.loads(result.stdout)
    manifest = run(tools / "aapt", "dump", "badging", apk).splitlines()
    enforce("sdkVersion:'26'" in manifest and "targetSdkVersion:'35'" in manifest,
            "Unexpected required or target Android SDK")
    return record


def version_name_for_code(code):
    return "0.1.0" if code == 133 else f"0.0.{code}"


def upgrade_target(previous_sha256, first):
    """Keep the APK gate and installed-version check on the same release path."""
    # Only exact published baselines can skip internal development builds.
    if previous_sha256 == PASTERN or first == 132:
        enforce(first == 132 and previous_sha256 == PASTERN, "Expected the published Pastern baseline")
        return 133
    enforce(first < 133, "No qualified release path from this version")
    if previous_sha256 == SHUTTLE or first == 131:
        enforce(first == 131 and previous_sha256 == SHUTTLE, "Expected the published Shuttle baseline")
        return 132
    enforce(first < 132, "No qualified release path from this version")
    if previous_sha256 == MARQUETRY or first == 130:
        enforce(first == 130 and previous_sha256 == MARQUETRY, "Expected the published Marquetry baseline")
        return 131
    enforce(first < 131, "No qualified release path from this version")
    if previous_sha256 == SILKSTEP or first == 129:
        enforce(first == 129 and previous_sha256 == SILKSTEP, "Expected the published Silkstep baseline")
        return 130
    enforce(first < 130, "No qualified release path from this version")
    if previous_sha256 == SPINDRIFT or first == 128:
        enforce(first == 128 and previous_sha256 == SPINDRIFT, "Expected the published Spindrift baseline")
        return 129
    enforce(first < 129, "No qualified release path from this version")
    if previous_sha256 == GILLSONG or first == 127:
        enforce(first == 127 and previous_sha256 == GILLSONG, "Expected the published Gillsong baseline")
        return 128
    enforce(first < 128, "No qualified release path from this version")
    if previous_sha256 == BUTTONWOOD or first == 126:
        enforce(first == 126 and previous_sha256 == BUTTONWOOD, "Expected the published Buttonwood baseline")
        return 127
    enforce(first < 127, "No qualified release path from this version")
    if previous_sha256 == FOXGLOVE or first == 125:
        enforce(first == 125 and previous_sha256 == FOXGLOVE, "Expected the published Foxglove baseline")
        return 126
    enforce(first < 126, "No qualified release path from this version")
    if previous_sha256 == GABLE or first == 124:
        enforce(first == 124 and previous_sha256 == GABLE, "Expected the published Gable baseline")
        return 125
    enforce(first < 125, "No qualified release path from this version")
    if previous_sha256 == THIMBLEWICK or first == 123:
        enforce(first == 123 and previous_sha256 == THIMBLEWICK, "Expected the published Thimblewick baseline")
        return 124
    enforce(first < 124, "No qualified release path from this version")
    if previous_sha256 == DIPTYCH or first == 122:
        enforce(first == 122 and previous_sha256 == DIPTYCH, "Expected the published Diptych baseline")
        return 123
    enforce(first < 123, "No qualified release path from this version")
    if previous_sha256 == WINDFALL or first == 121:
        enforce(first == 121 and previous_sha256 == WINDFALL, "Expected the published Windfall baseline")
        return 122
    enforce(first < 122, "No qualified release path from this version")
    if previous_sha256 == HOMEWARD or first == 120:
        enforce(first == 120 and previous_sha256 == HOMEWARD, "Expected the published Homeward baseline")
        return 121
    enforce(first < 121, "No qualified release path from this version")
    if previous_sha256 == HEDGEROW or first == 119:
        enforce(first == 119 and previous_sha256 == HEDGEROW, "Expected the published Hedgerow baseline")
        return 120
    enforce(first < 120, "No qualified release path from this version")
    if previous_sha256 == SQUALL or first == 118:
        enforce(first == 118 and previous_sha256 == SQUALL, "Expected the published Squall baseline")
        return 119
    enforce(first < 119, "No qualified release path from this version")
    if previous_sha256 == SORREL or first == 117:
        enforce(first == 117 and previous_sha256 == SORREL, "Expected the published Sorrel baseline")
        return 118
    enforce(first < 118, "No qualified release path from this version")
    if previous_sha256 == BOWER or first == 116:
        enforce(first == 116 and previous_sha256 == BOWER, "Expected the published Bower baseline")
        return 117
    enforce(first < 117, "No qualified release path from this version")
    if previous_sha256 == WAYSIDE or first == 115:
        enforce(first == 115 and previous_sha256 == WAYSIDE, "Expected the published Wayside baseline")
        return 116
    enforce(first not in range(94, 116), "Development builds are not published baselines")
    if previous_sha256 == WINGOVER or first == 93:
        enforce(first == 93 and previous_sha256 == WINGOVER, "Expected the published Wingover baseline")
        return 116
    if previous_sha256 == VELVETDEEP:
        enforce(first == 84, "Expected the published Velvetdeep baseline")
        return 93
    if previous_sha256 == HEELSTRIKE:
        enforce(first == 72, "Expected the published Heelstrike baseline")
        return 84
    if previous_sha256 == LACEWING:
        enforce(first == 62, "Expected the published Lacewing baseline")
        return 72
    if previous_sha256 == WHALEFALL:
        enforce(first == 53, "Expected the published Whalefall baseline")
        return 62
    if previous_sha256 == ARCFALL:
        enforce(first == 50, "Expected the published Arcfall baseline")
        return 53
    if previous_sha256 == BRINEGLASS:
        enforce(first == 47, "Expected the published Brineglass baseline")
        return 50
    if previous_sha256 == CROSSROADS:
        enforce(first == 33, "Expected the published Crossroads baseline")
        return 42
    return first + 1


def compare(previous, current):
    if previous["sha256"] == CONVERGENCE:
        first = 3
        enforce(current["sha256"] == OVERDRIVE, "Expected the published v0.0.4 APK")
    elif previous["sha256"] == RAINFORGE:
        first = 12
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE),
                "Expected a new Moonreach candidate")
    elif previous["sha256"] == NIGHTJAR:
        first = 44
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR),
                "Expected a new Swoop candidate")
    elif previous["sha256"] == SWOOP:
        first = 45
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP),
                "Expected a new Kilnwing candidate")
    elif previous["sha256"] == KILNWING:
        first = 46
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING),
                "Expected a new Brineglass candidate")
    elif previous["sha256"] == PASTERN:
        first = 132
        enforce(len(current["sha256"]) == 64 and set(current["sha256"]) <= set("0123456789abcdef"),
                "Expected a canonical SHA-256 for The Last Lantern")
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING, HEELSTRIKE, VELVETDEEP, WINGOVER, WAYSIDE, BOWER, SORREL, SQUALL, HEDGEROW, HOMEWARD, WINDFALL, DIPTYCH, THIMBLEWICK, GABLE, FOXGLOVE, BUTTONWOOD, GILLSONG, SPINDRIFT, SILKSTEP, MARQUETRY, SHUTTLE, PASTERN),
                "Expected a new The Last Lantern candidate")
    elif previous["sha256"] == SHUTTLE:
        first = 131
        enforce(len(current["sha256"]) == 64 and set(current["sha256"]) <= set("0123456789abcdef"),
                "Expected a canonical SHA-256 for Pastern")
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING, HEELSTRIKE, VELVETDEEP, WINGOVER, WAYSIDE, BOWER, SORREL, SQUALL, HEDGEROW, HOMEWARD, WINDFALL, DIPTYCH, THIMBLEWICK, GABLE, FOXGLOVE, BUTTONWOOD, GILLSONG, SPINDRIFT, SILKSTEP, MARQUETRY, SHUTTLE),
                "Expected a new Pastern candidate")
    elif previous["sha256"] == MARQUETRY:
        first = 130
        enforce(len(current["sha256"]) == 64 and set(current["sha256"]) <= set("0123456789abcdef"),
                "Expected a canonical SHA-256 for Shuttle")
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING, HEELSTRIKE, VELVETDEEP, WINGOVER, WAYSIDE, BOWER, SORREL, SQUALL, HEDGEROW, HOMEWARD, WINDFALL, DIPTYCH, THIMBLEWICK, GABLE, FOXGLOVE, BUTTONWOOD, GILLSONG, SPINDRIFT, SILKSTEP, MARQUETRY),
                "Expected a new Shuttle candidate")
    elif previous["sha256"] == SILKSTEP:
        first = 129
        enforce(len(current["sha256"]) == 64 and set(current["sha256"]) <= set("0123456789abcdef"),
                "Expected a canonical SHA-256 for Marquetry")
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING, HEELSTRIKE, VELVETDEEP, WINGOVER, WAYSIDE, BOWER, SORREL, SQUALL, HEDGEROW, HOMEWARD, WINDFALL, DIPTYCH, THIMBLEWICK, GABLE, FOXGLOVE, BUTTONWOOD, GILLSONG, SPINDRIFT, SILKSTEP),
                "Expected a new Marquetry candidate")
    elif previous["sha256"] == SPINDRIFT:
        first = 128
        enforce(len(current["sha256"]) == 64 and set(current["sha256"]) <= set("0123456789abcdef"),
                "Expected a canonical SHA-256 for Silkstep")
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING, HEELSTRIKE, VELVETDEEP, WINGOVER, WAYSIDE, BOWER, SORREL, SQUALL, HEDGEROW, HOMEWARD, WINDFALL, DIPTYCH, THIMBLEWICK, GABLE, FOXGLOVE, BUTTONWOOD, GILLSONG, SPINDRIFT),
                "Expected a new Silkstep candidate")
    elif previous["sha256"] == GILLSONG:
        first = 127
        enforce(len(current["sha256"]) == 64 and set(current["sha256"]) <= set("0123456789abcdef"),
                "Expected a canonical SHA-256 for Spindrift")
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING, HEELSTRIKE, VELVETDEEP, WINGOVER, WAYSIDE, BOWER, SORREL, SQUALL, HEDGEROW, HOMEWARD, WINDFALL, DIPTYCH, THIMBLEWICK, GABLE, FOXGLOVE, BUTTONWOOD, GILLSONG),
                "Expected a new Spindrift candidate")
    elif previous["sha256"] == BUTTONWOOD:
        first = 126
        enforce(len(current["sha256"]) == 64 and set(current["sha256"]) <= set("0123456789abcdef"),
                "Expected a canonical SHA-256 for Gillsong")
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING, HEELSTRIKE, VELVETDEEP, WINGOVER, WAYSIDE, BOWER, SORREL, SQUALL, HEDGEROW, HOMEWARD, WINDFALL, DIPTYCH, THIMBLEWICK, GABLE, FOXGLOVE, BUTTONWOOD),
                "Expected a new Gillsong candidate")
    elif previous["sha256"] == FOXGLOVE:
        first = 125
        enforce(len(current["sha256"]) == 64 and set(current["sha256"]) <= set("0123456789abcdef"),
                "Expected a canonical SHA-256 for Buttonwood")
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING, HEELSTRIKE, VELVETDEEP, WINGOVER, WAYSIDE, BOWER, SORREL, SQUALL, HEDGEROW, HOMEWARD, WINDFALL, DIPTYCH, THIMBLEWICK, GABLE, FOXGLOVE),
                "Expected a new Buttonwood candidate")
    elif previous["sha256"] == GABLE:
        first = 124
        enforce(len(current["sha256"]) == 64 and set(current["sha256"]) <= set("0123456789abcdef"),
                "Expected a canonical SHA-256 for Foxglove")
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING, HEELSTRIKE, VELVETDEEP, WINGOVER, WAYSIDE, BOWER, SORREL, SQUALL, HEDGEROW, HOMEWARD, WINDFALL, DIPTYCH, THIMBLEWICK, GABLE),
                "Expected a new Foxglove candidate")
    elif previous["sha256"] == THIMBLEWICK:
        first = 123
        enforce(len(current["sha256"]) == 64 and set(current["sha256"]) <= set("0123456789abcdef"),
                "Expected a canonical SHA-256 for Gable")
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING, HEELSTRIKE, VELVETDEEP, WINGOVER, WAYSIDE, BOWER, SORREL, SQUALL, HEDGEROW, HOMEWARD, WINDFALL, DIPTYCH, THIMBLEWICK),
                "Expected a new Gable candidate")
    elif previous["sha256"] == DIPTYCH:
        first = 122
        enforce(len(current["sha256"]) == 64 and set(current["sha256"]) <= set("0123456789abcdef"),
                "Expected a canonical SHA-256 for Thimblewick")
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING, HEELSTRIKE, VELVETDEEP, WINGOVER, WAYSIDE, BOWER, SORREL, SQUALL, HEDGEROW, HOMEWARD, WINDFALL, DIPTYCH),
                "Expected a new Thimblewick candidate")
    elif previous["sha256"] == WINDFALL:
        first = 121
        enforce(len(current["sha256"]) == 64 and set(current["sha256"]) <= set("0123456789abcdef"),
                "Expected a canonical SHA-256 for Diptych")
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING, HEELSTRIKE, VELVETDEEP, WINGOVER, WAYSIDE, BOWER, SORREL, SQUALL, HEDGEROW, HOMEWARD, WINDFALL),
                "Expected a new Diptych candidate")
    elif previous["sha256"] == HOMEWARD:
        first = 120
        enforce(len(current["sha256"]) == 64 and set(current["sha256"]) <= set("0123456789abcdef"),
                "Expected a canonical SHA-256 for Windfall")
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING, HEELSTRIKE, VELVETDEEP, WINGOVER, WAYSIDE, BOWER, SORREL, SQUALL, HEDGEROW, HOMEWARD),
                "Expected a new Windfall candidate")
    elif previous["sha256"] == HEDGEROW:
        first = 119
        enforce(len(current["sha256"]) == 64 and set(current["sha256"]) <= set("0123456789abcdef"),
                "Expected a canonical SHA-256 for Homeward")
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING, HEELSTRIKE, VELVETDEEP, WINGOVER, WAYSIDE, BOWER, SORREL, SQUALL, HEDGEROW),
                "Expected a new Homeward candidate")
    elif previous["sha256"] == SQUALL:
        first = 118
        enforce(len(current["sha256"]) == 64 and set(current["sha256"]) <= set("0123456789abcdef"),
                "Expected a canonical SHA-256 for Hedgerow")
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING, HEELSTRIKE, VELVETDEEP, WINGOVER, WAYSIDE, BOWER, SORREL, SQUALL),
                "Expected a new Hedgerow candidate")
    elif previous["sha256"] == SORREL:
        first = 117
        enforce(len(current["sha256"]) == 64 and set(current["sha256"]) <= set("0123456789abcdef"),
                "Expected a canonical SHA-256 for Squall")
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING, HEELSTRIKE, VELVETDEEP, WINGOVER, WAYSIDE, BOWER, SORREL),
                "Expected a new Squall candidate")
    elif previous["sha256"] == BOWER:
        first = 116
        enforce(len(current["sha256"]) == 64 and set(current["sha256"]) <= set("0123456789abcdef"),
                "Expected a canonical SHA-256 for Sorrel")
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING, HEELSTRIKE, VELVETDEEP, WINGOVER, WAYSIDE, BOWER),
                "Expected a new Sorrel candidate")
    elif previous["sha256"] in (WINGOVER, WAYSIDE):
        first = 115 if previous["sha256"] == WAYSIDE else 93
        enforce(len(current["sha256"]) == 64 and set(current["sha256"]) <= set("0123456789abcdef"),
                "Expected a canonical SHA-256 for Bower")
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING, HEELSTRIKE, VELVETDEEP, WINGOVER, WAYSIDE),
                "Expected a new Bower candidate")
    elif previous["sha256"] == VELVETDEEP:
        first = 84
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING, HEELSTRIKE, VELVETDEEP),
                "Expected a new Wingover candidate")
    elif previous["sha256"] == HEELSTRIKE:
        first = 72
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING, HEELSTRIKE),
                "Expected a new Velvetdeep candidate")
    elif previous["sha256"] == LACEWING:
        first = 62
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL, LACEWING),
                "Expected a new Heelstrike candidate")
    elif previous["sha256"] == WHALEFALL:
        first = 53
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL, WHALEFALL),
                "Expected a new Lacewing candidate")
    elif previous["sha256"] == ARCFALL:
        first = 50
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS, ARCFALL),
                "Expected a new Whalefall candidate")
    elif previous["sha256"] == BRINEGLASS:
        first = 47
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY, NIGHTJAR, SWOOP, KILNWING, BRINEGLASS),
                "Expected a new Arcfall candidate")
    elif previous["sha256"] == RELIQUARY:
        first = 43
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM, RELIQUARY),
                "Expected a new Nightjar candidate")
    elif previous["sha256"] == VELLUM:
        first = 42
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS, VELLUM),
                "Expected a new Reliquary candidate")
    elif previous["sha256"] == CROSSROADS:
        first = 33
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK, CROSSROADS),
                "Expected a new Vellum candidate")
    elif previous["sha256"] == BEDROCK:
        first = 32
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER, BEDROCK),
                "Expected a new Crossroads candidate")
    elif previous["sha256"] == WAYKEEPER:
        first = 31
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON, WAYKEEPER),
                "Expected a new Bedrock candidate")
    elif previous["sha256"] == HORIZON:
        first = 30
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT, HORIZON),
                "Expected a new Waykeeper candidate")
    elif previous["sha256"] == KINROOT:
        first = 29
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH, KINROOT),
                "Expected a new Horizon candidate")
    elif previous["sha256"] == HEARTH:
        first = 28
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE, HEARTH),
                "Expected a new Kinroot candidate")
    elif previous["sha256"] == GLASSWAKE:
        first = 27
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT, GLASSWAKE),
                "Expected a new Hearth candidate")
    elif previous["sha256"] == TWINROOT:
        first = 26
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT, TWINROOT),
                "Expected a new Glasswake candidate")
    elif previous["sha256"] == STARDRIFT:
        first = 25
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN, STARDRIFT),
                "Expected a new Twinroot candidate")
    elif previous["sha256"] == WATERSIGN:
        first = 24
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK, WATERSIGN),
                "Expected a new Stardrift candidate")
    elif previous["sha256"] == COUNTERMARK:
        first = 23
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD, COUNTERMARK),
                "Expected a new Watersign candidate")
    elif previous["sha256"] == RAINWARD:
        first = 22
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT, RAINWARD),
                "Expected a new Countermark candidate")
    elif previous["sha256"] == PATHLIGHT:
        first = 21
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN, PATHLIGHT),
                "Expected a new Rainward candidate")
    elif previous["sha256"] == SEEDKIN:
        first = 20
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE, SEEDKIN),
                "Expected a new Pathlight candidate")
    elif previous["sha256"] == DRYSTONE:
        first = 19
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE, DRYSTONE),
                "Expected a new Seedkin candidate")
    elif previous["sha256"] == STARWEAVE:
        first = 18
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL, STARWEAVE),
                "Expected a new Drystone candidate")
    elif previous["sha256"] == KILNFALL:
        first = 17
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE, KILNFALL),
                "Expected a new Starweave candidate")
    elif previous["sha256"] == WAYFIRE:
        first = 16
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT, WAYFIRE),
                "Expected a new Kilnfall candidate")
    elif previous["sha256"] == COUNTERLIGHT:
        first = 15
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP, COUNTERLIGHT),
                "Expected a new Wayfire candidate")
    elif previous["sha256"] == SKYSTEP:
        first = 14
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH, SKYSTEP),
                "Expected a new Counterlight candidate")
    elif previous["sha256"] == MOONREACH:
        first = 13
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT, RAINFORGE, MOONREACH),
                "Expected a new Skystep candidate")
    elif previous["sha256"] == AFTERCURRENT:
        first = 11
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT, AFTERCURRENT),
                "Expected a new Rainforge candidate")
    elif previous["sha256"] == SPELLFLIGHT:
        first = 10
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX, SPELLFLIGHT),
                "Expected a new Aftercurrent candidate")
    elif previous["sha256"] == PARALLAX:
        first = 9
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA, PARALLAX),
                "Expected a new Spellflight candidate")
    elif previous["sha256"] == AURELIA:
        first = 8
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE, AURELIA),
                "Expected a new Parallax candidate")
    elif previous["sha256"] == HEARTSTRIKE:
        first = 7
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE, HEARTSTRIKE),
                "Expected a new Aurelia candidate")
    elif previous["sha256"] == RAINLINE:
        first = 6
        enforce(current["sha256"] not in (CONVERGENCE, OVERDRIVE, WAYFARER, RAINLINE),
                "Expected a new Heartstrike candidate")
    elif previous["sha256"] == WAYFARER:
        first = 5
        enforce(current["sha256"] not in (CONVERGENCE,OVERDRIVE,WAYFARER),"Expected a new Rainline candidate")
    else:
        first = 4
        enforce(previous["sha256"] == OVERDRIVE, "Expected the published v0.0.4 baseline")
        enforce(current["sha256"] == WAYFARER, "Expected the published Wayfarer APK")
    target = upgrade_target(previous["sha256"], first)
    for record, code in ((previous, first), (current, target)):
        version = version_name_for_code(code)
        enforce(record["package"] == PKG and record["certificate_sha256"] == OWNER_CERT,
                "Unexpected application ID or certificate")
        enforce(record["distribution"] == "release" and record["debuggable"] is False,
                "Only standard release APKs qualify")
        enforce((record["version_name"], record["version_code"]) == (version, code),
                f"Expected {version} ({code})")
        enforce(record["native_abis"] == ["arm64-v8a"] and record["native_library"] == NATIVE_RELEASE_MEMBER
                and record["native_load_alignment_min_bytes"] == 16384, "Unexpected runtime")
    enforce(previous["requested_permissions"] == current["requested_permissions"], "Changed permissions")
    return dict(previous=previous, current=current, package_upgrade_identity_valid=True,
                installation_verified_by_this_check=False, save_preservation_verified_by_this_check=False)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("previous", type=Path)
    parser.add_argument("current", type=Path)
    parser.add_argument("--build-tools", required=True, type=Path)
    parser.add_argument("--result", required=True, type=Path)
    args = parser.parse_args()
    try:
        enforce(args.result.resolve() not in (args.previous.resolve(), args.current.resolve())
                and not args.result.is_symlink(), "Output must be a separate regular file")
        report = compare(verified(args.previous, args.build_tools), verified(args.current, args.build_tools))
        args.result.write_text(json.dumps(report, indent=2, sort_keys=True) + "\n", encoding="utf-8")
        print("Production upgrade identity verified", report["previous"]["sha256"], "->", report["current"]["sha256"])
    except (ValueError, OSError, KeyError, subprocess.SubprocessError) as error:
        parser.exit(1, f"Upgrade rejected: {error}\n")


if __name__ == "__main__":
    main()
