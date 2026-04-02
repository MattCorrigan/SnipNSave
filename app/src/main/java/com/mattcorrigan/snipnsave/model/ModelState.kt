package com.mattcorrigan.snipnsave.model

import java.io.File

enum class PreferredBackend(val label: String) {
    AUTO("Auto"), GPU("GPU"), CPU("CPU")
}

sealed class ModelState {
    object Checking : ModelState()
    data class NoModelsFound(val directory: String) : ModelState()
    data class ModelsAvailable(val models: List<File>) : ModelState()
    data class Ready(val modelPath: String, val preferredBackend: PreferredBackend) : ModelState()
    data class Error(val message: String) : ModelState()
}
