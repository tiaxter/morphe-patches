package io.github.tiaxter.extension.whatsposed.summary

import android.app.ActivityManager
import android.app.DownloadManager
import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/**
 * Writes the summaries in a process of its own of the WhatsPosed app, added to its manifest by the patch: a model takes
 * gigabytes of memory, and Android must be able to close it without closing WhatsApp.
 */
class SummaryService : Service() {

    private class Request(val id: Long, val data: Bundle, val client: Messenger?) {
        @Volatile
        var isCancelled = false
    }

    private class Failure(val string: String, detail: String? = null) : Exception(detail ?: string)

    /** The only thread that uses the model and the files. */
    private val worker = Executors.newSingleThreadScheduledExecutor { Thread(it, "VoiceSummary") }
    private val files by lazy { ModelFiles(this) }

    // Changed on the worker, and also read on the main thread to cancel
    private val lock = Any()
    private var handle = 0L
    private var loaded: SummaryModel? = null
    private var running: Request? = null

    private var unloading: Future<*>? = null

    // Used on the main thread
    private val requests = mutableListOf<Request>()

    private val messenger = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(message: Message) {
            // Any app can bind to the service, because WhatsApp must
            val callers = packageManager.getPackagesForUid(message.sendingUid).orEmpty()
            if (callers.none { it in CALLERS }) return
            val data = message.data
            val id = data.getLong(SummaryProtocol.REQUEST)
            when (message.what) {
                SummaryProtocol.SUMMARIZE -> {
                    val request = Request(id, data, message.replyTo ?: return)
                    requests += request
                    worker.execute { run(request) }
                }

                SummaryProtocol.PRELOAD -> {
                    val request = Request(id, data, null)
                    requests += request
                    worker.execute { run(request) }
                }

                SummaryProtocol.CANCEL -> requests.filter { it.id == id }.forEach(::cancel)
            }
        }
    })

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onUnbind(intent: Intent?): Boolean {
        requests.forEach(::cancel)
        return false
    }

    override fun onDestroy() {
        requests.forEach(::cancel)
        worker.execute(::unload)
        worker.shutdown()
    }

    private fun cancel(request: Request) {
        synchronized(lock) {
            request.isCancelled = true
            if (running === request && handle != 0L) SummaryNative.setCancelled(handle, true)
        }
    }

    private fun run(request: Request) {
        unloading?.cancel(false)
        try {
            when {
                request.isCancelled -> {}
                request.client == null -> preload(request)
                else -> summarize(request)
            }
        } catch (e: Failure) {
            Log.w(TAG, "No summary", e)
            fail(request, e.string, e.message)
        } catch (e: Throwable) {
            Log.e(TAG, "No summary", e)
            fail(request, "summary_failed", e.toString())
        } finally {
            Handler(Looper.getMainLooper()).post { requests -= request }
            if (!worker.isShutdown) {
                unloading = worker.schedule(::unload, UNLOAD_DELAY_SECONDS, TimeUnit.SECONDS)
            }
        }
    }

    private fun summarize(request: Request) {
        val data = request.data
        val model = SummaryModel.find(data.getString(SummaryProtocol.MODEL)) ?: throw Failure("summary_failed")
        if (!SummaryNative.isSupported) throw Failure("summary_unsupported")
        if (!files.isInstalled(model) && !fetch(request, model)) return

        send(request, SummaryProtocol.PREPARING)
        load(model)
        use(request) { write(request, model) }
    }

    private fun preload(request: Request) {
        val model = SummaryModel.find(request.data.getString(SummaryProtocol.MODEL)) ?: return
        if (!SummaryNative.isSupported || !files.isInstalled(model)) return
        load(model)
        use(request) { SummaryNative.prepare(handle, instructions(request, model)) }
    }

    /** Runs [action] on the loaded model, so that cancelling [request] stops it. */
    private fun use(request: Request, action: () -> Unit) {
        synchronized(lock) {
            if (request.isCancelled) return
            running = request
        }
        try {
            action()
        } finally {
            synchronized(lock) {
                running = null
                SummaryNative.setCancelled(handle, false)
            }
        }
    }

    private fun language(request: Request) =
        request.data.getString(SummaryProtocol.LANGUAGE) ?: "the language of the transcript"

    private fun instructions(request: Request, model: SummaryModel) =
        model.before(SummaryPrompt.instructions(request.data.getInt(SummaryProtocol.KIND), language(request))).toByteArray()

    private fun write(request: Request, model: SummaryModel) {
        val language = language(request)
        val text = request.data.getString(SummaryProtocol.TEXT).orEmpty()
        val kind = request.data.getInt(SummaryProtocol.KIND)
        val opening = SummaryPrompt.opening(kind, language, text)
        val listener = object : SummaryNative.Listener {
            private var lastSent = 0L

            override fun onText(text: ByteArray) {
                val now = SystemClock.elapsedRealtime()
                if (now - lastSent < UPDATE_MS) return
                lastSent = now
                val summary = SummaryPrompt.clean(opening + text.decodeToString())
                if (summary.isNotEmpty()) send(request, SummaryProtocol.WRITING) {
                    putString(SummaryProtocol.TEXT, summary)
                }
            }
        }
        val answer = try {
            SummaryNative.summarize(
                handle,
                instructions(request, model),
                text.toByteArray(),
                (SummaryPrompt.reminder(kind, language, text) + model.after() + opening).toByteArray(),
                MAX_TOKENS, MAX_CONTEXT, listener
            )
        } catch (e: IllegalArgumentException) {
            throw Failure("summary_too_long", e.message)
        } ?: return
        val summary = SummaryPrompt.clean(opening + answer.decodeToString())
        if (summary.isEmpty() || summary == opening) throw Failure("summary_failed", "Empty summary")
        send(request, SummaryProtocol.DONE) { putString(SummaryProtocol.TEXT, summary) }
    }

    /** Returns whether the model is there now. */
    private fun fetch(request: Request, model: SummaryModel): Boolean {
        // A finished download can still be there, not verified, if the service was closed
        if (!files.isDownloading(model)) {
            if (!request.data.getBoolean(SummaryProtocol.MAY_DOWNLOAD)) {
                send(request, SummaryProtocol.NEEDS_DOWNLOAD) {
                    putBoolean(SummaryProtocol.LOW_MEMORY, memoryGb() < model.minimumMemoryGb)
                }
                return false
            }
            if (!files.hasSpaceFor(model)) throw Failure("summary_no_space")
            files.download(model, request.data.getString(SummaryProtocol.DOWNLOAD_TITLE) ?: model.name)
        }
        while (true) {
            if (request.isCancelled) return false
            when (val download = files.progress(model)) {
                is ModelFiles.Download.Finished -> break
                is ModelFiles.Download.Running -> sendPercent(request, download.percent)
                is ModelFiles.Download.Paused -> sendPercent(request, -1)
                is ModelFiles.Download.Failed -> {
                    files.remove(model)
                    throw if (download.reason == DownloadManager.ERROR_INSUFFICIENT_SPACE) {
                        Failure("summary_no_space")
                    } else {
                        Failure("summary_download_failed", "Download failed: ${download.reason}")
                    }
                }
            }
            Thread.sleep(POLLING_MS)
        }
        send(request, SummaryProtocol.PREPARING)
        if (!files.install(model) { request.isCancelled }) {
            if (request.isCancelled) return false
            throw Failure("summary_download_failed", "The file is damaged")
        }
        files.removeAllExcept(model)
        return true
    }

    private fun load(model: SummaryModel) {
        if (loaded === model) return
        unload()
        val new = SummaryNative.load(files.file(model).path.toByteArray(), bigCores())
        synchronized(lock) {
            handle = new
            loaded = model
        }
    }

    private fun unload() {
        val old = synchronized(lock) { handle.also { handle = 0L; loaded = null } }
        if (old != 0L) SummaryNative.free(old)
    }

    /** The slow cores would only make the others wait. */
    private fun bigCores(): Int {
        val speeds = (0 until Runtime.getRuntime().availableProcessors()).mapNotNull { core ->
            runCatching {
                File("/sys/devices/system/cpu/cpu$core/cpufreq/cpuinfo_max_freq").readText().trim().toLong()
            }.getOrNull()
        }
        val fastest = speeds.maxOrNull() ?: return DEFAULT_THREADS
        return speeds.count { it >= fastest * 0.7 }.coerceIn(2, 6)
    }

    private fun memoryGb(): Int {
        val info = ActivityManager.MemoryInfo()
        getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        // What the system reports is less than what the phone is sold with
        return Math.ceil(info.totalMem / (1024.0 * 1024 * 1024)).toInt()
    }

    private fun sendPercent(request: Request, percent: Int) =
        send(request, SummaryProtocol.DOWNLOADING) { putInt(SummaryProtocol.PERCENT, percent) }

    private fun fail(request: Request, string: String, detail: String?) = send(request, SummaryProtocol.FAILED) {
        putString(SummaryProtocol.TEXT, string)
        putString(SummaryProtocol.DETAIL, detail)
    }

    private fun send(request: Request, what: Int, fill: Bundle.() -> Unit = {}) {
        val client = request.client ?: return
        if (request.isCancelled) return
        val message = Message.obtain(null, what)
        message.data = Bundle().apply {
            putLong(SummaryProtocol.REQUEST, request.id)
            fill()
        }
        try {
            client.send(message)
        } catch (_: RemoteException) {
            // WhatsApp was closed
            cancel(request)
        }
    }

    private companion object {
        private const val TAG = "VoiceSummary"
        private val CALLERS = setOf("com.whatsapp", "com.whatsapp.w4b")

        private const val DEFAULT_THREADS = 4
        private const val MAX_TOKENS = 512

        // About half an hour of speech
        private const val MAX_CONTEXT = 8192
        private const val UPDATE_MS = 150L
        private const val POLLING_MS = 1000L
        private const val UNLOAD_DELAY_SECONDS = 60L
    }
}
