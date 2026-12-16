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
