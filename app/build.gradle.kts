plugins { id("com.android.application"); kotlin("android") }
val enableVulkanProbe = providers.gradleProperty("vesperVulkanProbe").map(String::toBoolean).orElse(false).get()
val enableWsi = providers.gradleProperty("vesperWsiPreview").map(String::toBoolean).orElse(false).get()
val genesisPreview = providers.gradleProperty("vesperGenesisPreview").map(String::toBoolean).orElse(false).get()
val prismaPreview = providers.gradleProperty("vesperPrismaPreview").map(String::toBoolean).orElse(false).get()
val eidolithLab = providers.gradleProperty("vesperEidolithJniLab").map(String::toBoolean).orElse(false).get()
val strataLab = providers.gradleProperty("vesperEidolithStrataLab").map(String::toBoolean).orElse(false).get()
val directVulkanScene = providers.gradleProperty("vesperEidolithDirectVulkanSceneLab").map(String::toBoolean).orElse(false).get()
require(!directVulkanScene || strataLab) { "Direct Vulkan scene is isolated to the canonical Strata Debug lab" }
val surfaceControlProbe = providers.gradleProperty("vesperEidolithSurfaceControlProbe").map(String::toBoolean).orElse(false).get()
val ahbWitness = providers.gradleProperty("vesperEidolithAhbWitness").map(String::toBoolean).orElse(false).get()
val fieldTerrain = providers.gradleProperty("vesperEidolithFieldTerrain").map(String::toBoolean).orElse(false).get()
val fieldExport = providers.gradleProperty("vesperEidolithFieldExport").map(String::toBoolean).orElse(false).get()
val productionCandidate = providers.gradleProperty("vesperEidolithProductionCandidate").map(String::toBoolean).orElse(false).get()
val candidateAngleRuntime = providers.gradleProperty("vesperEidolithCandidateAngleRuntime").map(String::toBoolean).orElse(false).get()
require(!candidateAngleRuntime || productionCandidate) { "ANGLE runtime is isolated to the EIDOLITH candidate" }
val strictDualQa = providers.gradleProperty("vesperEidolithStrictDualQa").map(String::toBoolean).orElse(false).get()
require(!strictDualQa || (productionCandidate && candidateAngleRuntime)) {
    "Strict dual QA needs the candidate and explicit ANGLE runtime flags"
}
val expeditionQa = providers.gradleProperty("vesperEidolithExpeditionQa").map(String::toBoolean).orElse(false).get()
require(!expeditionQa || strictDualQa) { "Expedition is reserved for the isolated strict dual QA build" }
val candidateAbi = if (productionCandidate)
    providers.gradleProperty("vesperEidolithCandidateAbi").orElse("arm64-v8a").get() else ""
require(!productionCandidate || candidateAbi in setOf("arm64-v8a", "x86_64")) { "Unsupported EIDOLITH candidate ABI" }
// This named toolchain is for the isolated ARM64 debug owner preview only.
val hostedOwnerCandidateToolchain = providers.gradleProperty("vesperEidolithHostedOwnerToolchain").orNull
require(hostedOwnerCandidateToolchain == null ||
    (hostedOwnerCandidateToolchain == "ubuntu2404-ndk27.3-cmake3.31.5" &&
        productionCandidate && candidateAbi == "arm64-v8a")) {
    "Hosted toolchain is only supported by the isolated ARM64 EIDOLITH candidate"
}

require(!fieldExport || fieldTerrain) { "Vulkan-owned Field export requires the isolated Field debug fixture" }
require(!fieldTerrain || (strataLab && !ahbWitness)) { "Field terrain requires Strata debug and excludes the standalone AHB witness" }
require(!ahbWitness || strataLab) { "The buffer witness may only be enabled in the isolated Strata debug lab" }
require(!strataLab || eidolithLab) { "The combined Strata fixture requires the isolated JNI lab" }
require(!surfaceControlProbe || (strataLab && !fieldTerrain && !ahbWitness && !productionCandidate)) {
    "SurfaceControl buffer ownership probe is an explicit isolated Strata debug lane"
}
val eidolithLabAbi = if (eidolithLab)
    providers.gradleProperty("vesperEidolithJniAbi").orElse("x86_64").get() else ""
val eidolithLabArchives = if (eidolithLab)
    file(providers.gradleProperty("vesperEidolithJniArchives").get()).canonicalFile else null
