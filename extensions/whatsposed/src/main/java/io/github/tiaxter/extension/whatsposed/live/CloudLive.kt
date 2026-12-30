package io.github.tiaxter.extension.whatsposed.live

import org.json.JSONException
import java.io.IOException
import kotlin.concurrent.thread

/** Live transcription with a [provider] that only takes files: one request for each stretch of speech. */
internal class CloudLive(
    private val provider: CloudProvider,
    private val language: String?,
    private val listener: LiveTranscriber.Listener
) : LiveTranscriber {

    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private val lock = Object()

    // Guarded by lock. The audio not transcribed yet
    private var audio = FloatArray(30 * LiveTranscriber.SAMPLE_RATE)
    private var size = 0
    private var finished = false

    @Volatile
    private var closed = false

    private val worker = thread(name = "WAE-LiveTranscription", isDaemon = true, start = false) {
        try {
            run()
        } catch (_: InterruptedException) {
            // Closed
        } catch (e: Throwable) {
            if (!closed) listener.onError(e, fatal = true)
        }
    }

    init {
        worker.start()
    }

    override fun push(audio: FloatArray) = synchronized(lock) {
        if (size + audio.size > this.audio.size) this.audio = this.audio.copyOf((size + audio.size) * 2)
        audio.copyInto(this.audio, size)
        size += audio.size
        lock.notifyAll()
    }

    override fun finish() = synchronized(lock) {
        finished = true
        lock.notifyAll()
    }

    override fun pending(): FloatArray = synchronized(lock) { audio.copyOf(size) }

    override fun close() {
        closed = true
        worker.interrupt()
    }

    private fun run() {
        val text = StringBuilder()
        var failures = 0
        provider.checkKey()
        listener.onReady()
        while (!closed) {
            val (segment, isLast) = nextSegment()
            if (segment.isNotEmpty() && SpeechSplitter.hasSpeech(segment, segment.size)) {
                try {
                    val wav = CloudProvider.toWav(segment, segment.size)
                    val added = provider.transcribe(wav, language, text.toString()).trim()
                    failures = 0
                    if (added.isNotEmpty() && !closed) {
                        if (needsSpace(text, added)) text.append(' ')
                        text.append(added)
                        listener.onText(text.toString())
                    }
                } catch (e: IOException) {
                    if (closed) return
                    if (isFatal(e) || (isLast && failures >= MAX_FINAL_RETRIES)) throw e
                    listener.onError(e, fatal = false)
                    failures++
                    // Nothing is lost: the same audio, and what was said meanwhile, goes in the next request
                    Thread.sleep(minOf(RETRY_DELAY_MS * failures, MAX_RETRY_DELAY_MS))
                    continue
                } catch (e: JSONException) {
                    throw IOException("Unexpected answer", e)
                }
            }
            discard(segment.size)
            if (isLast) {
                if (!closed) listener.onFinished(text.toString())
                return
            }
        }
    }

    /** Waits for the next stretch of audio; true with the last one. It stays in [audio] until [discard]. */
    private fun nextSegment(): Pair<FloatArray, Boolean> = synchronized(lock) {
        var checked = 0
        while (!finished) {
            // Looking for a pause on every push would be a waste
            if (size - checked >= CHECK_STEP) {
                checked = size
                val end = SpeechSplitter.cut(audio, size)
                if (end > 0) return audio.copyOf(end) to false
            }
            lock.wait()
        }
        audio.copyOf(size) to true
    }

    private fun discard(length: Int) = synchronized(lock) {
        audio.copyInto(audio, 0, length, size)
        size -= length
    }

    private fun isFatal(e: IOException) = e is CloudProvider.MissingKeyException ||
        (e is CloudProvider.HttpException && (e.isAuthError || e.code == 400))

    private fun needsSpace(text: CharSequence, added: String): Boolean =
        text.isNotEmpty() && !(isUnspaced(text.last()) && isUnspaced(added.first()))

    /** Chinese and Japanese, whose words are not separated. */
    private fun isUnspaced(char: Char) = char in '\u3000'..'\u9fff' || char in '\uff00'..'\uffef'

    private companion object {
        private const val CHECK_STEP = LiveTranscriber.SAMPLE_RATE / 4
        private const val RETRY_DELAY_MS = 3_000L
        private const val MAX_RETRY_DELAY_MS = 15_000L
        private const val MAX_FINAL_RETRIES = 1
    }
}
