plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Auf GitHub steigt die Versionsnummer mit jedem Build (Run-Nummer)
val buildNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

android {
    namespace = "com.blumenthal.irlcam"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.blumenthal.irlcam2"
        minSdk = 29
        targetSdk = 35
        versionCode = buildNumber
        versionName = "0.2.$buildNumber"
    }
    // Testschlüssel, liegt bewusst im Repo: jeder Build ist gleich signiert,
    // damit Android Updates annimmt (derselbe wie beim Fahrtprofil).
    signingConfigs {
        create("shared") {
            storeFile = file("shared-debug.keystore")
            storePassword = "balltest123"
            keyAlias = "balltest"
            keyPassword = "balltest123"
        }
    }
    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("shared")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("com.github.pedroSG94.RootEncoder:library:2.8.2")
}
