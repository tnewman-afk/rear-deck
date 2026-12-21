// The drop-in kit for patched APKs. No dependencies, so it can be added to any app.
plugins { id("com.android.library") }

android {
    namespace = "app.reardeck.kit"
    compileSdk = 37
    defaultConfig { minSdk = 30 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
