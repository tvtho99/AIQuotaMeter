import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.detekt)
    alias(libs.plugins.roborazzi)
}

// App version defaults to `app.versionName` in gradle.properties (e.g. `1.0.1`).
// When a git tag `vX.Y.Z` reaches or exceeds that base version (or CI builds a tag),
// the tag overrides it so releases scale monotonically without needing manual edits.
// versionCode is packed from the semver (MAJOR*10000 + MINOR*100 + PATCH).
fun gitOutput(vararg args: String): String =
    try {
        ProcessBuilder(listOf("git", *args))
            .directory(rootDir)
            .redirectErrorStream(true)
            .start()
            .inputStream.bufferedReader()
            .use { it.readText() }
            .trim()
    } catch (e: Exception) {
        ""
    }

fun packVersionCode(version: String): Int =
    version.substringBefore("-").split(".").let { parts ->
        (parts.getOrNull(0)?.toIntOrNull() ?: 0) * 10000 +
            (parts.getOrNull(1)?.toIntOrNull() ?: 0) * 100 +
            (parts.getOrNull(2)?.toIntOrNull() ?: 0)
    }

val explicitReleaseVersionName = (findProperty("release.versionName") as String?)
    ?.trim()
    ?.removePrefix("v")
    ?.removePrefix("V")
    ?.ifBlank { null }
val baseVersionName = (findProperty("app.versionName") as String?)
    ?.trim()
    ?.removePrefix("v")
    ?.ifBlank { null }
    ?: "1.0.1"
val baseVersionCode = packVersionCode(baseVersionName).coerceAtLeast(1)
val refTagName = if (System.getenv("GITHUB_REF_TYPE") == "tag") {
    System.getenv("GITHUB_REF_NAME")?.trim()?.removePrefix("v").orEmpty()
} else {
    ""
}
val gitTagName = refTagName.ifBlank {
    gitOutput("describe", "--tags", "--abbrev=0").removePrefix("v")
}
val gitTagCode = packVersionCode(gitTagName)
val appVersionName = when {
    explicitReleaseVersionName != null -> explicitReleaseVersionName
    gitTagName.isBlank() -> baseVersionName
    gitTagCode > baseVersionCode -> gitTagName
    gitTagCode == baseVersionCode && (refTagName.isNotBlank() || !gitTagName.contains("-")) -> gitTagName
    else -> baseVersionName
}
val appVersionCode = packVersionCode(appVersionName).coerceAtLeast(1)

android {
    namespace = "com.kmnexus.quotameter"
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "com.kmnexus.quotameter"
        minSdk = 31
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Antigravity OAuth client secret. Extracted from the official Antigravity
        // installed-app client — non-confidential per Google's installed-app model,
        // but kept out of source so it never lands in the public repo. CI injects it
        // via env; local builds fall back to local.properties (gitignored).
        val antigravityOauthClientSecret =
            System.getenv("ANTIGRAVITY_OAUTH_CLIENT_SECRET")?.takeIf { it.isNotBlank() }
                ?: Properties().run {
                    val propsFile = rootProject.file("local.properties")
                    if (propsFile.exists()) propsFile.inputStream().use { load(it) }
                    getProperty("antigravity.oauth.clientSecret")?.takeIf { it.isNotBlank() }
                }
                ?: ""
        val escapedAntigravitySecret = antigravityOauthClientSecret
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\r", "")
            .replace("\n", "")
        buildConfigField(
            "String",
            "ANTIGRAVITY_OAUTH_CLIENT_SECRET",
            "\"$escapedAntigravitySecret\"",
        )
    }

    signingConfigs {
        create("release") {
            // CI: all four env vars are injected by GitHub Actions.
            // Local: falls back to ~/.android/ properties file — behaviour unchanged.
            val envKeystorePath  = System.getenv("RELEASE_KEYSTORE_PATH")
            val envStorePassword = System.getenv("RELEASE_STORE_PASSWORD")
            val envKeyAlias      = System.getenv("RELEASE_KEY_ALIAS")
            val envKeyPassword   = System.getenv("RELEASE_KEY_PASSWORD")

            if (envKeystorePath != null && envStorePassword != null &&
                envKeyAlias != null && envKeyPassword != null) {
                storeFile     = file(envKeystorePath)
                storePassword = envStorePassword
                keyAlias      = envKeyAlias
                keyPassword   = envKeyPassword
            } else {
                val keystoreProps = Properties().also { props ->
                    val propsFile = file("${System.getProperty("user.home")}/.android/quotameter-release-keystore.properties")
                    if (propsFile.exists()) propsFile.inputStream().use { props.load(it) }
                }
                storeFile     = keystoreProps.getProperty("storeFile")?.let { file(it) }
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias      = keystoreProps.getProperty("keyAlias")
                keyPassword   = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            isDebuggable = true
        }
        release {
            isDebuggable = false
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("release")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

// ArchitectureGuardrailsTest scans main-source text, res XML, and gradle files at
// runtime. Gradle does not track those as test inputs by default (it only tracks
// compiled classes), so without this the guardrail tests could silently reuse a
// stale "passed" result when only imports or resources change.
tasks.withType<Test>().configureEach {
    inputs.dir("src/main/java").withPropertyName("guardrailsMainSources")
    inputs.dir("src/main/res").withPropertyName("guardrailsResources")
    inputs.files(
        file("build.gradle.kts"),
        file("src/main/AndroidManifest.xml"),
        rootProject.file("build.gradle.kts"),
        rootProject.file("settings.gradle.kts"),
        rootProject.file("gradle/libs.versions.toml"),
    ).withPropertyName("guardrailsGradleFiles")
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}


// Detekt: static analysis gate for NEW/changed code. The baseline accepts the
// historical debt verbatim (config/detekt/baseline.xml, generated once); the five
// rules below are hard errors so anything written or edited from now on trips the
// build. Run with ./gradlew detekt; regenerate the baseline ONLY to shrink it.
detekt {
    buildUponDefaultConfig = true
    baseline = file("$rootDir/config/detekt/baseline.xml")
    config.setFrom("$rootDir/config/detekt/detekt.yml")
    autoCorrect = false
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.navigation.compose)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore.preferences)
    implementation(libs.work.runtime.ktx)
    implementation(libs.glance.appwidget)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.qm.liquidglass.core)
    implementation("androidx.browser:browser:1.8.0")

    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.turbine)
    // Roborazzi golden screenshots: test-only, never enters the release graph.
    testImplementation(libs.roborazzi.core)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.compose.ui.test.junit4)

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core-ktx:1.6.1")
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
