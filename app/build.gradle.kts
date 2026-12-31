import java.io.ByteArrayOutputStream
import java.util.Properties
import javax.inject.Inject
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import org.gradle.process.ExecOperations

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.androidx.baselineprofile)
    alias(libs.plugins.detekt)
    alias(libs.plugins.ktlint)
}

fun loadProperties(file: File) = Properties().apply { file.inputStream().use { load(it) } }

/**
 * Configuration-cache-safe reader for `git describe --tags --long --dirty --match "v[0-9]*"`.
 * Annotated `vX.Y.Z` Git tags are the single source of truth for app versioning.
 */
abstract class GitDescribeValueSource : ValueSource<String, GitDescribeValueSource.Parameters> {
    interface Parameters : ValueSourceParameters {
        val rootDir: DirectoryProperty
    }

    @get:Inject
    abstract val execOperations: ExecOperations

    override fun obtain(): String {
        val stdout = ByteArrayOutputStream()
        val result = execOperations.exec {
            workingDir = parameters.rootDir.get().asFile
            commandLine("git", "describe", "--tags", "--long", "--dirty", "--match", "v[0-9]*")
            standardOutput = stdout
            errorOutput = ByteArrayOutputStream()
            isIgnoreExitValue = true
        }
        return if (result.exitValue == 0) stdout.toString(Charsets.UTF_8).trim() else ""
    }
}

data class GitVersion(
    val versionName: String,
    val versionCode: Int,
    val isExactReleaseTag: Boolean,
)

val gitDescribe = providers.of(GitDescribeValueSource::class) {
    parameters.rootDir.set(rootProject.layout.projectDirectory)
}.get()

val gitVersion: GitVersion = run {
    val match = Regex("""^v(\d+)\.(\d+)\.(\d+)-(\d+)-g([0-9a-f]+)(-dirty)?$""").matchEntire(gitDescribe)
    if (match == null) {
        GitVersion(versionName = "0.0.0-dev", versionCode = 1, isExactReleaseTag = false)
    } else {
        val major = match.groupValues[1].toInt()
        val minor = match.groupValues[2].toInt()
        val patch = match.groupValues[3].toInt()
        val ahead = match.groupValues[4].toInt()
        val sha = match.groupValues[5]
        val dirty = match.groupValues[6].isNotEmpty()
        require(minor in 0..999 && patch in 0..999) {
            "minor ($minor) and patch ($patch) in tag must each be between 0 and 999."
        }
        val base = "$major.$minor.$patch"
        // Installed copies compute the code of a release from its tag as well (versionCodeOf in :core), and refuse an APK with another.
        val code = (major * 1_000_000 + minor * 1_000 + patch).coerceAtLeast(1)
        val exact = ahead == 0 && !dirty
        val name = when {
            exact -> base
            ahead == 0 -> "$base-dirty"
            dirty -> "$base-$ahead-g$sha-dirty"
            else -> "$base-$ahead-g$sha"
        }
        GitVersion(versionName = name, versionCode = code, isExactReleaseTag = exact)
    }
}

// The key for the shared copy lives outside git. This is the one-sentence reason the share
// build cannot run, or null when the key is ready. Never includes a value from the file.
val shareKeyFile = rootProject.file("signing/keystore.properties")
val shareKey = if (shareKeyFile.exists()) loadProperties(shareKeyFile) else null
val shareKeyProblem: String? = run {
    if (shareKey == null) {
        return@run "Cannot build the shared copy: signing/keystore.properties is missing."
    }
    val keys = listOf("storeFile", "keyAlias", "storePassword", "keyPassword")
    val unfilled = keys.filter { shareKey.getProperty(it).isNullOrBlank() || shareKey.getProperty(it) == "PUT_YOUR_PASSWORD_HERE" }
    if (unfilled.isNotEmpty()) {
        return@run "Cannot build the shared copy: signing/keystore.properties still lacks a real value for ${unfilled.joinToString()}."
    }
    if (!rootProject.file(shareKey.getProperty("storeFile")).exists()) {
        return@run "Cannot build the shared copy: the key file named by storeFile in signing/keystore.properties does not exist."
    }
    null
}

