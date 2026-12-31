package io.github.tiaxter.extension.whatsposed.summary

import java.io.File

/** Runs a loaded model. One call at a time, except [setCancelled]. */
internal interface SummaryEngine : AutoCloseable {

    class TextTooLong(message: String?) : Exception(message)

    /** Whether the model runs on the graphics processor now, and not on the main one. */
    val isOnGpu: Boolean

    /** Whether a smaller model drafts the words now, and the main one only checks them. */
    val hasDrafter: Boolean

    /** Stops the other calls, from any thread, until it is set to false. */
    fun setCancelled(cancelled: Boolean)

    /** Reads [instructions] in advance: [summarize] with the same ones is faster then. */
    fun prepare(instructions: String)

    /**
     * Returns the answer, or null if it was cancelled. [transcript] is never read as anything else than text.
     * [onText] receives all that was written so far.
     */
    fun summarize(instructions: String, transcript: String, ending: String, onText: (String) -> Unit): String?

    companion object {
        const val MAX_TOKENS = 512

        // About half an hour of speech
        const val MAX_CONTEXT = 8192
    }
}

/** llama.cpp, on the processor. */
internal class LlamaEngine(file: File, threads: Int) : SummaryEngine {

    override val isOnGpu = false
    override val hasDrafter = false
    private val handle = SummaryNative.load(file.path.toByteArray(), threads)

    override fun setCancelled(cancelled: Boolean) = SummaryNative.setCancelled(handle, cancelled)

    override fun prepare(instructions: String) = SummaryNative.prepare(handle, instructions.toByteArray())

    override fun summarize(
        instructions: String, transcript: String, ending: String, onText: (String) -> Unit
    ): String? = try {
        SummaryNative.summarize(
            handle, instructions.toByteArray(), transcript.toByteArray(), ending.toByteArray(),
            SummaryEngine.MAX_TOKENS, SummaryEngine.MAX_CONTEXT,
            object : SummaryNative.Listener {
                override fun onText(text: ByteArray) = onText(text.decodeToString())
            }
        )?.decodeToString()
    } catch (e: IllegalArgumentException) {
        throw SummaryEngine.TextTooLong(e.message)
    }

    override fun close() = SummaryNative.free(handle)
}
