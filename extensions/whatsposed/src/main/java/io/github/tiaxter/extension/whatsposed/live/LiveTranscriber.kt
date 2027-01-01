package io.github.tiaxter.extension.whatsposed.live

/** Turns audio (mono, 16 kHz) into text while it is being recorded. No method blocks. */
internal interface LiveTranscriber {

    /** The language that was detected, once it is known. */
    val spoken: String? get() = null

    fun push(audio: FloatArray)

    /** No more audio: [Listener.onFinished] follows with the final text, or [Listener.onError]. */
    fun finish()

    /** Audio that is not in the text yet, as far as it is known. */
    fun pending(): FloatArray

    /** Drops everything: the listener is not called anymore. */
    fun close()

    /** Called on any thread. */
    interface Listener {
        /** All the text so far; its end can still change. */
        fun onText(text: String)
        fun onDownload(bytes: Long)
        fun onReady()

        /** With [fatal], this transcriber does not go on; otherwise it tries again. */
        fun onError(error: Throwable, fatal: Boolean)
        fun onFinished(text: String)
    }

    companion object {
        const val SAMPLE_RATE = 16_000
    }
}
