import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    id("java")
    id("org.jetbrains.kotlin.jvm") version "2.4.21"
    id("org.jetbrains.intellij.platform")
}

group = providers.gradleProperty("pluginGroup").get()
version = providers.gradleProperty("pluginVersion").get()

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        val localIdePath = providers.gradleProperty("localIdePath").orNull
        if (!localIdePath.isNullOrBlank()) {
            local(localIdePath)
        } else {
            intellijIdeaCommunity("2024.3.5")
        }
        testFramework(TestFrameworkType.Platform)
    }
    testImplementation("junit:junit:4.13.2")
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
        apiVersion.set(KotlinVersion.KOTLIN_2_0)
        languageVersion.set(KotlinVersion.KOTLIN_2_0)
    }
}

intellijPlatform {
    pluginConfiguration {
        id = "com.github.aminshojaei13.apksimrunner"
        name = providers.gradleProperty("pluginName")
        version = providers.gradleProperty("pluginVersion")
        description = """
            Integrates the local <b>apksim</b> CLI simulator directly into Android Studio.<br/>
            <ul>
              <li>Lists available <code>apksim</code> device skins and built-in device profiles.</li>
              <li>Automatically discovers all Android build variants (flavors &times; build types) from Gradle files or via Gradle task sync.</li>
              <li>Builds the selected variant asynchronously, locates its exact APK, and launches it on the selected device.</li>
              <li>Streams build and CLI output cleanly inside a compact Tool Window.</li>
              <li>Cross-platform executable resolution (macOS Homebrew, Linux, Windows) with a configurable binary override in Settings.</li>
            </ul>
        """.trimIndent()
        vendor {
            name = "aminshojaei13"
            url = "https://github.com/aminshojaei13/apksim-runner"
        }
        ideaVersion {
            sinceBuild = providers.gradleProperty("pluginSinceBuild")
            untilBuild = provider { null }
        }
    }

    buildSearchableOptions = false
}

tasks {
    test {
        useJUnit()
    }
}
