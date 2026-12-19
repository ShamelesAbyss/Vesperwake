# EIDOLITH frame ABI v1

Host-native, dependency-free static library for one EDL1 packet-to-EDF1 drawing-frame call. The renderer can index the dense material map for neighbors or submit each contiguous material batch. The checked Kotlin/Rust viewport protocol remains presentation-only; no world or save is opened or modified.

Run the Linux C++ link test from the repository with `bash engine/eidolith-ffi/tests/run_linux.sh`. It compiles the public header as C11, statically links the optimized Rust code into a C++17 caller, and verifies the shared golden, per-batch order, maximum frame, malformed inputs, insufficient output, aliasing, and concurrent callers. It needs a Rust/Cargo toolchain and host C/C++ compilers; the build is offline.

The [C header](include/eidolith_frame_v1.h) defines caller ownership, wire offsets, integer widths and error semantics. The Rust engine still forbids unsafe operations; the companion crate limits unsafe operations to the input byte view and final output copy. The caller must provide valid, disjoint buffers and synchronize their lifetimes. To preserve atomic publication, the encoder stages at most one bounded frame per caller thread, then commits the bytes in a single copy.

This host ABI does not enable JNI, link an Android build, replace Canvas, or prove display performance. Native admission errors should fall back without touching gameplay or save data.
