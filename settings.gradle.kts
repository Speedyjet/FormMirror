pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
    }
}

rootProject.name = "formmirror"

// Чистое Kotlin-ядро: без Android и MediaPipe, тестируется на JVM.
include(":core:pose")
include(":core:exercise")

// Android-приложение (:app, :platform:*) подключается в S1-02.
