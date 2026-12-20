import java.net.URI

plugins {
    id("com.android.application") // версия задаётся в корневом build.gradle.kts
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.formmirror.app"
    // Compose BOM 2026.12 требует compileSdk 37.1 (targetSdk от этого не меняется).
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.formmirror.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0-s1"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // PoC: release подписывается debug-ключом, чтобы APK из CI можно было поставить на телефон.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }

    androidResources {
        // .task-модели MediaPipe нельзя сжимать: они читаются через mmap.
        noCompress += "task"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core:exercise"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)

    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)

    implementation(libs.mediapipe.tasks.vision)
}

// Модели MediaPipe Pose Landmarker не храним в git: скачиваем при сборке в assets (один раз).
val modelDir = layout.projectDirectory.dir("src/main/assets")
val models = mapOf(
    "pose_landmarker_full.task" to
        "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_full/float16/1/pose_landmarker_full.task",
    "pose_landmarker_lite.task" to
        "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_lite/float16/1/pose_landmarker_lite.task",
)
val downloadModels = tasks.register("downloadModels") {
    description = "Downloads MediaPipe pose models into src/main/assets"
    val dir = modelDir.asFile
    val urls = models
    outputs.files(urls.keys.map { File(dir, it) })
    doLast {
        dir.mkdirs()
        for ((name, url) in urls) {
            val target = File(dir, name)
            if (target.exists() && target.length() > 0) continue
            logger.lifecycle("Downloading $name")
            URI(url).toURL().openStream().use { input -> target.outputStream().use { input.copyTo(it) } }
        }
    }
}
tasks.named("preBuild") { dependsOn(downloadModels) }
