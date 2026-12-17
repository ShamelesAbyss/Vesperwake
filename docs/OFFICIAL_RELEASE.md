# Vesperwake v0.0.1: release gate

The official APK uses the standard `com.shamelessabyss.vesperwake` application ID. Alpha `versionName` is `0.0.1`, version code is 1; future official versions must strictly increase the version code and maintain the owner signing identity. A separately identified Genesis preview can stay installed. A previous, differently signed debug APK with the same standard application ID cannot be updated in-place; Android refuses the signature mismatch. Do not promise a debug-to-release save migration or recommend removing a debug install without backing up any data the player needs.

Production signing is restricted to the original GitHub repository's verified main commit and trusted events. The `release` environment is restricted to `main`, requires explicit owner approval, and disables administrator bypass. The unsigned job can run on a manual dispatch from trusted main; the signing job is held until the owner chooses **Review deployments**. No private key values are transferred. The build job has no owner credentials. The isolated signing step uses a temporary local PKCS12 with a private file mode, never logs or uploads the keystore, and rejects missing credentials, a changed alias, debug packaging, the wrong version or any signing certificate other than:

`4A:72:06:A2:41:7C:BE:03:69:B5:12:35:1D:55:23:F1:2B:D4:76:60:03:E2:64:65:87:77:0A:44:38:B3:B4:7F`

This is the owner-verified identity for the first public signing. The superseded certificate is not accepted. The publication job independently verifies the downloaded signed artifact with Android Build Tools before it can publish.

No test build or development key can stand in for the owner release. The signed Android job uses the finished APK, not a debug build or a separately signed instrumentation package. After gameplay and save-reopen pass: check the output checksums, attach the actual screenshot and install evidence, tag the tested source SHA, publish a normal GitHub **development** release, and download the published bytes to compare their hash with the qualified APK. Do not retarget, force-push, or replace any existing published tag or asset. Keep the memorial unchanged.

The smoke reads and validates both complete PNGs; the assembly stage requires each exact role, SHA-256, dimensions, source revision and CI run again before packaging. This prevents stale or mismatched capture transport from qualifying. It is not image attestation. Keep the same signed APK runtime, results and fresh gameplay evidence coupled throughout the release.
