plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.vtastudio.huskytube"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.vtastudio.huskytube"
        minSdk = 24
        targetSdk = 34
        versionCode = 11
        versionName = "2.0"
    }

    // Khoá ký cố định → các bản sau cài đè lên bản cũ được, không cần gỡ.
    signingConfigs {
        create("vta") {
            storeFile = rootProject.file("keystore/vta.jks")
            storePassword = "WatTaOcC5dzXLJrJBy2u071D"
            keyAlias = "vta"
            keyPassword = "WatTaOcC5dzXLJrJBy2u071D"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("vta")
        }
        debug { signingConfig = signingConfigs.getByName("vta") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.webkit:webkit:1.11.0")
    implementation("androidx.media:media:1.7.0")
}
