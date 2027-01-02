package io.github.tiaxter.extension.whatsposed.live

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.tiaxter.extension.whatsposed.speech.SpeechClient
import io.github.tiaxter.extension.whatsposed.speech.SpeechModel
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Transcribes the first [count] pieces of a recording again with [model], if it is already on the device.
 *
 * [onResult] is called once, on any thread, with the text or with null if there is none in time.
 */
internal class SecondPass(
    private val context: Context,
    private val modulePackage: String,
    private val model: SpeechModel,
    private val languages: List<String>,
    val count: Int,
    private val onResult: (String?) -> Unit
) {

    private val main = Handler(Looper.getMainLooper())
    private val isDone = AtomicBoolean()
    private val timeout = Runnable {
        Log.w(TAG, "${model.title} takes too long")
        finish(null)
    }

    fun start(audio: Sequence<FloatArray>, samples: Int) {
        main.postDelayed(timeout, BASE_MS + samples * 1000L / LiveTranscriber.SAMPLE_RATE / SPEED)
        thread(name = "WAE-SecondPass", isDaemon = true) {
            val text = try {
                SpeechClient.get(context, modulePackage).transcribe(model, languages, mayDownload = false) { onAudio ->
                    for (piece in audio) {
                        // Nobody waits for it: the next one should not have to either
                        if (isDone.get()) throw IOException("Not needed anymore")
                        onAudio(piece)
                    }
                }.getString("text")
            } catch (e: SpeechClient.NotReady) {
                null
            } catch (e: Exception) {
                if (!isDone.get()) Log.w(TAG, "No second pass", e)
                null
            }
            finish(text)
        }
    }

    /** The result is not needed anymore. */
    fun close() {
        isDone.set(true)
        main.removeCallbacks(timeout)
    }

    private fun finish(text: String?) {
        if (isDone.getAndSet(true)) return
        main.removeCallbacks(timeout)
        onResult(text)
    }

    private companion object {
        private const val TAG = "LiveTranscription"

        /** The model may have to be loaded first. */
        private const val BASE_MS = 8_000L

        /** It has to be this much faster than speech. */
        private const val SPEED = 5
    }
}
