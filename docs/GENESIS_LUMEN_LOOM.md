# Lumen Loom
## Real terrain and cave light, rendered in a separate software Vulkan atlas

This experiment adds light and sky evidence to the existing bounded
4×4-cell, four-layer CPU Vulkan readback. It does not switch the Android
game to Vulkan. The color ramp is a deliberately stylized palette, not
radiometry, GPU lighting, a gameplay capture, or a frame-time benchmark.

One byte describes each simulated cell:

| Bits | Value |
| --- | --- |
| 0–2 | Actual terrain tile ordinal (0–5) |
| 3 | Exact open-sky check for an Air cell, using its entire terrain column |
| 4–7 | Actual unscaled CaveLight value (0–8) |

The original push-constant size and output shape stay the same. Codes
outside those bounds, including sky on a solid tile, use a diagnostic
magenta texel. The versioned lit manifest admits only the legal codes.
The broader shader test deliberately exercises every arbitrary byte.

The Kotlin source emits four deliberate regions: the Fen before a mined
Moss block is placed overhead, the same region after that earned roof, a
natural Steppe Chime Arch, and an earned Switchback Step reopened from
exact saved bytes. A separate reverse path search independently checks
the BFS lighting values; an independent scan to the world ceiling checks
all open-sky bits. The roof changes sky access under the crop. The Arch is
natural Lumen with actual level 8 and nearby sheltered Air at level 7.
The player did not visit the sampled Chime Arch during this experiment.

The optional Python and C++ harness compares software Vulkan to a separate
CPU palette oracle for all 256 possible byte values in all 64 tile/layer
positions (1,048,576 exact RGBA8 pixels). It observes 63 legal codes and
193 diagnostic sentinel codes, including color and level anchors. A
changed oracle, truncated oracle, swapped layers, malformed hex, and
incorrect grid length all return without raw pixel output. The unchanged
C++ readback path and both previous unlit shaders are preserved.

The exhaustive mapped-output SHA-256 was
`018aafb90a263d8a1872d9477294af967644bef5741ef959855f5e5956ad6380`.
The locally used Vulkan 1.0 SPIR-V was validated before dispatch;
its SHA-256 was
`c12d299342c13d5d6d5f796dde8b20ddefb820d5ade1e9442815945e805f1bdf`.

From the exact generator checkout, use a verified local software Vulkan
ICD and the existing desktop C++ oracle:

```sh
gradle --offline -q :core:printLumenLoomAtlas --args="$pin" >loom.json
glslangValidator -V --target-env vulkan1.0 -S comp shaders/lumen_loom.comp -o loom.spv
spirv-val --target-env vulkan1.0 loom.spv
python3 tests/vulkan_lumen_loom.py ./vesper-vk-test loom.spv
python3 tests/vulkan_lumen_loom_capture.py ./vesper-vk-test loom.spv loom.json \
  loom-not-gameplay.png --expect-source "$pin"
```

Set `pin` to the full source commit being reproduced, not an inferred
commit from metadata. A manifest's declared identity is not attestation.
The test inputs and produced data have no runtime dependency on this
developer tool.

## Captured field evidence

The [declared-source manifest](evidence/genesis/lumen-loom-world-atlas.json)
and [software contact sheet](evidence/genesis/lumen-loom-software-atlas-not-gameplay.png)
were independently verified at generator source
`f87614d2735205bbf83625b147e557396b3d7721`.
All 4,096 field-derived pixels matched the independent oracle. A byte flip
in the third-layer reference prevented output. Recompiling the shader
matched its pinned SPIR-V; two qualified software captures also produced
identical PNG bytes. Neither is a frame from the Android game.

- Manifest: `bfa6c60ce9af8c16047790f5107be8dcdcfddbfc3ab15f3a492f831fb74102b8`
- Raw RGBA8: `e35685bae0676a07cf79263651a83e816e335554e9e8bc33cc815d5d05ae26f5`
- PNG: `e84dceb9c2945c4224406c29a09fffe2f9bfbf443a3cb477363484a2792e4d01`
