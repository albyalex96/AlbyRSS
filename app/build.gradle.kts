plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "it.albyrss.app"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "it.albyrss.app"
        // 28: da qui in poi Android accetta il passaggio alla chiave di firma definitiva.
        minSdk = 28
        targetSdk = 36
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = System.getenv("APP_VERSION") ?: rootProject.file("version.txt").readText().trim()
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // GeckoView contiene un motore per ogni processore: un APK ciascuno.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            // Provvisoria: la firma definitiva la mette .github/sign.sh nella build di GitHub.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    // Motore compresso: APK da scaricare molto più piccolo.
    packaging { jniLibs { useLegacyPackaging = true }; dex { useLegacyPackaging = true } }
    lint { checkReleaseBuilds = false }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.work:work-runtime:2.10.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("org.mozilla.geckoview:geckoview:162.0.20261218144139")
    // Traduzione e riconoscimento della lingua, sul telefono.
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.mlkit:language-id:17.0.6")
    testImplementation("junit:junit:4.13.2")
}
