plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.parcelize)
    id("com.google.devtools.ksp")
    id("androidx.room")
}

android {
    namespace = "com.stefansundin.sshremote"

    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.stefansundin.sshremote"
        minSdk = 23
        targetSdk = 37
        versionCode = 4
        versionName = "1.0.0"
        base.archivesName = "ssh-remote-$versionName"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "SSH_LIBRARY_NAME", "\"mwiede/jsch\"")
        buildConfigField("String", "SSH_LIBRARY_VERSION", "\"${libs.versions.jsch.get()}\"")
        buildConfigField("String", "SSH_LIBRARY_URL", "\"https://github.com/mwiede/jsch\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }

        debug {
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        generateLocaleConfig = true
    }

    lint {
        disable += "ExtraTranslation"
    }

    // Fix bouncycastle build error
    packaging {
        resources.excludes.add("META-INF/LICENSE.md")
    }

    // Options to make F-Droid happy
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

kotlin {
    compilerOptions {
        // Fixes @StringRes warning:
        freeCompilerArgs = listOf("-XXLanguage:+PropertyParamAnnotationDefaultTargetMode")
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    // Core and Lifecycle
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.fragment.ktx)

    // --- Desugaring to support newer Java features ---
    coreLibraryDesugaring(libs.desugar)

    // --- Compose BOM (Bill of Materials) ---
    // This correctly manages versions for all the Compose libraries below.
    implementation(platform(libs.androidx.compose.bom))

    // --- Compose UI Libraries ---
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended.android)
    implementation(libs.reorderable)

    // --- ViewModel ---
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    // --- Database ---
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.datastore.preferences)
    ksp(libs.androidx.room.compiler)

    // --- SSH ---
    implementation(libs.jsch)
    implementation(libs.bouncycastle.bcprov.jdk18on) // BouncyCastle is required for some SSH features on older Java versions
    // Used for Ed25519 key generation:
    implementation(libs.bouncycastle.bcpkix.jdk18on)
    implementation(libs.eddsa)

    // --- JSON Serialization ---
    implementation(libs.gson)

    // --- QR Code Scanning ---
    implementation(libs.zxing)

    // --- Markdown ---
    implementation(libs.commonmark)
    implementation(libs.commonmark.gfm.tables)
    implementation(libs.commonmark.gfm.strikethrough)
    implementation(libs.commonmark.task.list.items)

    // --- Testing Dependencies ---
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    // The BOM is also needed here for test-specific Compose dependencies.
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)

    // --- Debugging Dependencies ---
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
