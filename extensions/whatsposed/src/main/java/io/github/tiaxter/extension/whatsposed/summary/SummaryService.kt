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

/**
 * Writes the summaries in a process of its own of the WhatsPosed app, added to its manifest by the patch: a model takes
 * gigabytes of memory, and Android must be able to close it without closing WhatsApp.
 */
class SummaryService : Service() {

    private class Request(val id: Long, val data: Bundle, val client: Messenger?) {
        @Volatile
        var isCancelled = false

        // Used on the worker, after it is created
        var start = SystemClock.elapsedRealtime()
        var loadingMs = 0L
    }

    private class Failure(val string: String, detail: String? = null) : Exception(detail ?: string)

    /** The only thread that uses the model and the files. */
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "VoiceSummary") }
    private val files by lazy { ModelFiles(this) }

    // Changed on the worker, and also read on the main thread to cancel
    private val lock = Any()
    private var engine: SummaryEngine? = null
    private var loaded: Pair<SummaryModel, Boolean>? = null
    private var running: Request? = null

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
            if (running === request) engine?.setCancelled(true)
        }
    }

    private fun run(request: Request) {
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
            // It may not work anymore
            unload()
            fail(request, "summary_failed", e.toString())
        } finally {
            Handler(Looper.getMainLooper()).post { requests -= request }
        }
    }

    private fun summarize(request: Request) {
        val data = request.data
        val model = SummaryModel.find(data.getString(SummaryProtocol.MODEL)) ?: throw Failure("summary_failed")
        if (!SummaryNative.isSupported) throw Failure("summary_unsupported")
        if (!files.isInstalled(model)) {
            if (!fetch(request, model)) return
            request.start = SystemClock.elapsedRealtime()
        }

        send(request, SummaryProtocol.PREPARING)
        val engine = load(model, request)
        request.loadingMs = SystemClock.elapsedRealtime() - request.start
        use(request, engine) { write(request, model, engine) }
    }

    private fun preload(request: Request) {
        val model = SummaryModel.find(request.data.getString(SummaryProtocol.MODEL)) ?: return
        if (!SummaryNative.isSupported || !files.isInstalled(model)) return
        if (engine == null && memory().lowMemory) return
        val engine = load(model, request)
        use(request, engine) { engine.prepare(instructions(request, model)) }
    }

    /** Runs [action], which uses [engine], so that cancelling [request] stops it. */
    private fun use(request: Request, engine: SummaryEngine, action: () -> Unit) {
        synchronized(lock) {
            if (request.isCancelled) return
            running = request
        }
        try {
            action()
        } finally {
            synchronized(lock) {
                running = null
                engine.setCancelled(false)
            }
        }
    }

    private fun language(request: Request) =
        request.data.getString(SummaryProtocol.LANGUAGE) ?: "the language of the transcript"

    private fun kind(request: Request) = request.data.getInt(SummaryProtocol.KIND)

    private fun instructions(request: Request, model: SummaryModel) =
        model.before(SummaryPrompt.instructions(kind(request), language(request)))

    private fun write(request: Request, model: SummaryModel, engine: SummaryEngine) {
        val language = language(request)
        val text = request.data.getString(SummaryProtocol.TEXT).orEmpty()
        val opening = SummaryPrompt.opening(kind(request), language, text)
        val reminder = SummaryPrompt.reminder(
            kind(request), language, text,
            SummaryPrompt.Length.of(request.data.getString(SummaryProtocol.LENGTH)),
            request.data.getInt(SummaryProtocol.ATTEMPT), model.mistakesYou
        )
        var lastSent = 0L
        val onText = { written: String ->
            val now = SystemClock.elapsedRealtime()
            if (now - lastSent >= UPDATE_MS) {
                lastSent = now
                val summary = SummaryPrompt.clean(opening + written)
                if (summary.isNotEmpty()) send(request, SummaryProtocol.WRITING) {
                    putString(SummaryProtocol.TEXT, summary)
                }
            }
        }
        fun ask(more: String, onText: (String) -> Unit): String? {
            val answer = engine.summarize(
                instructions(request, model), text,
                reminder + more + model.after() + opening, onText
            ) ?: return null
            return SummaryPrompt.clean(opening + answer).takeIf { it != opening }.orEmpty()
        }
        var summary = try {
            ask("", onText)
        } catch (e: SummaryEngine.TextTooLong) {
            throw Failure("summary_too_long", e.message)
        } ?: return
        if (summary.isEmpty()) throw Failure("summary_failed", "Empty summary")
        // The answer about the jokes has numbers of its own, and a joke has no facts
        if (kind(request) != SummaryProtocol.KIND_JOKES && kind(request) != SummaryProtocol.KIND_FUN) {
            val check = FactCheck(text, language)
            val unknown = check.unknown(summary)
            if (unknown.isNotEmpty()) {
                // The first one stays on the screen meanwhile
                val second = try {
                    ask(SummaryPrompt.correction(unknown.map(summary::substring))) {} ?: return
                } catch (_: SummaryEngine.TextTooLong) {
                    ""
                }
                if (second.isNotEmpty() && check.unknown(second).size < unknown.size) summary = second
                summary = check.mark(summary)
            }
        }
        send(request, SummaryProtocol.DONE) {
            putString(SummaryProtocol.TEXT, summary)
            putBoolean(SummaryProtocol.IS_ON_GPU, engine.isOnGpu)
            putBoolean(SummaryProtocol.HAS_DRAFTER, engine.hasDrafter)
            putLong(SummaryProtocol.LOADING_MS, request.loadingMs)
            putLong(SummaryProtocol.TOTAL_MS, SystemClock.elapsedRealtime() - request.start)
        }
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

    private fun load(model: SummaryModel, request: Request): SummaryEngine {
        val mayDraft = request.data.getBoolean(SummaryProtocol.MAY_DRAFT)
        engine?.let { if (loaded == model to mayDraft) return it }
        unload()
        val file = files.file(model)
        val new = if (model.usesGpu) LiteRtEngine(this, file, bigCores(), mayDraft) else LlamaEngine(file, bigCores())
        synchronized(lock) {
            engine = new
            loaded = model to mayDraft
        }
        return new
    }

    private fun unload() {
        val old = synchronized(lock) { engine.also { engine = null; loaded = null } }
        old?.close()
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
        // What the system reports is less than what the phone is sold with
        return Math.ceil(memory().totalMem / (1024.0 * 1024 * 1024)).toInt()
    }

    private fun memory() = ActivityManager.MemoryInfo()
        .also { getSystemService(ActivityManager::class.java).getMemoryInfo(it) }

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
        private const val UPDATE_MS = 150L
        private const val POLLING_MS = 1000L
    }
}
