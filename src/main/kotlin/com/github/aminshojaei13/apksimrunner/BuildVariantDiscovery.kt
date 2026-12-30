package com.github.aminshojaei13.apksimrunner

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.name
import kotlin.io.path.readText

/**
 * Discovers Android build variants (flavors × build types) for any Gradle project:
 * - Fast static parsing of `build.gradle.kts` / `build.gradle` (runs in milliseconds).
 * - Authoritative parsing of `./gradlew :<module>:tasks --group=build` output
 *   (covers convention plugins, `build-logic`, and dynamically registered flavors).
 */
object BuildVariantDiscovery {

    private data class FlavorEntry(val name: String, val dimension: String?)

    /**
     * Discovers all Android application modules under [gradleRoot] and parses their variants.
     */
    fun discoverFromGradleFiles(gradleRoot: Path): List<BuildVariant> {
        val modules = findAppModules(gradleRoot)
        if (modules.isEmpty()) return BuildVariant.defaultVariants("app")

        val allVariants = mutableListOf<BuildVariant>()
        for (module in modules) {
            val buildFile = findModuleBuildFile(gradleRoot, module) ?: continue
            val content = runCatching { buildFile.readText() }.getOrNull() ?: continue
            allVariants += parseBuildScript(module, content)
        }
        return sortVariants(allVariants).ifEmpty { BuildVariant.defaultVariants(modules.first()) }
    }

    /**
     * Returns module paths (without leading colon, e.g. `app`) that apply the Android application plugin.
     */
    fun findAppModules(gradleRoot: Path): List<String> {
        if (!Files.isDirectory(gradleRoot)) return emptyList()

        val candidates = linkedSetOf<String>()

        // Always check conventional `app` module first.
        if (findModuleBuildFile(gradleRoot, "app") != null) {
            candidates += "app"
        }

        // Parse settings.gradle(.kts) for include(":foo", ":bar:baz").
        val settingsFile = listOf("settings.gradle.kts", "settings.gradle")
            .map { gradleRoot.resolve(it) }
            .firstOrNull { Files.isRegularFile(it) }

        if (settingsFile != null) {
            val text = stripComments(runCatching { settingsFile.readText() }.getOrDefault(""))
            val includeRegex = Regex("""include\s*\(([^)]*)\)|include\s+([^\n]+)""")
            for (match in includeRegex.findAll(text)) {
                val rawList = match.groupValues[1].ifBlank { match.groupValues[2] }
                Regex("""["']([^"']+)["']""").findAll(rawList).forEach { m ->
                    val mod = m.groupValues[1].trim().trim(':')
                    if (mod.isNotEmpty() && findModuleBuildFile(gradleRoot, mod) != null) {
                        candidates += mod
                    }
                }
            }
        }

        val appModules = candidates.filter { mod ->
            val buildFile = findModuleBuildFile(gradleRoot, mod) ?: return@filter false
            val text = stripComments(runCatching { buildFile.readText() }.getOrDefault(""))
            isApplicationModule(text)
        }

        return appModules.ifEmpty {
            if (findModuleBuildFile(gradleRoot, "app") != null) listOf("app") else emptyList()
        }
    }

    /**
     * Parses a single module's `build.gradle` or `build.gradle.kts` content into its build variants.
     */
    fun parseBuildScript(module: String, rawScript: String): List<BuildVariant> {
        val script = stripComments(rawScript)
        val androidBlock = extractNamedBlock(script, "android") ?: script

        val dimensions = parseFlavorDimensions(androidBlock)
        val flavors = parseProductFlavors(androidBlock)
        val buildTypes = parseBuildTypes(androidBlock)

        val effectiveBuildTypes = linkedSetOf<String>().apply {
            addAll(buildTypes)
            // AGP always defines `debug` and `release` implicitly.
            add("debug")
            add("release")
        }.toList()

        val flavorCombos = buildFlavorCombinations(dimensions, flavors)

        val variants = mutableListOf<BuildVariant>()
        if (flavorCombos.isEmpty()) {
            for (bt in effectiveBuildTypes) {
                variants += BuildVariant.fromName(
                    module = module,
                    name = bt,
                    flavors = emptyList(),
                    buildType = bt,
                    source = BuildVariantSource.GRADLE_DSL
                )
            }
        } else {
            for (combo in flavorCombos) {
                for (bt in effectiveBuildTypes) {
                    val variantName = buildString {
                        combo.forEachIndexed { idx, f ->
                            if (idx == 0) append(f.replaceFirstChar { it.lowercaseChar() })
                            else append(f.replaceFirstChar { it.uppercaseChar() })
                        }
                        append(bt.replaceFirstChar { it.uppercaseChar() })
                    }
                    variants += BuildVariant.fromName(
                        module = module,
                        name = variantName,
                        flavors = combo,
                        buildType = bt,
                        source = BuildVariantSource.GRADLE_DSL
                    )
                }
            }
        }

        return sortVariants(variants)
    }

