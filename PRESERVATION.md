# Preservation · The Last Lantern

## What is frozen

The final playable baseline is Pastern v0.0.132 (`522b2af708cd7fb46172391a11241a8665f05ecc`). The documentation-only pre-archive main snapshot is `d501af54ce9ee69da7c7aae83e79bae5487a51f5`. Final changes are documentation, original repository-only farewell artwork, and production version metadata. Keep upstream EIDOLITH, historical tags, original assets, licenses, and separate experimental branches distinct from the final playable source.

EIDOLITH **v0.7.0 PROMETHEUS** is vendored at `6851ad796e3737eb67159230f6e91e65a071a9bf`. The [WorldForge pin](tools/worldforge_pin.py) checks the vendored source against its lock. The engine is not fetched from a moving branch during reproduction.

## Retrieve and check the release

The [official release](https://github.com/ShamelesAbyss/Vesperwake/releases/tag/v0.1.0) lists the version, exact target and verification record. Get the signed APK and complete source ZIP there, plus `SHA256SUMS.txt`. Compare the computed file digests with that file (PowerShell: `Get-FileHash -Algorithm SHA256 <file>`; Unix: `sha256sum -c SHA256SUMS.txt`). The Android package is `com.shamelessabyss.vesperwake`, version code 133, and its production certificate SHA-256 is:

`4a7206a2417cbe0369b512351d5523f12bd4766003e2646587770a4438b3b47f`

Verify with Android Build Tools `apksigner verify --verbose --print-certs`. Do not install a differently signed build over a production installation. Do not delete the app to resolve an update problem; preserve a `.vwse` export first.

## Reproduce the source build

Use a Git checkout at the release tag to reproduce the embedded source identity. The matching source ZIP is an offline snapshot of the tracked files; it does not contain Git metadata. The source retains the Gradle settings, Android manifests, lockfiles, shaders, asset licenses and authoritative world-generation code. The preserved build environment is documented in the [Pastern build guide](PASTERN_README.md#build) and the [production workflow used for the frozen baseline](.github/workflows/android-official-v0132.yml): JDK 21, Gradle 8.11.1, Android SDK 35, Build Tools 35.0.0, NDK 27.2.12479018 and CMake 3.22.1. Use the exact pinned Rust toolchain documented by the release verification record.

The ARM64 native Rust archive is built before Gradle so the production configuration can link its Direct Vulkan runtime. Use the same production configuration and no QA flags. The public archive does not include the owner's signing key, passwords, private SDK settings, local saves, cache directories, or private branch backup. A rebuild without the owner’s signing identity is not a production upgrade.

## Archive boundaries

The tracked source preserves the soundtrack masters and runtime recordings already authorized for the project, existing game/artwork source, and the original silent opening film. See the [asset provenance](docs/ASSET_PROVENANCE.md), [soundtrack guide](soundtrack/README.md), [tree licenses](LICENSE) and source for their notices. No off-repository private assets or accounts are included in public release downloads.

The private archival location is `D:\Archives\Vesperwake\The-Last-Lantern\`. Its separate Git backup preserves history and reachable development refs; it is not part of the public release. Review its local manifest for the captured refs, source commit and SHA-256 checks. A portable world export is a separate kind of archive; the final source ZIP or Git history cannot restore your in-game world.

To inspect a recovered Git backup, verify it as described in the local manifest, inspect refs before writing changes, and check out `v0.1.0` in a fresh directory. Do not run or publish unfinished branches as part of the final release.

The final production build uses Rust 1.100.1. The exact production flags and build commands are archived in [the Build 133 workflow](.github/workflows/android-official-v0133.yml).
