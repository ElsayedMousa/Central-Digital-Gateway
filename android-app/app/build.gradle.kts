import java.util.Properties

plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }

// عنوان سيرفر المعهد: ./gradlew assembleRelease -PAPI_BASE_URL=https://gateway.institute.edu.eg/api/v1
// إن تُرك فارغًا يعمل التطبيق بوضع التجربة (بيانات محلية بدون سيرفر).
val apiBase = (project.findProperty("API_BASE_URL") as String?) ?: System.getenv("API_BASE_URL") ?: ""
// بصمة SHA-256 لشهادة توقيعك (يُحسب بـ: keytool -list -v -keystore release.jks) — إن وُجدت يرفض التطبيق العمل لو تغيّر التوقيع
val certSha = (project.findProperty("CERT_SHA256") as String?) ?: System.getenv("CERT_SHA256") ?: ""

android {
    namespace = "com.graduates.app"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.graduates.app"; minSdk = 24; targetSdk = 34; versionCode = 2; versionName = "2.0"
        buildConfigField("String", "API_BASE_URL", "\"$apiBase\"")
        buildConfigField("String", "EXPECTED_CERT_SHA256", "\"$certSha\"")
    }
    signingConfigs {
        // مفتاح التوقيع لا يُحفظ في المستودع أبدًا: يُمرَّر من متغيرات البيئة / GitHub Secrets
        val ks = System.getenv("RELEASE_KEYSTORE")
        if (ks != null && file(ks).exists()) create("release") {
            storeFile = file(ks); storePassword = System.getenv("RELEASE_STORE_PASSWORD"); keyAlias = System.getenv("RELEASE_KEY_ALIAS"); keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true; isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
