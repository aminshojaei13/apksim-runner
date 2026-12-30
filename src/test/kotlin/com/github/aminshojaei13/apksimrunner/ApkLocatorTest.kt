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

    private fun createFile(path: Path): Path {
        Files.createDirectories(path.parent)
        Files.writeString(path, "apk")
        return path
    }
}
