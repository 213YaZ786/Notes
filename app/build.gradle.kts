// Kotlin is built into AGP 9, so there is no kotlin-android plugin here.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
    // Screens drawn on the JVM and compared, as Contacts' and SMS's app/build.gradle.kts (roborazzi plugin).
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "com.yaz.notes"
    // Compose 1.13 and Material 3 1.5 need API 37.1 or newer: AGP 9's compileSdk spec with its minor level,
    // as Contacts' and Frontr's app/build.gradle.kts.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.yaz.notes"
        minSdk = 31
        targetSdk = 37
        versionCode = 20261203
        versionName = "2026.12.3"
    }

    // Signing comes from the environment, so no key and no password is ever
    // in the repository. Without them the release build is simply unsigned,
    // which keeps a local build working.
    val keystore = providers.environmentVariable("AMEHRUG_KEYSTORE").orNull

    signingConfigs {
        if (keystore != null) {
            create("release") {
                storeFile = file(keystore)
                storePassword = providers.environmentVariable("AMEHRUG_KEYSTORE_PASSWORD").orNull
                keyAlias = providers.environmentVariable("AMEHRUG_KEY_ALIAS").orNull
                keyPassword = providers.environmentVariable("AMEHRUG_KEY_PASSWORD").orNull
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            if (keystore != null) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    // One APK per architecture, plus a universal one for anything else.
    // SQLCipher ships four native builds, and they are most of the size.
    // If this DSL ever moves, removing the whole block leaves one working
    // APK and nothing else changes.
    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
            isUniversalApk = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
    }

    // The screens run on the JVM with Robolectric, compared by Roborazzi (its README's setup), as Contacts',
    // SMS's and Frontr's app/build.gradle.kts (testOptions); Robolectric's https://robolectric.org/getting-started/
    // for the JDK 17+ opens.
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            all {
                it.systemProperties["robolectric.pixelCopyRenderMode"] = "hardware"
                it.maxHeapSize = "4096m"
                it.jvmArgs(
                    "--add-opens=java.base/java.lang=ALL-UNNAMED",
                    "--add-opens=java.base/java.util=ALL-UNNAMED",
                    "--add-opens=java.base/java.io=ALL-UNNAMED",
                    "--add-opens=java.base/java.net=ALL-UNNAMED",
                    "--add-opens=java.base/java.security=ALL-UNNAMED",
                    "--add-opens=java.base/java.text=ALL-UNNAMED",
                    "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED",
                    "--add-opens=java.desktop/java.awt.font=ALL-UNNAMED",
                    "--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED"
                )
            }
        }
    }

    // Google's encrypted dependency report is not wanted in the APK.
    // F-Droid rejects it as well.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    androidResources {
        generateLocaleConfig = true
        // English only for now. This also drops the translations the
        // androidx libraries carry for seventy other languages, which the
        // app would otherwise ship without using.
        localeFilters += listOf("en")
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// Room writes one JSON file per schema version here, in a folder per variant.
// Commit them: they are the reference for every future migration.
//
// The Room plugin does this, not `ksp { arg("room.schemaLocation") }`: with
// the ksp argument, the debug and release tasks write the same file at the
// same time, and the release build read a half written file. That is what
// broke the first CI run.
room {
    schemaDirectory("$projectDir/schemas")
}

ksp {
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    // ProcessLifecycleOwner: Store is told the app was left at its ON_STOP (core/StoreDoor.kt), as Frontr's dependencies.
    implementation(libs.androidx.lifecycle.process)
    // Compose and Material 3 at the versions of the shared kit's BOM.
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    // Material 3 Expressive's shapes (EmptyZone's Sunny, Modules base): Jetpack graphics-shapes (Apache-2.0).
    implementation(libs.androidx.graphics.shapes)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.kotlinx.coroutines.android)

    // Unit tests run on the JVM, with no device and no emulator: the pure
    // Kotlin of the app (parsers, formatters, the span algebra, the lock
    // arithmetic) and the screens, drawn by Robolectric over fixed notes.
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.robolectric)
    testImplementation("androidx.test.ext:junit:1.3.0")
    // The screens' pictures, as Contacts' and Frontr's dependencies.
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    // The phone's own schemes in the pictures (screenshot/PhoneSchemes.kt), as Dialer's: MaterialKolor, MIT.
    // https://raw.githubusercontent.com/jordond/MaterialKolor/main/README.md#Setup
    testImplementation(libs.materialkolor.utilities)
    debugImplementation(libs.compose.ui.test.manifest)

    // Versions and the pairing with androidx.sqlite come from the SQLCipher
    // for Android README, read on 2026-09-17.
    implementation(libs.sqlcipher.android)
    implementation(libs.androidx.sqlite)

    // Argon2id for the backup password. Android has no memory hard key
    // derivation of its own, and OWASP puts Argon2id first.
    implementation(libs.bouncycastle)
    // GIF frames, decoded only inside the isolated DecoderService.
    implementation(libs.glide.gifdecoder)
    // Markdown and Google Keep's HTML read into text and styles by the imports, as NotallyX's dependencies.
    implementation(libs.commonmark)
    implementation(libs.commonmark.strikethrough)
    implementation(libs.jsoup)
}
