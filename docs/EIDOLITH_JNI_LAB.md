# EIDOLITH: Android JNI frame lab

This is an opt-in diagnostic as a step toward Android native frame preparation, **not a renderer replacement**. One synchronous JNI call converts the direct EDL1 input window to a direct EDF1 output window. Kotlin, JNI, and the C ABI independently reject unsupported buffers or ranges. It does not retain pointers, modify buffer position/limit, copy JVM arrays across JNI, select a graphics backend, start an engine worker, or read/write saves. Canvas remains the gameplay renderer. A missing library returns `NATIVE_UNAVAILABLE`.

## Host contract (verified)

Run `JAVA_HOME=/path/to/jdk bash engine/eidolith-ffi/tests/run_jni_linux.sh` with Linux C++17, Cargo and Kotlin on your PATH. The test compiles the same JNI C++ adapter with JNI headers, statically links the optimized Rust C ABI into a host shared library, and invokes the real Kotlin API in a JVM with `-Xcheck:jni`. It reads the shared EDL1 fixture, checks the exact EDF1 response, rejection/unchanged output behavior, nonzero/direct sliced windows, and a missing-library process.

The Android instrumentation source also compiles against SDK API 35. Host JNI parity is not Android runtime evidence. Host GNU Rust archives must not be placed in an Android APK.

## Debug-only Android integration

1. Use the Android NDK revision and minimum API already configured by Vesperwake. Build `engine/eidolith-ffi` in release mode with locked dependencies for `aarch64-linux-android` and/or `x86_64-linux-android`. Install only the Rust targets needed for the desired lab ABIs. Point `CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER` and `CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER` at the matching NDK Clang cross drivers for API 26. Place each architecture's own `libeidolith_ffi.a` in an isolated output directory under `arm64-v8a/` or `x86_64/`. Make input archives come from the reviewed commit rather than from a bundle or mutable download.
2. In the existing `app/build.gradle.kts`, read an explicit, default-off `vesperEidolithJniLab` property. Make the lab mutually exclusive with the existing probe/preview flags. Include it in the existing `beforeVariants(... "release")` exclusion, so a run with the lab enabled cannot generate release variants. For debug only: add `src/eidolithLab/java` to `debug` sources, `src/eidolithLabTest/java` to `androidTest` sources, add debug-only application ID suffix `.eidolithlab`, and supply the custom `com.shamelessabyss.vesperwake.eidolith.EidolithJniLabSmoke` test instrumentation runner. The application-ID suffix prevents replacement of an installed normal build. Keep the Java class package fixed: the suffix changes the Android identity, not the JNI class name.
3. Extend the already optional Gradle CMake/NDK block for this flag only. Pass `-DVESPER_EIDOLITH_JNI_LAB=ON` and `-DEIDOLITH_RUST_ARCHIVES=<absolute staging directory>`, and set ABI filters to only the built Rust archive architectures. In `app/src/main/cpp/CMakeLists.txt` include `add_subdirectory("../../eidolithLab/cpp" "${CMAKE_CURRENT_BINARY_DIR}/eidolith-jni-lab")` inside the default-off option. The isolated target fails if the archive for the exact Android ABI is absent, hides static symbol exports, and requires resolved link symbols. Confirm the Rust target's reported native-static-libs when building with the pinned NDK and add any platform libraries under the lab target only, not under gameplay targets.
4. Build the opt-in debug and Android test APKs. Verify the ELF machine and package identity for the selected ABI; the debug lab APK alone should contain `libvesper_eidolith_lab.so`. Install on a matching disposable Android emulator or a specifically authorized device and run:
   ```sh
   adb shell am instrument -w -r \
     com.shamelessabyss.vesperwake.eidolithlab.test/com.shamelessabyss.vesperwake.eidolith.EidolithJniLabSmoke
   ```
   Require `EIDOLITH_ANDROID_JNI_ROUNDTRIP_PASS`. The instrumentation uses the actual Kotlin EDL1 writer and requires material parity from the Rust result. A pass is a wrapper/buffer proof only, not a Vulkan presentation or timing claim.
5. Separately rebuild a standard debug and unsigned release APK with the flag absent. Verify neither contains JNI lab classes nor libraries, and that normal test runner, app ID, version metadata, signing and renderer remain unchanged. Before considering any future promotion, compare measured frame time and traffic on target devices and keep Canvas as a fallback.

## Hosted CI evidence and boundaries

- **x86_64:** `jni-lab` builds the isolated debug and instrumentation APKs, verifies the JNI symbol and package identities, and exercises the actual round trip on an API 35 Pixel 7 emulator. It also verifies the default unsigned release excludes the lab class and JNI library.
- **ARM64:** `jni-arm64-package` builds with the pinned NDK and Rust `aarch64-linux-android` target, stages the ABI-matched archive, builds the isolated debug and instrumentation APKs, and verifies the APK identity, debug signature, packaged ABI, AArch64 ELF, and defined JNI export. See the `eidolith-android-jni-arm64-package-evidence` workflow artifact after a successful run. It does **not** install or run the ARM64 APK; in particular, it does not qualify physical Pixel Fold devices, GrapheneOS, the graphics renderer, or performance.

The lab flag defaults off, and each job uses independent runners and archives. Neither job uses production credentials or changes the official release metadata, signing, or renderer.
