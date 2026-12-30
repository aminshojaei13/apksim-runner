package com.github.aminshojaei13.apksimrunner.settings

import com.github.aminshojaei13.apksimrunner.ApksimCliClient
import com.github.aminshojaei13.apksimrunner.ApksimExecutableResolver
import com.github.aminshojaei13.apksimrunner.ResolutionResult
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.SearchableConfigurable
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import java.awt.BorderLayout
import java.awt.FlowLayout
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel

class ApksimSettingsConfigurable : SearchableConfigurable {

    private var rootPanel: JPanel? = null
    private var executableField: TextFieldWithBrowseButton? = null
    private var detectStatusLabel: JBLabel? = null
    private var testButton: JButton? = null
    private var gradleTaskField: JBTextField? = null
    private var windowModeCombo: ComboBox<String>? = null
    private var extraArgsField: JBTextField? = null
    private var checkAvdsCheckBox: JBCheckBox? = null

    override fun getId(): String = "com.github.aminshojaei13.apksimrunner.settings"

    override fun getDisplayName(): String = "apksim Runner"

    override fun createComponent(): JComponent {
        val resolver = ApksimExecutableResolver()
        val autoDetectedHint = when (val res = resolver.resolve(null)) {
            is ResolutionResult.Found -> "Auto-detected: ${res.executable} (${res.source})"
            is ResolutionResult.Missing -> "Auto-detect did not find apksim (specify path here)"
        }

        val execField = TextFieldWithBrowseButton().apply {
            addBrowseFolderListener(
                "Select apksim Executable",
                "Choose the local apksim CLI executable (leave blank for automatic lookup).",
                null,
                FileChooserDescriptorFactory.createSingleFileNoJarsDescriptor()
            )
            (textField as? JBTextField)?.emptyText?.text = autoDetectedHint
        }
        executableField = execField

        val statusLabel = JBLabel(" ")
        detectStatusLabel = statusLabel

        val btnTest = JButton("Test / Detect").apply {
            addActionListener { runExecutableCheck() }
        }
        testButton = btnTest

        val execRow = JPanel(BorderLayout(6, 0)).apply {
            add(execField, BorderLayout.CENTER)
            add(btnTest, BorderLayout.EAST)
        }

        val taskField = JBTextField().apply {
            emptyText.text = "assembleDebug"
        }
        gradleTaskField = taskField

        val winCombo = ComboBox(ApksimCliClient.WINDOW_MODES.toTypedArray())
        windowModeCombo = winCombo

        val argsField = JBTextField().apply {
            emptyText.text = "Optional flags, e.g. --appearance dark --fresh"
        }
        extraArgsField = argsField

        val avdsBox = JBCheckBox("Check apksim AVDs on refresh (apksim avd list)")
        checkAvdsCheckBox = avdsBox

        val statusPanel = JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
            add(statusLabel)
        }

        val panel = FormBuilder.createFormBuilder()
            .addLabeledComponent(JBLabel("apksim executable:"), execRow, 1, false)
            .addComponentToRightColumn(statusPanel, 2)
            .addSeparator(8)
            .addLabeledComponent(JBLabel("Gradle task:"), taskField, 1, false)
            .addLabeledComponent(JBLabel("Window mode (--window):"), winCombo, 1, false)
            .addLabeledComponent(JBLabel("Extra launch arguments:"), argsField, 1, false)
            .addComponentToRightColumn(avdsBox, 4)
            .addComponentFillVertically(JPanel(), 0)
            .panel

        rootPanel = panel
        reset()
        return panel
    }

    private fun runExecutableCheck() {
        val statusLabel = detectStatusLabel ?: return
        val button = testButton ?: return
        val overridePath = executableField?.text?.trim().orEmpty()

        button.isEnabled = false
        statusLabel.foreground = JBColor.foreground()
        statusLabel.text = "Checking apksim..."

        ApplicationManager.getApplication().executeOnPooledThread {
            val client = ApksimCliClient()
            val outcome = runCatching { client.testExecutable(overridePath) }
            ApplicationManager.getApplication().invokeLater {
                button.isEnabled = true
                outcome
                    .onSuccess { (path, version) ->
                        statusLabel.foreground = JBColor(0x1E7E34, 0x62B565)
                        statusLabel.text = "OK: $version — $path"
                    }
                    .onFailure { err ->
                        statusLabel.foreground = JBColor.RED
                        statusLabel.text = err.message ?: "Failed to run apksim"
                    }
            }
        }
    }

    override fun isModified(): Boolean {
        val state = ApksimSettingsState.getInstance().state
        return executableField?.text?.trim().orEmpty() != state.apksimExecutablePath ||
            gradleTaskField?.text?.trim().orEmpty().ifEmpty { "assembleDebug" } != state.gradleTask ||
            (windowModeCombo?.selectedItem as? String ?: ApksimCliClient.WINDOW_MODE_AUTO) != state.windowMode ||
            extraArgsField?.text?.trim().orEmpty() != state.extraLaunchArgs ||
            (checkAvdsCheckBox?.isSelected ?: true) != state.checkAvdsOnRefresh
    }

    override fun apply() {
        val state = ApksimSettingsState.getInstance().state
        state.apksimExecutablePath = executableField?.text?.trim().orEmpty()
        state.gradleTask = gradleTaskField?.text?.trim().orEmpty().ifEmpty { "assembleDebug" }
        state.windowMode = (windowModeCombo?.selectedItem as? String) ?: ApksimCliClient.WINDOW_MODE_AUTO
        state.extraLaunchArgs = extraArgsField?.text?.trim().orEmpty()
        state.checkAvdsOnRefresh = checkAvdsCheckBox?.isSelected ?: true
    }

    override fun reset() {
        val state = ApksimSettingsState.getInstance().state
        executableField?.text = state.apksimExecutablePath
        gradleTaskField?.text = state.gradleTask
        windowModeCombo?.selectedItem = if (state.windowMode in ApksimCliClient.WINDOW_MODES) {
            state.windowMode
        } else {
            ApksimCliClient.WINDOW_MODE_AUTO
        }
        extraArgsField?.text = state.extraLaunchArgs
        checkAvdsCheckBox?.isSelected = state.checkAvdsOnRefresh
        detectStatusLabel?.text = " "
    }

    override fun disposeUIResources() {
        rootPanel = null
        executableField = null
        detectStatusLabel = null
        testButton = null
        gradleTaskField = null
        windowModeCombo = null
        extraArgsField = null
        checkAvdsCheckBox = null
    }
}
