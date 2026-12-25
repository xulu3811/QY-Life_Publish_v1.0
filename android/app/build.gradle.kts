import java.util.Properties
import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val versionPropsFile = file("version.properties")
val versionProps = Properties()
if (versionPropsFile.exists()) {
    versionPropsFile.inputStream().bufferedReader(Charsets.UTF_8).use { versionProps.load(it) }
}
val appVersionCode = (versionProps["versionCode"] as? String)?.trim()?.toIntOrNull() ?: 10
val appVersionName = (versionProps["versionName"] as? String)?.trim() ?: "1.0"

val releaseSigningPropsFile = File("D:/QY-life-Key/signing.properties")
val releaseSigningProps = Properties()
if (releaseSigningPropsFile.exists()) {
    releaseSigningPropsFile.inputStream().bufferedReader(Charsets.UTF_8).use { releaseSigningProps.load(it) }
}

android {
    namespace = "com.qingyuan.lslife"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.qingyuan.lslife"
        minSdk = 24
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters.addAll(listOf("armeabi-v7a", "arm64-v8a"))
        }
    }

    signingConfigs {
        create("release") {
            enableV1Signing = false
            enableV2Signing = true
            enableV3Signing = true
            val storeFilePath = releaseSigningProps.getProperty("storeFile")
            if (!storeFilePath.isNullOrBlank()) {
                storeFile = File(storeFilePath)
                storePassword = releaseSigningProps.getProperty("storePassword")
                keyAlias = releaseSigningProps.getProperty("keyAlias")
                keyPassword = releaseSigningProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "API_BASE_URL", "\"https://43.163.203.127/api/\"")
            buildConfigField("String", "WS_BASE_URL", "\"wss://43.163.203.127/ws\"")
        }
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("String", "API_BASE_URL", "\"https://43.163.203.127/api/\"")
            buildConfigField("String", "WS_BASE_URL", "\"wss://43.163.203.127/ws\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    debugImplementation(libs.androidx.ui.tooling)

    implementation(libs.androidx.navigation.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)

    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.datastore.preferences)
    implementation(libs.coil.compose)

    // Native lightweight geolocation only (ZERO third-party LBS/Map SDKs)
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("com.vanniktech:android-image-cropper:4.6.0")

    val camerax_version = "1.3.1"
    implementation("androidx.camera:camera-core:${camerax_version}")
    implementation("androidx.camera:camera-camera2:${camerax_version}")
    implementation("androidx.camera:camera-lifecycle:${camerax_version}")
    implementation("androidx.camera:camera-view:${camerax_version}")

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
}

afterEvaluate {
    val verName = android.defaultConfig.versionName ?: "1.0"
    val localReleases = rootProject.file("../releases")
    val buildReleaseDir = layout.buildDirectory.dir("outputs/apk/release").get().asFile

    val copyReleaseApk by tasks.registering {
        mustRunAfter("assembleRelease")
        doLast {
            if (!localReleases.exists()) {
                localReleases.mkdirs()
            }
            // 版本升级零残留规范：仅清理被替代的旧版 QY_life v*.apk，保留独立管理端 QY_Admin v*.apk
            localReleases.listFiles()
                ?.filter { it.name.startsWith("QY_life v") && it.name.endsWith(".apk") }
                ?.forEach { it.delete() }
            val builtApk = buildReleaseDir.listFiles()?.firstOrNull { it.name.endsWith(".apk") }
            if (builtApk != null) {
                builtApk.copyTo(File(localReleases, "QY_life v${verName}.apk"), overwrite = true)
            }
        }
    }

    tasks.named("assembleRelease") {
        finalizedBy(copyReleaseApk)
    }
}
