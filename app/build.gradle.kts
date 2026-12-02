import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.parcelize)
    id("com.google.devtools.ksp")
    id("androidx.room")
    alias(libs.plugins.baselineprofile)
}

// Fails the release build when the dependencies changed since the baseline profile was generated.
// Regenerate with `./gradlew generateBaselineProfile`, or build the `releaseUnoptimized` variant to bypass the check.
abstract class BaselineProfileStampTask : DefaultTask() {
    @get:Input
    abstract val dependencies: ListProperty<String>

    @get:Internal
    abstract val stampFile: RegularFileProperty

    @get:Input
    abstract val update: Property<Boolean>

    @TaskAction
    fun run() {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(dependencies.get().sorted().joinToString("\n").toByteArray())
            .joinToString("") { "%02x".format(it) }
        val file = stampFile.get().asFile
        if (update.get()) {
            file.writeText(digest + "\n")
        } else if (!file.exists() || file.readText().trim() != digest) {
            throw GradleException(
                "The baseline profile is outdated: the dependencies changed since it was generated.\n" +
                        "Run `./gradlew generateBaselineProfile` (needs a device or emulator) and commit the result,\n" +
                        "or build the `releaseUnoptimized` variant instead (e.g. `./gradlew assembleReleaseUnoptimized`).",
            )
        }
    }
}

val baselineProfileDependencies = provider {
    configurations.getByName("releaseRuntimeClasspath").incoming.artifacts.resolvedArtifacts
}.flatMap { it }.map { artifacts -> artifacts.map { it.id.componentIdentifier.displayName } }

val baselineProfileStamp = layout.projectDirectory.file("baseline-profile-dependencies.sha256")

val checkBaselineProfile = tasks.register<BaselineProfileStampTask>("checkBaselineProfile") {
    group = "verification"
    description = "Fails if the dependencies changed since the baseline profile was generated."
    dependencies.set(baselineProfileDependencies)
    stampFile.set(baselineProfileStamp)
    update.set(false)
    val skip = project.hasProperty("skipBaselineProfileCheck")
    onlyIf { !skip }
}

val updateBaselineProfileStamp = tasks.register<BaselineProfileStampTask>("updateBaselineProfileStamp") {
    description = "Records the current dependencies as the ones the baseline profile was generated for."
    dependencies.set(baselineProfileDependencies)
    stampFile.set(baselineProfileStamp)
    update.set(true)
}

val adbProvider = androidComponents.sdkComponents.adb

val checkSingleDevice = tasks.register("checkSingleDevice") {
    description = "Fails if multiple devices are connected, since Baseline Profile generation runs on all of them."
    val adb = adbProvider
    doLast {
        if (System.getenv("ANDROID_SERIAL") != null) return@doLast
        val output = ProcessBuilder(adb.get().asFile.absolutePath, "devices")
            .redirectErrorStream(true).start().let { p ->
                p.inputStream.bufferedReader().readText().also { p.waitFor() }
            }
        val devices = output.lines().drop(1).filter { it.trim().endsWith("device") }
        if (devices.size > 1) {
            throw GradleException(
                "Multiple devices connected. Baseline Profile generation runs on all of them " +
                        "and fails if any is below API 33 (or not rooted). Disconnect the extra devices or set " +
                        "ANDROID_SERIAL, e.g. ANDROID_SERIAL=emulator-5554 ./gradlew generateBaselineProfile\n" +
                        devices.joinToString("\n"),
            )
        }
    }
}

tasks.matching { it.name == "generateBaselineProfile" }.configureEach {
    dependsOn(checkSingleDevice)
    finalizedBy(updateBaselineProfileStamp)
}

// The unoptimized variant should not get its own generated baseline profile
tasks.matching {
    it.name in setOf(
        "generateReleaseUnoptimizedBaselineProfile",
        "mergeReleaseUnoptimizedBaselineProfile",
        "copyReleaseUnoptimizedBaselineProfileIntoSrc",
    )
}.configureEach {
    enabled = false
}

afterEvaluate {
    tasks.named("preReleaseBuild") { dependsOn(checkBaselineProfile) }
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

        // Same as release, but without the outdated baseline profile check
        create("releaseUnoptimized") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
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

    // Installs the baseline profile on devices when not installed through Google Play
    implementation(libs.androidx.profileinstaller)
    "baselineProfile"(project(":baselineprofile"))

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
