import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.rehearsecam.voice"
    compileSdk = 35
    defaultConfig {
        minSdk = 29
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin.compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)

dependencies {
    api(project(":contracts"))
    implementation(project(":engine:grammar"))
    implementation("com.alphacephei:vosk-android:0.3.75@aar")
    implementation("net.java.dev.jna:jna:5.18.1@aar")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
}

val speechModels = mapOf(
    "vosk-model-small-en-us-0.15" to "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498",
    "vosk-model-small-hi-0.22" to "7c50a10866889f0ac21d912c20537a055a597ed09fc1d3e5bcd798f9f0017e48"
)
val speechAssets = layout.buildDirectory.dir("generated/speechModelFiles")
val prepareSpeechModels = tasks.register("prepareSpeechModels") {
    inputs.property("models", speechModels)
    outputs.dir(speechAssets)
    doLast {
        val output = speechAssets.get().asFile.resolve("speech").apply { mkdirs() }
        fun checksum(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            .joinToString("") { "%02x".format(it) }
        for ((name, expected) in speechModels) {
            val archive = temporaryDir.resolve("$name.zip")
            if (!archive.exists() || checksum(archive) != expected) {
                URI("https://alphacephei.com/vosk/models/$name.zip").toURL().openConnection().apply {
                    connectTimeout = 30_000
                    readTimeout = 120_000
                }.getInputStream().use { input -> archive.outputStream().use(input::copyTo) }
                check(checksum(archive) == expected) { "Checksum mismatch for $name" }
            }
            ZipFile(archive).use { zip ->
                zip.entries().asSequence().filterNot { it.isDirectory }.forEach { entry ->
                    val file = output.resolve(entry.name)
                    require(file.canonicalFile.startsWith(output.resolve(name).canonicalFile))
                    file.parentFile.mkdirs()
                    zip.getInputStream(entry).use { input -> file.outputStream().use(input::copyTo) }
                }
            }
        }
    }
}
android.sourceSets["main"].assets.srcDir(speechAssets)
tasks.named("preBuild") { dependsOn(prepareSpeechModels) }
