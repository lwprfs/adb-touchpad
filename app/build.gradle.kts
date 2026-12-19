import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.alex.touchpad"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.alex.touchpad"
        minSdk = 33
        targetSdk = 36
        // Same scheme as HANiEX: code = UTC yyMMddHH, name = major.minor.patch-source+code
        val major = 1
        val minor = 0
        val patch = 0
        val source = System.getenv("HA1_VERSION_SOURCE")
            ?: if (gradle.startParameter.taskNames.any { it.contains("Release") }) "release" else "debug"
        val code = ZonedDateTime.now(ZoneOffset.UTC).format(DateTimeFormatter.ofPattern("yyMMddHH")).toInt()
        versionCode = code
        versionName = "$major.$minor.$patch-$source+$code"

        // Read-only token for the in-app updater. It ships inside the APK, so never give it write access.
        val githubToken = System.getenv("GH_TOKEN").orEmpty().trim()
        buildConfigField("String", "GH_TOKEN", "\"$githubToken\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Release signing comes from environment variables (set by the GitHub Actions release workflow).
    // Without them, assembleRelease still works locally and produces an unsigned APK.
    val releaseKeystorePath: String? = System.getenv("KEYSTORE_FILE")
    signingConfigs {
        if (!releaseKeystorePath.isNullOrBlank()) {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("boolean", "GLOBAL_DEBUG", "true")
        }

        release {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            buildConfigField("boolean", "GLOBAL_DEBUG", "false")
            isDebuggable = false
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.markwon.core)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)

    testImplementation(libs.junit)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core.ktx)
    androidTestImplementation(libs.androidx.test.espresso.core)
}
