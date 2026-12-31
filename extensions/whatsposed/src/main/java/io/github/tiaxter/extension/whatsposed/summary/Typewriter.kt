package io.github.tiaxter.extension.whatsposed.summary

import android.os.Handler
import android.os.Looper

/**
 * Passes a text that arrives in bursts to [show] a few words at a time, so that it seems to be written without breaks.
 * Everything is on the main thread.
 */
internal class Typewriter(private val show: (String) -> Unit) {

    private val main = Handler(Looper.getMainLooper())
    private var target = ""
    private var shown = ""
    private var isRunning = false
    private val next = Runnable { advance() }

    /** [text] is all that was written so far. */
    fun write(text: String) {
        target = text
        if (!isRunning) advance()
    }

    fun stop() = main.removeCallbacks(next)

    private fun advance() {
        isRunning = shown != target
        if (!isRunning) return
        shown = if (target.startsWith(shown)) {
            // The more is waiting, the faster it goes
            val end = shown.length + (target.length - shown.length) / 4 + 1
            target.indexOf(' ', end).let { if (it < 0) target else target.substring(0, it) }
        } else {
            target
        }
        show(shown)
        main.postDelayed(next, INTERVAL_MS)
    }

    private companion object {
        private const val INTERVAL_MS = 60L
    }
}
