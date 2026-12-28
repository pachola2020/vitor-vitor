plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val fixture = providers.gradleProperty("fixture").orNull == "true"

android {
    buildFeatures { buildConfig = true }
    namespace = "com.duascontas.pokeidle"
    compileSdk = 34

    defaultConfig {
        applicationId = if (fixture) "com.duascontas.pokeidle.lab" else "com.duascontas.pokeidle"
        buildConfigField("boolean", "LOCAL_FIXTURE", fixture.toString())
        manifestPlaceholders["allowCleartext"] = fixture.toString()
        minSdk = 28
        targetSdk = 34
        versionCode = 3
        versionName = "2.1"
    }

    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("keystore/app.jks")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}


dependencies { testImplementation("junit:junit:4.13.2") }

