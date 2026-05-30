plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.ideas.rps"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ideas.rps"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "1.0.2"
    }

    buildFeatures {
        buildConfig = true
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
    implementation(project(":ble_chinese_api"))
    implementation("androidx.activity:activity:1.9.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}

// APK文件名加版本号
tasks.register<Copy>("renameApk") {
    dependsOn("assembleDebug")
    from(layout.buildDirectory.dir("outputs/apk/debug"))
    into(layout.buildDirectory.dir("outputs/apk/debug"))
    include("rock_paper_scissors-debug.apk")
    rename { "rock_paper_scissors-v1.0.1-debug.apk" }
}
