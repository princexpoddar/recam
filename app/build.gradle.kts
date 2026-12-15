plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp") version "2.1.20-1.0.32"
    id("com.google.dagger.hilt.android") version "2.56.2"
}

// Run Hilt aggregation in KSP to isolate JavaPoet from the root Android plugin classpath.
hilt { enableAggregatingTask = false }

android {
    namespace = "com.rehearsecam.app"
    androidResources.noCompress += "task"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.rehearsecam.app"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures { compose = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Opt-in demo video frames: ./gradlew :app:testDebugUnitTest --tests "*DemoRecording*" -PdemoRecord=<outDir>
        unitTests.all { test ->
            providers.gradleProperty("demoRecord").orNull?.let { test.systemProperty("demo.record", it); test.maxHeapSize = "3g" }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin.compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)

dependencies {
    implementation(project(":contracts"))
    implementation(project(":camera"))
    implementation(project(":engine:api"))
    implementation(project(":director"))
    implementation(project(":export"))
    implementation(project(":perception"))
    implementation(project(":data"))
    implementation(project(":voice"))
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("com.google.dagger:hilt-android:2.56.2")
    ksp("com.google.dagger:hilt-compiler:2.56.2")
    testImplementation("junit:junit:4.13.2")
    // JVM screenshots of the UI (ScreenshotTest), rendered by Robolectric's native graphics.
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation(platform("androidx.compose:compose-bom:2025.04.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.04.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    // Synthetic performers for the opt-in demo recording (DemoRecording).
    testImplementation(project(":engine:harness"))
}
