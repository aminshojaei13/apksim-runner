package com.github.aminshojaei13.apksimrunner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.file.attribute.PosixFilePermission

class ApksimExecutableResolverTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    @Test
    fun `prefers explicit valid override path`() {
        val fakeBin = createExecutable("custom-apksim")
        val resolver = ApksimExecutableResolver(
            os = HostOs.MAC,
            env = mapOf("PATH" to "/usr/bin"),
            userHome = tempDir.root.absolutePath
        )

        val res = resolver.resolve(fakeBin.toString())
        assertTrue(res is ResolutionResult.Found)
        val found = res as ResolutionResult.Found
        assertEquals(fakeBin.toAbsolutePath().normalize(), found.executable)
        assertEquals("Settings override", found.source)
    }

    @Test
    fun `returns missing when explicit override is invalid`() {
        val resolver = ApksimExecutableResolver(
            os = HostOs.MAC,
            env = emptyMap(),
            userHome = tempDir.root.absolutePath
        )
        val missingPath = tempDir.root.toPath().resolve("does-not-exist").toString()
        val res = resolver.resolve(missingPath)
        assertTrue(res is ResolutionResult.Missing)
        assertTrue((res as ResolutionResult.Missing).reason.contains(missingPath))
    }

    @Test
    fun `finds executable on PATH`() {
        val fakeBin = createExecutable("apksim")
        val resolver = ApksimExecutableResolver(
            os = HostOs.LINUX,
            env = mapOf("PATH" to fakeBin.parent.toString()),
            userHome = tempDir.root.absolutePath
        )

        val res = resolver.resolve(null)
        assertTrue(res is ResolutionResult.Found)
        assertEquals("PATH", (res as ResolutionResult.Found).source)
        assertEquals(fakeBin.toAbsolutePath().normalize(), (res as ResolutionResult.Found).executable)
    }

    @Test
    fun `falls back to home local bin when PATH is empty`() {
        val homeBinDir = tempDir.root.toPath().resolve(".local/bin")
        Files.createDirectories(homeBinDir)
        val fakeBin = homeBinDir.resolve("apksim")
        Files.writeString(fakeBin, "#!/bin/sh\necho ok\n")
        markExecutable(fakeBin)

        // Use LINUX here so a real /opt/homebrew/bin/apksim on the host Mac doesn't shadow the temp binary.
        val resolver = ApksimExecutableResolver(
            os = HostOs.LINUX,
            env = emptyMap(),
            userHome = tempDir.root.absolutePath
        )

        val res = resolver.resolve("")
        assertTrue(res is ResolutionResult.Found)
        assertEquals(fakeBin.toAbsolutePath().normalize(), (res as ResolutionResult.Found).executable)
    }

    @Test
    fun `includes Homebrew path in macOS well-known candidates and env`() {
        val resolver = ApksimExecutableResolver(
            os = HostOs.MAC,
            env = mapOf("PATH" to "/usr/bin:/bin"),
            userHome = "/Users/dev"
        )
        val candidates = resolver.wellKnownCandidates().map { it.toString() }
        assertTrue("/opt/homebrew/bin/apksim" in candidates)
        assertTrue("/usr/local/bin/apksim" in candidates)

        val env = resolver.augmentedEnvironment()
        assertTrue(env["PATH"].orEmpty().contains("/opt/homebrew/bin"))
    }

    @Test
    fun `wraps windows script extensions properly`() {
        val resolver = ApksimExecutableResolver(os = HostOs.WINDOWS, env = emptyMap(), userHome = "C:\\Users\\dev")
        assertEquals(
            listOf("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", "C:/tools/apksim.ps1"),
            resolver.commandPrefix(Paths.get("C:/tools/apksim.ps1"))
        )
        assertEquals(
            listOf("cmd.exe", "/c", "C:/tools/apksim.cmd"),
            resolver.commandPrefix(Paths.get("C:/tools/apksim.cmd"))
        )
        assertEquals(
            listOf("C:/tools/apksim.exe"),
            resolver.commandPrefix(Paths.get("C:/tools/apksim.exe"))
        )
    }

    private fun createExecutable(name: String): java.nio.file.Path {
        val file = tempDir.root.toPath().resolve(name)
        Files.writeString(file, "#!/bin/sh\necho ok\n")
        markExecutable(file)
        return file
    }

    private fun markExecutable(path: java.nio.file.Path) {
        runCatching {
            val perms = Files.getPosixFilePermissions(path).toMutableSet()
            perms += PosixFilePermission.OWNER_EXECUTE
            Files.setPosixFilePermissions(path, perms)
        }
    }
}
