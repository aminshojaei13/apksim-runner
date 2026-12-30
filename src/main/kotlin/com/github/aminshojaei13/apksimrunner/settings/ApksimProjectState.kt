package com.github.aminshojaei13.apksimrunner.settings

import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.StoragePathMacros
import com.intellij.openapi.project.Project

/**
 * Stores per-project selection (such as the last chosen build variant) in the IDE workspace file
 * so each Android project remembers its own flavor/build type without modifying tracked files.
 */
@Service(Service.Level.PROJECT)
@State(
    name = "ApksimRunnerProjectState",
    storages = [Storage(StoragePathMacros.WORKSPACE_FILE)]
)
class ApksimProjectState : PersistentStateComponent<ApksimProjectState.State> {

    data class State(
        var lastSelectedVariantKey: String = ""
    )

    private var state = State()

    override fun getState(): State = state

    override fun loadState(state: State) {
        this.state = state
    }

    companion object {
        fun getInstance(project: Project): ApksimProjectState =
            project.getService(ApksimProjectState::class.java)
    }
}
