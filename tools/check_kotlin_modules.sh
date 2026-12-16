#!/usr/bin/env bash
# Compile-only API 35 fallback. Does not use Gradle, package, or run on Android.
set -euo pipefail
: "${VESPER_KOTLIN_COMPILER_CP:?Provide the pinned Kotlin 2.1.21 compiler and its dependencies}"
: "${VESPER_KOTLIN_STDLIB:?Provide the pinned kotlin-stdlib 2.1.21 jar}"
: "${VESPER_ANDROID_API35_CP:?Provide the API 35 android.jar, AndroidX classes jars, and coroutines}"
if [[ $# != 1 || -z $1 ]]; then
    echo 'Usage: bash tools/check_kotlin_modules.sh NEW_OUTPUT_DIRECTORY' >&2
    exit 2
fi
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd -P)
# Refuse existing destinations (including links); the fallback never replaces files.
mkdir -- "$1"
out=$(cd -- "$1" && pwd -P)
cd -- "$root"
kotlin=(java -Xmx650m -cp "$VESPER_KOTLIN_COMPILER_CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler)
version=$("${kotlin[@]}" -version 2>&1)
if ! grep -Eq 'kotlinc-jvm 2[.]1[.]21([[:space:]]|$)' <<<"$version"; then
    echo 'Expected Kotlin 2.1.21; no source modules compiled.' >&2
    exit 2
fi
if [[ ! -f "$VESPER_KOTLIN_STDLIB" ]]; then
    echo 'Pinned Kotlin stdlib jar not found. Use absolute classpath paths.' >&2
    exit 2
fi
cat > "$out/ResourceStubs.kt" <<'STUBS'
package com.shamelessabyss.vesperwake
object R {
    object id {
        const val vesper_bell_proof = 0x7f010001
        const val vesper_steppe_pixel_probe = 0x7f010002
        const val vesper_build_target_proof = 0x7f010003
        const val vesper_switchback_proof = 0x7f010004
    }
    object style { const val VesperFieldworkDialog = 0x7f020001 }
}
object BuildConfig {
    const val DEBUG = true
    const val VULKAN_PROBE = false
    const val WSI_PREVIEW = false
}
STUBS
flags=(-no-stdlib -no-reflect -jvm-target 17)
mapfile -t core < <(find core/src/main/kotlin -type f -name '*.kt' | LC_ALL=C sort)
mapfile -t app < <(find app/src/main/java -type f -name '*.kt' | LC_ALL=C sort)
mapfile -t instrument < <(find app/src/androidTest/java -type f -name '*.kt' | LC_ALL=C sort)
[[ ${#core[@]} != 0 && ${#app[@]} != 0 && ${#instrument[@]} != 0 ]]
"${kotlin[@]}" "${flags[@]}" -module-name vesper_core -classpath "$VESPER_KOTLIN_STDLIB" \
    -d "$out/core-source.jar" "${core[@]}"
classpath="$VESPER_KOTLIN_STDLIB:$out/core-source.jar:$VESPER_ANDROID_API35_CP"
"${kotlin[@]}" "${flags[@]}" -module-name vesper_app -classpath "$classpath" \
    -d "$out/app-source.jar" "${app[@]}" "$out/ResourceStubs.kt"
# Android instrumentation can use app internals, not the core module's internals.
"${kotlin[@]}" "${flags[@]}" -module-name vesper_android_test -Xfriend-paths="$out/app-source.jar" \
    -classpath "$classpath:$out/app-source.jar" -d "$out/android-test-source.jar" "${instrument[@]}"
(cd "$out"; sha256sum core-source.jar app-source.jar android-test-source.jar > SHA256SUMS.txt; cat SHA256SUMS.txt)
printf '%s\n' 'API 35 separate Kotlin source modules compiled (R/BuildConfig stubbed). No APK or native test run.'
