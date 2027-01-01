package io.github.tiaxter.extension.whatsposed

import android.content.Context
import android.util.Log
import com.wmods.wppenhacer.xposed.utils.tinyasr.TinyAsr
import io.github.tiaxter.extension.whatsposed.unread.Contacts
import io.github.tiaxter.extension.whatsposed.unread.WhatsAppDatabase
import java.io.File

/** The names that are likely to be said in a voice message, for tinyasr. Without them it only makes more mistakes. */
internal object ChatNames {

    private const val TAG = "ChatNames"

    // The path in the database starts from a folder that depends on the version. The last message is the one on the
    // screen, if the same file was forwarded
    private const val FIND = """
        SELECT chat_jid.raw_string, sender_jid.raw_string FROM message_media
        JOIN message ON message._id = message_media.message_row_id
        JOIN chat ON chat._id = message.chat_row_id
        JOIN jid chat_jid ON chat_jid._id = chat.jid_row_id
        LEFT JOIN jid sender_jid ON sender_jid._id = message.sender_jid_row_id
        WHERE substr(message_media.file_path, -length(?1)) = ?1
        ORDER BY message._id DESC LIMIT 1"""

    // The loader of the module, which also has this class
    private val contacts by lazy { Contacts(this) }
    private var database: WhatsAppDatabase? = null

    /** The chat where [file] is, and who sent it if it is a group. Blocks. */
    @Synchronized
    fun of(file: File, context: Context): TinyAsr.Context? = attempt {
        val database = database ?: WhatsAppDatabase(context).also { database = it }
        database.open()?.rawQuery(FIND, arrayOf("/${file.name}"))?.use { row ->
            if (!row.moveToFirst()) return@use null
            fun name(column: Int) = row.getString(column)?.let(contacts::name)
            TinyAsr.Context(name(0), name(1))
        }
    }

    /** The name of the chat with [jid]. Blocks. */
    fun find(jid: String): String? = attempt { contacts.name(jid) }

    private fun <T> attempt(action: () -> T?): T? = try {
        action()
    } catch (e: Throwable) {
        // WhatsPosed or WhatsApp changed
        Log.w(TAG, "No names", e)
        null
    }
}
