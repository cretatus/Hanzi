import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val sherpaAar = layout.buildDirectory.file("sherpa-onnx-1.12.40.aar")
val speechAssets = layout.buildDirectory.dir("generated/speechAssets")

fun downloadSpeechFile(url: String, destination: File, expectedSha256: String) {
    fun verified(file: File): Boolean {
        if (!file.isFile) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }.equals(expectedSha256, ignoreCase = true)
    }
    if (verified(destination)) return
    destination.parentFile.mkdirs()
    val temporary = File.createTempFile(destination.name, ".download", destination.parentFile)
    try {
        val connection = URI.create(url).toURL().openConnection().apply {
            connectTimeout = 30_000
            readTimeout = 60_000
        }
        connection.getInputStream().use { input -> temporary.outputStream().use { input.copyTo(it) } }
        check(verified(temporary)) { "SHA-256 mismatch for ${destination.name}" }
        Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
    } finally {
        temporary.delete()
    }
}

val prepareSherpa = tasks.register("prepareSherpa") {
    outputs.file(sherpaAar)
    doLast {
        downloadSpeechFile("https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.12.40/sherpa-onnx-1.12.40.aar",
            sherpaAar.get().asFile, "a7699d6a2e638a38791b2459cb0099c7577e6e5fca6b8ae916742c872a618b82")
    }
}

abstract class PrepareSpeechModel : DefaultTask() {
    @get:OutputDirectory
    abstract val assetsDirectory: DirectoryProperty
}

val prepareSpeechModel = tasks.register<PrepareSpeechModel>("prepareSpeechModel") {
    assetsDirectory.set(speechAssets)
    doLast {
        val source = "https://huggingface.co/csukuangfj/sherpa-onnx-paraformer-zh-small-2024-03-09/resolve/63ddc3cd0f2810b68289a7b3876e62ef5d53d6df"
        val modelDirectory = assetsDirectory.get().dir("mandarin").asFile
        downloadSpeechFile("$source/model.int8.onnx", modelDirectory.resolve("model.int8.onnx"),
            "3ef6c19369b912f7caf3cef8e545c5ccd1a33d9d7ec792a46668dc41c4b229ec")
        downloadSpeechFile("$source/tokens.txt", modelDirectory.resolve("tokens.txt"),
            "4b2d964e18b9cf139b473003b6698fb2ed9a2a5ec55b93daa677b28f578897aa")
    }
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
    androidResources.noCompress += "onnx"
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

androidComponents.onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(prepareSpeechModel, PrepareSpeechModel::assetsDirectory)
}

tasks.named("preBuild").configure { dependsOn(prepareSpeechModel) }

dependencies {
    implementation(files(sherpaAar).builtBy(prepareSherpa))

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
