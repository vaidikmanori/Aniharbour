plugins {
    id("com.android.application") version "9.5.3"
    id("org.jetbrains.kotlin.android") version "2.2.10"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10"
}

// Android Studio's signed APK wizard passes a complete signing override to AGP.
// Let AGP apply and validate that key, even if a CLI keystore is also configured.
val studioSigningReady = listOf("store.file", "store.password", "key.alias", "key.password").all {
    !providers.gradleProperty("android.injected.signing.$it").orNull.isNullOrBlank()
}

val releaseStorePath = providers.environmentVariable("ANIWORLD_RELEASE_STORE_FILE").orNull
val releaseStorePassword = providers.environmentVariable("ANIWORLD_RELEASE_STORE_PASSWORD").orNull
val releaseKeyAlias = providers.environmentVariable("ANIWORLD_RELEASE_KEY_ALIAS").orNull
val releaseKeyPassword = providers.environmentVariable("ANIWORLD_RELEASE_KEY_PASSWORD").orNull
val environmentSigningReady = listOf(releaseStorePath, releaseStorePassword,
    releaseKeyAlias, releaseKeyPassword).all { !it.isNullOrBlank() }
val environmentStore = if (!studioSigningReady && environmentSigningReady) file(releaseStorePath!!) else null

android {
    namespace = "io.github.bl1eaker.aniworld"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.bl1eaker.aniworld"
        minSdk = 29
        targetSdk = 36
        versionCode = 2
        versionName = "0.2.0"
    }

    if (environmentStore != null) {
        signingConfigs {
            create("release") {
                storeFile = environmentStore
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
        buildTypes {
            getByName("release") {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        compose = true
    }

    // Feature suites run with the existing local JVM tests.
    sourceSets.getByName("test").java.srcDir(rootProject.file("tests"))

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

if (!studioSigningReady) {
    tasks.matching { it.name == "preReleaseBuild" }.configureEach {
        val keystore = environmentStore
        doFirst {
            checkNotNull(keystore) {
                "Use Android Studio's Generate Signed Bundle / APK wizard or set all four " +
                    "ANIWORLD_RELEASE_* environment variables."
            }
            check(keystore.isFile) {
                "ANIWORLD_RELEASE_STORE_FILE must point to an existing keystore."
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.media3:media3-transformer:1.5.1")
    implementation("androidx.media3:media3-effect:1.5.1")
    implementation("androidx.media3:media3-muxer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
}
