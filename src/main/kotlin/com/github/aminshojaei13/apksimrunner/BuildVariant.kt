package com.github.aminshojaei13.apksimrunner

enum class BuildVariantSource {
    /** Discovered quickly by parsing `build.gradle(.kts)` files. */
    GRADLE_DSL,

    /** Discovered directly from `./gradlew :<module>:tasks --group=build`. */
    GRADLE_TASKS,

    /** Default AGP fallback when no build script could be parsed. */
    DEFAULT
}

data class BuildVariant(
    /** Gradle module path without leading colon, e.g. `"app"`. */
    val module: String,
    /** AGP variant name, e.g. `"bazaarDebug"`, `"freeProdStaging"`, `"debug"`. */
    val name: String,
    /** Full Gradle task to invoke, e.g. `":app:assembleBazaarDebug"`. */
    val gradleTask: String,
    /** Flavor names in dimension order (empty when the project has no flavors). */
    val flavors: List<String> = emptyList(),
    /** Build type name, e.g. `"debug"`, `"release"`, `"staging"`. */
    val buildType: String = inferBuildType(name),
    /** Combined flavor directory segment under `build/outputs/apk/`, e.g. `"bazaar"` or `"freeProd"`. */
    val flavorDir: String = combineFlavorDir(flavors),
    val source: BuildVariantSource = BuildVariantSource.GRADLE_DSL
) {
    val isDebug: Boolean
        get() = buildType.equals("debug", ignoreCase = true)

    val isRelease: Boolean
        get() = buildType.equals("release", ignoreCase = true)

    /** Unique stable key for remembering the selected variant per project. */
    val key: String
        get() = "$module:$name"

    val displayName: String
        get() = name

    override fun toString(): String = displayName

    companion object {
        fun fromName(
            module: String,
            name: String,
            flavors: List<String> = emptyList(),
            buildType: String = inferBuildType(name),
            source: BuildVariantSource = BuildVariantSource.GRADLE_DSL
        ): BuildVariant {
            val cleanModule = module.trim().trim(':')
            val capitalized = name.replaceFirstChar { it.uppercaseChar() }
            val task = if (cleanModule.isEmpty()) "assemble$capitalized" else ":$cleanModule:assemble$capitalized"
            val effectiveFlavorDir = if (flavors.isNotEmpty()) {
                combineFlavorDir(flavors)
            } else if (name.length > buildType.length && name.endsWith(buildType, ignoreCase = true)) {
                name.substring(0, name.length - buildType.length)
            } else {
                ""
            }
            return BuildVariant(
                module = cleanModule,
                name = name,
                gradleTask = task,
                flavors = flavors,
                buildType = buildType,
                flavorDir = effectiveFlavorDir,
                source = source
            )
        }

        fun combineFlavorDir(flavors: List<String>): String {
            if (flavors.isEmpty()) return ""
            return buildString {
                flavors.forEachIndexed { index, flavor ->
                    val clean = flavor.trim()
                    if (clean.isEmpty()) return@forEachIndexed
                    if (isEmpty()) {
                        append(clean.replaceFirstChar { it.lowercaseChar() })
                    } else {
                        append(clean.replaceFirstChar { it.uppercaseChar() })
                    }
                }
            }
        }

        fun inferBuildType(variantName: String): String {
            val lower = variantName.lowercase()
            return when {
                lower.endsWith("debug") -> "debug"
                lower.endsWith("release") -> "release"
                else -> {
                    val lastUpper = variantName.indexOfLast { it.isUpperCase() }
                    if (lastUpper > 0) variantName.substring(lastUpper).replaceFirstChar { it.lowercaseChar() }
                    else variantName
                }
            }
        }

        fun defaultVariants(module: String = "app"): List<BuildVariant> = listOf(
            fromName(module = module, name = "debug", buildType = "debug", source = BuildVariantSource.DEFAULT),
            fromName(module = module, name = "release", buildType = "release", source = BuildVariantSource.DEFAULT)
        )
    }
}
