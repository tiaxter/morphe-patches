package io.github.tiaxter.extension.whatsposed.speech

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * A model on the device, in the files of the WhatsPosed app. The system downloads it, so that a download goes on when
 * WhatsApp is closed and resumes by itself.
 */
internal class SpeechFiles(private val context: Context, private val model: SpeechModel) {

    private val state = context.getSharedPreferences("${model.provider}_model", Context.MODE_PRIVATE)
    private val manager = context.getSystemService(DownloadManager::class.java)

    fun directory() =
        context.getExternalFilesDir(model.provider) ?: throw IllegalStateException("The storage is not available")

    /** Whether all the files are there and were verified. */
    fun isInstalled() = state.getString(VERIFIED, null) == model.commit &&
        model.parts.all { file(it).length() == it.size }

    /**
     * Downloads what is missing over Wi-Fi, and returns how much is there in percent. It is 100 once the files are also
     * verified, which takes some seconds.
     */
    fun fetch(): Int {
        val done = model.parts.sumOf { part -> progress(part) ?: 0L.also { download(part) } }
        if (done < model.parts.sumOf { it.size }) return (done * 100 / model.parts.sumOf { it.size }).toInt().coerceAtMost(99)
        for (part in model.parts) {
            if (sha256(file(part)) == part.sha256) continue
            remove(part)
            throw IOException("${part.name} is damaged")
        }
        // The downloads stay in the download manager: removing them would delete the files
        state.edit().putString(VERIFIED, model.commit).commit()
        return 100
    }

    private fun file(part: SpeechModel.Part) = File(directory(), part.name)

    /** How many bytes are there, or null if the download has to start. */
    private fun progress(part: SpeechModel.Part): Long? {
        val id = state.getLong(part.sha256, -1)
        if (id < 0) return null
        manager.query(DownloadManager.Query().setFilterById(id)).use { row ->
            // Cancelled in the notification or in the app of the downloads
            if (row == null || !row.moveToFirst()) return null
            fun index(column: String) = row.getColumnIndexOrThrow(column)
            return when (row.getInt(index(DownloadManager.COLUMN_STATUS))) {
                DownloadManager.STATUS_SUCCESSFUL -> part.size.takeIf { file(part).length() == it }
                DownloadManager.STATUS_FAILED -> {
                    val reason = row.getInt(index(DownloadManager.COLUMN_REASON))
                    remove(part)
                    throw IOException("The download of ${part.name} failed: $reason")
                }

                else -> row.getLong(index(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)).coerceIn(0, part.size - 1)
            }
        }
    }

    private fun download(part: SpeechModel.Part) {
        remove(part)
        if (directory().usableSpace < part.size + SPARE_BYTES) throw IOException("There is not enough space")
        val request = DownloadManager.Request(Uri.parse("${model.url}/${part.name}"))
            .setTitle(model.title)
            .setAllowedOverMetered(false)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(context, model.provider, part.name)
        state.edit().putLong(part.sha256, manager.enqueue(request)).commit()
    }

    private fun remove(part: SpeechModel.Part) {
        val id = state.getLong(part.sha256, -1)
        if (id >= 0) manager.remove(id)
        file(part).delete()
        state.edit().remove(part.sha256).remove(VERIFIED).commit()
    }

    /** Deletes the model and stops its download. */
    fun removeAll() = model.parts.filter { state.contains(it.sha256) || file(it).exists() }.forEach(::remove)

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        private const val VERIFIED = "verified"
        private const val SPARE_BYTES = 300_000_000L
    }
}
