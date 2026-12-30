package com.github.aminshojaei13.apksimrunner

enum class ApksimDeviceSource {
    /** A stored skin returned by `apksim skin list --json` (launched via `--skin <id>`). */
    SKIN,

    /** A built-in generic device profile from `apksim --help` (launched via `--device <id>`). */
    PROFILE
}

data class ApksimDevice(
    val id: String,
    val title: String,
    val kind: String,
    val source: ApksimDeviceSource,
    val resolutionLabel: String? = null
) {
    /** CLI arguments used to select this device when launching an APK. */
    fun toLaunchArgs(): List<String> = when (source) {
        ApksimDeviceSource.SKIN -> listOf("--skin", id)
        ApksimDeviceSource.PROFILE -> listOf("--device", id)
    }

    val displayName: String
        get() = buildString {
            append(title)
            val meta = mutableListOf<String>()
            if (kind.isNotBlank() && !kind.equals(title, ignoreCase = true)) {
                meta += kind
            }
            if (!resolutionLabel.isNullOrBlank()) {
                meta += resolutionLabel
            }
            if (source == ApksimDeviceSource.PROFILE) {
                meta += "profile"
            }
            if (meta.isNotEmpty()) {
                append(" (")
                append(meta.joinToString(", "))
                append(")")
            }
        }

    override fun toString(): String = displayName

    companion object {
        /**
         * Generic `--device` profiles documented in `apksim --help`.
         * Always available even if no custom skins are installed.
         */
        val BUILT_IN_PROFILES: List<ApksimDevice> = listOf(
            ApksimDevice(id = "phone", title = "Phone", kind = "default", source = ApksimDeviceSource.PROFILE),
            ApksimDevice(id = "foldable", title = "Foldable", kind = "foldable", source = ApksimDeviceSource.PROFILE),
            ApksimDevice(id = "tablet", title = "Tablet", kind = "tablet", source = ApksimDeviceSource.PROFILE),
            ApksimDevice(id = "desktop", title = "Desktop", kind = "desktop", source = ApksimDeviceSource.PROFILE),
            ApksimDevice(id = "tv", title = "TV", kind = "tv", source = ApksimDeviceSource.PROFILE)
        )
    }
}
