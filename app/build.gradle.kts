import java.net.URI
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

room {
    schemaDirectory("$projectDir/schemas")
}

hilt {
    enableAggregatingTask = true
}

fun apiOrigin(value: String, allowHttp: Boolean): String {
    val uri = URI(value)
    require(
        (uri.scheme == "https" || allowHttp && uri.scheme == "http") &&
            uri.host != null && uri.userInfo == null && uri.query == null && uri.fragment == null &&
            uri.path in listOf("", "/") && (uri.port == -1 || uri.port in 1..65535)
    ) { "Bookio API URL must be an origin using an allowed scheme and, if specified, a port in 1..65535" }
    return "\"${uri.toASCIIString().trimEnd('/')}\""
}

val ciKeystorePath = providers.environmentVariable("BOOKIO_KEYSTORE_PATH").orNull
val localSigningFile = rootProject.file("keystore/keystore.properties")
val localSigning = Properties()

val localStagingUiTests = providers.fileContents(rootProject.layout.projectDirectory.file("local.properties"))
    .asText.map { text ->
        Properties().apply { text.reader().use { load(it) } }.getProperty("bookioStagingUiTests", "false")
    }
val runStagingUiTests = providers.gradleProperty("bookioStagingUiTests")
    .orElse(localStagingUiTests)
    .getOrElse("false") == "true"
if (ciKeystorePath == null && localSigningFile.isFile) {
    localSigningFile.inputStream().use { localSigning.load(it) }
}

fun releaseSigningValue(environmentName: String, propertyName: String): String {
    if (ciKeystorePath != null) {
        return requireNotNull(providers.environmentVariable(environmentName).orNull?.takeIf { it.isNotEmpty() }) {
            "Set $environmentName to sign the Bookio Release APK"
        }
    }
    return requireNotNull(localSigning.getProperty(propertyName)?.takeIf { it.isNotEmpty() }) {
        "Set $propertyName in keystore/keystore.properties to sign the Bookio Release APK"
    }
}

android {
    namespace = "ru.bookio.bookio"
    testFixtures.enable = true
    if (runStagingUiTests) testBuildType = "staging"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "ru.bookio.bookio"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "1.1.0"

        testInstrumentationRunner = "ru.bookio.bookio.BookioTestRunner"
    }

    signingConfigs {
        if (ciKeystorePath != null || localSigningFile.isFile) {
            create("release") {
                storeFile = rootProject.file(ciKeystorePath ?: "keystore/bookio-release.jks")
                storePassword = releaseSigningValue("BOOKIO_KEYSTORE_PASSWORD", "storePassword")
                keyAlias = releaseSigningValue("BOOKIO_KEY_ALIAS", "keyAlias")
                keyPassword = releaseSigningValue("BOOKIO_KEY_PASSWORD", "keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            val origin = providers.gradleProperty("bookioDebugApiUrl").orNull ?: "http://127.0.0.1:8080"
            buildConfigField("String", "API_ORIGIN", apiOrigin(origin, allowHttp = true))
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            buildConfigField("String", "API_ORIGIN", apiOrigin("https://bookio.duckdns.org", allowHttp = false))
            optimization {
                enable = true
            }
        }
        create("staging") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            isDebuggable = runStagingUiTests
            if (runStagingUiTests) {
                optimization {
                    enable = false
                }
            }
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".staging"
            val origin = providers.gradleProperty("bookioStagingApiUrl").orNull
                ?: "https://staging.bookio.duckdns.org"
            buildConfigField("String", "API_ORIGIN", apiOrigin(origin, allowHttp = false))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    androidTestImplementation(libs.hilt.testing)
    kspAndroidTest(libs.hilt.compiler)

    implementation(libs.kotlinx.datetime)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.json)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    testImplementation(libs.ktor.client.mock)
    testFixturesApi(libs.kotlinx.coroutines.core.jvm)
    testFixturesImplementation(platform(libs.androidx.compose.bom))
    testFixturesImplementation(libs.androidx.compose.runtime)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.kaspresso.core)
    androidTestImplementation(libs.kaspresso.compose)

    if (runStagingUiTests) {
        add("stagingImplementation", libs.androidx.concurrent.futures)
        add("stagingImplementation", libs.androidx.navigationevent.compose)
        add("stagingImplementation", libs.androidx.compose.ui.test.manifest)
    } else {
        debugImplementation(libs.androidx.concurrent.futures)
    }
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
