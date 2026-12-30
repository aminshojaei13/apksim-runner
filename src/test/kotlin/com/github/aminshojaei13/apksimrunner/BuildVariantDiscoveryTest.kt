package com.github.aminshojaei13.apksimrunner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class BuildVariantDiscoveryTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    @Test
    fun `parses kotlin dsl flavors and build types like real store project`() {
        val kts = """
            plugins {
                id("com.android.application")
            }

            android {
                defaultConfig {
                    applicationId = "com.example.app"
                }

                flavorDimensions += "store"
                productFlavors {
                    create("bazaar") {
                        dimension = "store"
                    }
                    create("myket") {
                        dimension = "store"
                        // Comment with fake flavor: create("ignored") {}
                    }
                }

                signingConfigs {
                    create("release") {
                        keyAlias = "mykey"
                    }
                }

                buildTypes {
                    debug {
                        applicationIdSuffix = ".debug"
                    }
                    release {
                        isMinifyEnabled = true
                    }
                }
            }
        """.trimIndent()

        val variants = BuildVariantDiscovery.parseBuildScript("app", kts)
        assertEquals(
            listOf("bazaarDebug", "myketDebug", "bazaarRelease", "myketRelease"),
            variants.map { it.name }
        )
        assertEquals(":app:assembleBazaarDebug", variants[0].gradleTask)
        assertEquals("bazaar", variants[0].flavorDir)
        assertEquals("debug", variants[0].buildType)
        assertEquals(listOf("bazaar"), variants[0].flavors)
    }

    @Test
    fun `parses multi-dimension flavors and custom build type`() {
        val kts = """
            android {
                flavorDimensions += listOf("tier", "env")
                productFlavors {
                    create("free") { dimension = "tier" }
                    create("paid") { dimension = "tier" }
                    register("dev") { dimension = "env" }
                    register("prod") { dimension = "env" }
                }
                buildTypes {
                    create("staging") {
                        isDebuggable = true
                    }
                }
            }
        """.trimIndent()

        val variants = BuildVariantDiscovery.parseBuildScript("app", kts)
        val names = variants.map { it.name }
        assertEquals(12, names.size)
        // Debug first, custom staging middle, release last.
        assertEquals(listOf("freeDevDebug", "freeProdDebug", "paidDevDebug", "paidProdDebug"), names.subList(0, 4))
        assertEquals(listOf("freeDevStaging", "freeProdStaging", "paidDevStaging", "paidProdStaging"), names.subList(4, 8))
        assertEquals(listOf("freeDevRelease", "freeProdRelease", "paidDevRelease", "paidProdRelease"), names.subList(8, 12))

        val freeProdStaging = variants.first { it.name == "freeProdStaging" }
        assertEquals("freeProd", freeProdStaging.flavorDir)
        assertEquals("staging", freeProdStaging.buildType)
        assertEquals(":app:assembleFreeProdStaging", freeProdStaging.gradleTask)
    }

    @Test
    fun `parses groovy dsl flavors and implicit debug build type`() {
        val groovy = """
            apply plugin: 'com.android.application'

            android {
                flavorDimensions 'market'
                productFlavors {
                    google {
                        dimension 'market'
                    }
                    cafe {
                        dimension 'market'
                    }
                }
                buildTypes {
                    release {
                        minifyEnabled false
                    }
                }
            }
        """.trimIndent()

        val variants = BuildVariantDiscovery.parseBuildScript("app", groovy)
        assertEquals(
            listOf("cafeDebug", "googleDebug", "cafeRelease", "googleRelease"),
            variants.map { it.name }
        )
    }

    @Test
    fun `parses project without flavors into debug and release`() {
        val groovy = """
            plugins {
                id 'com.android.application'
            }
            android {
                buildTypes {
                    release {
                        minifyEnabled false
                    }
                }
            }
        """.trimIndent()

        val variants = BuildVariantDiscovery.parseBuildScript("app", groovy)
        assertEquals(listOf("debug", "release"), variants.map { it.name })
    }

    @Test
    fun `parses gradle tasks output with explicit variant descriptions`() {
        val output = """
            Build tasks
            -----------
            assemble - Assemble main outputs for all the variants.
            assembleAndroidTest - Assembles all the Test applications.
            assembleBazaarDebug - Assembles main output for variant bazaarDebug
            assembleBazaarDebugAndroidTest - Assembles main output for variant bazaarDebugAndroidTest
            assembleBazaarRelease - Assembles main output for variant bazaarRelease
            assembleDebug - Assembles main outputs for all Debug variants.
            assembleMyketDebug - Assembles main output for variant myketDebug
            assembleMyketRelease - Assembles main output for variant myketRelease
            assembleRelease - Assembles main outputs for all Release variants.
            build - Assembles and tests this project.
        """.trimIndent()

        val variants = BuildVariantDiscovery.parseGradleTasksOutput("app", output)
        assertEquals(
            listOf("bazaarDebug", "myketDebug", "bazaarRelease", "myketRelease"),
            variants.map { it.name }
        )
        assertTrue(variants.all { it.source == BuildVariantSource.GRADLE_TASKS })
    }

    @Test
    fun `parses gradle tasks output fallback without descriptions and drops aggregates`() {
        val output = """
            assemble
            assembleDebug
            assembleRelease
            assembleAndroidTest
            assembleDevDebug
            assembleDevDebugAndroidTest
            assembleProdStaging
            assembleProdRelease
        """.trimIndent()

        val variants = BuildVariantDiscovery.parseGradleTasksOutput("app", output)
        assertEquals(
            listOf("devDebug", "prodStaging", "prodRelease"),
            variants.map { it.name }
        )
    }

    @Test
    fun `discovers variants from project directory`() {
        val root = tempDir.root.toPath()
        val appDir = root.resolve("app")
        Files.createDirectories(appDir)
        Files.writeString(
            root.resolve("settings.gradle.kts"),
            """include(":app", ":core")"""
        )
        Files.writeString(
            appDir.resolve("build.gradle.kts"),
            """
                plugins { id("com.android.application") }
                android {
                    flavorDimensions += "env"
                    productFlavors {
                        create("qa") { dimension = "env" }
                        create("prod") { dimension = "env" }
                    }
                    buildTypes {
                        debug {}
                        release {}
                    }
                }
            """.trimIndent()
        )
        val coreDir = root.resolve("core")
        Files.createDirectories(coreDir)
        Files.writeString(
            coreDir.resolve("build.gradle.kts"),
            """plugins { id("com.android.library") }"""
        )

        val variants = BuildVariantDiscovery.discoverFromGradleFiles(root)
        assertEquals(
            listOf("prodDebug", "qaDebug", "prodRelease", "qaRelease"),
            variants.map { it.name }
        )
    }
}
