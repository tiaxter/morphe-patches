package io.github.tiaxter.extension.whatsposed.summary

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.util.Log
import android.view.ViewGroup

/**
 * The colour of the bubble of a message as it is on the screen. Every theme of WhatsPosed changes it in its own way, so
 * it is read from the pixels instead of the settings.
 */
internal object BubbleColor {

    private const val TAG = "VoiceSummary"
    private const val STEPS = 40

    /** Below this the bubble is glass, and what is behind it would make the icons hard to see. */
    private const val MIN_ALPHA = 0x60

    /** The most common colour in the [bubble] of [row], or null. The [picture] is left out, it may not be drawable. */
    fun of(row: ViewGroup, bubble: Rect, picture: Rect): Int? {
        // The larger side next to the picture
        val area = Rect(bubble)
        if (picture.left - bubble.left > bubble.right - picture.right) area.right = picture.left
        else area.left = picture.right
        if (!area.intersect(0, 0, row.width, row.height)) return null

        val bitmap = Bitmap.createBitmap(area.width(), area.height(), Bitmap.Config.ARGB_8888)
        try {
            row.draw(Canvas(bitmap).apply { translate(-area.left.toFloat(), -area.top.toFloat()) })
            val counts = HashMap<Int, Int>()
            for (x in 0 until STEPS) {
                for (y in 0 until STEPS) {
                    val color = bitmap.getPixel(x * bitmap.width / STEPS, y * bitmap.height / STEPS)
                    counts[color] = (counts[color] ?: 0) + 1
                }
            }
            return counts.maxByOrNull { it.value }?.key?.takeIf { Color.alpha(it) >= MIN_ALPHA }
        } catch (e: Exception) {
            Log.w(TAG, "Cannot read the colour of the bubble", e)
            return null
        } finally {
            bitmap.recycle()
            row.invalidate()
        }
    }

    /** [color], or black or white if it cannot be told from [background]. */
    fun readable(color: Int, background: Int): Int {
        val light = maxOf(Color.luminance(color), Color.luminance(background)) + 0.05f
        val dark = minOf(Color.luminance(color), Color.luminance(background)) + 0.05f
        if (light / dark >= 1.8f) return color
        return if (Color.luminance(background) > 0.4f) 0xFF111B21.toInt() else 0xFFE9EDEF.toInt()
    }
}
