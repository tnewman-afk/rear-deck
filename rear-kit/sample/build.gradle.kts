// A deliberately ordinary app that knows nothing about the rear screen. Everything rear-related is in
// its manifest, exactly as it would be after patching an APK.
plugins { id("com.android.application") }

android {
    namespace = "app.reardeck.sample"
    compileSdk = 37
    defaultConfig {
        applicationId = "app.reardeck.sample"
        minSdk = 35
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies { implementation(project(":rear-kit")) }
