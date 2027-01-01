package io.github.tiaxter.extension.whatsposed.replay

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * The [WordTimes] of the latest transcripts, in the private files of WhatsApp and not in its backups. They are found by
 * the transcript, because the providers do not know which message it is for. Its text is not saved here.
 */
internal object SavedWordTimes {

    private const val TAG = "VoiceReplay"
    private const val MAX_TRANSCRIPTS = 2000

    private val worker = Executors.newSingleThreadExecutor { Thread(it, TAG).apply { isDaemon = true } }
    private val times = ConcurrentHashMap<String, WordTimes>()

    // Only on the worker. Null if it cannot be used
    private var database: SQLiteDatabase? = null
    private var isOpened = false

    /** Reads what was saved, and then calls [onLoaded] on another thread. Until then, [find] can miss some. */
    fun load(context: Context, onLoaded: () -> Unit = {}) {
        write(context) {}
        // Also if it cannot be read: the new ones are still in memory
        worker.execute(onLoaded)
    }

    fun find(transcript: String): WordTimes? = times[key(transcript)]

    fun save(context: Context, transcript: String, words: WordTimes) {
        if (words.isEmpty) return
        val key = key(transcript)
        times[key] = words
        write(context) {
            val values = ContentValues().apply {
                put("transcript", key)
                put("words", words.toString())
                put("time", System.currentTimeMillis())
            }
            it.insertWithOnConflict("word_times", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    private fun write(context: Context, action: (SQLiteDatabase) -> Unit) = worker.execute {
        try {
            if (!isOpened) {
                isOpened = true
                database = open(File(context.noBackupFilesDir, "voice_word_times.db"))
            }
            database?.let(action)
        } catch (e: Exception) {
            Log.w(TAG, "The times of the words cannot be saved", e)
        }
    }

    private fun open(file: File) = SQLiteDatabase.openOrCreateDatabase(file, null).apply {
        execSQL(
            "CREATE TABLE IF NOT EXISTS word_times " +
                "(transcript TEXT PRIMARY KEY, words TEXT NOT NULL, time INTEGER NOT NULL)"
        )
        execSQL(
            "DELETE FROM word_times WHERE transcript NOT IN " +
                "(SELECT transcript FROM word_times ORDER BY time DESC LIMIT $MAX_TRANSCRIPTS)"
        )
        rawQuery("SELECT transcript, words FROM word_times", null).use { row ->
            // Those saved in the meantime are newer
            while (row.moveToNext()) times.putIfAbsent(row.getString(0), WordTimes.parse(row.getString(1)))
        }
    }

    private fun key(transcript: String) = MessageDigest.getInstance("SHA-256")
        .digest(transcript.filterNot { it.isWhitespace() }.toByteArray())
        .joinToString("") { "%02x".format(it) }
}
