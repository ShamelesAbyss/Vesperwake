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
