package com.mattcorrigan.snipnsave.model

import android.content.Context
import android.net.Uri
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed class LlmSessionState {
    object Loading : LlmSessionState()
    object Unloaded : LlmSessionState()
    data class Ready(val backend: String) : LlmSessionState()
    data class Error(val message: String) : LlmSessionState()
}

class LlmSession(
    private val context: Context,
    val modelPath: String,
    private var preferredBackend: PreferredBackend = PreferredBackend.AUTO,
) {
    private val _state = MutableStateFlow<LlmSessionState>(LlmSessionState.Loading)
    val state: StateFlow<LlmSessionState> = _state

    private val _response = MutableStateFlow("")
    val response: StateFlow<String> = _response

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var engine: Engine? = null
    private var generationJob: Job? = null

    init {
        scope.launch { initialize() }
    }

    private suspend fun initialize() {
        _state.value = LlmSessionState.Loading
        var lastError: Exception? = null
        for (backend in backendsToTry()) {
            try {
                val config = EngineConfig(
                    modelPath = modelPath,
                    backend = backend,
                    visionBackend = if (backend.label().lowercase() == "gpu") backend else null,
                    maxNumTokens = null,
                    cacheDir = if (modelPath.startsWith("/data/local/tmp")) context.cacheDir.path else null,
                )
                val e = Engine(config)
                e.initialize()
                engine = e
                _state.value = LlmSessionState.Ready(backend.label())
                return
            } catch (e: Exception) {
                lastError = e
            }
        }
        _state.value = LlmSessionState.Error(
            "Failed to load: ${lastError?.message}"
        )
    }

    private fun backendsToTry(): List<Backend> = when (preferredBackend) {
        PreferredBackend.AUTO -> listOf(Backend.GPU(), Backend.CPU())
        PreferredBackend.GPU -> listOf(Backend.GPU())
        PreferredBackend.CPU -> listOf(Backend.CPU())
    }

    fun sendMessage(prompt: String, imageUri: Uri? = null) {
        val e = engine ?: return
        generationJob = scope.launch {
            _isGenerating.value = true
            _response.value = ""
            try {
                val imageBytes = imageUri?.let { uri ->
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }.getOrNull()
                }

                e.createConversation(
                    ConversationConfig(
                        samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.8)
                    )
                ).use { conversation ->
                    val flow = if (imageBytes != null) {
                        conversation.sendMessageAsync(
                            Contents.of(Content.ImageBytes(imageBytes), Content.Text(prompt))
                        )
                    } else {
                        conversation.sendMessageAsync(prompt)
                    }
                    flow.collect { msg ->
                        val token = (msg.contents.contents.firstOrNull() as? Content.Text)
                            ?.text
                            .orEmpty()
                        if (!token.contains("<pad>")) {
                            _response.value += token
                        }
                    }
                }
            } catch (_: CancellationException) {
                // stopped by user, partial response retained
            } catch (e: Exception) {
                _response.value = "Error: ${e.message}"
            } finally {
                _isGenerating.value = false
            }
        }
    }

    fun stopGeneration() {
        generationJob?.cancel()
    }

    fun unload() {
        generationJob?.cancel()
        scope.launch {
            engine?.close()
            engine = null
            _state.value = LlmSessionState.Unloaded
        }
    }

    fun reload(newBackend: PreferredBackend = preferredBackend) {
        preferredBackend = newBackend
        scope.launch { initialize() }
    }

    fun release() {
        val engineToClose = engine
        engine = null
        scope.cancel()
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { engineToClose?.close() }
        }
    }

    private fun Backend.label() = when (this) {
        is Backend.GPU -> "GPU"
        is Backend.CPU -> "CPU"
        is Backend.NPU -> "NPU"
        else -> "Unknown"
    }
}
