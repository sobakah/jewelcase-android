import com.android.build.api.variant.Variant
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

// The version lives here and only here. versionCode is derived from it: 1.2.3 → 10203.
val appVersion = "1.4.1"
val appVersionCode = appVersion.split(".").map(String::toInt).let { (major, minor, patch) ->
    major * 10_000 + minor * 100 + patch
}

// Release builds are arm64 only (the phone). `-PreleaseOnEmulator` adds x86_64, to try R8's
// output on the emulator; such an APK isn't one to hand out.
val releaseAbis = if (providers.gradleProperty("releaseOnEmulator").isPresent) {
    listOf("arm64-v8a", "x86_64")
} else {
    listOf("arm64-v8a")
}

android {
    namespace = "io.github.sobakah.jewelcase.mobile"
    // 37.2: Compose 1.13 needs at least 37.1.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    // The NDK cargo-ndk builds the Rust library with, and AGP strips it with.
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "io.github.sobakah.jewelcase.mobile"
        minSdk = 35
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersion
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            // Its own data, so it can sit next to a release build.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            // The phone and the emulator (matches the ABIs cargoNdk builds).
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            ndk { abiFilters += releaseAbis }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    lint {
        // Release builds are arm64 only: the app is for the owner's phone, not ChromeOS (DESIGN.md §1.2).
        disable += "ChromeOsAbiSupport"
    }

    androidResources {
        // The app's languages, for the libraries' texts too (settings/AppLanguage.kt).
        localeFilters += listOf("en", "de")
    }

    buildFeatures {
        compose = true
    }

    sourceSets {
        // The Rust tests' generated media, for ReadTagsTest.
        getByName("androidTest").assets.directories.add("../rust/tests/data")
        // What the JVM's and the device's tests both use.
        listOf("test", "androidTest").forEach { getByName(it).kotlin.directories.add("src/sharedTest/kotlin") }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

room {
    // The exported schemas: Room's migration tests read them. Never edit a migration once a
    // build has run it (CLAUDE.md).
    schemaDirectory("$projectDir/schemas")
}

ktlint {
    version = libs.versions.ktlint.get()
    filter {
        exclude { it.file.path.contains("/build/generated/") }
    }
}

// The Rust library (rust/, DESIGN.md §3.2). cargo comes from rustup's toolchain: source
// tools/env.sh first (Fedora's cargo has no Android targets and no cargo-ndk).

/** The crate's sources, as task inputs (not its target/ folder). */
val rustSources = rootProject.fileTree("rust") {
    include("Cargo.toml", "Cargo.lock", "uniffi.toml", "rust-toolchain.toml", "build.rs", "src/**", "data/**")
}

/** Builds the crate for Android with cargo-ndk: <outputDir>/<abi>/libjewelcase_mobile_core.so. */
abstract class CargoNdkTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Internal
    abstract val crateDir: DirectoryProperty

    @get:Internal
    abstract val ndkDir: DirectoryProperty

    @get:Input
    abstract val abis: ListProperty<String>

    @get:Input
    abstract val release: Property<Boolean>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val exec: ExecOperations

    @TaskAction
    fun build() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        exec.exec {
            workingDir = crateDir.get().asFile
            environment("ANDROID_NDK_HOME", ndkDir.get().asFile.path)
            commandLine(
                buildList {
                    addAll(listOf("cargo", "ndk", "--platform", "35", "-o", out.path))
                    abis.get().forEach { addAll(listOf("-t", it)) }
                    addAll(listOf("build", "--lib", "--locked"))
                    if (release.get()) add("--release")
                }
            )
        }
    }
}

/** Generates the Kotlin bindings from a host build of the crate (UniFFI's library mode). */
abstract class UniffiBindingsTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Internal
    abstract val crateDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val exec: ExecOperations

    @TaskAction
    fun generate() {
        val crate = crateDir.get().asFile
        val out = outputDir.get().asFile
        out.deleteRecursively()
        exec.exec {
            workingDir = crate
            commandLine("cargo", "build", "--lib", "--locked")
        }
        exec.exec {
            workingDir = crate
            commandLine(
                "cargo", "run", "--quiet", "--locked", "--features", "bindgen", "--bin", "uniffi-bindgen", "--",
                "generate", "--library", "target/debug/libjewelcase_mobile_core.so",
                "--language", "kotlin", "--no-format", "--out-dir", out.path
            )
        }
    }
}

