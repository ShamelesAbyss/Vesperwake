# Live Android Canvas → Rust viewport proof

The optional evidence hook is only for GenesisSmoke's already-authorized,
disposable PRISMA gameplay scenario. It pairs the existing end-of-Canvas-draw
witness with the same immutable terrain packet using identical tick, terrain
epoch and player coordinates. It never opens a real slot, invokes controls,
mines, or changes saves. The original test supplies the natural input changes.
A nonmatching snapshot is discarded rather than relabeled as a drawn frame.

The host runner takes two bounded evidence packets (before and after the real
mining action). It runs EDL1 through the actual Rust frame builder, checks all
render material bytes against the Android Canvas camouflage path, and verifies
at least one solid-to-air change at a shared **world** coordinate with an
advanced draw tick and terrain epoch. The host proof validates the presentation
bridge; it does not validate native Android Rust invocation, Vulkan playback or
hardware performance.

Add the two calls in the existing PRISMA gameplay scenario:

    EidolithLiveCanvasCapture.write(this, firstField, "before", initial.tick, initial.terrainEpoch)
    EidolithLiveCanvasCapture.write(this, firstField, "after", stationary.tick, stationary.terrainEpoch)

Call the first before the test deliberately alters terrain, after its initial
drawn-frame witness. Call the second after its stationary mined-state witness.
After the ordinary gameplay PASS marker, collect only those cache files:

    VESPER_DISPOSABLE_EMULATOR=1 bash tools/check_eidolith_live_canvas.sh emulator-5554 evidence/eidolith-live-canvas

Host test of the checker itself (fixtures here are synthetic, not live Android):

    cargo test --offline --locked --manifest-path engine/eidolith/Cargo.toml       --example viewport_live_canvas_check

## Replaying captured edits in software Vulkan

Run `bash tools/check_eidolith_live_gpu_replay.sh <disposable-capture-directory>`
with the six raw preview-test capture members above. Use a disposable automated
gameplay capture, not a player save. The script validates the capture, projects
both phases through one shared fractional camera, compares the packed shader
output against an independent Canvas-material reference, and checks rejection
of a swapped oracle. This exercises the viewport shader in host software Vulkan
only; it does not establish on-device gameplay rendering or performance.
