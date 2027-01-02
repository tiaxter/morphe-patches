package io.github.tiaxter.extension.whatsposed.speech

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Sends audio from WhatsApp to [SpeechService], which is in the app [modulePackage]. */
internal class SpeechClient private constructor(private val context: Context, private val modulePackage: String) {

    /** The model is not there yet. [percent] of it was downloaded. */
    class NotReady(val percent: Int) : IOException("$percent% of the model was downloaded")

    private val main = Handler(Looper.getMainLooper())

    // Used on the main thread
    private var service: CompletableFuture<Messenger>? = null

    @Volatile
    private var answer: CompletableFuture<Message>? = null

    @Volatile
    private var lastRequest = 0L

    private val answers = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(message: Message) {
            // The message is used again after this
            if (message.data.getLong(SpeechProtocol.REQUEST) == lastRequest) answer?.complete(Message.obtain(message))
        }
    })

    private val connection: ServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            main.removeCallbacks(wakeUp)
            service?.complete(Messenger(binder))
        }

        // The process was closed, usually because there is not enough memory
        override fun onServiceDisconnected(name: ComponentName) {
            unbind()
            answer?.completeExceptionally(IOException("The service was closed"))
        }
    }

    // Some phones do not start the service of an app that is closed
    private val wakeUp: Runnable = Runnable {
        try {
            context.startActivity(
                Intent().setClassName(modulePackage, FORCE_START)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            )
        } catch (e: Exception) {
            Log.w(TAG, "Cannot start the module", e)
        }
        context.unbindService(connection)
        bind()
    }

    private val unbind: Runnable = Runnable { unbind() }

    /**
     * Transcribes the audio that [decode] hands out, mono at 16 kHz, and returns it like tinyasr: "text" and "words", each
     * with its "text", "start" and "end" in seconds, and "p". Blocks, and only one goes on at a time. One or more of
     * [languages] are spoken. If the model is not there, its download only starts if [mayDownload].
     */
    @Synchronized
    fun transcribe(
        model: SpeechModel, languages: List<String>, mayDownload: Boolean, decode: (onAudio: (FloatArray) -> Unit) -> Unit
    ): JSONObject {
        main.removeCallbacks(unbind)
        try {
            val service = connect()
            val answer = CompletableFuture<Message>()
            val request = ++lastRequest
            this.answer = answer
            val (input, output) = ParcelFileDescriptor.createPipe()
            input.use {
                val message = Message.obtain(null, SpeechProtocol.TRANSCRIBE)
                message.replyTo = answers
                message.data = Bundle().apply {
                    putLong(SpeechProtocol.REQUEST, request)
                    putString(SpeechProtocol.MODEL, model.name)
                    putStringArray(SpeechProtocol.LANGUAGES, languages.toTypedArray())
                    putBoolean(SpeechProtocol.ONLY_IF_INSTALLED, !mayDownload)
                    putParcelable(SpeechProtocol.AUDIO, input)
                }
                try {
                    service.send(message)
                } catch (e: RemoteException) {
                    output.close()
                    throw IOException(e)
                }
            }
            write(output, decode, answer)
            val result = answer.await(ANSWER_MS)
            return when (result.what) {
                SpeechProtocol.DONE -> toJson(String(result.data.getByteArray(SpeechProtocol.WORDS)!!))
                SpeechProtocol.DOWNLOADING -> throw NotReady(result.data.getInt(SpeechProtocol.PERCENT))
                else -> throw IOException(result.data.getString(SpeechProtocol.DETAIL))
            }
        } finally {
            answer = null
            main.postDelayed(unbind, UNBIND_MS)
        }
    }

    private fun write(
        output: ParcelFileDescriptor, decode: (onAudio: (FloatArray) -> Unit) -> Unit, answer: CompletableFuture<Message>
    ) {
        var isClosed = false
        ParcelFileDescriptor.AutoCloseOutputStream(output).use { stream ->
            try {
                decode { audio ->
                    val bytes = ByteBuffer.allocate(audio.size * 2).order(ByteOrder.nativeOrder())
                    for (sample in audio) bytes.putShort((sample * 32768).toInt().coerceIn(-32768, 32767).toShort())
                    try {
                        stream.write(bytes.array())
                    } catch (e: IOException) {
                        isClosed = true
                        throw e
                    }
                }
            } catch (e: IOException) {
                // The service does not read it if the model is not there: its answer says so
                if (!isClosed) throw e
                Log.d(TAG, "The service stopped reading, ${answer.isDone}")
            }
        }
    }

    private fun connect(): Messenger {
        val service = CompletableFuture<Messenger>()
        main.post {
            val current = this.service
            if (current != null) {
                current.whenComplete { messenger, error ->
                    if (error == null) service.complete(messenger) else service.completeExceptionally(error)
                }
                return@post
            }
            this.service = service
            main.postDelayed(wakeUp, WAKE_UP_MS)
            bind()
        }
        try {
            return service.await(CONNECT_MS)
        } catch (e: IOException) {
            main.post(unbind)
            throw e
        }
    }

    private fun bind() {
        val intent = Intent().setClassName(modulePackage, SpeechService::class.java.name)
        try {
            context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        } catch (e: SecurityException) {
            service?.completeExceptionally(e)
        }
    }

    private fun unbind() {
        main.removeCallbacks(wakeUp)
        if (service == null) return
        service?.completeExceptionally(IOException("Not connected"))
        service = null
        context.unbindService(connection)
    }

    private fun <T> CompletableFuture<T>.await(ms: Long): T = try {
        get(ms, TimeUnit.MILLISECONDS)
    } catch (e: ExecutionException) {
        throw IOException(e.cause)
    } catch (e: TimeoutException) {
        throw IOException("No answer", e)
    }

    companion object {
        private const val TAG = "LocalSpeech"
        private const val FORCE_START = "com.wmods.wppenhacer.activities.ForceStartActivity"
        private const val WAKE_UP_MS = 3_000L
        private const val CONNECT_MS = 10_000L

        /** After all the audio was read. The last 30 seconds of it are transcribed then, and maybe the files verified. */
        private const val ANSWER_MS = 2 * 60_000L

        /** The service frees the model when nobody is bound to it. */
        private const val UNBIND_MS = 60_000L

        private var instance: SpeechClient? = null

        @Synchronized
        fun get(context: Context, modulePackage: String): SpeechClient =
            instance ?: SpeechClient(context.applicationContext, modulePackage).also { instance = it }

        internal fun toJson(lines: String): JSONObject {
            val words = JSONArray()
            val text = lines.lineSequence().filter { it.isNotBlank() }.joinToString("") { line ->
                val (start, end, probability, word) = line.split(' ', limit = 4)
                words.put(
                    JSONObject().put("text", word.trim()).put("start", start.toDouble()).put("end", end.toDouble())
                        .put("p", probability.toDouble())
                )
                word
            }.trim()
            return JSONObject().put("text", text).put("words", words)
        }
    }
}