    /**
     * Parses the output of `./gradlew :<module>:tasks --group=build` into real build variants.
     *
     * Prefers AGP's explicit task description (`Assembles main output for variant <name>`),
     * falling back to `assemble<Variant>` task names while skipping aggregate/test tasks.
     */
    fun parseGradleTasksOutput(module: String, output: String): List<BuildVariant> {
        val explicitVariants = linkedSetOf<String>()
        val fallbackAssembleNames = linkedSetOf<String>()

        val agpDescRegex = Regex("""^\s*(?:[\w:-]*:)?assemble[A-Za-z0-9_]*\s+-\s+Assembles\s+(?:main\s+)?outputs?\s+for\s+variant\s+([A-Za-z0-9_]+)\s*$""")
        val taskLineRegex = Regex("""^\s*(?:[\w:-]*:)?assemble([A-Z][A-Za-z0-9_]*)(?:\s+-.*)?$""")

        val ignoredSuffixes = setOf("AndroidTest", "UnitTest", "Test", "DebugAndroidTest", "DebugUnitTest")
        val ignoredExact = setOf("assemble", "assembleAndroidTest", "assembleUnitTest")

        for (rawLine in output.lineSequence()) {
            val line = rawLine.trimEnd()
            val explicitMatch = agpDescRegex.matchEntire(line)
            if (explicitMatch != null) {
                val variantName = explicitMatch.groupValues[1].trim()
                if (variantName.isNotEmpty() && !variantName.endsWith("AndroidTest") && !variantName.endsWith("UnitTest")) {
                    explicitVariants += variantName
                }
                continue
            }

            val taskToken = line.trim().substringBefore(" ")
            if (taskToken in ignoredExact) continue
            val taskMatch = taskLineRegex.matchEntire(line) ?: continue
            val suffix = taskMatch.groupValues[1]
            if (suffix in ignoredSuffixes || suffix.endsWith("AndroidTest") || suffix.endsWith("UnitTest")) continue
            fallbackAssembleNames += suffix.replaceFirstChar { it.lowercaseChar() }
        }

        val names = if (explicitVariants.isNotEmpty()) {
            explicitVariants.toList()
        } else {
            // If flavored variants like `bazaarDebug` exist, drop aggregate `debug`/`release` tasks.
            val hasFlavoredDebug = fallbackAssembleNames.any {
                it.length > "debug".length && it.endsWith("Debug")
            }
            val hasFlavoredRelease = fallbackAssembleNames.any {
                it.length > "release".length && it.endsWith("Release")
            }
            fallbackAssembleNames.filterNot { name ->
                (hasFlavoredDebug && name == "debug") || (hasFlavoredRelease && name == "release")
            }
        }

        return sortVariants(
            names.map { name ->
                BuildVariant.fromName(
                    module = module,
                    name = name,
                    source = BuildVariantSource.GRADLE_TASKS
                )
            }
        )
    }

    /**
     * Sorts variants with debug variants first, custom build types next, and release variants last.
     */
    fun sortVariants(variants: List<BuildVariant>): List<BuildVariant> =
        variants.distinctBy { it.key }.sortedWith(
            compareBy<BuildVariant> {
                when {
                    it.isDebug -> 0
                    !it.isRelease -> 1
                    else -> 2
                }
            }.thenBy { it.module.lowercase() }
                .thenBy { it.name.lowercase() }
        )

    private fun findModuleBuildFile(gradleRoot: Path, module: String): Path? {
        val dir = gradleRoot.resolve(module.replace(':', '/'))
        return listOf("build.gradle.kts", "build.gradle")
            .map { dir.resolve(it) }
            .firstOrNull { Files.isRegularFile(it) }
    }

    private fun isApplicationModule(strippedScript: String): Boolean {
        return Regex("""\bcom\.android\.application\b""").containsMatchIn(strippedScript) ||
            Regex("""alias\s*\([^)]*android[.\w-]*application[^)]*\)""").containsMatchIn(strippedScript)
    }

