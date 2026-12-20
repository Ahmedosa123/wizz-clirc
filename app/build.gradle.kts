plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// رقم البناء على GitHub: بيزيد مع كل نسخة، فالتحديث بينزل فوق القديم.
val runNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

android {
    namespace = "com.example.swapbot"
    compileSdk = 34

    buildFeatures { buildConfig = true }

    defaultConfig {
        buildConfigField("String", "LIC_SECRET", "\"${System.getenv("SWAPBOT_LICENSE_SECRET") ?: ""}\"")
        applicationId = "com.example.swapbot"
        minSdk = 30          // takeScreenshot في خدمة الوصول يحتاج أندرويد 11+
        targetSdk = 34
        versionCode = runNumber
        versionName = "2.$runNumber"
    }

    // مفتاح توقيع ثابت بيتقري من GitHub Secrets (مش موجود في المستودع).
    // لو الـ Secret مش موجود البناء بيستخدم توقيع debug العادي.
    val ksPath = System.getenv("SWAPBOT_KEYSTORE")
    val useFixed = ksPath != null && file(ksPath).exists()
    if (useFixed) {
        signingConfigs {
            create("fixed") {
                storeFile = file(ksPath!!)
                storePassword = System.getenv("SWAPBOT_KS_PASS")
                keyAlias = System.getenv("SWAPBOT_KS_ALIAS") ?: "swapbot"
                keyPassword = System.getenv("SWAPBOT_KS_PASS")
            }
        }
    }

    buildTypes {
        getByName("debug") {
            if (useFixed) signingConfig = signingConfigs.getByName("fixed")
        }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = if (useFixed) signingConfigs.getByName("fixed") else signingConfigs.getByName("debug")
        }
    }

    androidResources { noCompress += "traineddata" }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // قراءة النص من الشاشة (OCR) — بيشتغل على الموبايل من غير إنترنت
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // قراءة العربي (Tesseract)
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.7.0")
}
