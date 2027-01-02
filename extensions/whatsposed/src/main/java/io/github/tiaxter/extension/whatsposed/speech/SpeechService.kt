package io.github.tiaxter.extension.whatsposed.speech

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.util.Log
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Transcribes in a process of its own of the WhatsPosed app, added to its manifest by the patch: a model takes 1 or 2
 * gigabytes of memory, and Android must be able to close it without closing WhatsApp. It is freed when WhatsApp
 * unbinds.
 */
class SpeechService : Service() {

    /** The only thread that uses the model and the files. */
    private val worker = Executors.newSingleThreadExecutor { Thread(it, TAG) }
    private var model: SpeechModel? = null
    private var engine: SpeechEngine? = null

    private val messenger = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(message: Message) {
            val data = message.data
            data.classLoader = ParcelFileDescriptor::class.java.classLoader
            @Suppress("DEPRECATION")
            val audio = data.getParcelable<ParcelFileDescriptor>(SpeechProtocol.AUDIO)
            // Any app can bind to the service, because WhatsApp must
            val callers = packageManager.getPackagesForUid(message.sendingUid).orEmpty()
            val client = message.replyTo
            val model = SpeechModel.entries.firstOrNull { it.name == data.getString(SpeechProtocol.MODEL) }
            if (message.what != SpeechProtocol.TRANSCRIBE || callers.none { it in CALLERS } || client == null ||
                audio == null || model == null
            ) {
                audio?.close()
                return
            }
            val languages = data.getStringArray(SpeechProtocol.LANGUAGES).orEmpty().filter { it in model.languages }
            val mayDownload = !data.getBoolean(SpeechProtocol.ONLY_IF_INSTALLED)
            worker.execute { run(client, data.getLong(SpeechProtocol.REQUEST), audio, model, languages, mayDownload) }
        }
    })

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        worker.execute(::unload)
        worker.shutdown()
    }

    private fun run(
        client: Messenger, request: Long, audio: ParcelFileDescriptor, model: SpeechModel, languages: List<String>,
        mayDownload: Boolean
    ) {
        val answer = Message()
        answer.data = Bundle().apply { putLong(SpeechProtocol.REQUEST, request) }
        try {
            // Closing it also stops WhatsApp from writing
            ParcelFileDescriptor.AutoCloseInputStream(audio).use { input ->
                val files = SpeechFiles(this, model)
                val percent = when {
                    files.isInstalled() -> 100
                    mayDownload -> files.fetch()
                    else -> 0
                }
                if (percent < 100) {
                    answer.what = SpeechProtocol.DOWNLOADING
                    answer.data.putInt(SpeechProtocol.PERCENT, percent)
                } else {
                    answer.what = SpeechProtocol.DONE
                    answer.data.putByteArray(SpeechProtocol.WORDS, transcribe(input, model, files, languages).toByteArray())
                }
            }
        } catch (e: Throwable) {
            Log.e(TAG, "No transcript", e)
            // It may not work anymore
            unload()
            answer.what = SpeechProtocol.FAILED
            answer.data.putString(SpeechProtocol.DETAIL, e.toString())
        }
        try {
            client.send(answer)
        } catch (e: RemoteException) {
            Log.w(TAG, "WhatsApp was closed", e)
        }
    }

    private fun transcribe(
        input: InputStream, model: SpeechModel, files: SpeechFiles, languages: List<String>
    ): String {
        if (this.model != model) unload()
        val engine = engine ?: model.load(files.directory(), bigCores()).also {
            engine = it
            this.model = model
        }
        val lines = StringBuilder()
        PieceReader(input).forEachPiece { audio, size, offset ->
            for (word in engine.transcribe(audio, size, languages)) {
                lines.append("%.2f %.2f %.3f ".format(Locale.ROOT, offset + word.start, offset + word.end, word.probability))
                if (!word.isJoined) lines.append(' ')
                lines.append(word.text).append('\n')
            }
        }
        return lines.toString()
    }

    private fun unload() {
        engine?.close()
        engine = null
        model = null
    }

    /** The slow cores would only make the others wait. */
    private fun bigCores(): Int {
        val speeds = (0 until Runtime.getRuntime().availableProcessors()).mapNotNull { core ->
            runCatching {
                File("/sys/devices/system/cpu/cpu$core/cpufreq/cpuinfo_max_freq").readText().trim().toLong()
            }.getOrNull()
        }
        val fastest = speeds.maxOrNull() ?: return 4
        return speeds.count { it >= fastest * 0.7 }.coerceIn(2, 4)
    }

    private companion object {
        private const val TAG = "LocalSpeech"
        private val CALLERS = setOf("com.whatsapp", "com.whatsapp.w4b")
    }
}

/** Reads 16-bit samples from [input], and hands them out in pieces that the models can take. */
internal class PieceReader(private val input: InputStream) {

    private val audio = FloatArray(MAX_PIECE)
    private val bytes = ByteArray(MAX_PIECE * 2)
    private var size = 0
    private var isEnd = false

    /** [use] gets the audio, its size and its time in seconds. */
    fun forEachPiece(use: (FloatArray, Int, Float) -> Unit) {
        var used = 0L
        fill()
        while (size > 0) {
            val count = pieceLength(audio, size)
            use(audio, count, used.toFloat() / SAMPLE_RATE)
            audio.copyInto(audio, 0, count, size)
            size -= count
            used += count
            fill()
        }
    }

    private fun fill() {
        var length = 0
        val wanted = (audio.size - size) * 2
        while (!isEnd && length < wanted) {
            val count = input.read(bytes, length, wanted - length)
            if (count < 0) isEnd = true else length += count
        }
        val samples = ByteBuffer.wrap(bytes, 0, length).order(ByteOrder.nativeOrder()).asShortBuffer()
        while (samples.hasRemaining()) audio[size++] = samples.get() / 32768f
    }

    companion object {
        const val SAMPLE_RATE = 16_000

        // The memory and the time of the models grow faster than the audio
        const val MAX_PIECE = 30 * SAMPLE_RATE
        private const val MIN_PIECE = 15 * SAMPLE_RATE
        private const val FRAME = SAMPLE_RATE / 50
        private const val PAUSE_FRAMES = 15

        /** Cuts where it is quietest, so that no word is split. */
        internal fun pieceLength(audio: FloatArray, size: Int): Int {
            if (size < MAX_PIECE) return size
            val levels = FloatArray((MAX_PIECE - MIN_PIECE) / FRAME) { frame ->
                var sum = 0f
                for (i in MIN_PIECE + frame * FRAME until MIN_PIECE + (frame + 1) * FRAME) sum += audio[i] * audio[i]
                sum
            }
            var best = 0
            var lowest = Float.POSITIVE_INFINITY
            for (i in 0..levels.size - PAUSE_FRAMES) {
                var sum = 0f
                for (j in i until i + PAUSE_FRAMES) sum += levels[j]
                // The last one, if they are the same: with fewer pieces more is known around each word
                if (sum <= lowest) {
                    lowest = sum
                    best = i
                }
            }
            return MIN_PIECE + (best + PAUSE_FRAMES / 2) * FRAME
        }
    }
}
