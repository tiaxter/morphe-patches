package io.github.tiaxter.extension.whatsposed.summary

import android.os.Process
import java.io.File

/** JNI bridge to llama.cpp (native/summary). One call at a time for each handle, except [setCancelled]. */
internal object SummaryNative {

    interface Listener {
        /** All that was written so far, in UTF-8. */
        fun onText(text: ByteArray)
    }

    /** Whether the processor has what the library needs. */
    val isSupported: Boolean

    init {
        val features = runCatching {
            File("/proc/cpuinfo").useLines { lines ->
                lines.firstOrNull { it.startsWith("Features") }?.substringAfter(':')?.trim()?.split(' ')
            }
        }.getOrNull().orEmpty()
        isSupported = Process.is64Bit() && "asimddp" in features && "asimdhp" in features
        if (isSupported) System.loadLibrary(if ("i8mm" in features) "summary_i8mm_jni" else "summary_jni")
    }

    external fun load(path: ByteArray, threads: Int): Long
    external fun free(handle: Long)

    /** Stops [summarize], from any thread, until it is set to false. */
    external fun setCancelled(handle: Long, cancelled: Boolean)

    /** Reads [before] in advance: [summarize] with the same one is faster then. Stopped like [summarize]. */
    external fun prepare(handle: Long, before: ByteArray)

    /**
     * The answer in UTF-8, or null if it was cancelled. Special tokens are only recognized in [before] and [after].
     *
     * Throws IllegalArgumentException if it does not fit in [maxContext] tokens.
     */
    external fun summarize(
        handle: Long,
        before: ByteArray,
        text: ByteArray,
        after: ByteArray,
        maxTokens: Int,
        maxContext: Int,
        listener: Listener
    ): ByteArray?
}
