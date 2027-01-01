package io.github.tiaxter.extension.whatsposed.parakeet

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
import java.util.concurrent.Executors

/**
 * Transcribes in a process of its own of the WhatsPosed app, added to its manifest by the patch: the model takes almost a
 * gigabyte of memory, and Android must be able to close it without closing WhatsApp. The model is freed when WhatsApp
 * unbinds.
 */
class ParakeetService : Service() {

    /** The only thread that uses the model and the files. */
    private val worker = Executors.newSingleThreadExecutor { Thread(it, TAG) }
    private val files by lazy { ParakeetFiles(this) }
    private var model = 0L

    private val messenger = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(message: Message) {
            val data = message.data
            data.classLoader = ParcelFileDescriptor::class.java.classLoader
            @Suppress("DEPRECATION")
            val audio = data.getParcelable<ParcelFileDescriptor>(ParakeetProtocol.AUDIO)
            // Any app can bind to the service, because WhatsApp must
            val callers = packageManager.getPackagesForUid(message.sendingUid).orEmpty()
            val client = message.replyTo
            if (message.what != ParakeetProtocol.TRANSCRIBE || callers.none { it in CALLERS } || client == null ||
                audio == null
            ) {
                audio?.close()
                return
            }
            val title = data.getString(ParakeetProtocol.TITLE) ?: "Parakeet"
            val mayDownload = !data.getBoolean(ParakeetProtocol.ONLY_IF_INSTALLED)
            worker.execute { run(client, data.getLong(ParakeetProtocol.REQUEST), audio, title, mayDownload) }
        }
    })

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        worker.execute(::unload)
        worker.shutdown()
    }

    private fun run(
        client: Messenger, request: Long, audio: ParcelFileDescriptor, title: String, mayDownload: Boolean
    ) {
        val answer = Message()
        answer.data = Bundle().apply { putLong(ParakeetProtocol.REQUEST, request) }
        try {
            // Closing it also stops WhatsApp from writing
            ParcelFileDescriptor.AutoCloseInputStream(audio).use { input ->
                val percent = when {
                    files.isInstalled() -> 100
                    mayDownload -> files.fetch(title)
                    else -> 0
                }
                if (percent < 100) {
                    answer.what = ParakeetProtocol.DOWNLOADING
                    answer.data.putInt(ParakeetProtocol.PERCENT, percent)
                } else {
                    answer.what = ParakeetProtocol.DONE
                    answer.data.putByteArray(ParakeetProtocol.WORDS, transcribe(input).toByteArray())
                }
            }
        } catch (e: Throwable) {
            Log.e(TAG, "No transcript", e)
            // It may not work anymore
            unload()
            answer.what = ParakeetProtocol.FAILED
            answer.data.putString(ParakeetProtocol.DETAIL, e.toString())
        }
        try {
            client.send(answer)
        } catch (e: RemoteException) {
            Log.w(TAG, "WhatsApp was closed", e)
        }
    }

    private fun transcribe(input: InputStream): String {
        if (model == 0L) model = ParakeetNative.load(files.directory().path.toByteArray(), bigCores())
        val words = StringBuilder()
        PieceReader(input).forEachPiece { audio, size, offset ->
            val lines = String(ParakeetNative.transcribe(model, audio, size, offset))
            if ('\n' in lines) words.append(lines.substringAfter('\n')).append('\n')
            lines.substringBefore('\n').toInt()
        }
        return words.toString()
    }

    private fun unload() {
        if (model != 0L) ParakeetNative.free(model)
        model = 0L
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
        private const val TAG = "Parakeet"
        private val CALLERS = setOf("com.whatsapp", "com.whatsapp.w4b")
    }
}

/** Reads 16-bit samples from [input], and hands them out in pieces that the model can take. */
internal class PieceReader(private val input: InputStream) {

    private val audio = FloatArray(MAX_PIECE)
    private val bytes = ByteArray(MAX_PIECE * 2)
    private var size = 0
    private var isEnd = false

    /** [use] gets the audio, its size and its time in seconds, and returns how many samples it used. */
    fun forEachPiece(use: (FloatArray, Int, Float) -> Int) {
        var used = 0L
        fill()
        while (size > 0) {
            val count = use(audio, size, used.toFloat() / SAMPLE_RATE).coerceIn(1, size)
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

        /** The same as in parakeet.h. */
        const val MAX_PIECE = 30 * SAMPLE_RATE
    }
}
