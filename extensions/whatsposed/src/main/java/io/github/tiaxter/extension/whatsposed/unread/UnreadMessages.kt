package io.github.tiaxter.extension.whatsposed.unread

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import java.io.File

/** Reads the unread messages from the database of WhatsApp. It is only read, so nothing is marked as read. */
internal class UnreadMessages(private val context: Context) {

    class Chat(val id: Long, val unread: Int)

    /** [sender] is null in a chat with one person. */
    class Message(val sender: String?, val text: String?, val type: Int)

    private var path: String? = null
    private var database: SQLiteDatabase? = null

    /** The chat of [jid] if it has a number of unread messages. Those marked as unread by hand have a negative one. */
    fun find(jid: String): Chat? =
        open()?.rawQuery(FIND_CHAT, arrayOf(jid, jid, jid))?.use {
            val unread = if (it.moveToFirst()) it.getInt(1) else null
            if (unread == null) Log.w(TAG, "The chat is not in the database")
            if (unread != null && unread > 0) Chat(it.getLong(0), unread) else null
        }

    /** The unread messages of [chat], the oldest first. */
    fun load(chat: Chat): List<Message> {
        val messages = mutableListOf<Message>()
        open()?.rawQuery(LOAD_MESSAGES, arrayOf(chat.id.toString(), chat.unread.toString()))?.use {
            while (it.moveToNext()) messages += Message(it.getString(0), it.getString(1), it.getInt(2))
        }
        return messages.asReversed()
    }

    /**
     * Never closed while WhatsApp runs, as WhatsPosed does: closing a file also drops the locks that the other
     * connections of the same process have on it.
     */
    @Synchronized
    private fun open(): SQLiteDatabase? {
        val file = File(accountDirectory(), "databases/msgstore.db")
        database?.takeIf { it.isOpen && path == file.path }?.let { return it }
        if (!file.exists()) {
            Log.w(TAG, "The database of WhatsApp was not found")
            return null
        }
        return SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).also {
            database = it
            path = file.path
        }
    }

    /** WhatsApp can have more accounts, see getAccountDataDir in WhatsPosed. */
    private fun accountDirectory(): File {
        val directory = context.filesDir.parentFile!!
        val active = File(directory, "app_account_switching/active_account")
        val account = runCatching { active.readText().trim() }.getOrDefault("")
        return File(directory, "accounts/$account").takeIf { account.isNotEmpty() && it.exists() } ?: directory
    }

    companion object {
        private const val TAG = "UnreadSummary"

        const val TYPE_VOICE = 2
        private const val TYPE_SYSTEM = 7

        // The same person can have two identifiers, and the chat can be of either
        private const val FIND_CHAT = """
            SELECT _id, unseen_message_count FROM chat
            WHERE jid_row_id IN (
                SELECT _id FROM jid WHERE raw_string = ?
                UNION SELECT m.jid_row_id FROM jid_map m JOIN jid j ON j._id = m.lid_row_id WHERE j.raw_string = ?
                UNION SELECT m.lid_row_id FROM jid_map m JOIN jid j ON j._id = m.jid_row_id WHERE j.raw_string = ?
            )
            ORDER BY unseen_message_count DESC LIMIT 1"""

        private const val LOAD_MESSAGES = """
            SELECT jid.raw_string, message.text_data, message.message_type FROM message
            LEFT JOIN jid ON jid._id = message.sender_jid_row_id
            WHERE message.chat_row_id = ? AND message.from_me = 0 AND message.message_type <> $TYPE_SYSTEM
            ORDER BY message.sort_id DESC LIMIT CAST(? AS INTEGER)"""
    }
}
