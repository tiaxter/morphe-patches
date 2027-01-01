package io.github.tiaxter.extension.whatsposed.replay

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar

/** The player of WhatsApp in the row of a voice message. It is used like a finger would, because its code has no names. */
internal class VoicePlayer private constructor(private val bar: SeekBar, private val button: View) {

    private val main = Handler(Looper.getMainLooper())

    /**
     * Plays [sentence] of a message that lasts [duration], in milliseconds, and then pauses. It goes on only while
     * [isWanted]: the row can be used for another message, or another sentence can be chosen. [onEnd] is called at the
     * end, also if the user pauses or moves the message.
     */
    fun play(sentence: WordTimes.Sentence, duration: Int, isWanted: () -> Boolean, onEnd: () -> Unit) {
        val fraction = (sentence.start / duration.toFloat()).coerceIn(0f, 1f)
        seek(fraction)
        val before = bar.progress
        // If it was already playing it goes on by itself, and the button would stop it
        main.postDelayed({
            if (!isWanted()) return@postDelayed onEnd()
            val isStarted = bar.progress == before
            if (isStarted) button.performClick()
            Watch(sentence, duration, if (isStarted) fraction else null, isWanted, onEnd).run()
        }, MOVING_MS)
    }

    /** Follows the bar until the sentence ends. [retry] is where to move it again if it starts from elsewhere. */
    private inner class Watch(
        private val sentence: WordTimes.Sentence, private val duration: Int, private var retry: Float?,
        private val isWanted: () -> Boolean, private val onEnd: () -> Unit
    ) : Runnable {
        private var last = bar.progress
        private var lastMoved = SystemClock.uptimeMillis()

        // Until then the bar can still show where it was before
        private var settled = lastMoved + STARTING_MS

        // A bar with few steps does not move often
        private val patience = maxOf(STILL_MS, 3L * duration / bar.max.coerceAtLeast(1))

        override fun run() {
            if (!isWanted()) return onEnd()
            val now = SystemClock.uptimeMillis()
            val isMoved = bar.progress != last
            if (isMoved) lastMoved = now
            last = bar.progress
            val position = (last.toLong() * duration / bar.max.coerceAtLeast(1)).toInt()
            val isElsewhere = position < sentence.start - TOLERANCE_MS ||
                (sentence.end != null && position > sentence.end + TOLERANCE_MS)
            val again = retry
            when {
                isElsewhere && now < settled -> Unit
                isElsewhere && again != null -> {
                    // It started from where it was before
                    retry = null
                    settled = now + STARTING_MS
                    seek(again)
                }

                isElsewhere -> return onEnd()
                // Only if it moves: when it is paused, the button would start it again
                sentence.end != null && isMoved && position >= sentence.end -> {
                    button.performClick()
                    return onEnd()
                }

                now - lastMoved > patience -> return onEnd()
                now >= settled -> retry = null
            }
            main.postDelayed(this, INTERVAL_MS)
        }
    }

    private fun seek(fraction: Float) {
        val width = bar.width - bar.paddingLeft - bar.paddingRight
        val isMirrored = bar.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val x = bar.paddingLeft + width * if (isMirrored) 1 - fraction else fraction
        val time = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(time, time, action, x, bar.height / 2f, 0)
            bar.dispatchTouchEvent(event)
            event.recycle()
        }
    }

    companion object {
        private const val MOVING_MS = 250L
        private const val STARTING_MS = 600L
        private const val TOLERANCE_MS = 1500
        private const val STILL_MS = 1500L
        private const val INTERVAL_MS = 30L

        // Names of WhatsApp, and of a bar that WhatsPosed adds for the speed
        private const val PLAYER = "conversation_row_audio_player_view"
        private const val BUTTON = "control_btn"
        private const val SPEED = "audio_seek"

        fun find(row: ViewGroup): VoicePlayer? {
            val button = row.find(BUTTON) ?: return null
            val bar = (row.find(PLAYER) as? ViewGroup)?.let(::findBar) ?: findBar(row) ?: return null
            return VoicePlayer(bar, button).takeIf { bar.width > 0 && bar.isEnabled }
        }

        private fun findBar(group: ViewGroup): SeekBar? {
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (child is SeekBar && child.tag != SPEED) return child
                if (child is ViewGroup) findBar(child)?.let { return it }
            }
            return null
        }

        private fun View.find(name: String): View? =
            resources.getIdentifier(name, "id", context.packageName).takeIf { it != 0 }?.let { findViewById(it) }
    }
}
