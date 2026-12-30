package com.github.aminshojaei13.apksimrunner

import com.google.gson.JsonParser
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.util.concurrent.TimeUnit

data class DeviceInventory(
    val executable: Path,
    val resolutionSource: String,
    val version: String?,
    val devices: List<ApksimDevice>,
    val avdSummary: List<String>,
    val warnings: List<String>
)

data class CommandResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String
)

/**
 * Thin wrapper around the local `apksim` CLI.
 * All methods are blocking and must be called off the EDT.
 */
class ApksimCliClient(
    private val resolver: ApksimExecutableResolver = ApksimExecutableResolver(),
    private val os: HostOs = HostOs.detect()
) {
    /**
     * Queries `apksim --version`, `apksim skin list --json`, and optionally `apksim avd list`.
     * Always includes the built-in `--device` profiles documented in `apksim --help`.
     */
    fun loadDevices(overridePath: String?, checkAvds: Boolean): DeviceInventory {
        val executableResult = resolver.resolve(overridePath)
        val found = when (executableResult) {
            is ResolutionResult.Found -> executableResult
            is ResolutionResult.Missing -> throw ApksimCliException(executableResult.reason)
        }

        val warnings = mutableListOf<String>()

        val version = runCatching {
            val res = runQuick(found.executable, listOf("--version"), timeoutSeconds = 10)
            if (res.exitCode == 0) res.stdout.trim().lineSequence().firstOrNull()?.trim() else null
        }.getOrNull()

        val skins = try {
            val res = runQuick(found.executable, listOf("skin", "list", "--json"), timeoutSeconds = 15)
            if (res.exitCode == 0) {
                parseSkinsJson(res.stdout)
            } else {
                warnings += "apksim skin list --json exited with ${res.exitCode}: ${res.stderr.ifBlank { res.stdout }.trim()}"
                emptyList()
            }
        } catch (t: Throwable) {
            warnings += "Could not query apksim skins: ${t.message ?: t::class.simpleName}"
            emptyList()
        }

        val avdLines = if (checkAvds) {
            runCatching {
                val res = runQuick(found.executable, listOf("avd", "list"), timeoutSeconds = 10)
                if (res.exitCode == 0) {
                    parseAvdList(res.stdout)
                } else {
                    emptyList()
                }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val devices = skins + ApksimDevice.BUILT_IN_PROFILES

        return DeviceInventory(
            executable = found.executable,
            resolutionSource = found.source,
            version = version,
            devices = devices,
            avdSummary = avdLines,
            warnings = warnings
        )
    }

    /**
     * Resolves the `apksim` executable without spawning any subprocesses.
     */
    fun resolveExecutable(overridePath: String?): Path {
        return when (val res = resolver.resolve(overridePath)) {
            is ResolutionResult.Found -> res.executable
            is ResolutionResult.Missing -> throw ApksimCliException(res.reason)
        }
    }

    /**
     * Checks the resolved binary with `--version`.
     */
    fun testExecutable(overridePath: String?): Pair<Path, String> {
        val found = when (val res = resolver.resolve(overridePath)) {
            is ResolutionResult.Found -> res
            is ResolutionResult.Missing -> throw ApksimCliException(res.reason)
        }
        val cmdRes = runQuick(found.executable, listOf("--version"), timeoutSeconds = 10)
        if (cmdRes.exitCode != 0) {
            val detail = (cmdRes.stderr.ifBlank { cmdRes.stdout }).trim()
            throw ApksimCliException("apksim --version failed (exit ${cmdRes.exitCode}): $detail")
        }
        val versionText = cmdRes.stdout.trim().ifBlank { "OK (no version output)" }
        return found.executable to versionText
    }

    /**
     * Builds the full launch command line for running an APK on the selected device.
     */
    fun buildLaunchCommand(
        executable: Path,
        device: ApksimDevice,
        apkPath: Path,
        windowMode: String,
        extraArgs: String
    ): List<String> {
        val command = mutableListOf<String>()
        command += resolver.commandPrefix(executable)
        command += device.toLaunchArgs()

        val resolvedWindowMode = resolveWindowMode(windowMode, os)
        if (resolvedWindowMode != null) {
            command += "--window"
            command += resolvedWindowMode
        }

        command += splitCommandArgs(extraArgs)
        command += apkPath.toAbsolutePath().normalize().toString()
        return command
    }

    /**
     * Starts `apksim` to launch [apkPath] on [device] and streams stdout/stderr lines to [onLine].
     * Returns the started [Process] so the caller can monitor or cancel it.
     */
    fun startLaunch(
        executable: Path,
        device: ApksimDevice,
        apkPath: Path,
        workingDir: Path,
        windowMode: String,
        extraArgs: String,
        ownerLabel: String? = null,
        threadName: String = "apksim-output-reader",
        onCommandLine: (String) -> Unit,
        onLine: (String) -> Unit
    ): Process {
        val command = buildLaunchCommand(executable, device, apkPath, windowMode, extraArgs)
        onCommandLine(command.joinToString(" ") { quoteForDisplay(it) })

        val builder = ProcessBuilder(command)
            .directory(workingDir.toFile())
            .redirectErrorStream(true)

        val env = builder.environment()
        env.putAll(resolver.augmentedEnvironment(env))
        if (!ownerLabel.isNullOrBlank() && env["APKSIM_OWNER"].isNullOrBlank()) {
            env["APKSIM_OWNER"] = ownerLabel
        }

        val process = builder.start()
        Thread({
            try {
                BufferedReader(InputStreamReader(process.inputStream, StandardCharsets.UTF_8)).useLines { lines ->
                    lines.forEach { onLine(it) }
                }
            } catch (_: Throwable) {
                // Stream closed on process termination.
            }
        }, threadName).apply {
            isDaemon = true
            start()
        }
        return process
    }

    private fun runQuick(executable: Path, args: List<String>, timeoutSeconds: Long): CommandResult {
        val command = resolver.commandPrefix(executable) + args
        val builder = ProcessBuilder(command)
        val env = builder.environment()
        env.putAll(resolver.augmentedEnvironment(env))

        val process = builder.start()
        val stdoutBuilder = StringBuilder()
        val stderrBuilder = StringBuilder()

        val outThread = Thread({
            runCatching {
                stdoutBuilder.append(process.inputStream.bufferedReader(StandardCharsets.UTF_8).readText())
            }
        }, "apksim-stdout").apply { isDaemon = true; start() }

        val errThread = Thread({
            runCatching {
                stderrBuilder.append(process.errorStream.bufferedReader(StandardCharsets.UTF_8).readText())
            }
        }, "apksim-stderr").apply { isDaemon = true; start() }

        val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            throw ApksimCliException("Command timed out after ${timeoutSeconds}s: ${command.joinToString(" ")}")
        }
        outThread.join(1000)
        errThread.join(1000)

        return CommandResult(
            exitCode = process.exitValue(),
            stdout = stdoutBuilder.toString(),
            stderr = stderrBuilder.toString()
        )
    }

    companion object {
        const val WINDOW_MODE_AUTO = "auto"
        const val WINDOW_MODE_DEFAULT = "default"
        val WINDOW_MODES = listOf(WINDOW_MODE_AUTO, "front", "canvas", "nofocus", "background", WINDOW_MODE_DEFAULT)

        /**
         * Resolves `--window` value for the current OS.
         * On macOS, `apksim` defaults to `canvas` (menu bar), so `auto` passes `front`
         * so the app window opens immediately after launching from Android Studio.
         */
        fun resolveWindowMode(configured: String, os: HostOs = HostOs.detect()): String? {
            return when (configured.trim().lowercase()) {
                "", WINDOW_MODE_AUTO -> if (os == HostOs.MAC) "front" else null
                WINDOW_MODE_DEFAULT, "none", "omit" -> null
                else -> configured.trim().lowercase()
            }
        }

        /**
         * Parses the JSON array returned by `apksim skin list --json`.
         */
        fun parseSkinsJson(json: String): List<ApksimDevice> {
            val trimmed = json.trim()
            if (trimmed.isEmpty()) return emptyList()

            val element = runCatching { JsonParser.parseString(trimmed) }.getOrNull() ?: return emptyList()
            if (!element.isJsonArray) return emptyList()

            val result = mutableListOf<ApksimDevice>()
            for (item in element.asJsonArray) {
                if (!item.isJsonObject) continue
                val obj = item.asJsonObject
                val name = obj.get("name")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                if (name.isEmpty()) continue
                val title = obj.get("title")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty().ifEmpty { name }
                val kind = obj.get("kind")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()

                val resLabel = obj.get("deviceResolved")?.takeIf { it.isJsonObject }?.asJsonObject?.let { res ->
                    val w = res.get("widthPx")?.takeIf { !it.isJsonNull }?.asInt
                    val h = res.get("heightPx")?.takeIf { !it.isJsonNull }?.asInt
                    if (w != null && h != null) "${w}x${h}" else null
                }

                result += ApksimDevice(
                    id = name,
                    title = title,
                    kind = kind,
                    source = ApksimDeviceSource.SKIN,
                    resolutionLabel = resLabel
                )
            }
            return result
        }

        /**
         * Extracts non-empty AVD lines from `apksim avd list`, ignoring the "no apksim AVDs" notice.
         */
        fun parseAvdList(output: String): List<String> {
            return output.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .filterNot { it.startsWith("no apksim AVDs", ignoreCase = true) }
                .toList()
        }

        /**
         * Splits optional CLI argument string respecting single and double quotes.
         */
        fun splitCommandArgs(raw: String): List<String> {
            val tokens = mutableListOf<String>()
            val current = StringBuilder()
            var quote: Char? = null
            var escaping = false

            for (ch in raw) {
                when {
                    escaping -> {
                        current.append(ch)
                        escaping = false
                    }
                    ch == '\\' && quote != '\'' -> escaping = true
                    quote != null && ch == quote -> quote = null
                    quote == null && (ch == '"' || ch == '\'') -> quote = ch
                    quote == null && ch.isWhitespace() -> {
                        if (current.isNotEmpty()) {
                            tokens += current.toString()
                            current.setLength(0)
                        }
                    }
                    else -> current.append(ch)
                }
            }
            if (escaping) current.append('\\')
            if (current.isNotEmpty()) {
                tokens += current.toString()
            }
            return tokens
        }

        private fun quoteForDisplay(arg: String): String =
            if (arg.any { it.isWhitespace() }) "\"$arg\"" else arg
    }
}

class ApksimCliException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
