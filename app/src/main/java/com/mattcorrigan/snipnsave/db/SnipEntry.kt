package com.mattcorrigan.snipnsave.db

import org.json.JSONObject

data class SnipEntry(
    val id: String,
    val caption: String,
    val imageUri: String,
    val embedding: FloatArray? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("caption", caption)
        .put("image", imageUri)

    companion object {
        fun fromJson(json: JSONObject) = SnipEntry(
            id = json.getString("id"),
            caption = json.getString("caption"),
            imageUri = json.getString("image"),
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SnipEntry) return false
        return id == other.id && caption == other.caption && imageUri == other.imageUri &&
            when {
                embedding === other.embedding -> true
                embedding == null || other.embedding == null -> false
                else -> embedding.contentEquals(other.embedding)
            }
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + caption.hashCode()
        result = 31 * result + imageUri.hashCode()
        result = 31 * result + (embedding?.contentHashCode() ?: 0)
        return result
    }
}
