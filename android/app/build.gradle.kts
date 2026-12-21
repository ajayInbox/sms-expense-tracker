import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val localProperties = Properties().apply {
    val localFile = rootProject.file("local.properties")
    if (localFile.exists()) {
        localFile.inputStream().use { load(it) }
    }
}

fun getConfigValue(key: String): String? =
    System.getenv(key)?.takeIf { it.isNotBlank() }
        ?: localProperties.getProperty(key)?.takeIf { it.isNotBlank() }

fun normalizeBaseUrl(raw: String): String {
    val trimmed = raw.trim()
    return if (trimmed.endsWith("/")) trimmed else "$trimmed/"
}

fun resolveApiBaseUrlOrNull(variantKey: String): String? {
    val raw = providers.gradleProperty("apiUrl").orNull?.takeIf { it.isNotBlank() }
        ?: getConfigValue(variantKey)
        ?: getConfigValue("API_BASE_URL")
    return raw?.let { normalizeBaseUrl(it) }
}

fun resolveApiBaseUrl(variantKey: String, fallback: String): String =
    resolveApiBaseUrlOrNull(variantKey) ?: normalizeBaseUrl(fallback)

fun escapeForJavaString(value: String): String =
    value.replace("\\", "\\\\").replace("\"", "\\\"")

android {
    namespace = "com.tracker.mvp"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.tracker.mvp"
        minSdk = 26
        targetSdk = 35
        versionCode = getConfigValue("APP_VERSION_CODE")?.toIntOrNull() ?: 1
        versionName = getConfigValue("APP_VERSION_NAME") ?: "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    val keystorePath = getConfigValue("SIGNING_KEYSTORE_PATH")

    signingConfigs {
        create("release") {
            if (!keystorePath.isNullOrBlank()) {
                storeFile = rootProject.file(keystorePath)
                storePassword = getConfigValue("SIGNING_STORE_PASSWORD")
                keyAlias = getConfigValue("SIGNING_KEY_ALIAS")
                keyPassword = getConfigValue("SIGNING_KEY_PASSWORD")
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            val debugApiUrl = resolveApiBaseUrl("API_BASE_URL_DEBUG", "http://127.0.0.1:8080/")
            buildConfigField("String", "API_BASE_URL", "\"${escapeForJavaString(debugApiUrl)}\"")
        }
        release {
            val releaseApiUrl = resolveApiBaseUrlOrNull("API_BASE_URL_RELEASE")
            val effectiveReleaseApiUrl = releaseApiUrl ?: ""
            buildConfigField("String", "API_BASE_URL", "\"${escapeForJavaString(effectiveReleaseApiUrl)}\"")

            if (!keystorePath.isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    gradle.taskGraph.whenReady {
        val runsReleaseArtifact = allTasks.any { task ->
            task.project == project && (
                task.name == "assembleRelease" ||
                    task.name == "bundleRelease" ||
                    task.name == "packageRelease"
                )
        }
        if (runsReleaseArtifact) {
            val releaseUrl = resolveApiBaseUrlOrNull("API_BASE_URL_RELEASE")
            if (releaseUrl.isNullOrBlank() || !releaseUrl.startsWith("https://")) {
                throw GradleException(
                    "Release builds require API_BASE_URL_RELEASE (or API_BASE_URL / -PapiUrl) starting with https://"
                )
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.useJUnitPlatform()
            }
        }
    }
}

val robolectricSdk34 by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
}

val robolectricSdk35 by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
}

val robolectricDepsDir = layout.buildDirectory.dir("robolectric-deps")

val prepareRobolectricDeps by tasks.registering(Sync::class) {
    from(robolectricSdk34)
    from(robolectricSdk35)
    into(robolectricDepsDir)
}

tasks.withType<Test>().configureEach {
    dependsOn(prepareRobolectricDeps)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", robolectricDepsDir.get().asFile.absolutePath)
}

androidComponents {
    beforeVariants { variantBuilder ->
        // Avoid Kotlin LSP Gradle import failing on unexecuted generateDebugAndroidTestBuildConfig
        variantBuilder.enableAndroidTest = false
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(project(":parser"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.hilt.work)
    ksp(libs.hilt.ext.compiler)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.work.runtime.ktx)
    implementation(libs.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.re2j)

    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(platform(libs.junit5.bom))
    testImplementation(libs.junit5.jupiter)
    testRuntimeOnly(libs.junit5.vintage)
    testImplementation(libs.junit4)
    testImplementation(libs.truth)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.room.testing)
    testImplementation(libs.work.testing)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    robolectricSdk34("org.robolectric:android-all-instrumented:14-robolectric-10818077-i7") {
        isTransitive = false
    }
    robolectricSdk35("org.robolectric:android-all-instrumented:15-robolectric-12650502-i7") {
        isTransitive = false
    }
}