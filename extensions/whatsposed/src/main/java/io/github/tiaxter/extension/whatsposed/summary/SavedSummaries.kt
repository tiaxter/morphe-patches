package io.github.tiaxter.extension.whatsposed.summary

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.util.concurrent.Executors

/**
 * The latest summaries, in the private files of WhatsApp and not in its backups. They are used on the main thread, and
 * read and written on another one.
 */
internal class SavedSummaries(context: Context, onLoaded: () -> Unit) {

    /** [source] is the hash of what the summary was made from. [shown] is what was chosen with the buttons. */
    class Saved(val source: Int, val text: String, val details: String, var shown: String)

    private val file = File(context.noBackupFilesDir, "voice_summaries.db")
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "SavedSummaries").apply { isDaemon = true } }
    private val summaries = HashMap<Long, Saved>()

    /** Until then, [find] can miss some. */
    var isLoaded = false
        private set

    // Only on the worker. Null if it cannot be used
    private var database: SQLiteDatabase? = null

    init {
        worker.execute {
            val loaded = try {
                open().also { database = it }.let(::load)
            } catch (e: Exception) {
                Log.w(TAG, "The saved summaries are not available", e)
                emptyMap()
            }
            Handler(Looper.getMainLooper()).post {
                // Those written in the meantime are newer
                loaded.forEach { (id, saved) -> summaries.putIfAbsent(id, saved) }
                isLoaded = true
                onLoaded()
            }
        }
    }

    private fun open() = SQLiteDatabase.openOrCreateDatabase(file, null).apply {
        execSQL(
            "CREATE TABLE IF NOT EXISTS summaries (id INTEGER PRIMARY KEY, source INTEGER NOT NULL, " +
                "text TEXT NOT NULL, details TEXT NOT NULL, shown TEXT NOT NULL, time INTEGER NOT NULL)"
        )
        execSQL(
            "DELETE FROM summaries WHERE id NOT IN (SELECT id FROM summaries ORDER BY time DESC LIMIT $MAX_SUMMARIES)"
        )
    }

    private fun load(database: SQLiteDatabase): Map<Long, Saved> {
        val loaded = HashMap<Long, Saved>()
        database.rawQuery("SELECT id, source, text, details, shown FROM summaries", null).use { row ->
            while (row.moveToNext()) {
                loaded[row.getLong(0)] = Saved(row.getInt(1), row.getString(2), row.getString(3), row.getString(4))
            }
        }
        return loaded
    }

    /** The summary of the message with [id], if it was made from the same [source]. */
    fun find(id: Long, source: Int): Saved? = summaries[id]?.takeIf { it.source == source }

    fun save(id: Long, saved: Saved) {
        summaries[id] = saved
        val values = ContentValues().apply {
            put("id", id)
            put("source", saved.source)
            put("text", saved.text)
            put("details", saved.details)
            put("shown", saved.shown)
            put("time", System.currentTimeMillis())
        }
        write { it.insertWithOnConflict("summaries", null, values, SQLiteDatabase.CONFLICT_REPLACE) }
    }

    /** Remembers what is shown for the message with [id], if its summary is saved. */
    fun setShown(id: Long, shown: String) {
        val saved = summaries[id]?.takeIf { it.shown != shown } ?: return
        saved.shown = shown
        val values = ContentValues().apply { put("shown", shown) }
        write { it.update("summaries", values, "id = ?", arrayOf(id.toString())) }
    }

    private fun write(action: (SQLiteDatabase) -> Unit) = worker.execute {
        try {
            database?.let(action)
        } catch (e: Exception) {
            Log.w(TAG, "Cannot save", e)
        }
    }

    private companion object {
        private const val TAG = "VoiceSummary"
        private const val MAX_SUMMARIES = 1000
    }
}
