import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

// AGP и Kotlin-плагин должны жить в одном classloader (корневом), иначе Kotlin не видит классы AGP.
// AGP добавляется, только если есть Android SDK: ядро собирается и на машине с одним JDK
// (и в песочницах без доступа к Google Maven).
buildscript {
    val hasAndroidSdk = System.getenv("ANDROID_HOME") != null ||
        System.getenv("ANDROID_SDK_ROOT") != null ||
        file("local.properties").exists()
    if (hasAndroidSdk) {
        repositories { google(); maven("https://maven-central.storage-download.googleapis.com/maven2/"); mavenCentral() }
        dependencies { classpath("com.android.tools.build:gradle:9.5.3") } // держать в синхроне с agp в libs.versions.toml
    }
}

plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

// Общие настройки для модулей ядра: байткод Java 17 (совместим с Android), JUnit 5.
subprojects {
    plugins.withId("org.jetbrains.kotlin.jvm") {
        extensions.configure<KotlinJvmProjectExtension> {
            compilerOptions {
                jvmTarget.set(JvmTarget.JVM_17)
                allWarningsAsErrors.set(true)
            }
        }
        extensions.configure<JavaPluginExtension> {
            sourceCompatibility = JavaVersion.VERSION_17
            targetCompatibility = JavaVersion.VERSION_17
        }
        tasks.withType<Test>().configureEach {
            useJUnitPlatform()
            testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
        }
    }
}
