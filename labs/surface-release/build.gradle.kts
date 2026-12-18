plugins {
    id("com.android.application") version "8.9.3"
    kotlin("android") version "2.1.21"
}
android {
    namespace = "com.shamelessabyss.eidolith.syntheticlayer"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.shamelessabyss.eidolith.syntheticlayer"
        minSdk = 33
        targetSdk = 35
    }
}
