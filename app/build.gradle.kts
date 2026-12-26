import java.net.URI

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// MediaPipe pose and hand models are downloaded at build time (not committed) into a generated assets folder.
// Pinned to model version 1 so builds are reproducible.
val poseModels = mapOf(
    "pose_landmarker_lite.task" to
        "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_lite/float16/1/pose_landmarker_lite.task",
    "pose_landmarker_full.task" to
        "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_full/float16/1/pose_landmarker_full.task",
    "pose_landmarker_heavy.task" to
        "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_heavy/float16/1/pose_landmarker_heavy.task",
    // Finger tracking: palm detector plus 21-point hand landmarks (the current MediaPipe hand model, version 1).
    "hand_landmarker.task" to
        "https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task",
    // Finds the face in a profile photo.
    "blaze_face_short_range.tflite" to
        "https://storage.googleapis.com/mediapipe-models/face_detector/blaze_face_short_range/float16/1/blaze_face_short_range.tflite",
)
val unsignedRelease = providers.gradleProperty("unsignedRelease").map(String::toBoolean).orElse(false)
val emulatorBuild = providers.gradleProperty("emulatorBuild").map(String::toBoolean).orElse(false)
val gitCommitCount = providers.exec {
    commandLine("git", "rev-list", "--count", "HEAD")
    isIgnoreExitValue = true
}.standardOutput.asText.map { (it.trim().toIntOrNull() ?: 2).coerceAtLeast(2) }.orElse(2)
val appVersionCode = providers.gradleProperty("appVersionCode").map(String::toInt).orElse(gitCommitCount)
val appVersionName = providers.gradleProperty("appVersionName").orElse(gitCommitCount.map { "0.1.$it" })

abstract class DownloadPoseModelsTask : DefaultTask() {
    @get:Input
    abstract val modelUrls: MapProperty<String, String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun download() {
        val dir = outputDir.get().asFile.apply { mkdirs() }
        modelUrls.get().forEach { (name, url) ->
            val target = File(dir, name)
            if (target.exists() && target.length() > 0) return@forEach
            val partial = File(dir, "$name.part")
            try {
                URI(url).toURL().openStream().use { input -> partial.outputStream().use { input.copyTo(it) } }
            } catch (e: Exception) {
                partial.delete()
                throw GradleException("Could not download pose model $name from $url: ${e.message}", e)
            }
            if (!partial.renameTo(target)) throw GradleException("Could not move downloaded model into $target")
            logger.lifecycle("Downloaded $name (${target.length() / 1024} KB)")
        }
    }
}

val downloadPoseModels = tasks.register("downloadPoseModels", DownloadPoseModelsTask::class.java) {
    description = "Downloads the MediaPipe pose landmarker models into generated assets."
    modelUrls.set(poseModels)
}

android {
    namespace = "com.activetrainer"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "com.activetrainer"
        minSdk = 31
        targetSdk = 37
        versionCode = appVersionCode.get()
        versionName = appVersionName.get()
        // Pixel devices (and modern phones) are arm64; emulatorBuild switches to x86_64 for local AVD testing.
        ndk {
            abiFilters += if (emulatorBuild.get()) "x86_64" else "arm64-v8a"
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "4.4.5"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Local builds use the existing Android signing key. CI signs the unsigned APK separately.
            if (!unsignedRelease.get()) signingConfig = signingConfigs.getByName("debug")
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
    androidResources { noCompress += listOf("task", "tflite", "mp4", "mp3", "ogg") }
    testOptions { unitTests.isReturnDefaultValues = true }
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(downloadPoseModels, DownloadPoseModelsTask::outputDir)
    }
}

// The tests also build the native skin code and read the shipped figures.
tasks.withType<Test>().configureEach {
    inputs.file("src/main/cpp/figure_skin.c").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir("src/main/assets/figure").withPathSensitivity(PathSensitivity.RELATIVE)
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.fragment:fragment-ktx:1.9.2")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")

    val camerax = "1.7.0"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")

    implementation("com.google.mediapipe:tasks-vision:1.5.0")

    val litert = "2.5.0"
    implementation("com.google.ai.edge.litert:litert:$litert")
    implementation("com.google.ai.edge.litert:litert-gpu:$litert")
    implementation("com.google.ai.edge.litert:litert-npu-runtime-google-tensor:$litert")

    testImplementation("junit:junit:4.13.2")
}

// Run the real Kotlin pose solver offline. No exporter code or portable GLB ships in the APK.
val sampleFigureMotions = tasks.register<JavaExec>("sampleFigureMotions") {
    dependsOn("compileDebugUnitTestKotlin")
    classpath = tasks.named<Test>("testDebugUnitTest").get().classpath
    mainClass.set("com.activetrainer.game.figure.ExportMotionsKt")
    val coach = providers.gradleProperty("figureCoach").orElse("man").get()
    args(layout.buildDirectory.file("figure/motions_$coach.bin").get().asFile.absolutePath,
        providers.gradleProperty("figureExportFps").orElse("30").get(), coach)
}

tasks.register<Exec>("exportFigure") {
    dependsOn(sampleFigureMotions)
    workingDir(rootDir)
    commandLine("python3", "tools/figure/export_glb.py")
}
