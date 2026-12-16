plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.admoss.reelio"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.admoss.reelio"
        minSdk = 24
        targetSdk = 35
        versionCode = 10
        versionName = "1.2.0"
    }

    // مفتاح توقيع ثابت: كل نسخة جديدة تتثبت فوق القديمة من غير ما تمسح التطبيق.
    // (ده مفتاح للاستخدام الشخصي. لو هتنشر على Play Store استخدم مفتاحك الخاص)
    signingConfigs {
        create("reelio") {
            storeFile = file("reelio.jks")
            storePassword = "reelio123"
            keyAlias = "reelio"
            keyPassword = "reelio123"
        }
    }

    buildTypes {
        debug { signingConfig = signingConfigs.getByName("reelio") }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("reelio")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.navigation:navigation-compose:2.8.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    // QR: توليد ومسح أوفلاين بالكامل (من غير Google Play Services)
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.camera:camera-core:1.3.4")
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("androidx.camera:camera-view:1.3.4")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
}
