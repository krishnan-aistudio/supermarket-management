import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

// From local.properties, which stays out of git, or from -P on the command line.
val local = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}
fun setting(name: String): String? = (findProperty(name) as String?) ?: local.getProperty(name)

@Suppress("UNCHECKED_CAST")
val firebase = (rootProject.extra["firebaseValues"] as (String) -> Map<String, String>)("com.supermarket.customer")
val mapsApiKey = setting("mapsApiKey").orEmpty()

android {
    namespace = "com.supermarket.customer"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        applicationId = "com.supermarket.customer"
        minSdk = 26
        targetSdk = 37
        versionCode = 3
        versionName = "0.4.0"
        manifestPlaceholders["mapsApiKey"] = mapsApiKey
        buildConfigField("boolean", "HAS_MAPS", mapsApiKey.isNotEmpty().toString())
        firebase.forEach { (name, value) -> resValue("string", name, value) }
    }
    signingConfigs.getByName("debug") {
        // The same key everywhere, so that a new test build installs over the last one. It is public: never use it for a release.
        storeFile = rootProject.file("debug.keystore")
    }
    buildTypes {
        debug {
            // 10.0.2.2 is this computer, seen from the Android emulator.
            buildConfigField("String", "API_URL", "\"${setting("apiUrl") ?: "http://10.0.2.2:8080"}\"")
        }
        release {
            // Empty until it is set, and then the app refuses to start rather than call the wrong server.
            buildConfigField("String", "API_URL", "\"${setting("releaseApiUrl").orEmpty()}\"")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions.unitTests.isIncludeAndroidResources = true
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)
    implementation(libs.razorpay.checkout)
    constraints {
        // Razorpay asks for the "latest" version of this part, which would change under our feet.
        implementation(libs.razorpay.core) { version { strictly(libs.versions.razorpay.core.get()) } }
    }
    debugImplementation(libs.compose.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.junit)
    testImplementation(libs.compose.ui.test)
}
