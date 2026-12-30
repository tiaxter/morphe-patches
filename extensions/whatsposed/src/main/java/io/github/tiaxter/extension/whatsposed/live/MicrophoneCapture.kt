package io.github.tiaxter.extension.whatsposed.live

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import com.wmods.wppenhacer.xposed.utils.tinyasr.MonoResampler
import java.io.IOException
import kotlin.concurrent.thread

/**
 * Listens to the microphone next to WhatsApp, which records with native code whose audio cannot be read.
 *
 * Android lets one app open the microphone more than once. With the [source] and [rate] of WhatsApp both share the
 * same input, so the voice message is not affected.
 */
internal class MicrophoneCapture(
    private val source: Int?,
    private val rate: Int?,
    private val onAudio: (FloatArray) -> Unit,
    private val onError: (Throwable) -> Unit
) {

    @Volatile
    private var running = false

    fun start() {
        running = true
        thread(name = "WAE-LiveMicrophone", isDaemon = true) {
            try {
                record()
            } catch (e: Throwable) {
                if (running) onError(e)
            }
        }
    }

    fun stop() {
        running = false
    }

    private fun record() {
        val (recorder, rate) = open()
        try {
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) throw IOException("Microphone in use")
            val resampler =
                if (rate == LiveTranscriber.SAMPLE_RATE) null else MonoResampler(rate, LiveTranscriber.SAMPLE_RATE)
            val samples = ShortArray(rate / 10)
            while (running) {
                val count = recorder.read(samples, 0, samples.size)
                if (count < 0) throw IOException("Microphone error $count")
                if (count == 0 || !running) continue
                val audio = FloatArray(count) { samples[it] / 32768f }
                onAudio(resampler?.process(audio) ?: audio)
            }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
        }
    }

    // WhatsApp only records with the permission
    @SuppressLint("MissingPermission")
    private fun open(): Pair<AudioRecord, Int> {
        val configurations = listOf(
            (source ?: MediaRecorder.AudioSource.MIC) to (rate ?: LiveTranscriber.SAMPLE_RATE),
            MediaRecorder.AudioSource.MIC to LiveTranscriber.SAMPLE_RATE,
            MediaRecorder.AudioSource.MIC to 48_000
        ).distinct()
        for ((source, rate) in configurations) {
            val minimum = AudioRecord.getMinBufferSize(rate, CHANNEL, ENCODING)
            if (minimum <= 0) continue
            val recorder = try {
                // Room for a second, in case the phone is busy
                AudioRecord(source, rate, CHANNEL, ENCODING, maxOf(minimum, rate * 2))
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Microphone configuration $source, $rate not valid", e)
                continue
            }
            if (recorder.state == AudioRecord.STATE_INITIALIZED) return recorder to rate
            recorder.release()
        }
        throw IOException("Microphone not available")
    }

    private companion object {
        private const val TAG = "LiveTranscription"
        private const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
        private const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
    }
}
