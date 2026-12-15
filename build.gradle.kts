// FROZEN after Step 0. Do not edit (see TASKS.md §4).
// Plugins are declared here once (apply false) so every module uses the same versions.
// Modules apply them WITHOUT a version, for example:
//   plugins { id("org.jetbrains.kotlin.jvm") }
// Plugins not listed here (Hilt, KSP, ...) are declared with a version inside the module that needs them.
plugins {
    id("org.jetbrains.kotlin.jvm") version "2.1.20" apply false
    id("org.jetbrains.kotlin.android") version "2.1.20" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.1.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.20" apply false
    id("com.android.application") version "8.13.0" apply false
    id("com.android.library") version "8.13.0" apply false
}
