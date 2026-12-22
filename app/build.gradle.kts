import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "de.chatty.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "de.chatty.app"
        minSdk = 26
        targetSdk = 35
        // Auf GitHub gleich der Release-Nummer, lokal 1.
        val buildNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    // Feste Signatur, damit neue Versionen ohne Deinstallieren ueber die alte installiert werden koennen.
    // Fuer den Play Store spaeter eine eigene, geheime Signatur verwenden.
    signingConfigs {
        create("chatty") {
            storeFile = file("chatty.jks")
            storePassword = "chatty2026"
            keyAlias = "chatty"
            keyPassword = "chatty2026"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("chatty")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("chatty")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // Offline-Wake-Word-Erkennung (Apache 2.0, kostenlos)
    implementation("com.alphacephei:vosk-android:0.3.75@aar")
    implementation("net.java.dev.jna:jna:5.18.1@aar")
}
