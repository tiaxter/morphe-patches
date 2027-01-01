package io.github.tiaxter.extension.whatsposed.live

import com.wmods.wppenhacer.xposed.utils.tinyasr.TinyAsr
import com.wmods.wppenhacer.xposed.utils.tinyasr.TinyAsrFile
import com.wmods.wppenhacer.xposed.utils.tinyasr.TinyAsrModels
import com.wmods.wppenhacer.xposed.utils.tinyasr.TinyAsrNative
import com.wmods.wppenhacer.xposed.utils.tinyasr.TinyAsrStore
import org.json.JSONArray
import java.io.File
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Live transcription on the device.
 *
 * [selected] are the languages chosen in the settings, which decide the model; [language] is the spoken one, or
 * null to detect it among them. [chatName] may block.
 */
internal class TinyAsrLive(
    filesDir: File,
    private val selected: List<String>,
    private val language: String?,
    private val chatName: () -> String?,
    private val listener: LiveTranscriber.Listener
) : LiveTranscriber {

    private val store = TinyAsrStore(File(filesDir, MODELS_DIRECTORY))
    private val lock = Any()

    // Guarded by lock
    private var queue = ArrayList<FloatArray>()
    private var scheduled = false

    @Volatile
    private var closed = false

    @Volatile
    override var spoken: String? = null
        private set

    // The rest is only used on the thread of tinyasr
    private val text = LiveText()
    private var session = 0L
    private var waiting = ArrayList<FloatArray>()
    private var waitingSize = 0
    private var detectAt = DETECTION_START
    private var failed = false

    init {
        // Loads the model before there is something to recognize
        if (candidates().size == 1) execute { open(candidates().first()) }
    }

    private fun candidates() = if (language != null) listOf(language) else selected

    override fun push(audio: FloatArray) {
        synchronized(lock) {
            queue.add(audio)
            // When recognition is slower than speech, the audio that piles up is taken all at once
            if (scheduled) return
            scheduled = true
        }
        execute(::recognizeQueue)
    }

    override fun finish() = execute {
        recognizeQueue()
        if (session == 0L) open(detect() ?: candidates().first())
        TinyAsrLiveNative.finish(session)?.let(::apply)
        if (!closed) listener.onFinished(text.toString())
    }

    // Only behind by what is being said
    override fun pending() = FloatArray(0)

    override fun close() {
        closed = true
        TinyAsr.executor.execute {
            if (session != 0L) {
                TinyAsrLiveNative.close(session)
                Models.release()
            }
            session = 0L
        }
    }

    private fun execute(action: () -> Unit) = TinyAsr.executor.execute {
        if (closed || failed) return@execute
        try {
            action()
        } catch (e: Throwable) {
            failed = true
            if (!closed) listener.onError(e, fatal = true)
        }
    }

    private fun recognizeQueue() {
        val audio = synchronized(lock) {
            scheduled = false
            queue.also { queue = ArrayList() }
        }
        if (audio.isEmpty()) return
        if (session != 0L) {
            recognize(audio)
            return
        }
        waiting.addAll(audio)
        waitingSize += audio.sumOf { it.size }
        if (waitingSize >= detectAt) {
            detectAt = waitingSize + DETECTION_STEP
            detect()?.let(::open)
        }
    }

    /** The spoken language, or null when nobody has spoken yet. */
    private fun detect(): String? {
        if (candidates().size == 1) return candidates().first()
        val vad = fetch(TinyAsrModels.voiceDetector)
        val lid = fetch(TinyAsrModels.languageDetector)
        val audio = waiting.join()
        return TinyAsrNative.detectLanguage(lid.path, vad.path, audio, audio.size, selected.joinToString(","))
    }

    private fun open(spoken: String) {
        val model = TinyAsrModels.modelFor(spoken, selected)
            ?: throw IllegalStateException("Unsupported language: $spoken")
        this.spoken = spoken
        val vad = fetch(TinyAsrModels.voiceDetector)
        val opened = try {
            TinyAsrLiveNative.open(Models.load(fetch(model.file), vad), spoken)
        } catch (_: IllegalStateException) {
            // Damaged, or left by another version of the module: back to the one that is certain to work
            Models.unload()
            store.remove(model.file.name)
            TinyAsrLiveNative.open(Models.load(fetch(model.file), vad), spoken)
        }
        chatName()?.let { TinyAsrLiveNative.setContext(opened, it.toByteArray()) }
        session = opened
        Models.acquire()
        if (!closed) listener.onReady()
        if (waiting.isNotEmpty()) recognize(waiting)
        waiting = ArrayList()
        waitingSize = 0
    }

    private fun fetch(file: TinyAsrFile): File {
        if (!store.file(file.name).exists() && !closed) listener.onDownload(file.downloadSize)
        return store.ensure(file)
    }

    private fun recognize(audio: List<FloatArray>) {
        val joined = audio.join()
        // In pieces, so that the text also moves on while catching up
        var start = 0
        while (start < joined.size && !closed) {
            val end = minOf(start + MAX_PIECE, joined.size)
            TinyAsrLiveNative.push(session, joined.copyOfRange(start, end), end - start)?.let(::apply)
            start = end
        }
    }

    private fun apply(events: ByteArray) {
        if (text.apply(JSONArray(String(events))) && !closed) listener.onText(text.toString())
    }

    private fun List<FloatArray>.join(): FloatArray {
        val result = FloatArray(sumOf { it.size })
        var position = 0
        for (piece in this) {
            piece.copyInto(result, position)
            position += piece.size
        }
        return result
    }

    /** The model of the live sessions, kept for a while after the last one. Only for the thread of tinyasr. */
    private object Models {
        private var model = 0L
        private var path: String? = null
        private var sessions = 0
        private var unloadTask: ScheduledFuture<*>? = null

        fun load(asr: File, vad: File): Long {
            unloadTask?.cancel(false)
            if (path != asr.path) {
                unload()
                model = TinyAsrNative.loadModel(asr.path, vad.path)
                path = asr.path
            }
            return model
        }

        fun acquire() {
            sessions++
        }

        fun release() {
            sessions--
            unloadTask?.cancel(false)
            unloadTask = TinyAsr.executor.schedule(::unload, UNLOAD_DELAY_SECONDS, TimeUnit.SECONDS)
        }

        fun unload() {
            // The recording that uses it is closed before the next one is opened
            check(sessions == 0) { "The model is in use" }
            if (model != 0L) TinyAsrNative.freeModel(model)
            model = 0L
            path = null
        }
    }

    private companion object {
        // Same as TinyAsr
        private const val MODELS_DIRECTORY = "tinyasr"
        private const val UNLOAD_DELAY_SECONDS = 60L
        private const val DETECTION_START = 3 * LiveTranscriber.SAMPLE_RATE
        private const val DETECTION_STEP = 2 * LiveTranscriber.SAMPLE_RATE
        private const val MAX_PIECE = LiveTranscriber.SAMPLE_RATE
    }
}
