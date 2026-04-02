package com.mattcorrigan.snipnsave.db

import android.content.Context
import android.util.Log
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.text.textembedder.TextEmbedder

object EmbeddingGenerator {

    private const val TAG = "EmbeddingGenerator"
    private const val MODEL_ASSET = "universal_sentence_encoder.tflite"

    @Volatile private var embedder: TextEmbedder? = null

    @Synchronized
    private fun getEmbedder(context: Context): TextEmbedder {
        return embedder ?: run {
            val options = TextEmbedder.TextEmbedderOptions.builder()
                .setBaseOptions(
                    BaseOptions.builder()
                        .setModelAssetPath(MODEL_ASSET)
                        .build()
                )
                .build()
            TextEmbedder.createFromOptions(context.applicationContext, options)
                .also { embedder = it }
        }
    }

    @Synchronized
    fun generate(context: Context, text: String): FloatArray? {
        return try {
            val result = getEmbedder(context).embed(text)
            result.embeddingResult().embeddings()[0].floatEmbedding()
        } catch (e: Exception) {
            Log.e(TAG, "Embedding generation failed", e)
            null
        }
    }
}