android {
    namespace = "app.sideline.radio"

    compileSdk {
        // Compose 1.13 needs API 37.1 or newer.
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "app.sideline.radio"
        minSdk {
            version = release(26)
        }
        targetSdk {
            version = release(37)
        }
        versionCode = gitVersion.versionCode
        versionName = gitVersion.versionName
    }

    signingConfigs {
        create("share") {
            if (shareKeyProblem == null && shareKey != null) {
                storeFile = rootProject.file(shareKey.getProperty("storeFile"))
                keyAlias = shareKey.getProperty("keyAlias")
                storePassword = shareKey.getProperty("storePassword")
                keyPassword = shareKey.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            optimization {
                enable = true
            }
            // Never published, so the debug key will do, and it lets this build replace a debug one.
            signingConfig = signingConfigs.getByName("debug")
        }
        // Same as release but the real key. Testers install release builds over each other
        // without a password; a different signature would stop that, so release keeps the debug key.
        create("share") {
            initWith(getByName("release"))
            // The libraries have no share build type of their own.
            matchingFallbacks += "release"
            signingConfig = signingConfigs.getByName("share")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        // Hands the unit tests the merged manifest, for ManifestTest, and runs them again when only that has changed. See
        // https://developer.android.com/reference/tools/gradle-api/current/com/android/build/api/dsl/UnitTestOptions
        unitTests.isIncludeAndroidResources = true
    }
}

// The baseline profile plugin collects rules by name from its nonMinified builds. It turns off their isMinifyEnabled,
// which leaves R8 on as long as optimization.enable, copied from release, is set.
androidComponents {
    finalizeDsl { dsl -> dsl.buildTypes.filter { it.name.startsWith("nonMinified") }.forEach { it.optimization.enable = false } }
}

// The profile is generated only when asked for (AGENTS.md), never by a build.
baselineProfile {
    // Into src/main, which every build type reads: by default it goes into src/release, which share does not.
    mergeIntoMain = true
}

// MainActivity's Compose lambdas follow the same stability rules as :ui's code, so the file is :ui's.
val stabilityConfig: RegularFile = rootProject.layout.projectDirectory.file("ui/stability_config.conf")

composeCompiler {
    stabilityConfigurationFiles.add(stabilityConfig)
}

// The Kotlin compile tasks do not take the file as an input of their own: adding it, or changing it, left them up to
// date with classes compiled without it (measured 2026-12-13, AGP 9.5.3, Kotlin 2.5.0).
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    inputs.file(stabilityConfig).withPathSensitivity(PathSensitivity.NONE).withPropertyName("composeStabilityConfig")
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.okhttp)
    implementation(project(":core"))
    implementation(project(":platform-android"))
    implementation(project(":ui"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil)
    implementation(libs.coil.network.okhttp)
    implementation(libs.androidx.glance.appwidget)

    baselineProfile(project(":baselineprofile"))

    debugImplementation(libs.media3.session)

    testImplementation(testFixtures(project(":core")))
    testImplementation(libs.junit)

    // Only the rules jar: detekt runs it on its own Kotlin runtime, so our stdlib must stay off its classpath.
    detektPlugins(project(":detekt-rules")) { isTransitive = false }
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
    basePath = rootDir
    // These variants add no sources of their own, so the debug variant's check already covers their code.
    ignoredBuildTypes = listOf("release", "share")
}

ktlint {
    version = libs.versions.ktlint
    // The root project's build scripts. ktlint isn't applied there: with no JVM plugin, the root can't resolve ktlint.
    kotlinScriptAdditionalPaths {
        include(fileTree(rootDir) { include("*.gradle.kts") })
    }
}

val checkShareKey = tasks.register("checkShareKey") {
    val problem = shareKeyProblem
    doLast { problem?.let { throw GradleException(it) } }
}

// Fails before the long build when HEAD is not a clean release tag or when this version was already handed out.
// Installed copies update themselves from the file of exactly this name on the release (apkName in :core): renamed, it is lost to them.
val sharedApk = rootProject.file("dist/SidelineRadio-${gitVersion.versionName}.apk")
val checkDistTarget = tasks.register("checkDistTarget") {
    val exactRelease = gitVersion.isExactReleaseTag
    val resolvedVersion = gitVersion.versionName
    val targetApk = sharedApk
    doLast {
        if (!exactRelease) {
            throw GradleException(
                "Cannot build dist from untagged or dirty git state ($resolvedVersion); run .\\release.ps1 or tag HEAD with vX.Y.Z on a clean tree first.",
            )
        }
        if (targetApk.exists()) {
            throw GradleException("${targetApk.name} already exists in dist; tag a newer vX.Y.Z version before sharing a new build.")
        }
    }
}

// The key check must come before AGP's own signing validation so its message is the one shown.
tasks.configureEach {
    if (name == "validateSigningShare" || name == "packageShare") dependsOn(checkShareKey)
    if (name == "assembleShare") mustRunAfter(checkDistTarget)
}

tasks.register<Copy>("dist") {
    val targetDir = sharedApk.parentFile
    val targetName = sharedApk.name
    // With a dot, as the release page lists its files by name: the APK then comes first.
    val mappingName = "SidelineRadio-${gitVersion.versionName}.mapping.txt"
    dependsOn(checkDistTarget, "assembleShare")
    from(layout.buildDirectory.file("outputs/apk/share/app-share.apk")) {
        rename { targetName }
    }
    from(layout.buildDirectory.file("outputs/mapping/share/mapping.txt")) {
        rename { mappingName }
    }
    into(targetDir)
}
