package com.github.aminshojaei13.apksimrunner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path

class ApkLocatorTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    @Test
    fun `prefers app debug apk and excludes androidTest`() {
        val root = tempDir.root.toPath()
        val appApk = createFile(root.resolve("app/build/outputs/apk/debug/app-debug.apk"))
        createFile(root.resolve("app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"))
        createFile(root.resolve("feature/build/outputs/apk/debug/feature-debug.apk"))

        val found = ApkLocator.findDebugApks(root)
        assertEquals(2, found.size)
        assertEquals(appApk.toAbsolutePath().normalize(), found.first().toAbsolutePath().normalize())
        assertTrue(found.none { it.fileName.toString().contains("androidTest") })
    }

    @Test
    fun `finds flavor debug apk`() {
        val root = tempDir.root.toPath()
        val flavorApk = createFile(root.resolve("app/build/outputs/apk/dev/debug/app-dev-debug.apk"))
        val found = ApkLocator.findDebugApks(root)
        assertEquals(listOf(flavorApk.toAbsolutePath().normalize()), found.map { it.toAbsolutePath().normalize() })
    }

    @Test
    fun `finds gradle root in project or android subdir`() {
        val root = tempDir.root.toPath()
        val androidDir = root.resolve("android")
        createFile(androidDir.resolve("gradlew"))
        assertEquals(androidDir, ApkLocator.findGradleRoot(root, HostOs.MAC))

        createFile(root.resolve("gradlew"))
        assertEquals(root, ApkLocator.findGradleRoot(root, HostOs.MAC))
    }

    @Test
    fun `finds exact apk for selected flavored variant without mixing flavors`() {
        val root = tempDir.root.toPath()
        val bazaarDebug = createFile(root.resolve("app/build/outputs/apk/bazaar/debug/app-bazaar-debug.apk"))
        val myketDebug = createFile(root.resolve("app/build/outputs/apk/myket/debug/app-myket-debug.apk"))
        val myketRelease = createFile(root.resolve("app/build/outputs/apk/myket/release/app-myket-release.apk"))
        createFile(root.resolve("app/build/outputs/apk/androidTest/myket/debug/app-myket-debug-androidTest.apk"))

        val bazaarVariant = BuildVariant.fromName("app", "bazaarDebug", listOf("bazaar"), "debug")
        val myketDebugVariant = BuildVariant.fromName("app", "myketDebug", listOf("myket"), "debug")
        val myketReleaseVariant = BuildVariant.fromName("app", "myketRelease", listOf("myket"), "release")

        assertEquals(
            listOf(bazaarDebug.toAbsolutePath().normalize()),
            ApkLocator.findApksForVariant(root, bazaarVariant).map { it.toAbsolutePath().normalize() }
        )
        assertEquals(
            listOf(myketDebug.toAbsolutePath().normalize()),
            ApkLocator.findApksForVariant(root, myketDebugVariant).map { it.toAbsolutePath().normalize() }
        )
        assertEquals(
            listOf(myketRelease.toAbsolutePath().normalize()),
            ApkLocator.findApksForVariant(root, myketReleaseVariant).map { it.toAbsolutePath().normalize() }
        )
    }

    @Test
    fun `finds exact apk for multi-dimension variant and prefers signed over unsigned`() {
        val root = tempDir.root.toPath()
        createFile(root.resolve("app/build/outputs/apk/freeProd/release/app-free-prod-release-unsigned.apk"))
        val signed = createFile(root.resolve("app/build/outputs/apk/freeProd/release/app-free-prod-release.apk"))

        val variant = BuildVariant.fromName("app", "freeProdRelease", listOf("free", "prod"), "release")
        val found = ApkLocator.findApksForVariant(root, variant).map { it.toAbsolutePath().normalize() }
        assertEquals(signed.toAbsolutePath().normalize(), found.first())
    }

    private fun createFile(path: Path): Path {
        Files.createDirectories(path.parent)
        Files.writeString(path, "apk")
        return path
    }
}
