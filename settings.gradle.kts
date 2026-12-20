pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        // Официальное зеркало Maven Central от Google: Central отвечает 429 при частых запросах (первая синхронизация).
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        // Официальное зеркало Maven Central от Google: Central отвечает 429 при частых запросах (первая синхронизация).
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}

rootProject.name = "formmirror"

// Чистое Kotlin-ядро: без Android и MediaPipe, тестируется на JVM.
include(":core:pose")
include(":core:exercise")

// Android-приложение подключается, только если есть Android SDK (ANDROID_HOME или local.properties).
// Так ядро собирается и тестируется на любой машине с JDK.
val hasAndroidSdk = System.getenv("ANDROID_HOME") != null ||
    System.getenv("ANDROID_SDK_ROOT") != null ||
    file("local.properties").exists()
if (hasAndroidSdk) include(":app")
