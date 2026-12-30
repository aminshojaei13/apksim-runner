package com.github.aminshojaei13.apksimrunner.ui

import com.github.aminshojaei13.apksimrunner.ApkLocator
import com.github.aminshojaei13.apksimrunner.ApksimCliClient
import com.github.aminshojaei13.apksimrunner.ApksimDevice
import com.github.aminshojaei13.apksimrunner.ApksimDeviceSource
import com.github.aminshojaei13.apksimrunner.BuildVariant
import com.github.aminshojaei13.apksimrunner.BuildVariantDiscovery
import com.github.aminshojaei13.apksimrunner.GradleBuildRunner
import com.github.aminshojaei13.apksimrunner.settings.ApksimProjectState
import com.github.aminshojaei13.apksimrunner.settings.ApksimSettingsConfigurable
import com.github.aminshojaei13.apksimrunner.settings.ApksimSettingsState
import com.intellij.icons.AllIcons
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.FlowLayout
import java.nio.file.Path
import java.nio.file.Paths
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.swing.BoxLayout
import javax.swing.DefaultComboBoxModel
import javax.swing.JButton
import javax.swing.JPanel
import javax.swing.SwingConstants

class ApksimToolWindowPanel(private val project: Project) : JPanel(BorderLayout()), Disposable {

    private val cliClient = ApksimCliClient()
    private val gradleRunner = GradleBuildRunner()
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm:ss")

    private val deviceModel = DefaultComboBoxModel<ApksimDevice>()
    private val deviceCombo = ComboBox(deviceModel)
    private val refreshButton = createIconButton(AllIcons.Actions.Refresh, "Refresh apksim device list and build variants")
    private val settingsButton = createIconButton(AllIcons.General.Settings, "Open apksim Runner settings")

    private val variantModel = DefaultComboBoxModel<BuildVariant>()
    private val variantCombo = ComboBox(variantModel)
    private val syncVariantsButton = createIconButton(
        AllIcons.Actions.ForceRefresh,
        "Query Gradle tasks to discover dynamic build variants (e.g. from convention plugins)"
    )

    private val clearLogButton = createIconButton(AllIcons.Actions.GC, "Clear output log")
    private val runButton = JButton("Build & Run on apksim", AllIcons.Actions.Execute)
    private val stopButton = JButton("Stop", AllIcons.Actions.Suspend)
    private val statusLabel = JBLabel("Ready", SwingConstants.LEFT)

    private val logArea = JBTextArea().apply {
        isEditable = false
        lineWrap = true
        wrapStyleWord = false
        font = JBUI.Fonts.create("Monospaced", 12)
        margin = JBUI.insets(6)
    }

    private val isBusy = AtomicBoolean(false)
    private val isRefreshing = AtomicBoolean(false)
    private val isSyncingVariants = AtomicBoolean(false)
    private val cancelRequested = AtomicBoolean(false)
    private val activeProcess = AtomicReference<Process?>(null)
    private val resolvedExecutable = AtomicReference<Path?>(null)
    @Volatile
    private var disposed = false

    init {
        border = JBUI.Borders.empty(6)
        buildUi()
        wireListeners()
        refreshVariantsFromFiles()
        refreshDevices()
    }

    private fun buildUi() {
        val topContainer = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            border = JBUI.Borders.emptyBottom(6)
        }

        val labelWidth = JBUI.scale(52)

        // Row 1: Device selector + Refresh + Settings
        val deviceRow = JPanel(BorderLayout(4, 0)).apply {
            border = JBUI.Borders.emptyBottom(4)
            val deviceLabel = JBLabel("Device:").apply {
                preferredSize = Dimension(labelWidth, preferredSize.height)
            }
            deviceCombo.minimumSize = Dimension(120, deviceCombo.preferredSize.height)
            val rightButtons = JPanel(FlowLayout(FlowLayout.RIGHT, 2, 0)).apply {
                add(refreshButton)
                add(settingsButton)
            }
            add(deviceLabel, BorderLayout.WEST)
            add(deviceCombo, BorderLayout.CENTER)
            add(rightButtons, BorderLayout.EAST)
        }

