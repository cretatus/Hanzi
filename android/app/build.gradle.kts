plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "ru.kuzmin.hanzi"
    compileSdk = 36

    defaultConfig {
        applicationId = "ru.kuzmin.hanzi"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.0.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Shared development key keeps debug installations update-compatible across computers.
    // It is intentionally not a release signing key.
    signingConfigs.getByName("debug") {
        storeFile = rootProject.file("app/debug.keystore")
        storePassword = "android"
        keyAlias = "androiddebugkey"
        keyPassword = "android"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("uiTest") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".uitest"
            matchingFallbacks += listOf("debug")
        }
    }
    // Instrumented UI tests target a separate app installation, so they never
    // replace or clear the data of the ordinary debug build on a phone.
    // JVM-only checks can reuse debug compilation; device tests stay isolated by default.
    testBuildType = providers.gradleProperty("hanziTestBuildType").getOrElse("uiTest")
    // Historical review inputs are test evidence, never application assets.
    sourceSets.getByName("androidTest").assets.srcDir("../../catalog-history")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
    }
}

dependencies {

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    // The isolated build has its own dependency configuration. Compose tests
    // using createComposeRule need the test host activity in that APK as well.
    add("uiTestImplementation", libs.androidx.compose.ui.test.manifest)
}
