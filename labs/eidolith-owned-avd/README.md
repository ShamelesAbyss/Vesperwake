# EIDOLITH owned AVD provisioning calibration

A separate, non-booting engineering check. It validates whether Google's
pinned command-line tools can provision the previous Pixel 7/API 35 default
x86_64 test profile into an owned SDK and home. It starts no emulator or ADB
server, contacts no device, installs no APK, and does not build, sign or release
the game. Any success message establishes private AVD configuration only.

Archive names, SHA-256 and byte lengths are fixed from official downloads.
The previous clean-extraction attempt showed that avdmanager does not discover
an emulator LocalPackage from source.properties alone. Use the genuine
SDK-manager-registered package in the disposable runner SDK. If absent, try
the existing hosted SDK's official installer with no input and no new license
acceptance. Require exact revision and archive member equality before copying
the registered package into the private SDK, then reverify before avdmanager.
Do not hand-author any SDK metadata. No archive is published.

Host scope: explicit isolated branch, GitHub-hosted runner, no credentials,
no workflow artifacts, no persistent SDK changes and no references to the previously
stopped same-root instrumentation. This check is intentionally not a
substitute for independently proving an owned runtime and compositor.
