// Track B (Person B) owns this module. Pure Kotlin/JVM, no Android.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    api(project(":contracts"))
    implementation(project(":engine:framing"))
    implementation(project(":engine:rehearsal"))
    implementation(project(":engine:review"))
    implementation(project(":engine:compose"))
    implementation(project(":engine:reframe"))
    implementation(project(":engine:grammar"))
    testImplementation(kotlin("test"))
    testImplementation(project(":engine:harness")) // synthetic fixtures
}

tasks.test {
    useJUnitPlatform()
}
