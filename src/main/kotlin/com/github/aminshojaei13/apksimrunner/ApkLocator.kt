package com.github.aminshojaei13.apksimrunner

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.name

/**
 * Locates the debug APK produced by `./gradlew assembleDebug`.
 */
object ApkLocator {
    private val SKIP_DIRS = setOf(".git", ".gradle", ".idea", ".intellijPlatform", "src", "node_modules")

    /**
     * Locates APKs generated for a specific [BuildVariant] (flavor + build type).
     *
     * Checks `<module>/build/outputs/apk/<flavorDir>/<buildType>/` first (standard AGP layout),
     * then scans `<module>/build/outputs/apk/` for matching variant directories or filenames
     * (handles multi-dimension flavors regardless of whether they're flattened or nested).
     */
    fun findApksForVariant(gradleRoot: Path, variant: BuildVariant): List<Path> {
        if (!Files.isDirectory(gradleRoot)) return emptyList()

        val moduleDir = if (variant.module.isBlank()) {
            gradleRoot
        } else {
            gradleRoot.resolve(variant.module.replace(':', '/'))
        }
        val apkRoot = moduleDir.resolve("build/outputs/apk")
        if (!Files.isDirectory(apkRoot)) return emptyList()

        val candidates = mutableListOf<Path>()

        // 1. Direct AGP output directory check.
        val directDir = if (variant.flavorDir.isNotBlank()) {
            apkRoot.resolve(variant.flavorDir).resolve(variant.buildType)
        } else {
            apkRoot.resolve(variant.buildType)
        }
        collectApksInDir(directDir, candidates)

        // 2. Fallback scan under `<module>/build/outputs/apk/` matching variant flavorDir + buildType.
        val targetFlavorLower = variant.flavorDir.lowercase()
        val targetBuildTypeLower = variant.buildType.lowercase()
        val targetVariantNameLower = variant.name.lowercase()
        val flavorPartsLower = variant.flavors.map { it.lowercase() }.filter { it.isNotEmpty() }

        runCatching {
            Files.walk(apkRoot, 6).use { stream ->
                stream
                    .filter { path ->
                        if (!Files.isRegularFile(path)) return@filter false
                        if (!path.extension.equals("apk", ignoreCase = true)) return@filter false
                        val rel = apkRoot.relativize(path)
                        val segments = (0 until rel.nameCount).map { rel.getName(it).toString().lowercase() }
                        val fileName = segments.lastOrNull().orEmpty()
                        if (segments.any { it == "androidtest" } || fileName.contains("androidtest")) return@filter false

                        val dirSegments = segments.dropLast(1)
                        val hasBuildType = dirSegments.any { it == targetBuildTypeLower }
                        if (!hasBuildType) return@filter false

                        if (targetFlavorLower.isEmpty()) {
                            dirSegments.size == 1 && dirSegments.first() == targetBuildTypeLower
                        } else {
                            val dirJoined = dirSegments.filterNot { it == targetBuildTypeLower }.joinToString("")
                            val matchesDir = dirJoined == targetFlavorLower
                            val matchesParts = flavorPartsLower.isNotEmpty() && flavorPartsLower.all { part ->
                                dirSegments.any { it.contains(part) }
                            }
                            val matchesVariantName = fileName.contains(targetVariantNameLower)
                            matchesDir || matchesParts || matchesVariantName
                        }
                    }
                    .forEach { path ->
                        if (path !in candidates) {
                            candidates.add(path)
                        }
                    }
            }
        }

        return sortCandidates(gradleRoot, candidates)
    }

    /**
     * Returns candidate debug APKs ordered from most likely to least likely:
     * 1. `*.apk` in `app/build/outputs/apk/debug/`
     * 2. `*.apk` in any other `<module>/build/outputs/apk/debug/` or `<module>/build/outputs/apk/<flavor>/debug/`
     * 3. `*.apk` in root `build/outputs/apk/debug/`
     *
     * AndroidTest APKs are always excluded.
     */
    fun findDebugApks(projectDir: Path): List<Path> {
        if (!Files.isDirectory(projectDir)) return emptyList()

        val candidates = mutableListOf<Path>()

        // Fast direct checks for the common Android layout.
        val directAppDebug = projectDir.resolve("app/build/outputs/apk/debug")
        collectApksInDir(directAppDebug, candidates)

        // Scan up to depth 8 for multi-module or flavor debug APKs
        // (e.g. feature/sub/build/outputs/apk/prod/debug/app-prod-debug.apk).
        runCatching {
            Files.walk(projectDir, 8).use { stream ->
                stream
                    .filter { path ->
                        if (!Files.isRegularFile(path)) return@filter false
                        if (!path.extension.equals("apk", ignoreCase = true)) return@filter false
                        val rel = projectDir.relativize(path)
                        if (rel.any { it.toString() in SKIP_DIRS }) return@filter false
                        isDebugApkPath(rel)
                    }
                    .forEach { path ->
                        if (path !in candidates) {
                            candidates.add(path)
                        }
                    }
            }
        }

        return sortCandidates(projectDir, candidates)
    }

    private fun sortCandidates(baseDir: Path, candidates: List<Path>): List<Path> =
        candidates.distinctBy { it.toAbsolutePath().normalize() }.sortedWith(
            compareByDescending<Path> { isAppModule(baseDir, it) }
                .thenByDescending { !it.name.contains("unaligned", ignoreCase = true) }
                .thenByDescending { !it.name.contains("unsigned", ignoreCase = true) }
                .thenByDescending { runCatching { it.getLastModifiedTime().toMillis() }.getOrDefault(0L) }
        )

    /**
     * Finds the directory containing the Gradle wrapper (`gradlew` / `gradlew.bat`).
     * Checks the project root first, then `android/` (for Flutter / React Native repos).
     */
    fun findGradleRoot(projectDir: Path, os: HostOs = HostOs.detect()): Path? {
        val wrapperName = if (os == HostOs.WINDOWS) "gradlew.bat" else "gradlew"
        val direct = projectDir.resolve(wrapperName)
        if (Files.isRegularFile(direct)) return projectDir

        val androidSub = projectDir.resolve("android").resolve(wrapperName)
        if (Files.isRegularFile(androidSub)) return projectDir.resolve("android")

        return null
    }

    private fun collectApksInDir(dir: Path, out: MutableList<Path>) {
        if (!Files.isDirectory(dir)) return
        runCatching {
            Files.list(dir).use { stream ->
                stream
                    .filter { Files.isRegularFile(it) && it.extension.equals("apk", ignoreCase = true) }
                    .filter { !it.name.contains("androidTest", ignoreCase = true) }
                    .forEach { out.add(it) }
            }
        }
    }

    private fun isDebugApkPath(relativePath: Path): Boolean {
        val fileName = relativePath.name.lowercase()
        if (fileName.contains("androidtest")) return false
        val segments = (0 until relativePath.nameCount).map { relativePath.getName(it).toString().lowercase() }
        val apkIndex = segments.indexOf("apk")
        if (apkIndex < 2) return false
        if (segments[apkIndex - 2] != "build" || segments[apkIndex - 1] != "outputs") return false
        val variantSegments = segments.subList(apkIndex + 1, segments.size - 1)
        if (variantSegments.any { it == "androidtest" }) return false
        return variantSegments.any { it == "debug" } || fileName.contains("-debug")
    }

    private fun isAppModule(projectDir: Path, apk: Path): Boolean {
        val rel = runCatching { projectDir.relativize(apk) }.getOrNull() ?: return false
        return rel.nameCount > 0 && rel.getName(0).toString().equals("app", ignoreCase = true)
    }
}
