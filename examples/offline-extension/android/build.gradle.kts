plugins { id("com.android.application") version "8.12.0" }
android {
    namespace = "org.hearth.extensions.example"
    compileSdk = 36
    defaultConfig {
        applicationId = "org.hearth.extensions.example"
        minSdk = 28
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