if (eidolithLab) require(eidolithLabAbi in setOf("arm64-v8a", "x86_64") &&
    eidolithLabArchives!!.resolve("$eidolithLabAbi/libeidolith_ffi.a").isFile) {
    "Build the locked Android EIDOLITH Rust archive for the selected lab ABI before assembling"
}
require(listOf(enableWsi,enableVulkanProbe,genesisPreview,prismaPreview,eidolithLab,productionCandidate).count { it }<=1) { "Select at most one experimental Android build flag" }
androidComponents {
    // Explicitly no preview-enabled release variant.
    beforeVariants(selector().withBuildType("release")) { if (enableWsi || enableVulkanProbe || genesisPreview || prismaPreview || eidolithLab || productionCandidate) it.enable = false }
}
android {
    buildFeatures { buildConfig = true }
    // The archived canonical master is also the sole packaged film; no duplicate copy or transcode.
    sourceSets.getByName("main").assets.srcDir(rootProject.file("assets/cinematics"))
    if (expeditionQa) sourceSets.getByName("debug").assets.srcDir("src/eidolithExpedition/assets")
    androidResources { noCompress += "mp4" }
    sourceSets.getByName("main").java.srcDir(if (productionCandidate)
        "src/eidolithProductionCandidate/java" else "src/eidolithStock/java")
    if (productionCandidate || strataLab)
        sourceSets.getByName("debug").java.srcDir("src/eidolithFieldWorker/java")
    if (strictDualQa) sourceSets.getByName("debug").manifest.srcFile("src/eidolithPreferAngle/AndroidManifest.xml")
    if (enableWsi) {
        sourceSets.getByName("debug").apply {
            manifest.srcFile("src/wsiPreview/AndroidManifest.xml")
            java.srcDir("src/wsiPreview/java")
            assets.srcDir("src/wsiPreview/assets")
        }
        sourceSets.getByName("androidTest").java.srcDir("src/wsiPreviewTest/java")
    }
    if (eidolithLab) {
        sourceSets.getByName("debug").java.srcDir("src/eidolithLab/java")
        sourceSets.getByName("androidTest").java.srcDir("src/eidolithLabTest/java")
    }
    if (surfaceControlProbe) {
        sourceSets.getByName("debug").java.srcDir("src/eidolithSurfaceProbe/java")
        sourceSets.getByName("androidTest").java.srcDir("src/eidolithSurfaceProbeTest/java")
    }
    if (strataLab) {
        sourceSets.getByName("debug").apply {
            manifest.srcFile("src/eidolithStrataLab/AndroidManifest.xml")
            java.srcDir("src/eidolithStrataLab/java")
            assets.srcDir("src/eidolithStrataLab/assets")
        }
        sourceSets.getByName("androidTest").java.srcDir("src/eidolithStrataLabTest/java")
    }
    if (enableVulkanProbe || enableWsi || eidolithLab || productionCandidate) {
        ndkVersion = if (hostedOwnerCandidateToolchain == null) "27.2.12479018" else "27.3.13750724"
        externalNativeBuild {
            cmake {
                path = file("src/main/cpp/CMakeLists.txt")
                version = if (hostedOwnerCandidateToolchain == null) "3.22.1" else "3.31.5"
            }
        }
    }
    namespace = "com.shamelessabyss.vesperwake"
    compileSdk = 35
    if (hostedOwnerCandidateToolchain != null) buildToolsVersion = "35.0.0"
    defaultConfig {
        applicationId = when { prismaPreview -> "com.shamelessabyss.vesperwake.preview.prisma"
            genesisPreview -> "com.shamelessabyss.vesperwake.preview.genesis"; else -> "com.shamelessabyss.vesperwake" }
        manifestPlaceholders["vesperAppLabel"] = when { prismaPreview -> "Vesperwake Prisma Preview"
            genesisPreview -> "Vesperwake Genesis Preview"; expeditionQa -> "Vesperwake EIDOLITH Expedition 5"; productionCandidate -> "Vesperwake EIDOLITH Candidate"; fieldTerrain -> "Vesperwake EIDOLITH Field Preview"; strataLab -> "Vesperwake EIDOLITH Strata Lab"; eidolithLab -> "Vesperwake EIDOLITH Lab"; else -> "Vesperwake" }
        manifestPlaceholders["vesperFieldExported"] = false
        minSdk = 26
        targetSdk = 35
        val foldSource = if (productionCandidate) providers.gradleProperty("vesperEidolithFoldSource").orNull else null
        require(foldSource == null || foldSource.matches(Regex("[0-9a-f]{40}"))) { "Invalid EIDOLITH source revision" }
        buildConfigField("String", "EIDOLITH_FOLD_SOURCE", "\"${foldSource ?: ""}\"")
        buildConfigField("boolean", "EIDOLITH_STRICT_DUAL_QA", strictDualQa.toString())
        buildConfigField("boolean", "EIDOLITH_EXPEDITION_QA", expeditionQa.toString())
        buildConfigField("boolean", "VULKAN_PROBE", enableVulkanProbe.toString())
        buildConfigField("boolean", "WSI_PREVIEW", enableWsi.toString())
        buildConfigField("boolean", "EIDOLITH_FIELD_TERRAIN", fieldTerrain.toString())
        if (enableVulkanProbe || enableWsi || eidolithLab || productionCandidate) {
            ndk { abiFilters += if(eidolithLab) listOf(eidolithLabAbi) else if(productionCandidate) listOf(candidateAbi) else listOf("arm64-v8a", "x86_64") }
            externalNativeBuild {
                cmake {
                    arguments += listOf("-DVESPER_PROBE=${if(enableVulkanProbe) "ON" else "OFF"}",
                        "-DVESPER_WSI=${if(enableWsi || strataLab) "ON" else "OFF"}",
                        "-DVESPER_EIDOLITH_JNI_LAB=${if(eidolithLab) "ON" else "OFF"}",
                        "-DVESPER_EIDOLITH_WIDE_PROOF=${if(strataLab) "ON" else "OFF"}",
                        "-DVESPER_EIDOLITH_CANONICAL_ATLAS_WSI=${if(directVulkanScene) "ON" else "OFF"}",
                        "-DVESPER_EIDOLITH_VULKAN_SCENE=${if(directVulkanScene || strictDualQa) "ON" else "OFF"}",
                        "-DVESPER_EIDOLITH_STRICT_DUAL_QA=${if(strictDualQa) "ON" else "OFF"}",
                        "-DVESPER_EIDOLITH_AHB_WITNESS=${if(ahbWitness) "ON" else "OFF"}",
                        "-DVESPER_EIDOLITH_FIELD_TERRAIN=${if(fieldTerrain) "ON" else "OFF"}",
                        "-DVESPER_EIDOLITH_FIELD_EXPORT=${if(fieldExport) "ON" else "OFF"}")
                    arguments += "-DVESPER_EIDOLITH_PRODUCTION_CANDIDATE=${if(productionCandidate) "ON" else "OFF"}"
                    arguments += "-DVESPER_EIDOLITH_ANDROID_ANGLE=${if(candidateAngleRuntime) "ON" else "OFF"}"
                    arguments += "-DVESPER_EIDOLITH_EXPEDITION_ANGLE=${if(expeditionQa) "ON" else "OFF"}"
                    arguments += "-DVESPER_EIDOLITH_VULKAN_EXPEDITION=${if(expeditionQa) "ON" else "OFF"}"
                    if(eidolithLab) arguments += "-DEIDOLITH_RUST_ARCHIVES=${eidolithLabArchives!!.path}"
                }
            }
        }
        testInstrumentationRunner = when {
            enableWsi -> "com.shamelessabyss.vesperwake.WsiSmoke"
            strataLab -> "com.shamelessabyss.vesperwake.eidolith.EidolithStrataFixtureSmoke"
            eidolithLab -> "com.shamelessabyss.vesperwake.eidolith.EidolithJniLabSmoke"
            else -> "com.shamelessabyss.vesperwake.GenesisSmoke"
        }
        versionCode = 2
        versionName = when { prismaPreview -> "0.1.0-prisma-preview.dev"
            genesisPreview -> "0.2.0-genesis-preview.dev"; expeditionQa -> "0.0.3-eidolith-expedition5.dev"; productionCandidate -> "0.0.3-eidolith-candidate.dev"; fieldTerrain -> "0.2.0-eidolith-field.dev"; else -> "0.0.2" }
    }
    buildTypes.getByName("debug") {
        manifestPlaceholders["vesperFieldExported"] = !fieldTerrain && !productionCandidate
        if (productionCandidate) applicationIdSuffix = if (expeditionQa) ".preview.eidolithexpedition5" else ".preview.eidolithcandidate"
        if(enableWsi) applicationIdSuffix = ".wsi"
        if(eidolithLab) applicationIdSuffix = when {
            fieldTerrain -> ".preview.eidolith"
            strataLab -> ".eidolithstratalab"
            else -> ".eidolithlab"
        }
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
