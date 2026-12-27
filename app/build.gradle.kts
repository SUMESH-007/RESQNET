plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.kotlin.kapt")
    id("com.google.dagger.hilt.android")
}

android {
    namespace = "com.resqnet"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.resqnet"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true

        // Bulk tile download source for offline map packs. Empty means the download feature is off
        // and map packs are imported only. Set these only to a provider whose licence explicitly
        // allows offline or bulk tile download (for example a paid MapTiler or Thunderforest plan).
        // A URL on an OpenStreetMap community host (tile.openstreetmap.org,
        // vector.openstreetmap.org) is always rejected in code: the OSM tile usage policy forbids
        // offline and bulk downloads.
        buildConfigField("String", "OFFLINE_TILE_PROVIDER_NAME", "\"\"")
        buildConfigField("String", "OFFLINE_TILE_URL_TEMPLATE", "\"\"")
        buildConfigField("String", "OFFLINE_TILE_ATTRIBUTION", "\"\"")
        buildConfigField("String", "OFFLINE_TILE_LICENCE", "\"\"")
    }

    signingConfigs {
        // The debug key is kept inside the project instead of relying on the default
        // ~/.android/debug.keystore. That file is recreated silently (by the toolchain, or when it
        // is deleted/moved) with a brand new certificate, and every update then fails with
        // INSTALL_FAILED_UPDATE_INCOMPATIBLE because the signer no longer matches the installed
        // build. A project-local key makes the certificate stable across machines, JDKs and
        // clean checkouts. Rotation is only ever a deliberate, documented act.
        getByName("debug") {
            storeFile = file("signing/resqnet-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    flavorDimensions += "distribution"

    productFlavors {
        // Production identity, unchanged: this flavor builds the same com.resqnet package as before.
        create("prod") {
            dimension = "distribution"
            applicationId = "com.resqnet"
        }

        // Side-by-side development build. A different application id makes Android treat it as a
        // separate app (own data directory, own AndroidKeyStore namespace, own launcher entry), so
        // it can be installed next to a com.resqnet build without touching that installation or its
        // SQLCipher database. Nothing in the wire protocol, the transports or the crypto depends on
        // the package name, so a dev build interoperates with another dev build and with prod.
        create("dev") {
            dimension = "distribution"
            applicationId = "com.resqnet.dev"
        }

        // Separate installable identity for devices that already have a com.resqnet build signed
        // with a different certificate. Same code, permissions and features as prod; only the
        // application id differs, so it installs side by side without removing the existing app.
        create("universal") {
            dimension = "distribution"
            applicationId = "com.resqnet.release"
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ""
            isMinifyEnabled = false
            // The androidTest APK is signed with this same config, so instrumentation runs against
            // an identically signed app under test.
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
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
        compose = true
        buildConfig = true
    }

    androidResources {
        // The bundled Coimbatore MBTiles file is a SQLite database. It must stay stored without
        // compression so Android packaging does not recompress or alter the file, and so the app
        // can copy it byte for byte and check its SHA-256 checksum.
        noCompress += "mbtiles"
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/LICENSE*",
                "/META-INF/DEPENDENCIES",
                "META-INF/*.kotlin_module"
            )
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = false
    }

    sourceSets {
        // Migration tests read the exported schema JSON files from the test APK assets.
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        freeCompilerArgs.add("-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi")
    }
}

kapt {
    correctErrorTypes = true
    arguments {
        arg("room.schemaLocation", "$projectDir/schemas")
        arg("room.incremental", "true")
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.10.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-service:2.9.4")
    implementation("androidx.navigation:navigation-compose:2.9.4")

    implementation("com.google.dagger:hilt-android:2.57.2")
    kapt("com.google.dagger:hilt-android-compiler:2.57.2")
    implementation("androidx.hilt:hilt-navigation-compose:1.3.0")

    implementation("androidx.room:room-runtime:2.8.1")
    implementation("androidx.room:room-ktx:2.8.1")
    kapt("androidx.room:room-compiler:2.8.1")

    // Whole-database encryption at rest. The database key itself is wrapped by the Android
    // Keystore (see com.resqnet.security.DatabaseKeyStore); SQLCipher only ever sees the unwrapped
    // passphrase in memory.
    implementation("net.zetetic:sqlcipher-android:4.20.0")
    implementation("androidx.sqlite:sqlite:2.7.0")

    implementation("androidx.datastore:datastore-preferences:1.1.7")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")

    implementation("org.osmdroid:osmdroid-android:6.1.20")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("androidx.room:room-testing:2.8.1")

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core-ktx:1.6.1")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    androidTestImplementation("androidx.room:room-testing:2.8.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
