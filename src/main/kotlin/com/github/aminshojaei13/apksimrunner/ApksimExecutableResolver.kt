package com.github.aminshojaei13.apksimrunner

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

enum class HostOs {
    MAC,
    LINUX,
    WINDOWS;

    companion object {
        fun detect(osName: String = System.getProperty("os.name").orEmpty()): HostOs {
            val lower = osName.lowercase()
            return when {
                lower.contains("mac") || lower.contains("darwin") -> MAC
                lower.contains("win") -> WINDOWS
                else -> LINUX
            }
        }
    }
}

sealed interface ResolutionResult {
    data class Found(val executable: Path, val source: String) : ResolutionResult
    data class Missing(val reason: String, val searchedLocations: List<String>) : ResolutionResult
}

/**
 * Resolves the `apksim` executable across macOS, Linux, and Windows.
 *
 * Resolution order:
 * 1. Explicit user override from Settings (fails fast with a clear message if invalid).
 * 2. Entries in the `PATH` environment variable.
 * 3. Common platform install paths (including Homebrew on Apple Silicon & Intel Macs).
 */
class ApksimExecutableResolver(
    private val os: HostOs = HostOs.detect(),
    private val env: Map<String, String> = System.getenv(),
    private val userHome: String = System.getProperty("user.home").orEmpty()
) {
    fun resolve(overridePath: String?): ResolutionResult {
        val trimmedOverride = overridePath?.trim().orEmpty()
        if (trimmedOverride.isNotEmpty()) {
            val candidate = expandHome(trimmedOverride)
            return if (isUsableExecutable(candidate)) {
                ResolutionResult.Found(candidate.toAbsolutePath().normalize(), "Settings override")
            } else {
                ResolutionResult.Missing(
                    reason = "Configured apksim path does not exist or is not executable: $trimmedOverride",
                    searchedLocations = listOf(trimmedOverride)
                )
            }
        }

        val searched = mutableListOf<String>()
        val names = executableNames()

        // 1. Check PATH
        val pathVar = env.entries.firstOrNull { it.key.equals("PATH", ignoreCase = true) }?.value.orEmpty()
        val pathSeparator = if (os == HostOs.WINDOWS) ";" else ":"
        if (pathVar.isNotBlank()) {
            for (dirRaw in pathVar.split(pathSeparator)) {
                val dir = dirRaw.trim().trim('"')
                if (dir.isEmpty()) continue
                for (name in names) {
                    val candidate = safePath(dir, name) ?: continue
                    if (isUsableExecutable(candidate)) {
                        return ResolutionResult.Found(candidate.toAbsolutePath().normalize(), "PATH")
                    }
                }
            }
            searched += "PATH ($pathVar)"
        }

        // 2. Check well-known platform locations (useful when GUI IDEs miss shell PATH)
        for (candidate in wellKnownCandidates()) {
            val normalized = candidate.toAbsolutePath().normalize()
            searched += normalized.toString()
            if (isUsableExecutable(normalized)) {
                return ResolutionResult.Found(normalized, "well-known install location")
            }
        }

        return ResolutionResult.Missing(
            reason = "Could not find the 'apksim' CLI executable. Install apksim or set its path in Settings → Tools → apksim Runner.",
            searchedLocations = searched
        )
    }

    /**
     * Builds the command prefix needed to execute the resolved binary on this OS.
     * Handles Windows `.ps1`, `.cmd`, and `.bat` wrappers properly.
     */
    fun commandPrefix(executable: Path): List<String> {
        val pathStr = executable.toString()
        val lower = pathStr.lowercase()
        return when {
            os == HostOs.WINDOWS && lower.endsWith(".ps1") ->
                listOf("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", pathStr)
            os == HostOs.WINDOWS && (lower.endsWith(".cmd") || lower.endsWith(".bat")) ->
                listOf("cmd.exe", "/c", pathStr)
            else -> listOf(pathStr)
        }
    }

    /**
     * Augments PATH for child processes launched from a GUI IDE so helper tools
     * installed via Homebrew or `~/.local/bin` remain discoverable.
     */
    fun augmentedEnvironment(baseEnv: Map<String, String> = env): Map<String, String> {
        val result = baseEnv.toMutableMap()
        if (os == HostOs.WINDOWS) return result

        val extraDirs = when (os) {
            HostOs.MAC -> listOf("/opt/homebrew/bin", "/usr/local/bin", "$userHome/.local/bin")
            HostOs.LINUX -> listOf("/home/linuxbrew/.linuxbrew/bin", "/usr/local/bin", "$userHome/.local/bin")
            HostOs.WINDOWS -> emptyList()
        }.filter { it.isNotBlank() }

        val currentPath = result["PATH"].orEmpty()
        val parts = currentPath.split(":").filter { it.isNotBlank() }.toMutableList()
        var changed = false
        for (dir in extraDirs) {
            if (dir !in parts) {
                parts.add(dir)
                changed = true
            }
        }
        if (changed) {
            result["PATH"] = parts.joinToString(":")
        }
        return result
    }

    internal fun wellKnownCandidates(): List<Path> = when (os) {
        HostOs.MAC -> listOfNotNull(
            safePath("/opt/homebrew/bin/apksim"),
            safePath("/usr/local/bin/apksim"),
            safePath("/opt/local/bin/apksim"),
            if (userHome.isNotBlank()) safePath(userHome, ".local", "bin", "apksim") else null,
            if (userHome.isNotBlank()) safePath(userHome, "bin", "apksim") else null
        )

        HostOs.LINUX -> listOfNotNull(
            safePath("/usr/local/bin/apksim"),
            safePath("/usr/bin/apksim"),
            safePath("/home/linuxbrew/.linuxbrew/bin/apksim"),
            safePath("/snap/bin/apksim"),
            if (userHome.isNotBlank()) safePath(userHome, ".local", "bin", "apksim") else null,
            if (userHome.isNotBlank()) safePath(userHome, "bin", "apksim") else null
        )

        HostOs.WINDOWS -> {
            val localAppData = env["LOCALAPPDATA"].orEmpty()
            val programFiles = env["ProgramFiles"].orEmpty()
            val userProfile = env["USERPROFILE"].orEmpty().ifBlank { userHome }
            listOfNotNull(
                if (localAppData.isNotBlank()) safePath(localAppData, "apksim", "apksim.exe") else null,
                if (localAppData.isNotBlank()) safePath(localAppData, "apksim", "apksim.cmd") else null,
                if (localAppData.isNotBlank()) safePath(localAppData, "apksim", "apksim.ps1") else null,
                if (localAppData.isNotBlank()) safePath(localAppData, "Programs", "apksim", "apksim.exe") else null,
                if (localAppData.isNotBlank()) safePath(localAppData, "Programs", "apksim", "apksim.cmd") else null,
                if (userProfile.isNotBlank()) safePath(userProfile, ".local", "bin", "apksim.exe") else null,
                if (userProfile.isNotBlank()) safePath(userProfile, ".local", "bin", "apksim.cmd") else null,
                if (userProfile.isNotBlank()) safePath(userProfile, "scoop", "shims", "apksim.exe") else null,
                if (programFiles.isNotBlank()) safePath(programFiles, "apksim", "apksim.exe") else null
            )
        }
    }

    private fun executableNames(): List<String> = when (os) {
        HostOs.WINDOWS -> listOf("apksim.exe", "apksim.cmd", "apksim.bat", "apksim.ps1", "apksim")
        HostOs.MAC, HostOs.LINUX -> listOf("apksim")
    }

    private fun isUsableExecutable(path: Path): Boolean {
        if (!Files.exists(path) || !Files.isRegularFile(path)) return false
        if (os == HostOs.WINDOWS) {
            val lower = path.fileName.toString().lowercase()
            return lower.endsWith(".exe") || lower.endsWith(".cmd") || lower.endsWith(".bat") || lower.endsWith(".ps1") || Files.isExecutable(path)
        }
        return Files.isExecutable(path)
    }

    private fun expandHome(raw: String): Path {
        val expanded = if (raw == "~" && userHome.isNotBlank()) {
            userHome
        } else if ((raw.startsWith("~/") || raw.startsWith("~\\")) && userHome.isNotBlank()) {
            userHome + raw.substring(1)
        } else {
            raw
        }
        return Paths.get(expanded)
    }

    private fun safePath(first: String, vararg more: String): Path? =
        runCatching { Paths.get(first, *more) }.getOrNull()
}
