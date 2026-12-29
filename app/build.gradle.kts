plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val extName = "PolySub"
val extClass = ".PolySubSource"
val extVersionCode = 3
val extLibVersion = 14

android {
    namespace = "eu.kanade.tachiyomi.animeextension.all.polysub"
    compileSdk = 35

    defaultConfig {
        applicationId = "eu.kanade.tachiyomi.animeextension.all.polysub"
        minSdk = 21
        targetSdk = 35
        versionCode = extVersionCode
        versionName = "$extLibVersion.$extVersionCode"

        manifestPlaceholders["appName"] = "Aniyomi: $extName"
        manifestPlaceholders["extClass"] = extClass
        manifestPlaceholders["nsfw"] = 0
        manifestPlaceholders["torrent"] = 1
    }

    val releaseKeystorePath = System.getenv("KEYSTORE_PATH")
    val hasReleaseKeystore = !releaseKeystorePath.isNullOrBlank()

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = file(releaseKeystorePath!!)
                storePassword = System.getenv("KEY_STORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            isMinifyEnabled = false
        }
        debug {
            isMinifyEnabled = false
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildFeatures {
        aidl = false
        renderScript = false
        resValues = false
        shaders = false
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_1_8)
        freeCompilerArgs.add("-opt-in=kotlinx.serialization.ExperimentalSerializationApi")
    }
}

base {
    archivesName.set("anikku-all.polysub-v$extLibVersion.$extVersionCode")
}

dependencies {
    // Provided by Anikku / Aniyomi host app at runtime
    compileOnly("com.github.aniyomiorg:extensions-lib:14")
    compileOnly("org.jetbrains.kotlin:kotlin-stdlib-jdk8:2.0.21")
    compileOnly("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")
    compileOnly("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")
    compileOnly("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    compileOnly("com.github.mihonapp:injekt:91edab2317")
    compileOnly("io.reactivex:rxjava:1.3.8")
    compileOnly("org.jsoup:jsoup:1.17.2")
    compileOnly("com.squareup.okhttp3:okhttp:4.12.0")

    // Unit testing on JVM
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.0.21")
    testImplementation("org.jsoup:jsoup:1.17.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")
    testImplementation("com.squareup.okhttp3:okhttp:4.12.0")
}
