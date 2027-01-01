package io.github.tiaxter.extension.whatsposed.replay

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import kotlin.math.abs

/** The player of WhatsApp in the row of a voice message. It is used like a finger would, because its code has no names. */
internal class VoicePlayer private constructor(private val bar: SeekBar, private val button: View) {

    private val main = Handler(Looper.getMainLooper())

    /**
     * Plays from [start] of a message that lasts [duration], in milliseconds. [isValid] tells if the row still has the
     * same message: after a while it can be used for another one.
     */
    fun play(start: Int, duration: Int, isValid: () -> Boolean) {
        val fraction = (start / duration.toFloat()).coerceIn(0f, 1f)
        seek(fraction)
        val before = bar.progress
        fun later(delay: Long, action: () -> Unit) = main.postDelayed({ if (isValid()) action() }, delay)
        // If it was already playing it goes on by itself, and the button would stop it
        later(MOVING_MS) {
            if (bar.progress != before) return@later
            button.performClick()
            // It could have started from where it was before
            later(STARTING_MS) {
                val position = bar.progress / bar.max.coerceAtLeast(1).toFloat()
                if (abs(position - fraction) * duration > TOLERANCE_MS) seek(fraction)
            }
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
        private const val TOLERANCE_MS = 3000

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
