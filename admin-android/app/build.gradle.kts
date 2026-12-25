import java.io.File
import java.util.Properties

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
    namespace = "com.qingyuan.lslife.admin"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.qingyuan.lslife.admin"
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
            buildConfigField("String", "PIN_HOST", "\"43.163.203.127\"")
            buildConfigField("String", "PIN_CA_SHA256", "\"sha256/OyP+eIvqzUgN+9h63iaJBrpkgfsvjIEvXiNNSpF3P4Q=\"")
            buildConfigField("String", "PIN_LEAF_SHA256", "\"sha256/3MzPm7cb00X1jHaPzTy5TAkgUny7Blf6LZNAXPH8Um8=\"")
        }
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("String", "API_BASE_URL", "\"https://43.163.203.127/api/\"")
            buildConfigField("String", "WS_BASE_URL", "\"wss://43.163.203.127/ws\"")
            buildConfigField("String", "PIN_HOST", "\"43.163.203.127\"")
            buildConfigField("String", "PIN_CA_SHA256", "\"sha256/OyP+eIvqzUgN+9h63iaJBrpkgfsvjIEvXiNNSpF3P4Q=\"")
            buildConfigField("String", "PIN_LEAF_SHA256", "\"sha256/3MzPm7cb00X1jHaPzTy5TAkgUny7Blf6LZNAXPH8Um8=\"")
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
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.work.runtime.ktx)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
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
    implementation(libs.coil.compose)
    implementation(libs.zxing.core)

    testImplementation(libs.junit)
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
            // 仅清理被替代的旧版 QY_Admin v*.apk，绝不误删 C 端 QY_life v*.apk
            localReleases.listFiles()
                ?.filter { it.name.startsWith("QY_Admin v") && it.name.endsWith(".apk") }
                ?.forEach { it.delete() }
            val builtApk = buildReleaseDir.listFiles()?.firstOrNull { it.name.endsWith(".apk") }
            if (builtApk != null) {
                builtApk.copyTo(File(localReleases, "QY_Admin v${verName}.apk"), overwrite = true)
            }
        }
    }

    tasks.named("assembleRelease") {
        finalizedBy(copyReleaseApk)
    }
}
