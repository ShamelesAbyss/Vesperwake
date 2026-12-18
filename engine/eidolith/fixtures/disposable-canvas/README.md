# Disposable Android Canvas mining capture

These six unmodified members came from GitHub Actions run 50203455591, compact
gameplay job 154831746451, artifact 17184409929 (`vesperwake-prisma-emulator-compact`),
PR #97 at `249d1068`. The capture script reads only `cache/eidolith-live-canvas`
on the opted-in disposable PRISMA emulator. No save file was extracted.

Each 2,316-byte EDL1 member holds a 16-byte header and 1,150 two-byte tile records.
The Canvas witness holds 1,150 material IDs (0–6); the text witness contains
only seven decimal counters and viewport coordinates. No player data, device
identity, credentials, screenshots, or original world-save bytes are included.
The compact preview was seeded by the CI harness, not taken from a user's world.

`sha256sum --strict -c SHA256SUMS` checks the exact extracted members. The
Rust viewport probe separately checks Canvas/EDL1 agreement and puts both
phases under one fractional 137×73 camera. Six real mining edits are visible.
The independent scalar oracle emits packed RGBA for the Android lab only.
Host and Android GPU readbacks must match the oracle byte-for-byte; the
Android TextureView consumer check separately allows RGB tolerance.
