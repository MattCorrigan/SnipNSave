package com.mattcorrigan.snipnsave.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationCompat
import com.mattcorrigan.snipnsave.db.EmbeddingGenerator
import com.mattcorrigan.snipnsave.db.SnipEntry
import com.mattcorrigan.snipnsave.db.SnipRepository
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.mattcorrigan.snipnsave.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/**
 * Runs one-shot image analysis against the first available on-device model.
 * Takes ownership of the supplied bitmap and recycles it when done.
 * Posts progress notifications and logs the result to Logcat.
 */
class ImageAnalyser(private val context: Context) {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val notificationManager = context.getSystemService(NotificationManager::class.java)

    fun analyse(bitmap: Bitmap, imageUri: Uri?) {
        scope.launch {
            try {
                analyseInternal(bitmap, imageUri)
            } catch (e: Exception) {
                Log.e(TAG, "Analysis failed", e)
                notificationManager.cancel(NOTIFICATION_ID)
            } finally {
                bitmap.recycle()
            }
        }
    }

    private suspend fun analyseInternal(bitmap: Bitmap, imageUri: Uri?) {
        val modelFile = findModel() ?: run {
            Log.w(TAG, "No .litertlm model found — skipping analysis")
            return
        }

        ensureNotificationChannel()
        postNotification("Loading model…", ongoing = true)

        val config = EngineConfig(
            modelPath = modelFile.absolutePath,
            backend = Backend.GPU(),
            visionBackend = Backend.GPU(),
            maxNumTokens = null,
            cacheDir = null,
        )

        val engine: Engine
        try {
            engine = Engine(config)
            engine.initialize()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialise engine: ${e.message}")
            notificationManager.cancel(NOTIFICATION_ID)
            return
        }

        try {
            postNotification("Generating description…", ongoing = true)

            val imageBytes = bitmapToJpegBytes(bitmap)
            val result = StringBuilder()

            engine.createConversation(
                ConversationConfig(
                    samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.6)
                )
            ).use { conversation ->
                conversation.sendMessageAsync(
                    Contents.of(Content.ImageBytes(imageBytes), Content.Text(PROMPT))
                ).collect { msg ->
                    val token = (msg.contents.contents.firstOrNull() as? Content.Text)
                        ?.text
                        .orEmpty()
                    if (!token.contains("<pad>")) result.append(token)
                }
            }

            val description = result.toString().trim()
            Log.i(TAG, "Snip description:\n$description")

            val embedding = EmbeddingGenerator.generate(context, description)
            Log.i(TAG, "Embedding generated: ${embedding?.size ?: 0} dims")

            val entry = SnipEntry(
                id = UUID.randomUUID().toString(),
                caption = description,
                imageUri = imageUri?.toString() ?: "",
                embedding = embedding,
            )
            SnipRepository(context).insert(entry)

            postNotification("Analysis complete", ongoing = false)

        } finally {
            runCatching { engine.close() }
        }
    }

    private fun findModel(): File? =
        (context.getExternalFilesDir(null) ?: context.filesDir)
            .listFiles { f -> f.extension == "litertlm" }
            ?.minByOrNull { it.name }

    private fun bitmapToJpegBytes(bitmap: Bitmap): ByteArray {
        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, stream)
        return stream.toByteArray()
    }

    private fun ensureNotificationChannel() {
        if (notificationManager.getNotificationChannel(CHANNEL_ID) == null) {
            notificationManager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Snip Analysis", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun postNotification(status: String, ongoing: Boolean) {
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle(status)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)

        if (ongoing) {
            builder.setProgress(0, 0, true)
        }

        notificationManager.notify(NOTIFICATION_ID, builder.build())
    }

    companion object {
        private const val TAG = "ImageAnalyser"
        private const val CHANNEL_ID = "snipnsave_analysis_channel"
        private const val NOTIFICATION_ID = 1002

        private val PROMPT = """
            Describe what is shown in this image. Include any visible text, key objects, and relevant
            details. Keep the description to 1-3 sentences. Only describe what is clearly visible —
            do not infer or guess at anything uncertain. Output the description only, no preamble.
        """.trimIndent()
    }
}
