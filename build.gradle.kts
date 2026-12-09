plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

fun prop(name: String, fallback: String): String =
    (project.findProperty(name) as String?)?.takeIf { it.isNotBlank() } ?: fallback

fun env(name: String, fallback: String): String =
    System.getenv(name)?.takeIf { it.isNotBlank() } ?: fallback

val alsaherRepo = prop("ALSAHER_REPO", "USERNAME/alsaher-tv")
val alsaherBranch = prop("ALSAHER_BRANCH", "main")
val appVersionCode = prop("VERSION_CODE", "1").toIntOrNull() ?: 1
val appVersionName = prop("VERSION_NAME", "1.0.$appVersionCode")

android {
    namespace = "com.alsaher.tv"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.alsaher.tv"
        minSdk = 21
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName

        buildConfigField("String", "GITHUB_REPO", "\"$alsaherRepo\"")
        buildConfigField(
            "String",
            "CATALOG_URL",
            "\"https://raw.githubusercontent.com/$alsaherRepo/$alsaherBranch/catalog/catalog.json\""
        )
    }

    signingConfigs {
        create("alsaher") {
            storeFile = file(env("ALSAHER_KEYSTORE", "${rootDir}/keystore/alsaher-tv.jks"))
            storePassword = env("ALSAHER_KEYSTORE_PASSWORD", "AlsaherTv2026Key")
            keyAlias = env("ALSAHER_KEY_ALIAS", "alsaher")
            keyPassword = env("ALSAHER_KEY_PASSWORD", "AlsaherTv2026Key")
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("alsaher")
        }
        getByName("debug") {
            signingConfig = signingConfigs.getByName("alsaher")
        }
    }

    // الكتالوج الافتراضي يُضمَّن داخل التطبيق حتى يعمل من أول تشغيل
    sourceSets {
        getByName("main") {
            assets.srcDir("${rootDir}/catalog")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    packaging {
        resources {
            excludes += setOf("META-INF/*.kotlin_module", "META-INF/AL2.0", "META-INF/LGPL2.1")
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.leanback:leanback:1.0.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.annotation:annotation-experimental:1.4.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.github.bumptech.glide:glide:4.16.0")

    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
}
