plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.siso.browser"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.siso.browser"
        minSdk = 24
        targetSdk = 34
        versionCode = 31
        versionName = "1.10.12"
    }
    signingConfigs {
        // Khoá ký cố định: các bản build từ GitHub luôn cùng chữ ký nên cài đè lên nhau được.
        create("siso") {
            storeFile = file("siso.keystore")
            storePassword = "android"
            keyAlias = "siso"
            keyPassword = "android"
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("siso") }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("siso")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    packaging { jniLibs { useLegacyPackaging = true } }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
}
