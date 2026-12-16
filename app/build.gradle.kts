plugins { id("com.android.application"); kotlin("android") }
android {
    namespace = "com.shamelessabyss.vesperwake"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.shamelessabyss.vesperwake"
        minSdk = 26
        targetSdk = 35
        testInstrumentationRunner = "com.shamelessabyss.vesperwake.GenesisSmoke"
        versionCode = 1
        versionName = "0.1.0-dev"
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
