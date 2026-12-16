# Vesperwake developer-only CPU Vulkan paired atlas diagnostic

This independent host QA experiment is not part of the renderer, the default
test target, Android APKs, release CI, or a physical-GPU benchmark. Nothing
needs to be installed on the player's machine. Use a Linux x86_64 development
host with existing, verified loader, Vulkan headers, glslang 15.1.0, SPIR-V
Tools, Mesa lavapipe and the Khronos validation layer. Runs reported llvmpipe
(LLVM 19.1.7, 256 bits) with AMD EPYC 9V74 nominal CPU model; platform load,
scheduler and software-driver topology apply to these observations.

## Exact source and invocation

The working inputs match private Vesperwake checkpoint
29547bbe21d05965fa1496c92996005d18724e7d. No C++ or GLSL was changed:

| Source | Git blob |
| --- | --- |
| tests/vulkan_readback.cpp | 9084cec3539eb88f06833afb20a21a106d5053b7 |
| app/src/main/cpp/atlas_grid.hpp | 4b3e051ec2db21bb5a3cba25a675aa079a3273de |
| shaders/terrain_atlas.comp | 579234c847c7d980a1cd72923f24ae4078479c7b |
| shaders/terrain_atlas_batch.comp | ebaa2b1443ce0d7061f3b30d07339b4645ecdb79 |

The generated paired C++ file is a disposable benchmark adaptation, not
production source. Its SHA-256 is
cb5657b247d9d7e5b3b87966c861f4faee1a9fae73b00c431e854e346931a3ea.
Production files, process-default oracle, packages, and workflow stay unchanged.
Tools and outputs have no embedded local paths or credentials. Locally set:

    export VESPER_VULKAN_SDK_USR=/path/to/verified/vulkan-sdk/usr
    export VESPER_VULKAN_LIB=/path/to/verified/vulkan-sdk/lib-directory
    export VESPER_LAVAPIPE_ICD=/path/to/verified/cpu-only-icd.json
    export VESPER_KHRONOS_LAYER_DIR=/path/to/verified/validation-layer-manifests
    bash tools/vulkan_paired_run.sh /path/to/private/Vesperwake /path/to/new-output
    python3 tools/vulkan_paired_stats.py /path/to/new-output/trial{1,2,3}.csv

The runner refuses an existing output directory. It does not create a package,
mutate checked out sources, install dependencies, contact a device, or run CI.
To integrate, keep the four files under tools in the same directory and invoke
the shell file explicitly on a developer host. Keep this document and trial
evidence separate from release gameplay, or leave raw evidence in the handoff.

The existing Sandbox manifest at source dc40692edd4c5483d469aaa1a3fca403b45e13df
contains four real terrain grids; the declared source pin alone is not an
attestation. Exact manifest SHA-256:
f13244df419797da45987a40efaee4cf2f710ae528e60314cccd90280a9202ff.
Existing independent Python oracle produced 16,384 RGBA8 bytes, SHA-256
5b68fe275dc89ee76ffabb476e99972eb3f90f019ceb8f649e7aa9964c471c25.
Single and batch SPIR-V are individually validated and pinned by the wrapper.

## Method and limitations

One shared instance, CPU device, graphics+compute queue, reused fence, and
pre-recorded commands; each round runs three equivalent-output cases:

- A: four vkQueueSubmit calls for four single-layer atlas commands.
- B: one vkQueueSubmit call with the exact same four recorded commands.
- C: one vkQueueSubmit call for one dispatch into a four-layer atlas.

One fence wait follows the complete bundle for every case. A high-resolution
steady host clock captures enqueue time and first-submit to fence-return.
The latter includes pipeline barriers, compute, image-to-buffer copy and
waiting; it is not a command timestamp or isolated kernel time. Neither
measure includes startup, pipeline construction, command recording, fence
reset, map/invalidate/compare, or CSV writes. Resource topology differs between
the four separate textures/buffers and the array texture/buffer; differences
are not attributed to command count alone. Reuse does not quantify cold
start. Ordinary samples exclude validation overhead, while a separate
correctness-only run explicitly loaded validation with synchronization
validation requested and checked logs for VUID/validation/sync diagnostics.

Each of three fresh processes used 36 warm-up and 180 timed rounds per case.
All six permutations were rotated and each occupies 30 timed rounds per
trial, 60 observations per case at each order position. All output bytes
matched the expected oracle on every timed and warm-up sample. A flipped
third-layer reference byte stopped execution before timed rows were emitted.
A modified canonical C++ input was rejected before output creation, and a
truncated timing CSV was rejected instead of summarized. Wrapping the complete
procedure in the opt-in shell tool was verified again in three fresh processes
with another correctness-only validation and wrong-oracle check.

## Recorded result, not a general performance claim

Complete-bundle p50 in microseconds, in trial order:

| Trial | A | B | C |
| --- | ---: | ---: | ---: |
| 1 | 402.149 | 397.667 | 152.280 |
| 2 | 349.261 | 342.921 | 126.311 |
| 3 | 323.423 | 346.697 | 141.529 |

B was slower than A for p50 in trial 3, and for p95 in trials 2 and 3. The
separate complete-wrapper replay again contains at least one adverse B vs A
median. Timing variations and the adverse result are retained. This fixture
only supports that its one array dispatch was consistently faster from
submission to fence on this CPU software stack. It gives no warrant to
project game FPS, Android thermal behavior, mobile GPU gains, physical
Tensor performance, or a benefit from merely collapsing queue calls.

[Raw timing rows and checksums](evidence/genesis/vulkan-paired/SHA256SUMS.txt)
include the initial series and a separately verified fresh-wrapper series.
The latter measured complete-bundle p50 in microseconds:

| Trial | A | B | C |
| --- | ---: | ---: | ---: |
| 1 | 418.724 | 406.411 | 141.685 |
| 2 | 402.560 | 407.389 | 136.052 |
| 3 | 378.394 | 380.046 | 127.168 |

The bundle case B again had worse p50 than A in two trials. Raw samples are
included; local driver paths, system logs, third-party binaries and duplicate
generated C++ are not. The normal workflows are unchanged.
