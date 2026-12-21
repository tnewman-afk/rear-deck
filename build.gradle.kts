buildscript {
    dependencies { classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21") }
}
plugins {
    id("com.android.application") version "9.4.1" apply false
    id("com.android.library") version "9.4.1" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}

// The Android tools cannot write paths past Windows' 260 characters, so a deeply nested checkout
// builds into the temp folder instead.
if (rootDir.path.length > 110 && System.getProperty("os.name").startsWith("Windows")) {
    allprojects { layout.buildDirectory.set(File(System.getProperty("java.io.tmpdir"), "reardeck-build/${project.name}")) }
}