val uniffiBindings = tasks.register<UniffiBindingsTask>("uniffiBindings") {
    sources.from(rustSources)
    crateDir = rootProject.layout.projectDirectory.dir("rust")
    outputDir = layout.buildDirectory.dir("generated/uniffi")
}

/**
 * Fails a release build when R8 dropped what App Remote loads by reflection: it finds the
 * Spotify app through `ReleaseSpotifyLocator`, by name and its no-argument constructor. The
 * `.aar`'s rules keep only the class's name; without app/proguard-rules.pro's rule every
 * release build said "The Spotify app isn't installed". Read from R8's seeds (what keep rules
 * held), as the emulator can't run App Remote.
 */
abstract class CheckR8SeedsTask : DefaultTask() {
    @get:InputFile
    abstract val seeds: RegularFileProperty

    @get:Input
    abstract val required: ListProperty<String>

    @get:OutputFile
    abstract val checked: RegularFileProperty

    @TaskAction
    fun check() {
        val kept = seeds.get().asFile.readLines().toSet()
        val missing = required.get().filterNot { it in kept }
        if (missing.isNotEmpty()) {
            throw GradleException(
                "R8 dropped what App Remote loads by reflection (app/proguard-rules.pro):\n" +
                    missing.joinToString("\n")
            )
        }
        checked.get().asFile.writeText(required.get().joinToString("\n", postfix = "\n"))
    }
}

val checkReleaseR8Seeds = tasks.register<CheckR8SeedsTask>("checkReleaseR8Seeds") {
    dependsOn("minifyReleaseWithR8")
    seeds = layout.buildDirectory.file("outputs/mapping/release/seeds.txt")
    val locator = "com.spotify.android.appremote.internal.ReleaseSpotifyLocator"
    required = listOf(
        "com.spotify.android.appremote.internal.PackageProvider",
        "$locator: ReleaseSpotifyLocator()",
        "$locator: java.lang.String getPackageName(android.content.Context)"
    )
    checked = layout.buildDirectory.file("intermediates/checkReleaseR8Seeds/checked.txt")
}
tasks.matching { it.name == "assembleRelease" }.configureEach { dependsOn(checkReleaseR8Seeds) }

// JVM unit tests call the Rust library too: the host build that uniffiBindings makes.
tasks.withType<Test>().configureEach {
    dependsOn(uniffiBindings)
    systemProperty("jna.library.path", rootProject.file("rust/target/debug").path)
}

androidComponents {
    onVariants { variant: Variant ->
        val release = variant.buildType == "release"
        val name = variant.name.replaceFirstChar(Char::uppercase)
        val cargoNdk = tasks.register<CargoNdkTask>("cargoNdk$name") {
            sources.from(rustSources)
            crateDir = rootProject.layout.projectDirectory.dir("rust")
            ndkDir = androidComponents.sdkComponents.ndkDirectory
            // The phone is arm64; debug builds also run on the x86_64 emulator.
            abis = if (release) releaseAbis else listOf("arm64-v8a", "x86_64")
            this.release = release
            outputDir = layout.buildDirectory.dir("generated/rustJniLibs/${variant.name}")
        }
        variant.sources.jniLibs?.addGeneratedSourceDirectory(cargoNdk, CargoNdkTask::outputDir)
        variant.sources.kotlin?.addGeneratedSourceDirectory(uniffiBindings, UniffiBindingsTask::outputDir)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    // UniFFI's Kotlin bindings call the Rust library through JNA (its Android build: the .aar).
    implementation(libs.jna) { artifact { type = "aar" } }
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.coil.compose)
    // Spotify's covers (playlist and song images).
    implementation(libs.coil.network.okhttp)
    // WebDAV to the NAS (DESIGN.md §4.4).
    implementation(libs.okhttp)
    implementation(libs.material.kolor)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.kotlinx.coroutines.guava)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.browser)
    // Spotify App Remote: not on Maven (app/libs/README.md); it needs Gson.
    implementation(files("libs/spotify-app-remote-release-0.8.0.aar"))
    implementation(libs.gson)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    // The Rust library built for this computer, through JNA's jar (it has the desktop natives).
    testImplementation(libs.jna)
    androidTestImplementation(libs.androidx.room.testing)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.compose.ui.test.junit4.accessibility)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    debugImplementation(libs.compose.ui.test.manifest)
}
