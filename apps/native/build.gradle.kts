import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("multiplatform") version "2.1.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.21"
    id("org.jetbrains.compose") version "1.7.3"
    id("com.android.application") version "8.7.3"
}

val runNumber = System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 1

kotlin {
    androidTarget { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    jvm("desktop") { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    sourceSets {
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.materialIconsExtended)
            implementation("com.squareup.okhttp3:okhttp:4.12.0")
        }
        // Code used by both apps. It is plain Java/Kotlin, so both targets compile it directly.
        androidMain {
            kotlin.srcDir("src/shared/kotlin")
            dependencies {
                implementation("androidx.activity:activity-compose:1.9.3")
                implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
                implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
            }
        }
        val desktopMain by getting {
            kotlin.srcDir("src/shared/kotlin")
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation("org.json:json:20240303")
                implementation("net.java.dev.jna:jna-platform:5.15.0")
                implementation("net.jthink:jaudiotagger:3.0.1")
                for (m in listOf("base", "graphics", "media")) implementation("org.openjfx:javafx-$m:21.0.5:win")
            }
        }
    }
}

android {
    namespace = "knight"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.maxido.knightadmin"
        minSdk = 26
        targetSdk = 35
        versionCode = 100 + runNumber
        versionName = "2.0.$runNumber"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    // One fixed signing key lets updates install over each other and lets a reinstall read the saved sign-in.
    val key = System.getenv("KNIGHT_KEYSTORE")
    if (!key.isNullOrEmpty()) signingConfigs.getByName("debug") {
        storeFile = file(key)
        storePassword = System.getenv("KNIGHT_KEYSTORE_PASSWORD")
        keyAlias = "knight"
        keyPassword = System.getenv("KNIGHT_KEYSTORE_PASSWORD")
    }
    buildTypes {
        release {
            // A release build is several times smoother than a debug build, which matters on a budget phone.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    lint { checkReleaseBuilds = false; abortOnError = false }
    // yt-dlp and ffmpeg must be unpacked on the phone to run.
    packaging {
        jniLibs { useLegacyPackaging = true }
        resources { excludes += "META-INF/{DEPENDENCIES,LICENSE*,NOTICE*}" }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    sourceSets["main"].manifest.srcFile("src/androidMain/AndroidManifest.xml")
    sourceSets["main"].res.srcDirs("src/androidMain/res")
}

compose.desktop.application {
    mainClass = "knight.MainKt"
    nativeDistributions {
        targetFormats(TargetFormat.Exe)
        packageName = "K-night Admin"
        packageVersion = "2.0.$runNumber"
        includeAllModules = true
        windows {
            iconFile.set(file("icon.ico"))
            menu = true
            shortcut = true
            perUserInstall = true
            upgradeUuid = "8f3b6a52-2c1d-4a7e-9b0e-5d6c1f7a9e21"
        }
    }
}
