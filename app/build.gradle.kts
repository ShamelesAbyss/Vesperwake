import java.io.File

plugins { id("com.android.application"); kotlin("android") }
val enableVulkanProbe = providers.gradleProperty("vesperVulkanProbe").map(String::toBoolean).orElse(false).get()
val enableWsi = providers.gradleProperty("vesperWsiPreview").map(String::toBoolean).orElse(false).get()
val genesisPreview = providers.gradleProperty("vesperGenesisPreview").map(String::toBoolean).orElse(false).get()
val prismaPreview = providers.gradleProperty("vesperPrismaPreview").map(String::toBoolean).orElse(false).get()
val qaTester = providers.gradleProperty("vesperQaTester").map(String::toBoolean).orElse(false).get()
val overdriveQa = providers.gradleProperty("vesperOverdrive").map(String::toBoolean).orElse(false).get()
// Never borrow the user's ordinary Gradle debug key or the official release key.
val overdriveKeystore = if (overdriveQa) {
    val path = providers.gradleProperty("vesperOverdriveKeystore").orNull
        ?: error("Overdrive requires a temporary development keystore")
    File(path).also {
        require(it.isAbsolute && it.isFile) { "Overdrive development keystore is missing" }
    }
} else null
val engineeringTools = providers.gradleProperty("vesperEngineeringTools").map(String::toBoolean).orElse(false).get()
val qaVersionName = providers.gradleProperty("vesperQaVersionName").orElse("0.0.3-qa").get()
val gitShortSha = providers.exec {
    commandLine("git", "rev-parse", "--short=7", "HEAD")
}.standardOutput.asText.map { it.trim().ifEmpty { "unknown" } }.orElse("unknown").get()
val buildFlavorLabel = when {
    overdriveQa -> "overdrive"
    qaTester -> "qa-omega"
    prismaPreview -> "preview-prisma"
    genesisPreview -> "preview-genesis"
    else -> "standard"
}
require(listOf(enableWsi,enableVulkanProbe,genesisPreview,prismaPreview,qaTester,overdriveQa).count { it }<=1) { "Select at most one experimental Android build flag" }
androidComponents {
    // Explicitly no preview-enabled release variant.
    beforeVariants(selector().withBuildType("release")) { if (enableWsi || enableVulkanProbe || genesisPreview || prismaPreview || qaTester || overdriveQa) it.enable = false }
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
    val eidolithFfiArm64 = rootProject.file("engine/eidolith-ffi/target/aarch64-linux-android/release/libeidolith_ffi.a")
    val hasEidolithFfi = eidolithFfiArm64.isFile
    require(!overdriveQa || hasEidolithFfi) {
        "Build the ARM64 EIDOLITH Rust archive before assembling Overdrive"
    }
    val overdriveSigning = overdriveKeystore?.let { developmentKey ->
        signingConfigs.create("overdriveDevelopment") {
            storeFile = developmentKey
            storeType = "PKCS12"
            // Deliberately public local-only passwords, like stock Android debug signing.
            storePassword = "android"
            keyAlias = "vesperwake-overdrive-development"
            keyPassword = "android"
            enableV1Signing = false
            enableV2Signing = true
            enableV3Signing = true
        }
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
        applicationId = when { overdriveQa -> "com.shamelessabyss.vesperwake.overdrive"
            qaTester -> "com.shamelessabyss.vesperwake.qa.omega"
            prismaPreview -> "com.shamelessabyss.vesperwake.preview.prisma"
            genesisPreview -> "com.shamelessabyss.vesperwake.preview.genesis"; else -> "com.shamelessabyss.vesperwake" }
        manifestPlaceholders["vesperAppLabel"] = when { overdriveQa -> "Vesperwake Overdrive"
            qaTester -> "Vesperwake v0.0.3 QA"
            prismaPreview -> "Vesperwake Prisma Preview"
            genesisPreview -> "Vesperwake Genesis Preview"; else -> "Vesperwake" }
        manifestPlaceholders["vesperFieldExported"] = false
        minSdk = 26
        targetSdk = 35
        buildConfigField("boolean", "OVERDRIVE_QA", overdriveQa.toString())
        buildConfigField("boolean", "VULKAN_PROBE", enableVulkanProbe.toString())
        buildConfigField("boolean", "WSI_PREVIEW", enableWsi.toString())
        buildConfigField("boolean", "EIDOLITH_NATIVE", hasEidolithFfi.toString())
        buildConfigField("boolean", "ENGINEERING_TOOLS", engineeringTools.toString())
        buildConfigField("String", "GIT_SHORT_SHA", "\"$gitShortSha\"")
        buildConfigField("String", "BUILD_FLAVOR_LABEL", "\"$buildFlavorLabel\"")
        if (enableVulkanProbe || enableWsi || hasEidolithFfi) {
            ndk {
                abiFilters += if (hasEidolithFfi && !enableVulkanProbe && !enableWsi) listOf("arm64-v8a")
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
                        cmakeArgs += "-DEIDOLITH_FFI_LIB=${eidolithFfiArm64.absolutePath.replace('\\', '/')}"
                    }
                    arguments += cmakeArgs
                }
            }
        }
        testInstrumentationRunner = if(enableWsi) "com.shamelessabyss.vesperwake.WsiSmoke" else "com.shamelessabyss.vesperwake.GenesisSmoke"
        versionCode = if (overdriveQa) 30001 else 3
        versionName = when { overdriveQa -> "0.0.3-overdrive.$gitShortSha"
            qaTester -> "$qaVersionName.$gitShortSha"
            prismaPreview -> "0.1.0-prisma-preview.dev"
            genesisPreview -> "0.2.0-genesis-preview.dev"; else -> "0.0.3" }
    }
    buildTypes.getByName("debug") {
        manifestPlaceholders["vesperFieldExported"] = !overdriveQa
        if (overdriveSigning != null) signingConfig = overdriveSigning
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
