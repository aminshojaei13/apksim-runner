package com.github.aminshojaei13.apksimrunner

import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * Runs Gradle tasks (default: `assembleDebug`) using the project's Gradle wrapper
 * asynchronously off the EDT, streaming output line-by-line.
 */
class GradleBuildRunner(
    private val resolver: ApksimExecutableResolver = ApksimExecutableResolver(),
    private val os: HostOs = HostOs.detect()
) {
    /**
     * Starts `./gradlew <task>` (or `gradlew.bat <task>` on Windows) in [gradleRoot].
     * Caller can keep the returned [Process] reference to cancel the build.
     */
    fun startBuild(
        gradleRoot: Path,
        taskArgs: List<String>,
        onNote: (String) -> Unit,
        onLine: (String) -> Unit
    ): Process {
        val wrapper = if (os == HostOs.WINDOWS) {
            gradleRoot.resolve("gradlew.bat")
        } else {
            gradleRoot.resolve("gradlew")
        }
        if (!Files.isRegularFile(wrapper)) {
            throw ApksimCliException("Gradle wrapper not found at ${wrapper.toAbsolutePath()}")
        }

        val command = if (os == HostOs.WINDOWS) {
            listOf("cmd.exe", "/c", wrapper.toAbsolutePath().toString()) + taskArgs
        } else {
            // Use sh if executable bit was stripped when cloning/unzipping.
            if (Files.isExecutable(wrapper)) {
                listOf(wrapper.toAbsolutePath().toString()) + taskArgs
            } else {
                listOf("sh", wrapper.toAbsolutePath().toString()) + taskArgs
            }
        }

        val builder = ProcessBuilder(command)
            .directory(gradleRoot.toFile())
            .redirectErrorStream(true)

        val env = builder.environment()
        env.putAll(resolver.augmentedEnvironment(env))

        // If the IDE was launched without JAVA_HOME in the environment, fall back to the IDE's JBR
        // so Gradle can still run instead of failing with "Unable to locate a Java Runtime".
        val hasJavaHome = !env["JAVA_HOME"].isNullOrBlank()
        if (!hasJavaHome) {
            val ideJavaHome = System.getProperty("java.home")
            if (!ideJavaHome.isNullOrBlank()) {
                env["JAVA_HOME"] = ideJavaHome
                onNote("JAVA_HOME is not set; using IDE bundled JDK: $ideJavaHome")
            }
        }

        onNote("Running: ${command.joinToString(" ")} (in ${gradleRoot.toAbsolutePath()})")

        val process = builder.start()
        val readerThread = Thread({
            try {
                BufferedReader(InputStreamReader(process.inputStream, StandardCharsets.UTF_8)).useLines { lines ->
                    lines.forEach { onLine(it) }
                }
            } catch (_: Throwable) {
                // Stream closed on process termination.
            }
        }, "apksim-gradle-reader").apply {
            isDaemon = true
            start()
        }

        // Track completion only via process.waitFor(); reader thread is daemon and joins when caller waits.
        return process
    }

    /**
     * Runs a Gradle command (e.g. `:app:tasks --group=build`) and captures its combined output.
     * Blocks until completion or timeout; must be called off the EDT.
     */
    fun runAndCapture(
        gradleRoot: Path,
        taskArgs: List<String>,
        timeoutSeconds: Long = 120,
        onNote: (String) -> Unit = {}
    ): CommandResult {
        val output = StringBuilder()
        val process = startBuild(
            gradleRoot = gradleRoot,
            taskArgs = taskArgs,
            onNote = onNote,
            onLine = { line ->
                synchronized(output) {
                    output.appendLine(line)
                }
            }
        )
        val finished = process.waitFor(timeoutSeconds, java.util.concurrent.TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            throw ApksimCliException("Gradle command timed out after ${timeoutSeconds}s.")
        }
        // Brief pause for daemon reader to flush final buffered lines.
        Thread.sleep(100)
        val text = synchronized(output) { output.toString() }
        return CommandResult(
            exitCode = process.exitValue(),
            stdout = text,
            stderr = ""
        )
    }
}
