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
