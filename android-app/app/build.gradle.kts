plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.xiaomi15u.irremote"
    // AGP 8.7.2 离线工具链使用 compileSdk 35 编译，targetSdk=37 适配 Android 17 行为变更
    compileSdk = 35

    defaultConfig {
        applicationId = "com.xiaomi15u.irremote"
        minSdk = 29
        targetSdk = 37
        versionCode = 5
        versionName = "0.3.1"
    }

    buildFeatures {
        compose = true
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
    testImplementation("junit:junit:4.13.2")
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // USB-C OTG 串口驱动（原生支持 ESP32-C3 USB-CDC）
    implementation("com.github.mik3y:usb-serial-for-android:3.8.0")
    // 纯离线端侧中英文 OCR（ML Kit Bundled，无需 Google Play Services）
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
}
