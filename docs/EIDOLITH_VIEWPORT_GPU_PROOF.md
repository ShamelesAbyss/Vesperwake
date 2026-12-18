# EIDOLITH viewport GPU proof

The viewport shader consumes the host compositor's signed projected tile edges
and disjoint chunk scissors. A Rust-generated lab packet carries masked
materials, not world/save data, and supplies one common viewport so neighboring
terrain samples cross chunk boundaries without discontinuity. The shader
renders a world-anchored palette and highlights into a bounded RGBA8-packed
storage buffer using only Vulkan 1.0 compute and 32-bit shader arithmetic.
Background pixels stay clear and do not overwrite layers outside this lab.

Run on Linux with the Vulkan headers/loader, a CPU implementation such as
lavapipe, glslang, SPIRV-Tools, Rust, and a C++17 compiler:

    bash tools/check_eidolith_viewport_gpu.sh

Four 137×73 views pan and zoom the real Kotlin-generated conformance seed. The
first two include actual draws in signed chunk columns -2, -1 and 0. The
independent CPU oracle projects each individual cell directly (using exact
binary-fraction fixture coordinates), without consuming the GPU scissor or
search data. The runner compares every RGBA8 pixel and rejects an intentional
oracle swap. Use VK_DRIVER_FILES to pin the software device if necessary. The
runner will not silently select a physical or discrete device.

The input is a lab-only little-endian array of 32-bit words: output width and
height, material columns and rows, signed world origin x/y, then batch count.
This is followed by signed projected x/y edge arrays (each with its final
exclusive edge), dense validated Rust materials, and four half-open scissor
coordinates per disjoint chunk. Bounds are 192×128 pixels, 128×128 materials and
25 batches. Input is local fixture output, not an untrusted file format. A
future Android debug presenter can reuse the shader and upload contract with
storage buffers; it still needs an explicit copy/blit into the Android-owned
surface and verified teardown. This proof does not exercise Android, physical
hardware, FPS, or production Canvas.
