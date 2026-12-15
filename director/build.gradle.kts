plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.rehearsecam.director"
    compileSdk = 35
    sourceSets["main"].java.srcDir(if (providers.gradleProperty("directorLlm").orNull == "false") "src/off/java" else "src/local/java")
    defaultConfig { minSdk = 29 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
// The LiteRT-LM AAR uses Kotlin 2.3 metadata; the application uses the frozen 2.1 toolchain.
kotlin.compilerOptions.freeCompilerArgs.add("-Xskip-metadata-version-check")
kotlin.compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)

dependencies {
    api(project(":contracts"))
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    if (providers.gradleProperty("directorLlm").orNull != "false") implementation("com.google.ai.edge.litertlm:litertlm-android:0.13.1")
    testImplementation("junit:junit:4.13.2")
}
