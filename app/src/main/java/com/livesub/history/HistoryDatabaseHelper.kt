package com.livesub.history

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 极简本地 SQLite 双语历史记录库（无 Room 依赖，零体积负担）
 */
class HistoryDatabaseHelper(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    companion object {
        private const val DB_NAME = "livesub_history.db"
        private const val DB_VERSION = 1

        private const val TABLE_SESSIONS = "sessions"
        private const val TABLE_ENTRIES = "entries"
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_SESSIONS (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                start_time INTEGER NOT NULL,
                provider TEXT NOT NULL,
                entry_count INTEGER NOT NULL DEFAULT 0,
                preview TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE $TABLE_ENTRIES (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                session_id INTEGER NOT NULL,
                timestamp INTEGER NOT NULL,
                original_text TEXT NOT NULL,
                translated_text TEXT NOT NULL,
                FOREIGN KEY(session_id) REFERENCES $TABLE_SESSIONS(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_entries_session_id ON $TABLE_ENTRIES(session_id)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // 后续版本升级逻辑
    }

    fun createSession(providerName: String): Long {
        val now = System.currentTimeMillis()
        val fmt = SimpleDateFormat("MM月dd日 HH:mm", Locale.getDefault())
        val title = "${fmt.format(Date(now))} 直播笔记"

        val values = ContentValues().apply {
            put("title", title)
            put("start_time", now)
            put("provider", providerName)
            put("entry_count", 0)
            put("preview", "")
        }
        return writableDatabase.insert(TABLE_SESSIONS, null, values)
    }

    fun addEntry(sessionId: Long, original: String, translated: String): Long {
        if (sessionId <= 0L) return -1L
        val db = writableDatabase
        val now = System.currentTimeMillis()
        val entryValues = ContentValues().apply {
            put("session_id", sessionId)
            put("timestamp", now)
            put("original_text", original)
            put("translated_text", translated)
        }
        val entryId = db.insert(TABLE_ENTRIES, null, entryValues)

        // 更新会话计数与首句预览
        db.execSQL(
            """
            UPDATE $TABLE_SESSIONS
            SET entry_count = entry_count + 1,
                preview = CASE WHEN preview = '' THEN ? ELSE preview END
            WHERE id = ?
            """.trimIndent(),
            arrayOf(translated.take(80), sessionId)
        )
        return entryId
    }

    fun getAllSessions(): List<TranscriptSession> {
        val list = mutableListOf<TranscriptSession>()
        val cursor = readableDatabase.rawQuery(
            """
            SELECT id, title, start_time, provider, entry_count, preview
            FROM $TABLE_SESSIONS
            WHERE entry_count > 0
            ORDER BY start_time DESC
            """.trimIndent(),
            null
        )
        cursor.use {
            while (it.moveToNext()) {
                list.add(
                    TranscriptSession(
                        id = it.getLong(0),
                        title = it.getString(1),
                        startTime = it.getLong(2),
                        provider = it.getString(3),
                        entryCount = it.getInt(4),
                        preview = it.getString(5)
                    )
                )
            }
        }
        return list
    }

    fun getSessionById(sessionId: Long): TranscriptSession? {
        val cursor = readableDatabase.rawQuery(
            "SELECT id, title, start_time, provider, entry_count, preview FROM $TABLE_SESSIONS WHERE id = ?",
            arrayOf(sessionId.toString())
        )
        cursor.use {
            if (it.moveToFirst()) {
                return TranscriptSession(
                    id = it.getLong(0),
                    title = it.getString(1),
                    startTime = it.getLong(2),
                    provider = it.getString(3),
                    entryCount = it.getInt(4),
                    preview = it.getString(5)
                )
            }
        }
        return null
    }

    fun getEntriesForSession(sessionId: Long): List<TranscriptEntry> {
        val list = mutableListOf<TranscriptEntry>()
        val cursor = readableDatabase.rawQuery(
            """
            SELECT id, session_id, timestamp, original_text, translated_text
            FROM $TABLE_ENTRIES
            WHERE session_id = ?
            ORDER BY id ASC
            """.trimIndent(),
            arrayOf(sessionId.toString())
        )
        cursor.use {
            while (it.moveToNext()) {
                list.add(
                    TranscriptEntry(
                        id = it.getLong(0),
                        sessionId = it.getLong(1),
                        timestamp = it.getLong(2),
                        originalText = it.getString(3),
                        translatedText = it.getString(4)
                    )
                )
            }
        }
        return list
    }

    fun deleteSession(sessionId: Long) {
        writableDatabase.delete(TABLE_SESSIONS, "id = ?", arrayOf(sessionId.toString()))
    }

    fun deleteEmptySessions() {
        writableDatabase.delete(TABLE_SESSIONS, "entry_count = 0", null)
    }
}
