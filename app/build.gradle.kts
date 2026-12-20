plugins { id("com.android.application"); kotlin("android") }
val enableVulkanProbe = providers.gradleProperty("vesperVulkanProbe").map(String::toBoolean).orElse(false).get()
val enableWsi = providers.gradleProperty("vesperWsiPreview").map(String::toBoolean).orElse(false).get()
val genesisPreview = providers.gradleProperty("vesperGenesisPreview").map(String::toBoolean).orElse(false).get()
val prismaPreview = providers.gradleProperty("vesperPrismaPreview").map(String::toBoolean).orElse(false).get()
// x86_64 is an explicit disposable-emulator fixture, never the default release ABI.
val eidolithAbi = providers.gradleProperty("vesperEidolithAbi").orElse("arm64-v8a").get()
require(eidolithAbi in listOf("arm64-v8a", "x86_64")) { "Unsupported EIDOLITH ABI: $eidolithAbi" }
val emulatorEidolith = eidolithAbi == "x86_64"
val eidolithRustTarget = if (emulatorEidolith) "x86_64-linux-android" else "aarch64-linux-android"
val qaTester = providers.gradleProperty("vesperQaTester").map(String::toBoolean).orElse(false).get()
val qaVersionName = providers.gradleProperty("vesperQaVersionName").orElse("0.0.3-qa").get()
val gitShortSha = providers.exec {
    commandLine("git", "rev-parse", "--short=7", "HEAD")
}.standardOutput.asText.map { it.trim().ifEmpty { "unknown" } }.orElse("unknown").get()
val buildFlavorLabel = when {
    qaTester -> "qa-omega"
    prismaPreview -> "preview-prisma"
    genesisPreview -> "preview-genesis"
    else -> "standard"
}
require(listOf(enableWsi,enableVulkanProbe,genesisPreview,prismaPreview,qaTester).count { it }<=1) { "Select at most one experimental Android build flag" }
androidComponents {
    // Explicitly no preview-enabled release variant.
    beforeVariants(selector().withBuildType("release")) { if (enableWsi || enableVulkanProbe || genesisPreview || prismaPreview || qaTester) it.enable = false }
}
android {
    buildFeatures { buildConfig = true }
    // The archived canonical master is also the sole packaged film; no duplicate copy or transcode.
    sourceSets.getByName("main").assets.srcDir(rootProject.file("assets/cinematics"))
    androidResources { noCompress += "mp4" }
    if (enableWsi) {
        sourceSets.getByName("debug").apply {
            manifest.srcFile("src/wsiPreview/AndroidManifest.xml")
            java.srcDir("src/wsiPreview/java")
            assets.srcDir("src/wsiPreview/assets")
        }
        sourceSets.getByName("androidTest").java.srcDir("src/wsiPreviewTest/java")
    }
    require(!emulatorEidolith || (!enableVulkanProbe && !enableWsi && !qaTester)) {
        "The x86_64 gameplay fixture cannot be combined with probe, WSI, or Fold QA builds"
    }
    val eidolithFfi = rootProject.file("engine/eidolith-ffi/target/$eidolithRustTarget/release/libeidolith_ffi.a")
    val hasEidolithFfi = eidolithFfi.isFile && eidolithFfi.length() > 0
    require(!emulatorEidolith || hasEidolithFfi) {
        "Missing x86_64 EIDOLITH archive; run tools/build_eidolith_emulator_ffi.sh"
    }
    if (enableVulkanProbe || enableWsi || hasEidolithFfi) {
        ndkVersion = "27.2.12479018"
        externalNativeBuild {
            cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" }
        }
    }
    namespace = "com.shamelessabyss.vesperwake"
    compileSdk = 35
    defaultConfig {
        applicationId = when { qaTester -> "com.shamelessabyss.vesperwake.qa.omega"
            prismaPreview -> "com.shamelessabyss.vesperwake.preview.prisma"
            genesisPreview -> "com.shamelessabyss.vesperwake.preview.genesis"; else -> "com.shamelessabyss.vesperwake" }
        manifestPlaceholders["vesperAppLabel"] = when { qaTester -> "Vesperwake v0.0.3 QA"
            prismaPreview -> "Vesperwake Prisma Preview"
            genesisPreview -> "Vesperwake Genesis Preview"; else -> "Vesperwake" }
        manifestPlaceholders["vesperFieldExported"] = false
        minSdk = 26
        targetSdk = 35
        buildConfigField("boolean", "VULKAN_PROBE", enableVulkanProbe.toString())
        buildConfigField("boolean", "WSI_PREVIEW", enableWsi.toString())
        buildConfigField("boolean", "EIDOLITH_NATIVE", hasEidolithFfi.toString())
        buildConfigField("String", "GIT_SHORT_SHA", "\"$gitShortSha\"")
        buildConfigField("String", "BUILD_FLAVOR_LABEL", "\"$buildFlavorLabel\"")
        if (enableVulkanProbe || enableWsi || hasEidolithFfi) {
            ndk {
                abiFilters += if (hasEidolithFfi && !enableVulkanProbe && !enableWsi) listOf(eidolithAbi)
                    else listOf("arm64-v8a", "x86_64")
            }
            externalNativeBuild {
                cmake {
                    val cmakeArgs = mutableListOf(
                        "-DVESPER_PROBE=${if(enableVulkanProbe) "ON" else "OFF"}",
                        "-DVESPER_WSI=${if(enableWsi) "ON" else "OFF"}",
                        "-DVESPER_EIDOLITH=${if(hasEidolithFfi) "ON" else "OFF"}",
                    )
                    if (hasEidolithFfi) {
                        cmakeArgs += "-DEIDOLITH_FFI_LIB=${eidolithFfi.absolutePath.replace('\\', '/')}"
                    }
                    arguments += cmakeArgs
                }
            }
        }
        testInstrumentationRunner = if(enableWsi) "com.shamelessabyss.vesperwake.WsiSmoke" else "com.shamelessabyss.vesperwake.GenesisSmoke"
        versionCode = 3
        versionName = when { qaTester -> "$qaVersionName.$gitShortSha"
            prismaPreview -> "0.1.0-prisma-preview.dev"
            genesisPreview -> "0.2.0-genesis-preview.dev"; else -> "0.0.3" }
    }
    buildTypes.getByName("debug") {
        manifestPlaceholders["vesperFieldExported"] = true
        if(enableWsi) applicationIdSuffix = ".wsi"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions.jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 }
dependencies {
    implementation(project(":core"))
    implementation("androidx.window:window-java:1.4.0")
    implementation("androidx.core:core:1.13.1")
}
