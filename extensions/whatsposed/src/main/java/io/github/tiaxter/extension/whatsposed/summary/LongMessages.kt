package io.github.tiaxter.extension.whatsposed.summary

import android.content.Context
import android.content.SharedPreferences
import io.github.tiaxter.extension.whatsposed.unread.WhatsAppDatabase

/** Which voice messages are summarized without being asked. */
internal class LongMessages(context: Context, private val minutes: Int) {

    private val database = WhatsAppDatabase(context)

    /** Whether the message with [id] was received in the last days and is long. Blocks. */
    fun contains(id: Long): Boolean {
        val oldest = System.currentTimeMillis() - MAX_AGE_MS
        return database.open()?.rawQuery(FIND, arrayOf("$id", "${minutes * 60}", "$oldest"))
            ?.use { it.moveToFirst() } == true
    }

    companion object {
        private const val MAX_AGE_MS = 2 * 24 * 60 * 60_000L

        // Durations are in seconds, and times in milliseconds
        private const val FIND = """
            SELECT 1 FROM message JOIN message_media ON message_media.message_row_id = message._id
            WHERE message._id = CAST(? AS INTEGER) AND message.from_me = 0
            AND message_media.media_duration >= CAST(? AS INTEGER) AND message.timestamp >= CAST(? AS INTEGER)"""

        /** From how many minutes, or null if it is turned off. */
        fun minutes(preferences: SharedPreferences) = preferences.getString("summary_auto", null)?.toIntOrNull()
    }
}