        // Row 2: Build variant selector + Sync from Gradle
        val variantRow = JPanel(BorderLayout(4, 0)).apply {
            border = JBUI.Borders.emptyBottom(6)
            val variantLabel = JBLabel("Variant:").apply {
                preferredSize = Dimension(labelWidth, preferredSize.height)
            }
            variantCombo.minimumSize = Dimension(120, variantCombo.preferredSize.height)
            val rightButtons = JPanel(FlowLayout(FlowLayout.RIGHT, 2, 0)).apply {
                add(syncVariantsButton)
            }
            add(variantLabel, BorderLayout.WEST)
            add(variantCombo, BorderLayout.CENTER)
            add(rightButtons, BorderLayout.EAST)
        }

        // Row 3: Build & Run + Stop + Clear
        val actionRow = JPanel(BorderLayout(4, 0)).apply {
            val leftButtons = JPanel(FlowLayout(FlowLayout.LEFT, 4, 0)).apply {
                add(runButton)
                stopButton.isEnabled = false
                add(stopButton)
            }
            add(leftButtons, BorderLayout.WEST)
            add(clearLogButton, BorderLayout.EAST)
        }

        topContainer.add(deviceRow)
        topContainer.add(variantRow)
        topContainer.add(actionRow)

        val scrollPane = JBScrollPane(logArea).apply {
            border = JBUI.Borders.customLine(JBColor.border(), 1)
        }

        val statusBar = JPanel(BorderLayout()).apply {
            border = JBUI.Borders.emptyTop(4)
            statusLabel.foreground = UIUtil.getContextHelpForeground()
            add(statusLabel, BorderLayout.CENTER)
        }

