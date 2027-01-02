package io.github.tiaxter.extension.whatsposed.summary

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import java.io.File
import java.security.MessageDigest

/**
 * The models on the device, in the files of the WhatsPosed app. The system downloads them, so that a download goes on
 * when WhatsApp is closed and resumes by itself.
 */
internal class ModelFiles(private val context: Context) {

    sealed interface Download {
        class Running(val percent: Int) : Download

        /** Waiting for Wi-Fi, usually. */
        object Paused : Download
        object Finished : Download
        class Failed(val reason: Int) : Download
    }

    private val state = context.getSharedPreferences("summary_models", Context.MODE_PRIVATE)
    private val manager = context.getSystemService(DownloadManager::class.java)

    fun file(model: SummaryModel) = File(directory(), model.file)

    private fun directory() =
        context.getExternalFilesDir(DIRECTORY) ?: throw IllegalStateException("The storage is not available")

    /** Whether the whole file is there and was verified. */
    fun isInstalled(model: SummaryModel): Boolean {
        val size = state.getLong(verifiedKey(model), 0)
        return size > 0 && file(model).length() == size
    }

    fun isDownloading(model: SummaryModel) = state.contains(downloadKey(model))

    fun hasSpaceFor(model: SummaryModel) =
        directory().usableSpace > (model.megabytes + SPARE_MEGABYTES) * 1_000_000L

    /** Downloads [model] over Wi-Fi, from the beginning. */
    fun download(model: SummaryModel, title: String) {
        remove(model)
        val request = DownloadManager.Request(Uri.parse(model.url))
            .setTitle(title)
            .setAllowedOverMetered(false)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(context, DIRECTORY, model.file)
        state.edit().putLong(downloadKey(model), manager.enqueue(request)).commit()
    }

    fun progress(model: SummaryModel): Download {
        val query = DownloadManager.Query().setFilterById(state.getLong(downloadKey(model), -1))
        manager.query(query).use { row ->
            // Cancelled in the notification or in the app of the downloads
            if (row == null || !row.moveToFirst()) return Download.Failed(0)
            fun value(column: String) = row.getLong(row.getColumnIndexOrThrow(column))
            return when (value(DownloadManager.COLUMN_STATUS).toInt()) {
                DownloadManager.STATUS_SUCCESSFUL -> Download.Finished
                DownloadManager.STATUS_FAILED -> Download.Failed(value(DownloadManager.COLUMN_REASON).toInt())
                DownloadManager.STATUS_RUNNING -> {
                    val total = value(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                        .takeIf { it > 0 } ?: (model.megabytes * 1_000_000L)
                    val done = value(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                    Download.Running((done * 100 / total).toInt().coerceIn(0, 100))
                }

                else -> Download.Paused
            }
        }
    }

    /** Checks the finished download, which takes some seconds. Returns false, and removes it, if it is damaged. */
    fun install(model: SummaryModel, isCancelled: () -> Boolean): Boolean {
        val file = file(model)
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                // It is checked again the next time
                if (isCancelled()) return false
                digest.update(buffer, 0, count)
            }
        }
        if (digest.digest().joinToString("") { "%02x".format(it) } != model.sha256) {
            remove(model)
            return false
        }
        // The entry stays in the download manager: removing it would delete the file
        state.edit().putLong(verifiedKey(model), file.length()).commit()
        return true
    }

    fun remove(model: SummaryModel) {
        listOfNotNull(model.replaced, model.sha256).forEach { remove(model.file, it) }
        // What LiteRT-LM compiled from the file
        context.cacheDir.listFiles { file -> file.name.startsWith(model.file) }?.forEach { it.deleteRecursively() }
    }

    private fun remove(name: String, sha256: String) {
        val id = state.getLong(downloadKey(sha256), -1)
        if (id >= 0) manager.remove(id)
        File(directory(), name).delete()
        state.edit().remove(downloadKey(sha256)).remove(verifiedKey(sha256)).commit()
    }

    /** Only one model is kept, because they are large. */
    fun removeAllExcept(kept: SummaryModel?) {
        SummaryModel.all.filter { it.id != kept?.id && (isDownloading(it) || file(it).exists()) }.forEach(::remove)
        SummaryModel.removed
            .filter { (name, sha256) -> state.contains(downloadKey(sha256)) || File(directory(), name).exists() }
            .forEach { (name, sha256) -> remove(name, sha256) }
    }

    private fun downloadKey(model: SummaryModel) = downloadKey(model.sha256)
    private fun downloadKey(sha256: String) = "download:$sha256"
    private fun verifiedKey(model: SummaryModel) = verifiedKey(model.sha256)
    private fun verifiedKey(sha256: String) = "verified:$sha256"

    private companion object {
        private const val DIRECTORY = "summary"
        private const val SPARE_MEGABYTES = 500L
    }
}
