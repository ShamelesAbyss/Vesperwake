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

tasks.register<JavaExec>("checkEidolithViewportWire") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.EidolithViewportWireChecksKt")
    args(rootProject.file("engine/fixtures/viewport-v1.hex").absolutePath)
}
tasks.check { dependsOn("checkEidolithViewportWire") }

tasks.register<JavaExec>("checkEidolithRendererPolicy") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.EidolithRendererPolicyCheckKt")
}
tasks.check { dependsOn("checkEidolithRendererPolicy") }

tasks.register<JavaExec>("checkEidolithViewportAdmission") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.EidolithViewportAdmissionCheckKt")
}
tasks.register<JavaExec>("checkEidolithViewportWorkerSequence") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.EidolithViewportWorkerSequenceCheckKt")
}
tasks.check { dependsOn("checkEidolithViewportAdmission", "checkEidolithViewportWorkerSequence") }

tasks.register<JavaExec>("checkSkylineRidgeProfile") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.SkylineRidgeProfileChecksKt")
}
tasks.check { dependsOn("checkSkylineRidgeProfile") }

tasks.register<JavaExec>("checkCavernCurtain") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.CavernCurtainChecksKt")
}
tasks.check { dependsOn("checkCavernCurtain") }

tasks.register<JavaExec>("checkPreviewCreatureAmbient") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.PreviewCreatureAmbientChecksKt")
}
tasks.check { dependsOn("checkPreviewCreatureAmbient") }

tasks.register<JavaExec>("checkEidolithChunkAdmission") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.EidolithChunkAdmissionCheckKt")
}
tasks.check { dependsOn("checkEidolithChunkAdmission") }
tasks.register<JavaExec>("checkEidolithChunkOccupancy") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.EidolithChunkOccupancyCheckKt")
}
tasks.check { dependsOn("checkEidolithChunkOccupancy") }

tasks.register<JavaExec>("benchmarkEidolithChunkPrescan") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.EidolithChunkPrescanBenchKt")
}

tasks.register<JavaExec>("checkEidolithChunkDelta") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.EidolithChunkDeltaChecksKt")
}
tasks.check { dependsOn("checkEidolithChunkDelta") }

tasks.register<JavaExec>("checkEidolithChunkRenderHandoff") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.EidolithChunkRenderHandoffChecksKt")
}
tasks.check { dependsOn("checkEidolithChunkRenderHandoff") }

tasks.register<JavaExec>("checkEidolithChunkScreenCrop") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.EidolithChunkScreenCropChecksKt")
}
tasks.check { dependsOn("checkEidolithChunkScreenCrop") }

tasks.register<JavaExec>("checkEidolithLatestChunkPlan") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.EidolithLatestChunkPlanChecksKt")
}
tasks.check { dependsOn("checkEidolithLatestChunkPlan") }

tasks.register<JavaExec>("checkEidolithCutoverSaveNeutrality") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.EidolithCutoverSaveNeutralityCheckKt")
}
tasks.check { dependsOn("checkEidolithCutoverSaveNeutrality") }

tasks.register<JavaExec>("checkV002EidolithSaveCompatibility") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.V002EidolithSaveCompatibilityChecksKt")
}
tasks.check { dependsOn("checkV002EidolithSaveCompatibility") }

tasks.register<JavaExec>("checkExpeditionLivePath") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.ExpeditionLivePathChecksKt")
}
tasks.check { dependsOn("checkExpeditionLivePath") }

tasks.register<JavaExec>("profileExpeditionLivePath") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("ExpeditionLiveProfileKt")
    args(rootProject.layout.buildDirectory.dir("expedition-live-profile").get().asFile.absolutePath)
}