    private fun parseFlavorDimensions(androidBlock: String): List<String> {
        val result = linkedSetOf<String>()
        val patterns = listOf(
            // flavorDimensions += listOf("a", "b") or flavorDimensions = ["a", "b"] or flavorDimensions("a", "b")
            Regex("""flavorDimensions\s*(?:\+?=|\()\s*(?:listOf\s*\(|mutableListOf\s*\(|\[)?([^)\n\]]*)"""),
            // flavorDimensions.add("a") / flavorDimensions.addAll(listOf("a", "b"))
            Regex("""flavorDimensions\.add(?:All)?\s*\(([^)]*)\)"""),
            // Groovy: flavorDimensions "a", "b"
            Regex("""flavorDimensions\s+["']([^"'\n]+)["'](?:\s*,\s*["']([^"'\n]+)["'])*""")
        )
        for (pattern in patterns) {
            for (match in pattern.findAll(androidBlock)) {
                val segment = match.value
                Regex("""["']([^"']+)["']""").findAll(segment).forEach { strMatch ->
                    val dim = strMatch.groupValues[1].trim()
                    if (dim.isNotEmpty()) result += dim
                }
            }
        }
        return result.toList()
    }

    private fun parseProductFlavors(androidBlock: String): List<FlavorEntry> {
        val block = extractNamedBlock(androidBlock, "productFlavors") ?: return emptyList()
        val entries = parseNamedSubBlocks(block)
        val ignoredNames = setOf("all", "each", "configureEach", "create", "register", "named", "getByName", "matching")
        return entries
            .filter { (name, _) -> name !in ignoredNames && name.isNotBlank() }
            .map { (name, body) ->
                val dim = Regex("""\bdimension\s*(?:=|\s)\s*["']([^"']+)["']""")
                    .find(body)?.groupValues?.get(1)?.trim()
                FlavorEntry(name = name, dimension = dim)
            }
    }

    private fun parseBuildTypes(androidBlock: String): List<String> {
        val block = extractNamedBlock(androidBlock, "buildTypes") ?: return emptyList()
        val ignoredNames = setOf("all", "each", "configureEach", "create", "register", "named", "getByName", "matching")
        return parseNamedSubBlocks(block)
            .map { it.first }
            .filter { it !in ignoredNames && it.isNotBlank() }
    }

    private fun buildFlavorCombinations(
        declaredDimensions: List<String>,
        flavors: List<FlavorEntry>
    ): List<List<String>> {
        if (flavors.isEmpty()) return emptyList()

        // Group flavors by dimension, preserving declaration order.
        val groups = linkedMapOf<String, MutableList<String>>()
        for (dim in declaredDimensions) {
            groups[dim] = mutableListOf()
        }
        val defaultDim = declaredDimensions.firstOrNull() ?: "__default__"
        for (flavor in flavors) {
            val dim = flavor.dimension?.takeIf { it.isNotBlank() } ?: defaultDim
            groups.getOrPut(dim) { mutableListOf() }.add(flavor.name)
        }

        val nonEmptyGroups = groups.values.filter { it.isNotEmpty() }
        if (nonEmptyGroups.isEmpty()) return emptyList()

        var combos: List<List<String>> = listOf(emptyList())
        for (group in nonEmptyGroups) {
            combos = combos.flatMap { prefix ->
                group.map { flavor -> prefix + flavor }
            }
        }
        return combos
    }

