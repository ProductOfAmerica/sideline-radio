plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.detekt)
    alias(libs.plugins.ktlint)
}

android {
    // Not app.sideline.radio: that is :app's, which the manifest's relative component names resolve against.
    namespace = "app.sideline.radio.ui"

    compileSdk {
        // Compose 1.13 needs API 37.1 or newer.
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        minSdk {
            version = release(26)
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

val stabilityConfig: RegularFile = layout.projectDirectory.file("stability_config.conf")

composeCompiler {
    stabilityConfigurationFiles.add(stabilityConfig)
}

// The Kotlin compile tasks do not take the file as an input of their own: adding it, or changing it, left them up to
// date with classes compiled without it (measured 2026-12-13, AGP 9.5.3, Kotlin 2.5.0).
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    inputs.file(stabilityConfig).withPathSensitivity(PathSensitivity.NONE).withPropertyName("composeStabilityConfig")
}

dependencies {
    api(project(":platform-android"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.androidx.activity.compose)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.work.runtime)

    testImplementation(testFixtures(project(":core")))
    testImplementation(testFixtures(project(":platform-android")))
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    // Only the rules jar: detekt runs it on its own Kotlin runtime, so our stdlib must stay off its classpath.
    detektPlugins(project(":detekt-rules")) { isTransitive = false }
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
    basePath = rootDir
    // The release variant adds no sources of its own, so the debug variant's check already covers their code.
    ignoredBuildTypes = listOf("release")
}

ktlint {
    version = libs.versions.ktlint
}
