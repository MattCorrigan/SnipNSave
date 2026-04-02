package com.mattcorrigan.snipnsave.db

import org.json.JSONObject

data class SnipEntry(
    val id: String,
    val caption: String,
    val imageUri: String,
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
}
