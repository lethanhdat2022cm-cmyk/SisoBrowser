plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Khóa Gemini mặc định đóng gói sẵn (tùy chọn): đặt biến môi trường / gradle property GEMINI_API_KEY lúc build.
// Không bắt buộc: người dùng vẫn dán khóa trong Hỗ trợ game → Huấn luyện viên AI. Đừng ghi khóa thẳng vào file này (repo công khai sẽ bị lộ).
val geminiDefault: String = (project.findProperty("GEMINI_API_KEY") as String?) ?: System.getenv("GEMINI_API_KEY") ?: ""
// Hai khóa riêng cho hai luồng (đi / skill). Không đặt thì dùng chung GEMINI_API_KEY.
fun geminiProp(name: String): String = (project.findProperty(name) as String?) ?: System.getenv(name) ?: ""
val geminiMove: String = geminiProp("GEMINI_API_KEY_MOVE").ifBlank { geminiDefault }
val geminiSkill: String = geminiProp("GEMINI_API_KEY_SKILL").ifBlank { geminiDefault }

android {
    namespace = "com.siso.browser"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.siso.browser"
        minSdk = 24
        targetSdk = 34
        versionCode = 103
        versionName = "1.17.41"
        buildConfigField("String", "GEMINI_API_KEY", "\"$geminiDefault\"")
        buildConfigField("String", "GEMINI_API_KEY_MOVE", "\"$geminiMove\"")
        buildConfigField("String", "GEMINI_API_KEY_SKILL", "\"$geminiSkill\"")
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
    buildFeatures { buildConfig = true }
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
