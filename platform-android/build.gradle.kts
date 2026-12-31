plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.detekt)
    alias(libs.plugins.ktlint)
}

android {
    // Not app.sideline.radio: that is :app's, which the manifest's relative component names resolve against.
    namespace = "app.sideline.radio.platform"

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

    testFixtures {
        enable = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core"))
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.session)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.okhttp)
    implementation(libs.okhttp.coroutines)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.core)

    testFixturesApi(libs.androidx.datastore.preferences)
    testFixturesApi(libs.okhttp)
    testFixturesImplementation(libs.kotlinx.coroutines.core)

    testImplementation(testFixtures(project(":core")))
    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.okhttp.tls)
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
