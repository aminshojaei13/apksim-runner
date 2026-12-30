package com.github.aminshojaei13.apksimrunner.settings

import com.github.aminshojaei13.apksimrunner.ApksimCliClient
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage

@Service(Service.Level.APP)
@State(
    name = "ApksimRunnerSettings",
    storages = [Storage("ApksimRunnerSettings.xml")]
)
class ApksimSettingsState : PersistentStateComponent<ApksimSettingsState.State> {

    data class State(
        /** Optional explicit path to the `apksim` binary. Blank means auto-detect. */
        var apksimExecutablePath: String = "",
        /** Optional Gradle task override. Blank uses the variant selected in the Tool Window. */
        var gradleTask: String = "",
        /** Window mode passed via `--window` (`auto` passes `front` on macOS). */
        var windowMode: String = ApksimCliClient.WINDOW_MODE_AUTO,
        /** Extra CLI flags passed to `apksim` when launching an APK. */
        var extraLaunchArgs: String = "",
        /** Whether to also query `apksim avd list` when refreshing devices. */
        var checkAvdsOnRefresh: Boolean = true,
        /** Last selected device id in the Tool Window dropdown. */
        var lastSelectedDeviceId: String = ""
    )

    private var state = State()

    override fun getState(): State = state

    override fun loadState(state: State) {
        this.state = state
    }

    companion object {
        fun getInstance(): ApksimSettingsState =
            ApplicationManager.getApplication().getService(ApksimSettingsState::class.java)
    }
}
