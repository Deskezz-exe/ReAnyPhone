import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/** The single source of the app version. A release tag must be `v` followed by exactly this value. */
val appVersionName = "0.1.0-alpha.4"

/**
 * Derives a monotonic versionCode from a version name of the form `MAJOR.MINOR.PATCH[-(alpha|beta|rc).N]`:
 * MAJOR * 10^7 + MINOR * 10^5 + PATCH * 10^3 + stage, where stage is N for alpha.N, 300 + N for beta.N,
 * 600 + N for rc.N and 999 for a stable release. Must stay in sync with `AppVersion.versionCode`.
 */
fun versionCodeOf(name: String): Int {
    val match = Regex("""(\d+)\.(\d+)\.(\d+)(?:-(alpha|beta|rc)\.(\d+))?""").matchEntire(name)
        ?: error("Unsupported version name: $name")
    val (major, minor, patch, stage, number) = match.destructured
    require(minor.toInt() < 100 && patch.toInt() < 100) { "Minor and patch must be below 100: $name" }
    val stageCode = when (stage) {
        "" -> 999
        else -> {
            val n = number.toInt()
            require(n in 1..299) { "Pre-release number must be 1..299: $name" }
            n + mapOf("alpha" to 0, "beta" to 300, "rc" to 600).getValue(stage)
        }
    }
    return major.toInt() * 10_000_000 + minor.toInt() * 100_000 + patch.toInt() * 1_000 + stageCode
}

// Release signing comes from environment variables (CI) or from an untracked keystore.properties file
// in the project root (local builds). Without either, the release APK is built unsigned.
val keystoreProperties = Properties().apply {
    providers.fileContents(rootProject.layout.projectDirectory.file("keystore.properties"))
        .asText.orNull?.let { load(it.reader()) }
}

fun signingValue(env: String, property: String): String? =
    providers.environmentVariable(env).orNull?.takeIf { it.isNotBlank() }
        ?: keystoreProperties.getProperty(property)?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingValue("SIGNING_STORE_FILE", "storeFile")

android {
    namespace = "io.github.deskezz_exe.reanyphone"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "io.github.deskezz_exe.reanyphone"
        minSdk = 26
        targetSdk = 36
        versionCode = versionCodeOf(appVersionName)
        versionName = appVersionName
        buildConfigField("String", "APP_VERSION", "\"$appVersionName\"")

        // The Linux environment and its native helpers exist for arm64 only.
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile)
                storePassword = signingValue("SIGNING_STORE_PASSWORD", "storePassword")
                keyAlias = signingValue("SIGNING_KEY_ALIAS", "keyAlias")
                keyPassword = signingValue("SIGNING_KEY_PASSWORD", "keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // Lets a debug build live next to the release one; they are signed with different keys.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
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

    testOptions {
        // Code under test may write to the Android log.
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        // Native helpers are executed from nativeLibraryDir, so they must be extracted on install.
        jniLibs {
            useLegacyPackaging = true
            // Prebuilt and already stripped; package them byte for byte.
            keepDebugSymbols += "**/*.so"
        }
    }
}

// proot and its libraries are not stored in git; tools/fetch-proot.py downloads and prepares them.
val checkNativeHelpers = tasks.register("checkNativeHelpers") {
    val helpers = listOf("libproot.so", "libproot-loader.so", "libtalloc.so", "libandroid-shmem.so")
        .map { layout.projectDirectory.file("src/main/jniLibs/arm64-v8a/$it").asFile }
    doLast {
        val absent = helpers.filterNot { it.isFile }.map { it.name }
        if (absent.isNotEmpty()) {
            throw GradleException("Missing ${absent.joinToString()}. Run: python3 tools/fetch-proot.py")
        }
    }
}
tasks.named("preBuild") { dependsOn(checkNativeHelpers) }

/**
 * The speech commands of the Linux environment (environment/speech), packed into the app as assets/speech:
 * the app writes them into Linux, so that an app update brings their changes without a new environment.
 */
abstract class SpeechScriptsTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val scripts: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun copy() {
        val folder = outputDirectory.get().asFile.resolve("speech")
        folder.deleteRecursively()
        folder.mkdirs()
        scripts.forEach { it.copyTo(folder.resolve(it.name)) }
    }
}

val speechScripts = tasks.register<SpeechScriptsTask>("speechScripts") {
    scripts.from(rootProject.layout.projectDirectory.files("environment/speech/lib.mjs", "environment/speech/gigaam.mjs", "environment/speech/server.mjs"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(speechScripts, SpeechScriptsTask::outputDirectory)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
}