    /**
     * Parses direct child blocks inside `productFlavors { ... }` or `buildTypes { ... }`.
     * Supports both Kotlin DSL (`create("foo") { ... }`, `register("foo") { ... }`, `getByName("foo") { ... }`,
     * `named("foo") { ... }`, `debug { ... }`) and Groovy DSL (`foo { ... }`, `"foo" { ... }`).
     */
    private fun parseNamedSubBlocks(containerBody: String): List<Pair<String, String>> {
        val results = mutableListOf<Pair<String, String>>()
        val dslCallRegex = Regex("""^(?:create|register|getByName|named|maybeCreate)\s*\(\s*["']([^"']+)["']\s*\)\s*\{""")
        val simpleBlockRegex = Regex("""^["']?([A-Za-z_][A-Za-z0-9_]*)["']?\s*\{""")

        var index = 0
        val length = containerBody.length
        while (index < length) {
            // Skip whitespace and semicolons.
            while (index < length && (containerBody[index].isWhitespace() || containerBody[index] == ';')) {
                index++
            }
            if (index >= length) break

            val remaining = containerBody.substring(index)
            val dslMatch = dslCallRegex.find(remaining)
            if (dslMatch != null) {
                val name = dslMatch.groupValues[1]
                val openBrace = index + dslMatch.range.last
                val closeBrace = findMatchingBrace(containerBody, openBrace)
                if (closeBrace != -1) {
                    results += name to containerBody.substring(openBrace + 1, closeBrace)
                    index = closeBrace + 1
                    continue
                }
            }

            val simpleMatch = simpleBlockRegex.find(remaining)
            if (simpleMatch != null) {
                val name = simpleMatch.groupValues[1]
                val openBrace = index + simpleMatch.range.last
                val closeBrace = findMatchingBrace(containerBody, openBrace)
                if (closeBrace != -1) {
                    results += name to containerBody.substring(openBrace + 1, closeBrace)
                    index = closeBrace + 1
                    continue
                }
            }

            // Advance to next top-level block or end of line.
            val nextBrace = containerBody.indexOf('{', index)
            val nextNewline = containerBody.indexOf('\n', index)
            if (nextBrace != -1 && (nextNewline == -1 || nextBrace < nextNewline)) {
                val closeBrace = findMatchingBrace(containerBody, nextBrace)
                index = if (closeBrace != -1) closeBrace + 1 else nextBrace + 1
            } else if (nextNewline != -1) {
                index = nextNewline + 1
            } else {
                break
            }
        }

        return results
    }

    /**
     * Extracts the body of the first top-level block named [blockName] (`android { ... }`, `productFlavors { ... }`).
     */
    internal fun extractNamedBlock(source: String, blockName: String): String? {
        val regex = Regex("""\b$blockName\s*\{""")
        var searchStart = 0
        while (searchStart < source.length) {
            val match = regex.find(source, searchStart) ?: return null
            val openBrace = match.range.last
            // Only accept blocks that aren't nested inside strings (comments already stripped).
            val closeBrace = findMatchingBrace(source, openBrace)
            if (closeBrace == -1) return null
            // Ensure this is at depth 0 relative to `source`.
            if (braceDepthAt(source, match.range.first) == 0) {
                return source.substring(openBrace + 1, closeBrace)
            }
            searchStart = openBrace + 1
        }
        return null
    }

    private fun braceDepthAt(text: String, targetIndex: Int): Int {
        var depth = 0
        var i = 0
        var quote: Char? = null
        while (i < targetIndex && i < text.length) {
            val ch = text[i]
            if (quote != null) {
                if (ch == '\\') {
                    i += 2
                    continue
                }
                if (ch == quote) quote = null
            } else {
                when (ch) {
                    '"', '\'' -> quote = ch
                    '{' -> depth++
                    '}' -> if (depth > 0) depth--
                }
            }
            i++
        }
        return depth
    }

    private fun findMatchingBrace(text: String, openBraceIndex: Int): Int {
        var depth = 0
        var i = openBraceIndex
        var quote: Char? = null
        while (i < text.length) {
            val ch = text[i]
            if (quote != null) {
                if (ch == '\\') {
                    i += 2
                    continue
                }
                if (ch == quote) quote = null
            } else {
                when (ch) {
                    '"', '\'' -> quote = ch
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return i
                    }
                }
            }
            i++
        }
        return -1
    }

    /**
     * Strips `//` and `/* ... */` comments while preserving string literals.
     */
    internal fun stripComments(input: String): String {
        val out = StringBuilder(input.length)
        var i = 0
        var quote: Char? = null
        while (i < input.length) {
            val ch = input[i]
            val next = if (i + 1 < input.length) input[i + 1] else '\u0000'
            if (quote != null) {
                out.append(ch)
                if (ch == '\\' && i + 1 < input.length) {
                    out.append(next)
                    i += 2
                    continue
                }
                if (ch == quote) quote = null
                i++
            } else {
                when {
                    ch == '"' || ch == '\'' -> {
                        quote = ch
                        out.append(ch)
                        i++
                    }
                    ch == '/' && next == '/' -> {
                        i += 2
                        while (i < input.length && input[i] != '\n') i++
                    }
                    ch == '/' && next == '*' -> {
                        i += 2
                        while (i + 1 < input.length && !(input[i] == '*' && input[i + 1] == '/')) {
                            if (input[i] == '\n') out.append('\n')
                            i++
                        }
                        i += 2
                    }
                    else -> {
                        out.append(ch)
                        i++
                    }
                }
            }
        }
        return out.toString()
    }
}
