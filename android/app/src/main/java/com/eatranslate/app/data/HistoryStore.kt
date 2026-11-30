package com.eatranslate.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class HistoryItem(
    val id: Long,
    val timestamp: String,
    val source: String,
    val translation: String,
    val targetLanguage: String,
    val style: String,
    val model: String,
)

class HistoryStore(context: Context) :
    SQLiteOpenHelper(context, "eatranslate_history.db", null, 1) {

    private val lock = Any()
    private val _items = MutableStateFlow<List<HistoryItem>>(emptyList())
    val items: StateFlow<List<HistoryItem>> = _items.asStateFlow()

    init {
        refresh()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE history (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp TEXT NOT NULL,
                source TEXT NOT NULL,
                translation TEXT NOT NULL,
                target_language TEXT NOT NULL,
                style TEXT NOT NULL,
                model TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS history")
        onCreate(db)
    }

    fun add(
        source: String,
        translation: String,
        targetLanguage: String,
        style: String,
        model: String,
    ) {
        val cleanSrc = source.trim()
        val cleanTr = translation.trim()
        if (cleanSrc.isEmpty() || cleanTr.isEmpty()) return

        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        synchronized(lock) {
            val db = writableDatabase
            val latest = _items.value.firstOrNull()
            if (latest != null &&
                latest.source == cleanSrc &&
                latest.translation == cleanTr &&
                latest.targetLanguage == targetLanguage
            ) {
                val cv = ContentValues().apply { put("timestamp", now) }
                db.update("history", cv, "id = ?", arrayOf(latest.id.toString()))
            } else {
                val cv = ContentValues().apply {
                    put("timestamp", now)
                    put("source", cleanSrc)
                    put("translation", cleanTr)
                    put("target_language", targetLanguage)
                    put("style", style)
                    put("model", model)
                }
                db.insert("history", null, cv)
                // Keep at most 200 most recent entries
                db.execSQL(
                    "DELETE FROM history WHERE id NOT IN (SELECT id FROM history ORDER BY id DESC LIMIT 200)"
                )
            }
            _items.value = readAllLocked(db)
        }
    }

    fun delete(id: Long) {
        synchronized(lock) {
            val db = writableDatabase
            db.delete("history", "id = ?", arrayOf(id.toString()))
            _items.value = readAllLocked(db)
        }
    }

    fun clear() {
        synchronized(lock) {
            val db = writableDatabase
            db.delete("history", null, null)
            _items.value = emptyList()
        }
    }

    fun refresh() {
        synchronized(lock) {
            _items.value = readAllLocked(readableDatabase)
        }
    }

    private fun readAllLocked(db: SQLiteDatabase): List<HistoryItem> {
        val result = mutableListOf<HistoryItem>()
        db.query(
            "history",
            arrayOf("id", "timestamp", "source", "translation", "target_language", "style", "model"),
            null,
            null,
            null,
            null,
            "id DESC",
            "200",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(
                    HistoryItem(
                        id = cursor.getLong(0),
                        timestamp = cursor.getString(1),
                        source = cursor.getString(2),
                        translation = cursor.getString(3),
                        targetLanguage = cursor.getString(4),
                        style = cursor.getString(5),
                        model = cursor.getString(6),
                    )
                )
            }
        }
        return result
    }
}
