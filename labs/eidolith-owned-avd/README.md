# EIDOLITH owned AVD provisioning calibration

A separate, non-booting engineering check. It validates whether Google's
pinned command-line tools can provision the previous Pixel 7/API 35 default
x86_64 test profile into an owned SDK and home. It starts no emulator or ADB
server, contacts no device, installs no APK, and does not build, sign or release
the game. Any success message establishes private AVD configuration only.

Archive names, SHA-256 and byte lengths are fixed from official downloads.
We stage the exact archived SDK emulator and image packages so the SDK can
discover them without a synthetic descriptor; no archive is published.

Host scope: explicit isolated branch, GitHub-hosted runner, no credentials,
no workflow artifacts, no shared SDK changes and no references to the previously
stopped same-root instrumentation. This check is intentionally not a
substitute for independently proving an owned runtime and compositor.
