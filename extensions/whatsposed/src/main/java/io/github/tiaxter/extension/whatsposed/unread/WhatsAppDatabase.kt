package io.github.tiaxter.extension.whatsposed.unread

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import java.io.File

/** The messages of the active account. They are only read. */
internal class WhatsAppDatabase(private val context: Context) {

    private var path: String? = null
    private var database: SQLiteDatabase? = null

    /**
     * Never closed while WhatsApp runs, as WhatsPosed does: closing a file also drops the locks that the other
     * connections of the same process have on it.
     */
    @Synchronized
    fun open(): SQLiteDatabase? {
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

    private companion object {
        private const val TAG = "WhatsAppDatabase"
    }
}
