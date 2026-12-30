import java.security.MessageDigest

plugins { id("com.android.application"); kotlin("android") }
val enableVulkanProbe = providers.gradleProperty("vesperVulkanProbe").map(String::toBoolean).orElse(false).get()
val enableWsi = providers.gradleProperty("vesperWsiPreview").map(String::toBoolean).orElse(false).get()
val genesisPreview = providers.gradleProperty("vesperGenesisPreview").map(String::toBoolean).orElse(false).get()
val prismaPreview = providers.gradleProperty("vesperPrismaPreview").map(String::toBoolean).orElse(false).get()
// Private expeditions have a separate data directory on both test architectures.
val rootsQa = providers.gradleProperty("vesperRootsQa").map(String::toBoolean).orElse(false).get()
val wildQa = rootsQa || providers.gradleProperty("vesperWildQa").map(String::toBoolean).orElse(false).get()
val trailsQa = wildQa || providers.gradleProperty("vesperTrailsQa").map(String::toBoolean).orElse(false).get()
val trailsX64 = providers.gradleProperty("vesperTrailsX64").map(String::toBoolean).orElse(false).get()
val qaTester = trailsQa || providers.gradleProperty("vesperQaTester").map(String::toBoolean).orElse(false).get()
val livingPlanetM3 = providers.gradleProperty("vesperLivingPlanetM3").map(String::toBoolean).orElse(false).get()
val deepCountryQa = providers.gradleProperty("vesperDeepCountryQa").map(String::toBoolean).orElse(false).get()
val livingPlanetV = providers.gradleProperty("vesperLivingPlanetV").map(String::toBoolean).orElse(false).get()
val horizonComparison = providers.gradleProperty("vesperHorizonComparison").map(String::toBoolean).orElse(false).get()
require(!horizonComparison || livingPlanetV)
require(!trailsX64 || trailsQa || livingPlanetV)
// Only the disposable release-mode emulator fixture uses x86_64.
val ascensionFixtureX64 = providers.gradleProperty("vesperAscensionFixtureX64").map(String::toBoolean).orElse(false).get()
val debugX64 = providers.gradleProperty("vesperDebugX64").map(String::toBoolean).orElse(false).get()
require(!debugX64 || listOf(ascensionFixtureX64,enableWsi,enableVulkanProbe,qaTester,livingPlanetM3,deepCountryQa,livingPlanetV).none { it }) {
    "Emulator debugging is only available for standard, Genesis and Prisma development packages"
}
val engineeringTools = debugX64 || providers.gradleProperty("vesperEngineeringTools").map(String::toBoolean).orElse(false).get()
require(!livingPlanetV || !engineeringTools)
val qaVersionName = providers.gradleProperty("vesperQaVersionName").orElse("0.0.3-qa").get()
val gitShortSha = providers.exec {
    commandLine("git", "rev-parse", "--short=7", "HEAD")
}.standardOutput.asText.map { it.trim().ifEmpty { "unknown" } }.orElse("unknown").get()
val riverReport = livingPlanetV && !horizonComparison
// The standard ARM game and the release-mode preflight use the same expedition
// code. The debug compatibility fixtures keep their own input and survey contract.
val nightfall = riverReport || !(enableVulkanProbe || enableWsi || genesisPreview || prismaPreview ||
    qaTester || livingPlanetM3 || deepCountryQa || livingPlanetV || debugX64)
