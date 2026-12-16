# Vesperwake v0.0.1: release gate

The official APK uses the standard `com.shamelessabyss.vesperwake` application ID. Alpha `versionName` is `0.0.1`, version code is 1; future official versions must strictly increase the version code and maintain the owner signing identity. A separately identified Genesis preview can stay installed. A previous, differently signed debug APK with the same standard application ID cannot be updated in-place; Android refuses the signature mismatch. Do not promise a debug-to-release save migration or recommend removing a debug install without backing up any data the player needs.

Production signing is restricted to the original GitHub repository's verified main commit and trusted events. The build job has no owner credentials. The isolated signing step uses a temporary local PKCS12 with a private file mode, never logs or uploads the keystore, and rejects missing credentials, a changed alias, debug packaging, the wrong version or any signing certificate other than:

`22:9A:11:DE:29:13:8D:C6:8D:5F:97:41:53:C3:4F:DC:4A:B8:F7:E6:B6:F7:1B:AF:88:CE:F7:AC:D1:A1:87:E0`

No test build or development key can stand in for the owner release. The signed Android job uses the finished APK, not a debug build or a separately signed instrumentation package. After gameplay and save-reopen pass: check the output checksums, attach the actual screenshot and install evidence, tag the tested source SHA, publish a normal GitHub **development** release, and download the published bytes to compare their hash with the qualified APK. Do not retarget, force-push, or replace any existing published tag or asset. Keep the memorial unchanged.

The smoke reads and validates both complete PNGs; the assembly stage requires each exact role, SHA-256, dimensions, source revision and CI run again before packaging. This prevents stale or mismatched capture transport from qualifying. It is not image attestation. Keep the same signed APK runtime, results and fresh gameplay evidence coupled throughout the release.
