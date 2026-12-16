plugins { id("com.android.application"); kotlin("android") }
val enableVulkanProbe = providers.gradleProperty("vesperVulkanProbe").map(String::toBoolean).orElse(false).get()
val sidePreview = providers.gradleProperty("vesperSidePreview").map(String::toBoolean).orElse(false).get()
androidComponents {
    beforeVariants(selector().withBuildType("release")) { if(sidePreview) it.enable=false }
}
android {
    buildFeatures { buildConfig = true }
    if (enableVulkanProbe) {
        ndkVersion = "27.2.12479018"
        externalNativeBuild {
            cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" }
        }
    }
    namespace = "com.shamelessabyss.vesperwake"
    compileSdk = 35
    defaultConfig {
        applicationId = if(sidePreview) "com.shamelessabyss.vesperwake.preview" else "com.shamelessabyss.vesperwake"
        manifestPlaceholders["vesperLabel"] = if(sidePreview) "Vesperwake Preview" else "Vesperwake"
        minSdk = 26
        targetSdk = 35
        buildConfigField("boolean", "VULKAN_PROBE", enableVulkanProbe.toString())
        if (enableVulkanProbe) ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        testInstrumentationRunner = "com.shamelessabyss.vesperwake.GenesisSmoke"
        versionCode = 1
        versionName = if(sidePreview) "0.1.0-preview.dev" else "0.1.0-dev"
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
