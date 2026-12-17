# PRISMA integration ledger for v0.0.2

The PRISMA integration starts from the shipped Genesis history plus its publication repair (`b70b690`). The first official release tag and signed artifact are unchanged. The release integrates the qualified code in a single consolidation commit. The original branch and pull request records are preserved separately; prior evidence stays attached to the commit on which it was measured.

| Pull requests | Pinned head(s) | Integrated work |
|---|---|---|
| #65, #66 | `213c89b`, `e2271e5` | Native two-thumb controls and contextual HUD, sprite terrain and Surveyor atlas, adaptive native audio and frame analysis tooling/raw emulator traces. |
| #67, #68 | `6647940`, `163d6a7` | Positional Glassback cues and separate movement-safe visual warning crest. |
| #69, #70 | `8f14d27`, `0b87419` | Bounded reusable terrain buffer and normalized controller axes using reported hardware ranges. |
| #71, #72, #73, #74 | `248e0e7`, `4b10c20`, `82ca512`, `8225d79` | Surveyor motion admission, material-specific footsteps, landing sounds weighted by authoritative impact speed, and original flight/landing poses. |
| #75, #76, #77 | `68c9107`, `14631de`, `fda705a` | Ordered review and reconciliation; floating controls across either authorized half, opt-in pinch, and contextual mining default for new profiles with explicit aim-only setting retained. |
| #78, #79 | `838b370`, `5859e59` | Biome-aware daytime compositions and movement-derived Mosskipper footfall/bob. |
| #81, #82 | `93db866`, `43e5ce2` | Bounded, reduced-motion-aware Steppe tuft sway and Glassback scuttle derived from live movement; #82 depends on #79. |

PR #80 (`0be80b1`) is an older signing repair from the owner account, not a PRISMA gameplay change. It is not included: Genesis main already retains the corrected ingestion behavior and the verified permanent certificate. No signing code, credentials, certificate or published artifact were changed by this integration.

## Compatibility and verification boundaries

- World serialization, world seed/slot identity, inventory codecs, and tile IDs are unchanged. The diff to `Sandbox` adds three read-only queries to the existing simulation. Existing byte/replay and save checks remain in the complete core test graph.
- The original application ID and production/preview trust boundaries are retained. Debug previews remain distinct packages; the default distribution still has no preview runtime or test instrumentation.
- PRISMA contributes native Canvas sprites, bounded bitmap batching and native SoundPool/MediaPlayer playback. It does not introduce Unity, network dependencies, production Vulkan rendering, or unverified hardware compatibility claims.
- The archived frame traces in #66 are historical and retained byte-for-byte. They are not performance results for the v0.0.2 build. Host synthesis tests and Android playback-state checks do not establish audibility or physical-device performance.
- The final candidate still requires native qualification on its exact binary after cinematic integration, including in-place upgrade and save/inventory persistence.
