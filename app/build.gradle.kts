plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val fixture = providers.gradleProperty("fixture").orNull == "true"
val staged = providers.gradleProperty("staged").orNull != "false"
val compact = providers.gradleProperty("compact").orNull != "false"

android {
    buildFeatures { buildConfig = true }
    namespace = "com.duascontas.pokeidle"
    compileSdk = 34

    defaultConfig {
        applicationId = if (fixture) "com.duascontas.pokeidle.lab" else "com.duascontas.pokeidle"
        buildConfigField("boolean", "LOCAL_FIXTURE", fixture.toString())
        buildConfigField("boolean", "COMPACT_BACKGROUND", compact.toString())
        buildConfigField("boolean", "STAGED_STARTUP", staged.toString())
        manifestPlaceholders["allowCleartext"] = fixture.toString()
        minSdk = 28
        targetSdk = 34
        versionCode = 6
        versionName = "2.4"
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

