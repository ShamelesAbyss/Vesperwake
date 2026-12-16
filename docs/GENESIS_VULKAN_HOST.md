# Genesis software Vulkan: terrain atlas readback

The protected historical WSI work remains an isolated Android experiment.
The normal game still uses Canvas. Hosted Android passes on the old WSI
branches do not validate the current integrated APK or native frame pacing.

On 2026-12-16, exact GLSL source blob
`579234c847c7d980a1cd72923f24ae4078479c7b` was compiled with glslang
15.1.0 and validated for Vulkan 1.0 with SPIR-V Tools. The resulting
4,860-byte shader SHA-256 was
`b8d09b3ade82e8200c0480f065bf0f642c544c8175bb994ebb701649c7b3969b`.

Linux Mesa lavapipe (reported llvmpipe, LLVM 19.1.7) executed the compute
shader. The independently generated 4,096-byte baseline matched every
terrain byte: SHA-256
`11a6483101028ba3d9b55d6dc97241ca03c3f8d7f9b2f74435737a5603bdbe4d`.
A changed oracle byte was detected at byte 4. The extended fixture matrix
checked **22 grids and 22,528 RGBA8 pixels**, covering every byte-valued
tile ID and all six supported materials at every atlas position. Its
ordered inputs and matched reference bytes had digest
`31b2e09cf5f4121b1e7e6415a57b5938a0e1cc76ad3c60251fa560542dcf1a3a`.
A malformed grid and altered pixel both failed as expected.

Reproduce with the software Vulkan workflow's source, compiler and CPU ICD.
After building the C++ oracle and validating the generated SPIR-V, run:

```sh
VK_DRIVER_FILES=/path/to/lavapipe-icd.json python3 tests/vulkan_atlas_matrix.py ./vesper-vk-test ./atlas.spv
```

This is a Linux CPU Vulkan **offscreen compute** and readback test. It is
not a gameplay screenshot, Android presentation or swapchain proof for this
checkpoint, Tensor hardware measurement, or frame-rate benchmark.

## Independent private checkpoint replay

The same shader, C++ readback and Python matrix blobs were replayed from private
commit `f8cdfd2b3c4772df93fbe4a66c8e8fd7178f3190`. Temporary, hash-verified
Debian trixie packages supplied Mesa 25.0.7, Vulkan headers and loader
1.4.309.0, glslang 15.1.0 and SPIR-V Tools 2025.1 RC1. A single CPU ICD
reported llvmpipe (LLVM 19.1.7). The 16-pixel flat clear, 1,024 default atlas
pixels, all 22,528 matrix pixels, and both deliberate rejection cases
passed again. Shader, oracle and matrix digests stayed exactly as above.

The isolated Android WSI script now verifies the emulator target before any
installation, display-size or launcher change, pins it throughout and registers
viewport rollback before the first geometry setting. Failing to change density
and a truncated capture both exercise the rollback in fake-ADB tests. The
complete PNG transport check is not a visual oracle, and runner diagnostics are
not qualified screenshots. No Android target received any of these commands
during the host verification.

## Four-layer atlas prototype

The host oracle's opt-in `--batch` path sends four different 4×4 terrain
grids with a 64-byte push constant block, then drives a 32×32 RGBA8 image
array with one `vkCmdDispatch(4,4,4)`. It reads all four layers back through
one readback buffer. The original shader, single-atlas path, Android WSI
preview and standard Canvas renderer are unchanged.

The new shader also validates as Vulkan 1.0 SPIR-V and has SHA-256
`8aceb4b0a94c51e2fa45fca393c8f0dd730c829b8fa5bb5d93da1229d99439c1`.
On Linux CPU Vulkan, three independent batched runs checked 12,288 exact
RGBA8 pixels against the Python terrain reference. The matched reference
digest was `c4ee8cb3e5f0dd24c16f15a69b84a0632995b440f74ffa781b81cb8e5ca104ea`.
Swapped layers, a changed pixel byte in a later layer, and invalid hex all
failed. The single-atlas matrix and clear test still pass. This validates
batch semantics without measuring speed or enabling them in the Android game.

Reproduce after building the same C++ oracle and pinning the CPU ICD:

```sh
glslangValidator -V --target-env vulkan1.0 -S comp shaders/terrain_atlas_batch.comp -o /tmp/atlas-batch.spv
spirv-val --target-env vulkan1.0 /tmp/atlas-batch.spv
VK_DRIVER_FILES=/path/to/lavapipe-icd.json python3 tests/vulkan_atlas_batch.py ./vesper-vk-test /tmp/atlas-batch.spv
```

### Validation-layer replay

A separate temporary Khronos validation layer 1.4.309.0 was loaded explicitly
on the Linux CPU ICD. The loader log confirmed the instance layer was inserted.
The flat clear, 22 single-atlas grids, and three batched dispatches all completed
with matching bytes and zero reported validation errors. This does not qualify
presentation, Android synchronization or GPU hardware. On a host with the
layer installed, set `VK_INSTANCE_LAYERS=VK_LAYER_KHRONOS_validation` for the
same oracles. Both matrix scripts reject validation diagnostics on readback.

