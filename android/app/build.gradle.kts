import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// İmza anahtarı depoya girmez. keystore.properties yoksa sürüm APK'sı imzasız çıkar.
val signing = Properties().apply { rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }

android {
    namespace = "app.yakala"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.yakala"
        minSdk = 26
        targetSdk = 36
        versionCode = 6
        versionName = "1.2.2"
        // Deneme için: -PdenemeDurum=http://127.0.0.1:8000/durum.json
        val test = findProperty("denemeDurum") as String?
        buildConfigField("String", "FEED_URL", "\"${test ?: "https://raw.githubusercontent.com/ArcixBAY/Yakala/main/yayin/durum.json"}\"")
        buildConfigField("String", "FEED_FILES", "\"${if (test != null) "http" else "https://github.com/ArcixBAY/Yakala/releases/download/"}\"")
        manifestPlaceholders["cleartext"] = test != null
        buildConfigField("String", "YTDLP_VERSION", "\"2026.12.12\"")
    }
    signingConfigs {
        if (signing.isNotEmpty()) create("release") {
            storeFile = rootProject.file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("password")
            keyAlias = signing.getProperty("alias")
            keyPassword = signing.getProperty("password")
        }
    }
    buildTypes { release { signingConfig = signingConfigs.findByName("release") } }
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    // Python ve ffmpeg telefonda dosya olarak çalıştırıldığı için açılmış halde kurulmalı.
    packaging { jniLibs.useLegacyPackaging = true }
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("plugin-assets"))
}
kotlin { jvmToolchain(21); compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

// Threads eklentisi PC ile ortak klasörden gelir. (Android, "_" ile başlamayan klasörleri olduğu gibi paketler.)
val copyPlugins by tasks.registering(Copy::class) {
    from("../../shared/plugins") { include("**/*.py") }
    into(layout.buildDirectory.dir("plugin-assets/plugins"))
}
tasks.named("preBuild") { dependsOn(copyPlugins) }

dependencies {
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
    implementation(platform("androidx.compose:compose-bom:2025.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.4")
    implementation("androidx.work:work-runtime:2.10.5")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}
