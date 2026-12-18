plugins { id("com.android.application"); kotlin("android") }
val enableVulkanProbe = providers.gradleProperty("vesperVulkanProbe").map(String::toBoolean).orElse(false).get()
val enableWsi = providers.gradleProperty("vesperWsiPreview").map(String::toBoolean).orElse(false).get()
val genesisPreview = providers.gradleProperty("vesperGenesisPreview").map(String::toBoolean).orElse(false).get()
val prismaPreview = providers.gradleProperty("vesperPrismaPreview").map(String::toBoolean).orElse(false).get()
val eidolithLab = providers.gradleProperty("vesperEidolithJniLab").map(String::toBoolean).orElse(false).get()
val strataLab = providers.gradleProperty("vesperEidolithStrataLab").map(String::toBoolean).orElse(false).get()
val ahbWitness = providers.gradleProperty("vesperEidolithAhbWitness").map(String::toBoolean).orElse(false).get()
val ownerRevision = providers.gradleProperty("vesperOwnerRevision").orElse("unverified").get()
val ownerRoute = providers.gradleProperty("vesperOwnerRouteSha256").orElse("unverified").get()
require(ownerRevision == "unverified" || ownerRevision.matches(Regex("[0-9a-f]{40}")))
require(ownerRoute == "unverified" || ownerRoute.matches(Regex("[0-9a-f]{64}")))
val fieldTerrain = providers.gradleProperty("vesperEidolithFieldTerrain").map(String::toBoolean).orElse(false).get()
val fieldExport = providers.gradleProperty("vesperEidolithFieldExport").map(String::toBoolean).orElse(false).get()
require(!fieldExport || fieldTerrain) { "Vulkan-owned Field export requires the isolated Field debug fixture" }
require(!fieldTerrain || (strataLab && !ahbWitness)) { "Field terrain requires Strata debug and excludes the standalone AHB witness" }
require(!fieldTerrain || (!prismaPreview && !genesisPreview && !enableWsi)) { "Field owner preview requires its exact isolated package" }
require(!ahbWitness || strataLab) { "The buffer witness may only be enabled in the isolated Strata debug lab" }
require(!strataLab || eidolithLab) { "The combined Strata fixture requires the isolated JNI lab" }
val eidolithLabAbi = if (eidolithLab)
    providers.gradleProperty("vesperEidolithJniAbi").orElse("x86_64").get() else ""
val eidolithLabArchives = if (eidolithLab)
    file(providers.gradleProperty("vesperEidolithJniArchives").get()).canonicalFile else null
if (eidolithLab) require(eidolithLabAbi in setOf("arm64-v8a", "x86_64") &&
    eidolithLabArchives!!.resolve("$eidolithLabAbi/libeidolith_ffi.a").isFile) {
    "Build the locked Android EIDOLITH Rust archive for the selected lab ABI before assembling"
}
require(listOf(enableWsi,enableVulkanProbe,genesisPreview,prismaPreview,eidolithLab).count { it }<=1) { "Select at most one experimental Android build flag" }
androidComponents {
    // Explicitly no preview-enabled release variant.
    beforeVariants(selector().withBuildType("release")) { if (enableWsi || enableVulkanProbe || genesisPreview || prismaPreview || eidolithLab) it.enable = false }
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
    if (eidolithLab) {
        sourceSets.getByName("debug").java.srcDir("src/eidolithLab/java")
        sourceSets.getByName("androidTest").java.srcDir("src/eidolithLabTest/java")
    }
    if (strataLab) {
        sourceSets.getByName("debug").apply {
            manifest.srcFile("src/eidolithStrataLab/AndroidManifest.xml")
            java.srcDir("src/eidolithStrataLab/java")
            assets.srcDir("src/eidolithStrataLab/assets")
        }
        sourceSets.getByName("androidTest").java.srcDir("src/eidolithStrataLabTest/java")
    }
    if (enableVulkanProbe || enableWsi || eidolithLab) {
        ndkVersion = "27.2.12479018"
        externalNativeBuild {
            cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" }
        }
    }
    namespace = "com.shamelessabyss.vesperwake"
    compileSdk = 35
    defaultConfig {
        applicationId = when { prismaPreview -> "com.shamelessabyss.vesperwake.preview.prisma"
            genesisPreview -> "com.shamelessabyss.vesperwake.preview.genesis"; else -> "com.shamelessabyss.vesperwake" }
        manifestPlaceholders["vesperAppLabel"] = when { prismaPreview -> "Vesperwake Prisma Preview"
            genesisPreview -> "Vesperwake Genesis Preview"; fieldTerrain -> "Vesperwake EIDOLITH Field Preview"; strataLab -> "Vesperwake EIDOLITH Strata Lab"; eidolithLab -> "Vesperwake EIDOLITH Lab"; else -> "Vesperwake" }
        manifestPlaceholders["vesperFieldExported"] = false
        manifestPlaceholders["vesperFieldLaunchMode"] = "singleTop"
        minSdk = 26
        targetSdk = 35
        buildConfigField("boolean", "VULKAN_PROBE", enableVulkanProbe.toString())
        buildConfigField("boolean", "WSI_PREVIEW", enableWsi.toString())
        buildConfigField("boolean", "EIDOLITH_FIELD_TERRAIN", fieldTerrain.toString())
        buildConfigField("String", "EIDOLITH_OWNER_REVISION", "\"${if(fieldTerrain) ownerRevision else "unverified"}\"")
        buildConfigField("String", "EIDOLITH_OWNER_ROUTE", "\"${if(fieldTerrain) ownerRoute else "unverified"}\"")
        if (enableVulkanProbe || enableWsi || eidolithLab) {
            ndk { abiFilters += if(eidolithLab) listOf(eidolithLabAbi) else listOf("arm64-v8a", "x86_64") }
            externalNativeBuild {
                cmake {
                    arguments += listOf("-DVESPER_PROBE=${if(enableVulkanProbe) "ON" else "OFF"}",
                        "-DVESPER_WSI=${if(enableWsi || strataLab) "ON" else "OFF"}",
                        "-DVESPER_EIDOLITH_JNI_LAB=${if(eidolithLab) "ON" else "OFF"}",
                        "-DVESPER_EIDOLITH_WIDE_PROOF=${if(strataLab) "ON" else "OFF"}",
                        "-DVESPER_EIDOLITH_AHB_WITNESS=${if(ahbWitness) "ON" else "OFF"}",
                        "-DVESPER_EIDOLITH_FIELD_TERRAIN=${if(fieldTerrain) "ON" else "OFF"}",
                        "-DVESPER_EIDOLITH_FIELD_EXPORT=${if(fieldExport) "ON" else "OFF"}")
                    if(eidolithLab) arguments += "-DEIDOLITH_RUST_ARCHIVES=${eidolithLabArchives!!.path}"
                    if(fieldTerrain) arguments += "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON"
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
            genesisPreview -> "0.2.0-genesis-preview.dev"; fieldTerrain -> "0.2.0-eidolith-field.dev"; else -> "0.0.2" }
    }
    buildTypes.getByName("debug") {
        manifestPlaceholders["vesperFieldExported"] = !fieldTerrain
        if(fieldTerrain) manifestPlaceholders["vesperFieldLaunchMode"] = "standard"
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