val fullRevision = if (nightfall) providers.exec {
    commandLine("git", "rev-parse", "HEAD")
}.standardOutput.asText.get().trim() else ""
val forgeRecord = rootProject.file("engine/worldforge-vii.json")
val forgeSha = if (nightfall) Regex(""""commit":\s*"([0-9a-f]{40})"""")
    .find(forgeRecord.readText())!!.groupValues[1] else ""
val forgeDigest = if (nightfall) MessageDigest.getInstance("SHA-256")
    .digest(forgeRecord.readText().replace("\r\n", "\n").toByteArray()).joinToString("") { "%02x".format(it) } else ""
val buildFlavorLabel = when {
    ascensionFixtureX64 -> "preflight-x86-fixture"
    rootsQa -> "roots-and-ruin"
    wildQa -> "wild-between"
    trailsQa -> "qa-trails"
    deepCountryQa -> "qa-deepcountry"
    horizonComparison -> "horizon-comparison"
    livingPlanetV -> "world-remembers"
    livingPlanetM3 -> "livingplanet-iv"
    qaTester -> "qa-omega"
    prismaPreview -> "preview-prisma"
    genesisPreview -> "preview-genesis"
    else -> "standard"
}
require(listOf(enableWsi,enableVulkanProbe,genesisPreview,prismaPreview,qaTester,livingPlanetM3,deepCountryQa,livingPlanetV).count { it }<=1) { "Select at most one experimental Android build flag" }
require(!ascensionFixtureX64 || listOf(enableWsi,enableVulkanProbe,genesisPreview,prismaPreview,qaTester,livingPlanetM3,deepCountryQa,livingPlanetV).none { it }) {
    "The x86_64 launch fixture cannot be combined with a preview"
}
androidComponents {
    // Explicitly no preview-enabled release variant.
    beforeVariants(selector().withBuildType("release")) { if (debugX64 || engineeringTools || enableWsi || enableVulkanProbe || genesisPreview || prismaPreview || qaTester || livingPlanetM3 || deepCountryQa || livingPlanetV) it.enable = false }
}
android {
    buildFeatures { buildConfig = true }
    // The archived canonical master is also the sole packaged film; no duplicate copy or transcode.
    sourceSets.getByName("main").assets.srcDir(rootProject.file("assets/cinematics"))
    sourceSets.getByName("main").assets.srcDir(rootProject.file("soundtrack/runtime"))
    androidResources { noCompress += listOf("mp4","ogg") }
    if (enableWsi) {
        sourceSets.getByName("debug").apply {
            manifest.srcFile("src/wsiPreview/AndroidManifest.xml")
            java.srcDir("src/wsiPreview/java")
            assets.srcDir("src/wsiPreview/assets")
        }
        sourceSets.getByName("androidTest").java.srcDir("src/wsiPreviewTest/java")
    }
    val eidolithRustTarget = if (debugX64 || ascensionFixtureX64 || trailsX64) "x86_64-linux-android" else "aarch64-linux-android"
    val rustBuild = if (horizonComparison) "target/horizon" else "target"
    val eidolithFfi = rootProject.file("engine/eidolith-ffi/$rustBuild/$eidolithRustTarget/release/libeidolith_ffi.a")
    val hasEidolithFfi = eidolithFfi.isFile
    require(!debugX64 || (hasEidolithFfi && eidolithFfi.length()>0)) { "Build the x86_64 debug FFI first" }
    require(!trailsQa || (hasEidolithFfi && eidolithFfi.length()>0)) { "Build the expedition FFI first" }
    require(!ascensionFixtureX64 || hasEidolithFfi) {
        "Build the x86_64 EIDOLITH Rust archive before assembling the launch fixture"
    }
    require(!livingPlanetM3 || hasEidolithFfi) {
        "Build ARM64 libeidolith_ffi.a before assembling Living Planet M3"
    }
    require(!deepCountryQa || hasEidolithFfi) {
        "Build ARM64 libeidolith_ffi.a before assembling Deep Country QA"
    }
    require(!livingPlanetV || hasEidolithFfi) {
        "Build ARM64 libeidolith_ffi.a before assembling Living Planet V"
    }
    // Never let a missing archive silently turn a release into a shell.
    tasks.matching { it.name == "preReleaseBuild" }.configureEach {
        doFirst {
            check(hasEidolithFfi && eidolithFfi.length() > 0 && nightfall) {
                "Build the matching EIDOLITH archive before configuring a Nightfall release"
            }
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
        applicationId = when { rootsQa -> "com.shamelessabyss.vesperwake.qa.roots"
            wildQa -> "com.shamelessabyss.vesperwake.qa.wild"
            trailsQa -> "com.shamelessabyss.vesperwake.qa.trails"
            horizonComparison -> "com.shamelessabyss.vesperwake.qa.horizon"
            livingPlanetV -> "com.shamelessabyss.vesperwake.qa.river"
            deepCountryQa -> "com.shamelessabyss.vesperwake.qa.deepcountry"
            livingPlanetM3 -> "com.shamelessabyss.vesperwake.livingplanet.m3"
            qaTester -> "com.shamelessabyss.vesperwake.qa.omega"
            prismaPreview -> "com.shamelessabyss.vesperwake.preview.prisma"
            genesisPreview -> "com.shamelessabyss.vesperwake.preview.genesis"; else -> "com.shamelessabyss.vesperwake" }
        manifestPlaceholders["vesperAppLabel"] = when { rootsQa -> "Vesperwake Roots QA"
            wildQa -> "Vesperwake Wild QA"
            trailsQa -> "Vesperwake Trails QA"
            horizonComparison -> "Vesperwake • Horizon QA"
            livingPlanetV -> "Vesperwake • Living Planet V"
            deepCountryQa -> "Vesperwake • Deep Country QA"
            livingPlanetM3 -> "Vesperwake • Living Planet IV"
            qaTester -> "Vesperwake v0.0.3 QA"
            prismaPreview -> "Vesperwake Prisma Preview"
            genesisPreview -> "Vesperwake Genesis Preview"; else -> "Vesperwake" }
        manifestPlaceholders["vesperFieldExported"] = false
        minSdk = 26
        targetSdk = 35
        buildConfigField("boolean", "VULKAN_PROBE", enableVulkanProbe.toString())
        buildConfigField("boolean", "WSI_PREVIEW", enableWsi.toString())
        buildConfigField("boolean", "EIDOLITH_NATIVE", hasEidolithFfi.toString())
        buildConfigField("boolean", "NIGHTFALL", nightfall.toString())
        buildConfigField("boolean", "MYCELITH", (nightfall &&
            providers.gradleProperty("vesperMycelith").orNull != "false").toString())
        buildConfigField("boolean", "RIVER_REPORT", riverReport.toString())
        buildConfigField("String", "FULL_REVISION", "\"$fullRevision\"")
        buildConfigField("String", "FORGE_REVISION", "\"$forgeSha\"")
        buildConfigField("String", "FORGE_MANIFEST", "\"$forgeDigest\"")
        buildConfigField("boolean", "ENGINEERING_TOOLS", engineeringTools.toString())
        buildConfigField("String", "GIT_SHORT_SHA", "\"$gitShortSha\"")
        buildConfigField("String", "BUILD_FLAVOR_LABEL", "\"$buildFlavorLabel\"")
        if (enableVulkanProbe || enableWsi || hasEidolithFfi) {
            ndk {
                abiFilters += when {
                    debugX64 || ascensionFixtureX64 || trailsX64 -> listOf("x86_64")
                    hasEidolithFfi && !enableVulkanProbe && !enableWsi -> listOf("arm64-v8a")
                    else -> listOf("arm64-v8a", "x86_64")
                }
            }
            externalNativeBuild {
                cmake {
                    val cmakeArgs = mutableListOf(
                        "-DVESPER_PROBE=${if(enableVulkanProbe) "ON" else "OFF"}",
                        "-DVESPER_WSI=${if(enableWsi) "ON" else "OFF"}",
                        "-DVESPER_NIGHTFALL=${if(nightfall) "ON" else "OFF"}",
                        "-DVESPER_RIVER_IDLE_TRANSFER=OFF",
                        "-DVESPER_RIVER_OWNERS=${if(livingPlanetV && trailsX64) "ON" else "OFF"}",
                        "-DVESPER_HORIZON_COMPARISON=${if(horizonComparison) "ON" else "OFF"}",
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
        versionCode = when { livingPlanetV -> 30046; deepCountryQa -> 30004; livingPlanetM3 -> 30003; else -> 129 }
        versionName = when { ascensionFixtureX64 -> "preflight-x86.$gitShortSha"
            horizonComparison -> "0.0.4-horizon.30046.$gitShortSha"
            livingPlanetV -> "0.0.4-qa.30046.$gitShortSha"
            deepCountryQa -> "0.0.4-deepcountry.$gitShortSha"
            livingPlanetM3 -> "0.0.4-lp4.$gitShortSha"
            qaTester -> "$qaVersionName.$gitShortSha"
            prismaPreview -> "0.1.0-prisma-preview.dev"
            genesisPreview -> "0.2.0-genesis-preview.dev"; else -> "0.0.129" }
    }
    buildTypes.getByName("debug") {
        manifestPlaceholders["vesperFieldExported"] = !(livingPlanetM3 || deepCountryQa || livingPlanetV)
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
