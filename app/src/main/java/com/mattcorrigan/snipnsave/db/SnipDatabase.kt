package com.mattcorrigan.snipnsave.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class SnipDatabase(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_SNIPS (
                $COL_ID         TEXT PRIMARY KEY,
                $COL_CAPTION    TEXT NOT NULL,
                $COL_IMAGE_URI  TEXT NOT NULL,
                $COL_CREATED_AT INTEGER NOT NULL,
                $COL_EMBEDDING  TEXT
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS $TABLE_SNIPS")
        onCreate(db)
    }

    companion object {
        const val DB_NAME = "snipnsave.db"
        const val DB_VERSION = 2
        const val TABLE_SNIPS = "snips"
        const val COL_ID = "id"
        const val COL_CAPTION = "caption"
        const val COL_IMAGE_URI = "image_uri"
        const val COL_CREATED_AT = "created_at"
        const val COL_EMBEDDING = "embedding"
    }
}
