plugins { kotlin("jvm") }
kotlin { compilerOptions.jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
tasks.register<JavaExec>("checkSandbox") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.SandboxChecksKt")
}
tasks.check { dependsOn("checkSandbox") }

tasks.register<JavaExec>("benchmarkSandbox") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.SandboxBenchKt")
    jvmArgs("-Xms256m", "-Xmx256m")
}

tasks.register<JavaExec>("benchmarkLightWindow") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.BenchWindowKt")
    jvmArgs("-Xms256m", "-Xmx256m")
}
tasks.register<JavaExec>("benchmarkLightFrontier") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.FrontierBenchKt")
    jvmArgs("-Xms256m", "-Xmx256m")
}

tasks.register<JavaExec>("checkSteppeSurface") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.SteppeSurfaceChecksKt")
}
tasks.check { dependsOn("checkSteppeSurface") }

tasks.register<JavaExec>("checkOreVisibility") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.OreVisibilityChecksKt")
}
tasks.check { dependsOn("checkOreVisibility") }

tasks.register<JavaExec>("checkBackpackCatalog") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.BackpackCatalogChecksKt")
}
tasks.check { dependsOn("checkBackpackCatalog") }

tasks.register<JavaExec>("benchmarkEnduranceReplay") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.EnduranceProbeKt")
    jvmArgs("-Xms32m","-Xmx256m")
}
tasks.register<JavaExec>("checkRegionBlueprint") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.RegionBlueprintChecksKt")
}
tasks.check { dependsOn("checkRegionBlueprint") }

tasks.register<JavaExec>("checkRegionCaves") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.RegionCaveChecksKt")
}
tasks.check { dependsOn("checkRegionCaves") }

tasks.register<JavaExec>("checkLivingDescriptor") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.LivingDescriptorChecksKt")
}
tasks.check { dependsOn("checkLivingDescriptor") }

tasks.register<JavaExec>("checkLivingPlan") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.LivingWorldPlanChecksKt")
}
tasks.check { dependsOn("checkLivingPlan") }

tasks.register<JavaExec>("checkLivingChunkAccess") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.LivingChunkAccessChecksKt")
}
tasks.check { dependsOn("checkLivingChunkAccess") }

tasks.register<JavaExec>("checkTrailAccess") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.TrailAccessWitnessChecksKt")
}
tasks.check { dependsOn("checkTrailAccess") }

tasks.register<JavaExec>("livingStrataMap") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.LivingStrataMapKt")
}

tasks.register<JavaExec>("checkGalleryEntrances") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.GalleryEntranceChecksKt")
}
tasks.check { dependsOn("checkGalleryEntrances") }

tasks.register<JavaExec>("surveyLivingReturns") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.LivingReturnSurveyKt")
}

tasks.register<JavaExec>("checkWorldPulse") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.WorldPulseChecksKt")
}
tasks.check { dependsOn("checkWorldPulse") }

tasks.register<JavaExec>("checkFieldTerrain") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.FieldTerrainChecksKt")
}
tasks.check { dependsOn("checkFieldTerrain") }

tasks.register<JavaExec>("checkStallCosts") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.StallFlightLogChecksKt")
}
tasks.check { dependsOn("checkStallCosts") }

tasks.register<JavaExec>("checkSurveyTransect") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.SurveyTransectChecksKt")
}
tasks.check { dependsOn("checkSurveyTransect") }

tasks.register<JavaExec>("checkSurveyColumnCursor") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.SurveyColumnCursorChecksKt")
}
tasks.register<JavaExec>("checkSurveyTapGate") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.SurveyTapGateChecksKt")
}
tasks.check { dependsOn("checkSurveyColumnCursor", "checkSurveyTapGate") }

tasks.register<JavaExec>("checkSurveyTableExhibit") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.SurveyTableExhibitChecksKt")
}
tasks.check { dependsOn("checkSurveyTableExhibit") }

tasks.register<JavaExec>("benchmarkRainSky") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.RainSkyBenchKt")
    jvmArgs("-Xms128m", "-Xmx128m", "-XX:-UsePerfData")
}

tasks.register<JavaExec>("printSandboxAtlas") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.SandboxAtlasKt")
}

tasks.register<JavaExec>("drawTinyGalleryWitness") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.TinyGalleryWitnessSvgKt")
}

tasks.register<JavaExec>("renderMoonwakeSample") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.MoonwakeSampleKt")
}

tasks.register<JavaExec>("printLumenLoomAtlas") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.LumenLoomAtlasKt")
}

val checkContinentalSave by tasks.registering(JavaExec::class) {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.ContinentalSaveChecksKt")
}
tasks.check { dependsOn(checkContinentalSave) }
val checkContinentalRecovery by tasks.registering(JavaExec::class) {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.ContinentalRecoveryChecksKt")
}
tasks.check { dependsOn(checkContinentalRecovery) }