        add(topContainer, BorderLayout.NORTH)
        add(scrollPane, BorderLayout.CENTER)
        add(statusBar, BorderLayout.SOUTH)
    }

    private fun wireListeners() {
        refreshButton.addActionListener {
            refreshVariantsFromFiles()
            refreshDevices()
        }
        syncVariantsButton.addActionListener {
            syncVariantsFromGradle()
        }
        settingsButton.addActionListener {
            ShowSettingsUtil.getInstance().showSettingsDialog(project, ApksimSettingsConfigurable::class.java)
            updateRunButtonTooltip()
        }
        clearLogButton.addActionListener {
            logArea.text = ""
        }
        deviceCombo.addActionListener {
            val selected = deviceCombo.selectedItem as? ApksimDevice
            if (selected != null) {
                ApksimSettingsState.getInstance().state.lastSelectedDeviceId = selected.id
                updateRunButtonTooltip()
            }
        }
        variantCombo.addActionListener {
            val selected = variantCombo.selectedItem as? BuildVariant
            if (selected != null) {
                ApksimProjectState.getInstance(project).state.lastSelectedVariantKey = selected.key
                updateRunButtonTooltip()
            }
        }
        runButton.addActionListener { buildAndRun() }
        stopButton.addActionListener { stopActiveProcess() }
    }

    private fun updateRunButtonTooltip() {
        val overrideTask = ApksimSettingsState.getInstance().state.gradleTask.trim()
        val variant = variantCombo.selectedItem as? BuildVariant
        val device = deviceCombo.selectedItem as? ApksimDevice
        val taskLabel = when {
            overrideTask.isNotEmpty() -> overrideTask
            variant != null -> variant.gradleTask
            else -> "assembleDebug"
        }
        val deviceLabel = device?.title ?: "selected device"
        runButton.toolTipText = "Runs $taskLabel and launches the APK on $deviceLabel"
        variantCombo.toolTipText = variant?.let { "Task: ${it.gradleTask}" } ?: "Select a build variant"
    }

    private fun refreshVariantsFromFiles() {
        val basePathStr = project.basePath ?: return
        val projectDir = Paths.get(basePathStr)
        val savedKey = ApksimProjectState.getInstance(project).state.lastSelectedVariantKey

        ApplicationManager.getApplication().executeOnPooledThread {
            val gradleRoot = ApkLocator.findGradleRoot(projectDir) ?: return@executeOnPooledThread
            val variants = BuildVariantDiscovery.discoverFromGradleFiles(gradleRoot)
            runOnEdt {
                updateVariantCombo(variants, savedKey)
                val summary = variants.joinToString(", ") { it.name }
                appendLog("Detected ${variants.size} build variant(s): $summary")
            }
        }
    }

    private fun syncVariantsFromGradle() {
        val basePathStr = project.basePath
        if (basePathStr.isNullOrBlank()) {
            appendLog("ERROR: Project base directory could not be determined.")
            return
        }
        val projectDir = Paths.get(basePathStr)
        if (!isSyncingVariants.compareAndSet(false, true)) return

        val savedKey = ApksimProjectState.getInstance(project).state.lastSelectedVariantKey
        runOnEdt {
            syncVariantsButton.isEnabled = false
            setStatus("Syncing variants from Gradle...")
        }

        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                val gradleRoot = ApkLocator.findGradleRoot(projectDir)
                    ?: throw IllegalStateException(
                        "Could not find gradlew / gradlew.bat in ${projectDir.toAbsolutePath()} (or its android/ subdirectory)."
                    )

                val modules = BuildVariantDiscovery.findAppModules(gradleRoot).ifEmpty { listOf("app") }
                val collected = mutableListOf<BuildVariant>()
                for (module in modules) {
                    val taskArg = ":$module:tasks"
                    appendLog("── Querying Gradle variants ($taskArg --group=build) ──")
                    val res = gradleRunner.runAndCapture(
                        gradleRoot = gradleRoot,
                        taskArgs = listOf(taskArg, "--group=build", "--quiet"),
                        timeoutSeconds = 120,
                        onNote = { note -> appendLog(note) }
                    )
                    if (res.exitCode != 0) {
                        appendLog("WARN: $taskArg exited with ${res.exitCode}.")
                        continue
                    }
                    collected += BuildVariantDiscovery.parseGradleTasksOutput(module, res.stdout)
                }

                val sorted = BuildVariantDiscovery.sortVariants(collected)
                if (sorted.isEmpty()) {
                    appendLog("WARN: No assemble variants found from Gradle tasks output; keeping current list.")
                    setStatus("No variants found from Gradle")
                } else {
                    runOnEdt {
                        updateVariantCombo(sorted, savedKey)
                        appendLog("Synced ${sorted.size} variant(s) from Gradle: ${sorted.joinToString(", ") { it.name }}")
                        setStatus("Synced ${sorted.size} variant(s)")
                    }
                }
            } catch (t: Throwable) {
                appendLog("ERROR: Failed to sync variants: ${t.message ?: t::class.simpleName}")
                setStatus("Variant sync failed")
            } finally {
                isSyncingVariants.set(false)
                runOnEdt {
                    syncVariantsButton.isEnabled = true
                }
            }
        }
    }

    private fun updateVariantCombo(variants: List<BuildVariant>, preferredKey: String) {
        val currentKey = (variantCombo.selectedItem as? BuildVariant)?.key
        variantModel.removeAllElements()
        variants.forEach { variantModel.addElement(it) }

        val targetKey = currentKey?.takeIf { it.isNotBlank() } ?: preferredKey
        val match = variants.firstOrNull { it.key == targetKey }
            ?: variants.firstOrNull { it.name == targetKey }
            ?: variants.firstOrNull { it.isDebug }
            ?: variants.firstOrNull()
        if (match != null) {
            variantCombo.selectedItem = match
        }
        updateRunButtonTooltip()
    }

    private fun refreshDevices() {
        if (!isRefreshing.compareAndSet(false, true)) return

        val settings = ApksimSettingsState.getInstance().state
        val overridePath = settings.apksimExecutablePath
        val checkAvds = settings.checkAvdsOnRefresh

        runOnEdt {
            refreshButton.isEnabled = false
            setStatus("Loading apksim devices...")
        }

        ApplicationManager.getApplication().executeOnPooledThread {
            val outcome = runCatching { cliClient.loadDevices(overridePath, checkAvds) }
            isRefreshing.set(false)

            runOnEdt {
                refreshButton.isEnabled = true
                outcome
                    .onSuccess { inventory ->
                        resolvedExecutable.set(inventory.executable)
                        updateDeviceCombo(inventory.devices, settings.lastSelectedDeviceId)

                        val versionInfo = inventory.version ?: "apksim"
                        appendLog("Found $versionInfo at ${inventory.executable} (${inventory.resolutionSource})")
                        val skinCount = inventory.devices.count { it.source == ApksimDeviceSource.SKIN }
                        val profileCount = inventory.devices.count { it.source == ApksimDeviceSource.PROFILE }
                        appendLog("Loaded ${inventory.devices.size} devices ($skinCount skins + $profileCount built-in profiles).")

                        if (inventory.avdSummary.isNotEmpty()) {
                            appendLog("apksim AVDs:")
                            inventory.avdSummary.forEach { appendLog("  $it") }
                        }
                        inventory.warnings.forEach { appendLog("WARN: $it") }

                        setStatus("Ready — $versionInfo")
                    }
                    .onFailure { err ->
                        resolvedExecutable.set(null)
                        if (deviceModel.size == 0) {
                            updateDeviceCombo(ApksimDevice.BUILT_IN_PROFILES, settings.lastSelectedDeviceId)
                        }
                        appendLog("ERROR: ${err.message ?: err::class.simpleName}")
                        setStatus("apksim not found — check Settings")
                    }
            }
        }
    }

    private fun updateDeviceCombo(devices: List<ApksimDevice>, preferredId: String) {
        val currentSelectionId = (deviceCombo.selectedItem as? ApksimDevice)?.id
        deviceModel.removeAllElements()
        devices.forEach { deviceModel.addElement(it) }

        val targetId = currentSelectionId?.takeIf { it.isNotBlank() } ?: preferredId
        val match = devices.firstOrNull { it.id == targetId } ?: devices.firstOrNull()
        if (match != null) {
            deviceCombo.selectedItem = match
        }
        updateRunButtonTooltip()
    }

    private fun buildAndRun() {
        val selectedDevice = deviceCombo.selectedItem as? ApksimDevice
        if (selectedDevice == null) {
            appendLog("ERROR: No device selected. Click Refresh first.")
            setStatus("No device selected")
            return
        }

        val selectedVariant = variantCombo.selectedItem as? BuildVariant
        val settings = ApksimSettingsState.getInstance().state
        val overrideTaskRaw = settings.gradleTask.trim()

        val gradleTaskLabel: String
        val taskArgs: List<String>
        if (overrideTaskRaw.isNotEmpty()) {
            gradleTaskLabel = overrideTaskRaw
            taskArgs = ApksimCliClient.splitCommandArgs(overrideTaskRaw)
        } else if (selectedVariant != null) {
            gradleTaskLabel = selectedVariant.gradleTask
            taskArgs = listOf(selectedVariant.gradleTask)
        } else {
            appendLog("ERROR: No build variant selected. Click Sync from Gradle or set a task override in Settings.")
            setStatus("No variant selected")
            return
        }

        val basePathStr = project.basePath
        if (basePathStr.isNullOrBlank()) {
            appendLog("ERROR: Project base directory could not be determined.")
            setStatus("No project directory")
            return
        }
        val projectDir = Paths.get(basePathStr)

        if (!isBusy.compareAndSet(false, true)) return
        cancelRequested.set(false)

        val overridePath = settings.apksimExecutablePath
        val windowMode = settings.windowMode
        val extraArgs = settings.extraLaunchArgs

        runOnEdt {
            runButton.isEnabled = false
            stopButton.isEnabled = true
            setStatus("Building ($gradleTaskLabel)...")
        }

        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                // 1. Resolve apksim executable before spending time building.
                val executable = resolveExecutableNow(overridePath)
                if (cancelRequested.get()) {
                    onCancelled()
                    return@executeOnPooledThread
                }

                // 2. Locate Gradle wrapper root.
                val gradleRoot = ApkLocator.findGradleRoot(projectDir)
                    ?: throw IllegalStateException(
                        "Could not find gradlew / gradlew.bat in ${projectDir.toAbsolutePath()} (or its android/ subdirectory)."
                    )

                appendLog("── Building ($gradleTaskLabel) ──")
                val buildProcess = gradleRunner.startBuild(
                    gradleRoot = gradleRoot,
                    taskArgs = taskArgs,
                    onNote = { note -> appendLog(note) },
                    onLine = { line -> appendLogRaw(line) }
                )
                activeProcess.set(buildProcess)
                val buildExit = buildProcess.waitFor()
                activeProcess.compareAndSet(buildProcess, null)

                if (cancelRequested.get()) {
                    onCancelled()
                    return@executeOnPooledThread
                }

                if (buildExit != 0) {
                    appendLog("ERROR: Gradle build failed with exit code $buildExit.")
                    setStatus("Build failed (exit $buildExit)")
                    return@executeOnPooledThread
                }

                // 3. Locate generated APK for the selected variant.
                val apks = if (overrideTaskRaw.isEmpty() && selectedVariant != null) {
                    ApkLocator.findApksForVariant(gradleRoot, selectedVariant)
                } else {
                    ApkLocator.findDebugApks(gradleRoot)
                }
                if (apks.isEmpty()) {
                    val targetDesc = if (overrideTaskRaw.isEmpty() && selectedVariant != null) {
                        "variant '${selectedVariant.name}'"
                    } else {
                        "build/outputs/apk/"
                    }
                    appendLog("ERROR: Build succeeded, but no APK was found for $targetDesc.")
                    setStatus("No APK found")
                    return@executeOnPooledThread
                }
                val apk = apks.first()
                if (apks.size > 1) {
                    appendLog("Found ${apks.size} APKs; using: ${apk.toAbsolutePath()}")
                } else {
                    appendLog("Located APK: ${apk.toAbsolutePath()}")
                }

                // 4. Launch on apksim.
                setStatus("Launching on ${selectedDevice.title}...")
                appendLog("── Launching ${selectedVariant?.name ?: apk.fileName} on ${selectedDevice.displayName} ──")

                val runProcess = cliClient.startLaunch(
                    executable = executable,
                    device = selectedDevice,
                    apkPath = apk,
                    workingDir = gradleRoot,
                    windowMode = windowMode,
                    extraArgs = extraArgs,
                    onCommandLine = { cmdLine -> appendLog("$ $cmdLine") },
                    onLine = { line -> appendLogRaw(line) }
                )
                activeProcess.set(runProcess)
                val runExit = runProcess.waitFor()
                activeProcess.compareAndSet(runProcess, null)

                if (cancelRequested.get()) {
                    onCancelled()
                } else if (runExit == 0) {
                    appendLog("apksim exited cleanly (code 0).")
                    setStatus("Finished — ${selectedDevice.title}")
                } else {
                    appendLog("ERROR: apksim exited with code $runExit.")
                    setStatus("apksim exited (code $runExit)")
                }
            } catch (t: Throwable) {
                if (cancelRequested.get()) {
                    onCancelled()
                } else {
                    appendLog("ERROR: ${t.message ?: t::class.simpleName}")
                    setStatus("Failed — see log")
                }
            } finally {
                activeProcess.set(null)
                isBusy.set(false)
                runOnEdt {
                    runButton.isEnabled = true
                    stopButton.isEnabled = false
                }
            }
        }
    }

    private fun resolveExecutableNow(overridePath: String?): Path {
        val executable = cliClient.resolveExecutable(overridePath)
        resolvedExecutable.set(executable)
        return executable
    }

    private fun stopActiveProcess() {
        cancelRequested.set(true)
        val process = activeProcess.getAndSet(null)
        if (process != null && process.isAlive) {
            appendLog("Stopping active process...")
            process.destroy()
            ApplicationManager.getApplication().executeOnPooledThread {
                runCatching {
                    if (!process.waitFor(2, TimeUnit.SECONDS)) {
                        process.destroyForcibly()
                    }
                }
            }
        }
    }

    private fun onCancelled() {
        appendLog("Cancelled by user.")
        setStatus("Cancelled")
    }

    private fun setStatus(text: String) {
        runOnEdt {
            statusLabel.text = text
        }
    }

    private fun appendLog(message: String) {
        val stamp = LocalTime.now().format(timeFormat)
        appendLogRaw("[$stamp] $message")
    }

    private fun appendLogRaw(line: String) {
        runOnEdt {
            val doc = logArea.document
            if (doc.length > MAX_LOG_CHARS) {
                val removeLength = doc.length - KEEP_LOG_CHARS
                runCatching { doc.remove(0, removeLength) }
            }
            logArea.append(line)
            logArea.append("\n")
            logArea.caretPosition = logArea.document.length
        }
    }

    private fun runOnEdt(block: () -> Unit) {
        if (disposed || project.isDisposed) return
        val app = ApplicationManager.getApplication()
        if (app.isDispatchThread) {
            block()
        } else {
            app.invokeLater {
                if (!disposed && !project.isDisposed) {
                    block()
                }
            }
        }
    }

    override fun dispose() {
        disposed = true
        val process = activeProcess.getAndSet(null)
        if (process != null && process.isAlive && cancelRequested.get()) {
            process.destroy()
        }
    }

    companion object {
        private const val MAX_LOG_CHARS = 200_000
        private const val KEEP_LOG_CHARS = 120_000

        private fun createIconButton(icon: javax.swing.Icon, tooltip: String): JButton =
            JButton(icon).apply {
                toolTipText = tooltip
                isFocusPainted = false
                isFocusable = false
                preferredSize = Dimension(JBUI.scale(28), JBUI.scale(28))
                margin = JBUI.emptyInsets()
            }
    }
}
