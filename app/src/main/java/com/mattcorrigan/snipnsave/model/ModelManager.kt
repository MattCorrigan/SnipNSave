package com.mattcorrigan.snipnsave.model

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File

class ModelManager(private val context: Context) {

    private val _state = MutableStateFlow<ModelState>(ModelState.Checking)
    val state: StateFlow<ModelState> = _state

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    init {
        checkModel()
    }

    fun checkModel() {
        _state.value = ModelState.Checking
        scope.launch {
            val dir = modelDirectory()
            val taskFiles = dir.listFiles { f -> f.extension == "litertlm" }
                ?.sortedBy { it.name }
                ?: emptyList()

            _state.value = if (taskFiles.isEmpty()) {
                ModelState.NoModelsFound(dir.absolutePath)
            } else {
                ModelState.ModelsAvailable(taskFiles)
            }
        }
    }

    fun selectModel(path: String, preferredBackend: PreferredBackend = PreferredBackend.AUTO) {
        _state.value = ModelState.Ready(path, preferredBackend)
    }

    fun deselectModel() {
        checkModel()
    }

    fun release() {
        scope.cancel()
    }

    fun modelDirectory(): File {
        return context.getExternalFilesDir(null) ?: context.filesDir
    }
}
