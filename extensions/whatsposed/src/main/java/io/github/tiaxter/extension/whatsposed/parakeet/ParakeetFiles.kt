package io.github.tiaxter.extension.whatsposed.parakeet

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * The model on the device, in the files of the WhatsPosed app. The system downloads it, so that a download goes on when
 * WhatsApp is closed and resumes by itself.
 */
internal class ParakeetFiles(private val context: Context) {

    private class Part(val name: String, val size: Long, val sha256: String)

    private val state = context.getSharedPreferences("parakeet_model", Context.MODE_PRIVATE)
    private val manager = context.getSystemService(DownloadManager::class.java)

    fun directory() =
        context.getExternalFilesDir(DIRECTORY) ?: throw IllegalStateException("The storage is not available")

    /** Whether all the files are there and were verified. */
    fun isInstalled() = state.getString(VERIFIED, null) == COMMIT && PARTS.all { file(it).length() == it.size }

    /**
     * Downloads what is missing over Wi-Fi, and returns how much is there in percent. It is 100 once the files are also
     * verified, which takes some seconds.
     */
    fun fetch(title: String): Int {
        val done = PARTS.sumOf { part -> progress(part) ?: 0L.also { download(part, title) } }
        if (done < PARTS.sumOf { it.size }) return (done * 100 / PARTS.sumOf { it.size }).toInt().coerceAtMost(99)
        for (part in PARTS) {
            if (sha256(file(part)) == part.sha256) continue
            remove(part)
            throw IOException("${part.name} is damaged")
        }
        // The downloads stay in the download manager: removing them would delete the files
        state.edit().putString(VERIFIED, COMMIT).commit()
        return 100
    }

    private fun file(part: Part) = File(directory(), part.name)

    /** How many bytes are there, or null if the download has to start. */
    private fun progress(part: Part): Long? {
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

    private fun download(part: Part, title: String) {
        remove(part)
        if (directory().usableSpace < part.size + SPARE_BYTES) throw IOException("There is not enough space")
        val request = DownloadManager.Request(Uri.parse("$URL/${part.name}"))
            .setTitle(title)
            .setAllowedOverMetered(false)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(context, DIRECTORY, part.name)
        state.edit().putLong(part.sha256, manager.enqueue(request)).commit()
    }

    private fun remove(part: Part) {
        val id = state.getLong(part.sha256, -1)
        if (id >= 0) manager.remove(id)
        file(part).delete()
        state.edit().remove(part.sha256).remove(VERIFIED).commit()
    }

    /** Deletes the model and stops its download. */
    fun removeAll() = PARTS.filter { state.contains(it.sha256) || file(it).exists() }.forEach(::remove)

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

    companion object {
        private const val DIRECTORY = "parakeet"
        private const val VERIFIED = "verified"
        private const val SPARE_BYTES = 300_000_000L

        // Parakeet TDT 0.6B v3 by NVIDIA (CC BY 4.0), converted by the authors of sherpa-onnx
        private const val COMMIT = "1b9656b62082e659d631466eedad15e7fa75b2e0"
        private const val URL = "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8/resolve/$COMMIT"
        private val PARTS = listOf(
            Part("encoder.int8.onnx", 653312901, "75746d7d8c3c386eb12e4a853f97bc821c577f2635aba078777ed3466c5dfd2f"),
            Part("decoder.int8.onnx", 11845274, "0222a86147299d4dee90edf95b6d13827edb42ad8b7c9cf0b2582f030937c0b5"),
            Part("joiner.int8.onnx", 6355277, "cbd02f3696e9944970111fb439d9c3fd365a80374565f13f2b9c7007d253fc98"),
            Part("tokens.txt", 93939, "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d")
        )

        /** The languages it knows, with the codes of tinyasr. It finds out by itself which one is spoken. */
        val LANGUAGES = setOf(
            "bg", "hr", "cs", "da", "nl", "en", "et", "fi", "fr", "de", "el", "hu", "it", "lv", "lt", "mt", "pl", "pt",
            "ro", "sk", "sl", "es", "sv", "ru", "uk"
        )
    }
}
