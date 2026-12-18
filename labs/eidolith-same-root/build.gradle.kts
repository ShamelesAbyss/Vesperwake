plugins {
    id("com.android.application") version "8.9.3"
    kotlin("android") version "2.1.21"
}
android {
    namespace = "com.shamelessabyss.eidolith.syntheticlayer"
    compileSdk = 35
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    defaultConfig {
        applicationId = "com.shamelessabyss.eidolith.syntheticlayer"
        versionCode = 1
        versionName = "same-root-synthetic-qa"
        minSdk = 34
        targetSdk = 35
    }
}
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}
