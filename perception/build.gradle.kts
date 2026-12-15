import java.net.URI
import java.util.zip.ZipFile
import java.security.MessageDigest

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.rehearsecam.perception"
    compileSdk = 35
    defaultConfig { minSdk = 29 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin.compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)

dependencies {
    api(project(":contracts"))
    implementation("org.tensorflow:tensorflow-lite:2.16.1")
    testImplementation("junit:junit:4.13.2")
    implementation("androidx.camera:camera-core:1.5.0")
    implementation("com.google.mediapipe:tasks-vision:0.10.29")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
}

val modelSpecs = mapOf(
    "selfie" to ("https://storage.googleapis.com/mediapipe-models/image_segmenter/selfie_segmenter/float16/1/selfie_segmenter.tflite" to "191ac9529ae506ee0beefa6b2c945a172dab9d07d1e802a290a4e4038226658b"),
    "yamnet" to ("https://storage.googleapis.com/mediapipe-models/audio_classifier/yamnet/float32/1/yamnet.tflite" to "4d8b4a53282dc83ef04e3e7dbc4fbc98082e34e44ed798e16c3a0cdd4c584faf"),
    "pose" to ("https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_lite/float16/1/pose_landmarker_lite.task" to "59929e1d1ee95287735ddd833b19cf4ac46d29bc7afddbbf6753c459690d574a"),
    "gesture" to ("https://storage.googleapis.com/mediapipe-models/gesture_recognizer/gesture_recognizer/float16/1/gesture_recognizer.task" to "97952348cf6a6a4915c2ea1496b4b37ebabc50cbbf80571435643c455f2b0482"),
    "face" to ("https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task" to "64184e229b263107bc2b804c6625db1341ff2bb731874b0bcc2fe6544e0bc9ff")
)
val modelAssets = layout.buildDirectory.dir("generated/modelAssets")
val prepareModels = tasks.register("prepareModels") {
    inputs.property("modelSpecs", modelSpecs.toString())
    outputs.dir(modelAssets)
    doLast {
        val directory = modelAssets.get().asFile.apply { mkdirs() }
        fun digest(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            .joinToString("") { "%02x".format(it) }
        modelSpecs.forEach { (name, spec) ->
            val file = directory.resolve("$name.task")
            if (!file.exists() || digest(file) != spec.second) {
                val temp = temporaryDir.resolve("$name.task")
                URI(spec.first).toURL().openConnection().apply { connectTimeout = 30_000; readTimeout = 120_000 }
                    .getInputStream().use { input -> temp.outputStream().use(input::copyTo) }
                check(digest(temp) == spec.second) { "Checksum mismatch for $name" }
                temp.copyTo(file, overwrite = true)
            }
            if (name == "yamnet") ZipFile(file).use { zip ->
                zip.getInputStream(zip.getEntry("yamnet_label_list.txt")).use { input ->
                    directory.resolve("yamnet.labels").outputStream().use(input::copyTo)
                }
            }
        }
    }
}
android.sourceSets["main"].assets.srcDir(modelAssets)
android.androidResources.noCompress += "task"
tasks.named("preBuild") { dependsOn(prepareModels) }
