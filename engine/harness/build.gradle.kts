// Track B (Person B) owns this module. Pure Kotlin/JVM, no Android.
// Synthetic FrameObs fixtures, JSON Lines session I/O and the replay CLI (TASKS.md B1).
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":engine:api"))
    implementation(project(":engine:framing"))
    implementation(project(":engine:rehearsal"))
    implementation(project(":engine:review"))
    implementation(project(":engine:reframe"))
    implementation(project(":engine:compose"))
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
}

val harnessMain = "com.rehearsecam.harness.MainKt"

application {
    mainClass.set(harnessMain)
}

// Fixtures are deterministic, so they are generated rather than committed.
val generateFixtures by tasks.registering(JavaExec::class) {
    group = "rehearsecam"
    description = "Writes the synthetic FrameObs fixtures to engine/harness/fixtures/*.jsonl."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set(harnessMain)
    args("generate", "fixtures")
    workingDir = projectDir
}

tasks.named<JavaExec>("run") {
    workingDir = projectDir
    dependsOn(generateFixtures)
}
