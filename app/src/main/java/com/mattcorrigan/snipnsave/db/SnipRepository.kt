package com.mattcorrigan.snipnsave.db

import android.content.ContentValues
import android.content.Context
import android.util.Log
import kotlin.math.sqrt

class SnipRepository(context: Context) {

    private val db = SnipDatabase(context)

    fun insert(entry: SnipEntry) {
        val values = ContentValues().apply {
            put(SnipDatabase.COL_ID, entry.id)
            put(SnipDatabase.COL_CAPTION, entry.caption)
            put(SnipDatabase.COL_IMAGE_URI, entry.imageUri)
            put(SnipDatabase.COL_CREATED_AT, System.currentTimeMillis())
            put(SnipDatabase.COL_EMBEDDING, entry.embedding?.joinToString(","))
        }
        db.writableDatabase.insertOrThrow(SnipDatabase.TABLE_SNIPS, null, values)
        Log.d(TAG, "Saved snip: ${entry.id} (embedding=${entry.embedding?.size ?: 0} dims)")
    }

    fun getAll(): List<SnipEntry> {
        val cursor = db.readableDatabase.query(
            SnipDatabase.TABLE_SNIPS,
            arrayOf(
                SnipDatabase.COL_ID,
                SnipDatabase.COL_CAPTION,
                SnipDatabase.COL_IMAGE_URI,
                SnipDatabase.COL_EMBEDDING,
            ),
            null, null, null, null,
            "${SnipDatabase.COL_CREATED_AT} DESC"
        )
        return buildList {
            cursor.use {
                while (it.moveToNext()) {
                    val embeddingStr = it.getString(it.getColumnIndexOrThrow(SnipDatabase.COL_EMBEDDING))
                    add(
                        SnipEntry(
                            id = it.getString(it.getColumnIndexOrThrow(SnipDatabase.COL_ID)),
                            caption = it.getString(it.getColumnIndexOrThrow(SnipDatabase.COL_CAPTION)),
                            imageUri = it.getString(it.getColumnIndexOrThrow(SnipDatabase.COL_IMAGE_URI)),
                            embedding = embeddingStr?.split(",")?.map { f -> f.toFloat() }?.toFloatArray(),
                        )
                    )
                }
            }
        }
    }

    fun findSimilar(queryEmbedding: FloatArray, topK: Int = 20): List<Pair<SnipEntry, Float>> {
        return getAll()
            .filter { it.embedding != null }
            .map { entry -> entry to cosineSimilarity(queryEmbedding, entry.embedding!!) }
            .sortedByDescending { (_, score) -> score }
            .take(topK)
    }

    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        var dot = 0f; var normA = 0f; var normB = 0f
        for (i in a.indices) { dot += a[i] * b[i]; normA += a[i] * a[i]; normB += b[i] * b[i] }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom == 0f) 0f else dot / denom
    }

    companion object {
        private const val TAG = "SnipRepository"
    }
}
