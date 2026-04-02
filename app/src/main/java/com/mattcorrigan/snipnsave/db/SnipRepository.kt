package com.mattcorrigan.snipnsave.db

import android.content.ContentValues
import android.content.Context
import android.util.Log
import org.json.JSONObject

class SnipRepository(context: Context) {

    private val db = SnipDatabase(context)

    fun insert(entry: SnipEntry) {
        val values = ContentValues().apply {
            put(SnipDatabase.COL_ID, entry.id)
            put(SnipDatabase.COL_CAPTION, entry.caption)
            put(SnipDatabase.COL_IMAGE_URI, entry.imageUri)
            put(SnipDatabase.COL_CREATED_AT, System.currentTimeMillis())
        }
        db.writableDatabase.insertOrThrow(SnipDatabase.TABLE_SNIPS, null, values)
        Log.d(TAG, "Saved snip: ${entry.toJson()}")
    }

    fun getAll(): List<SnipEntry> {
        val cursor = db.readableDatabase.query(
            SnipDatabase.TABLE_SNIPS,
            arrayOf(SnipDatabase.COL_ID, SnipDatabase.COL_CAPTION, SnipDatabase.COL_IMAGE_URI),
            null, null, null, null,
            "${SnipDatabase.COL_CREATED_AT} DESC"
        )
        return buildList {
            cursor.use {
                while (it.moveToNext()) {
                    add(
                        SnipEntry(
                            id = it.getString(it.getColumnIndexOrThrow(SnipDatabase.COL_ID)),
                            caption = it.getString(it.getColumnIndexOrThrow(SnipDatabase.COL_CAPTION)),
                            imageUri = it.getString(it.getColumnIndexOrThrow(SnipDatabase.COL_IMAGE_URI)),
                        )
                    )
                }
            }
        }
    }

    fun getAllAsJson(): List<JSONObject> = getAll().map { it.toJson() }

    companion object {
        private const val TAG = "SnipRepository"
    }
}