## Capturing the tested terrain palette

The batch check can export the exact mapped Vulkan readback. This is a
256×256, nearest-neighbor contact sheet of four synthetic 32×32 test layers,
not an Android screenshot, gameplay, physical GPU measurement, or surface
qualification.

```sh
VK_DRIVER_FILES=/path/to/lavapipe-icd.json python3 tests/vulkan_atlas_capture.py \
  ./vesper-vk-test /tmp/atlas-batch.spv /tmp/Vesperwake-CPU-Vulkan-Terrain-Atlas-NOT-GAMEPLAY.png
```

The executable releases raw bytes only after the full independent oracle
comparison passes. The collector checks that a deliberately corrupted
third-layer oracle produces no raw output, refuses to replace an existing PNG,
and prints hashes separately for the captured bytes and their PNG encoding.

## Field Atlas: real terrain, separate software render

The same checked four-layer capture can take the
[fixed Sandbox manifest](evidence/genesis/sandbox-world-atlas.json). It was
generated by Kotlin from source commit
`dc40692edd4c5483d469aaa1a3fca403b45e13df`; the generator, Sandbox and batch
shader blobs were independently compared with that commit. The manifest is not
executable, and matching a declared SHA alone is not an attestation.

The [CPU Vulkan contact sheet](evidence/genesis/cpu-vulkan-world-atlas-not-gameplay.png)
shows the original Fen cell grid, a legal mined-and-placed moss roof on the same
grid, a natural cave cap, and the natural Steppe Chime Arch. The first two
differ at exactly two world cells and the earned version survived byte-exact
save/reopen. The fixed cave and arch views are terrain samples, not claims that
the camera or a player reached those positions during this render.

Run the generator at the pinned source and the latest capture reader with the
same expected full SHA:

```sh
pin=dc40692edd4c5483d469aaa1a3fca403b45e13df
gradle --offline -q :core:printSandboxAtlas --args="$pin" >world-atlas.json
VK_DRIVER_FILES=/path/to/lavapipe-icd.json python3 tests/vulkan_atlas_capture.py \
  ./vesper-vk-test /tmp/atlas-batch.spv ./world-atlas-not-gameplay.png \
  --manifest world-atlas.json --expect-source "$pin"
```

- Input manifest SHA-256: `f13244df419797da45987a40efaee4cf2f710ae528e60314cccd90280a9202ff`
- Mapped RGBA8 readback SHA-256: `5b68fe275dc89ee76ffabb476e99972eb3f90f019ceb8f649e7aa9964c471c25`
- Captured PNG SHA-256: `7de7bb821d543b50bde479bac27af8ce30c9a0d7b8ae1a514bb1873a78d129ba`

All 4,096 pixels matched the independent oracle, a wrong oracle returned no
pixel bytes, and two driver captures reproduced the entire PNG. The original
synthetic capture reproduced its prior PNG separately. This is a small
Linux software Vulkan fixture. It is **not** Android rendering, a game
screenshot, a production GPU backend, or a physical performance result.

## Switchback Step: four edits and an exact return from disk

The [software Vulkan contact sheet](evidence/genesis/switchback-software-atlas-not-gameplay.png)
uses four recorded layers from the same earned seed −117 expedition.
The square starts at (0, 19). First there is natural Stone obstructing
the site. Then the player mines that exact tile and holds sufficient
Stone. The paid build adds exactly three Stone cells in the sampled
footprint; one restores the original natural cell. The final layer is
the same built terrain after decoding the exact saved bytes. The last
two layers should be equal, not merely similar.

The normal manifest reader still rejects duplicate tile grids.
`--expect-switchback-reopen` permits only the deliberately matched final
layer with the exact ordered keys, coordinates, expected edits and
unchanged unrelated cells. Seven parser tests exercise existing and
new refusal paths. It is an experimental developer validation tool;
a manifest's declared source is not external attestation.

The [manifest](evidence/genesis/switchback-world-atlas.json) was generated from
the exact test source at `0bebcc3fd5380e86fc4c90e6ca67b73a7ef1f57e`.
Reproduce it using `:core:printSandboxAtlas --args='--switchback FULLSHA'`
and the real-terrain capture command above with both `--expect-source`
and `--expect-switchback-reopen`. Software Vulkan matched all 4,096
pixels, a damaged oracle emitted no bytes, and two complete captures
reproduced byte-for-byte. This is **not gameplay or Android GPU evidence**.

- Manifest SHA-256: `419db488ffebe5da12c9727e70e1608b72b189d1f8744adfe2b029ee9e808e6d`
- Raw readback SHA-256: `9c96b03a7edadcf023019d05e0750b37382855dfef0f6937fad692f6e0f56873`
- PNG SHA-256: `e344a249014aa3e4f3b070d6c53e5369f849b5111571eed6ab4dc10aa269ee97`
