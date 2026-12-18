plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val omegaAbis = (findProperty("omega.abis") as String?)
    ?.split(",")
    ?.map { it.trim() }
    ?.filter { it.isNotEmpty() }
    ?: listOf("arm64-v8a")

val omegaVersionName = (findProperty("omega.version") as String?)
    ?.removePrefix("v")
    ?.takeIf { it.matches(Regex("""\d+\.\d+\.\d+(-[0-9A-Za-z.]+)?""")) }
    ?: "0.1.0"

val omegaGoogleClientId = ((findProperty("omega.googleClientId") as String?) ?: System.getenv("GOOGLE_CLIENT_ID"))
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
    ?: "919671671274-886k2ec0b06g5i2rj1d1ej5doql71d05.apps.googleusercontent.com"

val omegaVersionCode = (findProperty("omega.versionCode") as String?)?.toIntOrNull()
    ?: omegaVersionName.substringBefore('-').split(".")
        .map { it.toInt() }
        .let { (major, minor, patch) -> major * 10000 + minor * 100 + patch }

// ScreenScraper developer account: a CI secret when set, else the one UltimateEnd ships with.
val omegaScreenScraperDevId = (findProperty("omega.screenScraperDevId") as String?) ?: System.getenv("SCREENSCRAPER_DEV_U")?.trim()?.takeIf { it.isNotEmpty() } ?: "cdh5"
val omegaScreenScraperDevPassword = (findProperty("omega.screenScraperDevPassword") as String?) ?: System.getenv("SCREENSCRAPER_DEV_P")?.trim()?.takeIf { it.isNotEmpty() } ?: "4uYSPOGJlWP"

android {
    namespace = "com.sinjunyoung.omega"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.sinjunyoung.omega"
        minSdk = 26
        targetSdk = 35
        versionCode = omegaVersionCode
        versionName = omegaVersionName

        ndk {
            abiFilters += omegaAbis
        }

        buildConfigField("String", "GOOGLE_CLIENT_ID", "\"$omegaGoogleClientId\"")
        buildConfigField("String", "SCREENSCRAPER_DEV_ID", "\"$omegaScreenScraperDevId\"")
        buildConfigField("String", "SCREENSCRAPER_DEV_PASSWORD", "\"$omegaScreenScraperDevPassword\"")
    }

    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("keystore/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            buildConfigField("boolean", "APP_UPDATES", "false")
        }
        release {
            buildConfigField("boolean", "APP_UPDATES", "true")
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            // smbj's Bouncy Castle jar is a multi-release jar with an OSGi manifest per Java version.
            excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
            // dcerpc brings commons-io and commons-lang3, each with the same license files.
            excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.core)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidsvg)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.lottie)
    implementation(libs.smbj)
    // Lists a server's shared folders (srvsvc NetShareEnum) for picking one; it is built on smbj
    // 0.14, whose classes it uses are the same in 0.15.
    implementation(libs.dcerpc)
    testImplementation(libs.junit)
    debugImplementation(libs.androidx.ui.tooling)
}
