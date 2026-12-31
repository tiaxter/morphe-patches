package io.github.tiaxter.extension.whatsposed.live

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min

/** The colours of a window over WhatsApp. */
internal class WindowColors(val accent: Int, val surface: Int, val text: Int, val secondaryText: Int) {

    companion object {
        private const val TAG = "LiveTranscription"
        private const val MIN_CONTRAST = 3.0

        /** Those of the field for messages, as it is on the screen: every theme of WhatsPosed changes it its own way. */
        fun of(activity: Activity, accent: Int): WindowColors {
            val default = if (isDark(activity)) 0xFF1F2C34.toInt() else Color.WHITE
            val entry = find(activity, "entry") as? TextView
            val surface = try {
                fieldColor(activity, entry, default)
            } catch (e: Exception) {
                Log.e(TAG, "Error while reading the colour of the field", e)
                default
            }
            return on(surface, accent, entry)
        }

        /** Those of a window over the list of the chats, a little lighter than what is behind it. */
        fun overList(activity: Activity, accent: Int): WindowColors {
            val default = if (isDark(activity)) 0xFF111B21.toInt() else Color.WHITE
            val list = try {
                blend(activity, largeViews(activity.window.decorView), default)
            } catch (e: Exception) {
                Log.e(TAG, "Error while reading the colour of the list", e)
                default
            }
            return on(over(0x12FFFFFF, list), accent, null)
        }

        /** The views at the centre of [root], from the back to the front, without the small ones such as the rows. */
        private fun largeViews(root: View): List<View> = generateSequence(root) { view ->
            val group = view as? ViewGroup ?: return@generateSequence null
            (group.childCount - 1 downTo 0).map(group::getChildAt).firstOrNull {
                it.isShown && it.alpha == 1f && it.height > root.height / 2 &&
                    group.width / 2 + group.scrollX in it.left until it.right
            }
        }.toList()

        private fun on(surface: Int, accent: Int, entry: TextView?): WindowColors {
            val isSurfaceDark = contrast(surface, Color.WHITE) > contrast(surface, Color.BLACK)
            fun readable(color: Int?, fallback: Int) =
                color?.let { over(it, surface) }?.takeIf { contrast(it, surface) >= MIN_CONTRAST } ?: fallback
            val text = readable(
                entry?.currentTextColor, if (isSurfaceDark) 0xFFE9EDEF.toInt() else 0xFF111B21.toInt()
            )
            return WindowColors(
                accent, surface, text,
                secondaryText = readable(entry?.currentHintTextColor, over(text and 0xFFFFFF or (0xB3 shl 24), surface))
            )
        }

        private fun fieldColor(activity: Activity, entry: View?, default: Int): Int {
            val field = find(activity, "input_layout") ?: return default
            // The backgrounds from the field to the text in it, which are drawn one over the other
            val views = generateSequence(entry) { it.parent as? View }.takeWhile { it !== field }.toList()
            val inside = if (views.lastOrNull()?.parent === field) views.asReversed() else emptyList()
            return blend(activity, listOf(field) + inside, default)
        }

        /** The colour of the backgrounds of [views], drawn one over the other. */
        private fun blend(activity: Activity, views: List<View>, default: Int): Int =
            views.mapNotNull { it.background }.fold(default) { color, background ->
                over(centre(activity, background), color)
            }

        private fun isDark(activity: Activity) =
            activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES

        /** The colour that is drawn at the centre of [background], which is not changed. */
        private fun centre(activity: Activity, background: Drawable): Int {
            var drawable = background
            if (drawable.bounds.isEmpty) {
                // Not drawn yet
                drawable = background.constantState?.newDrawable(activity.resources)?.mutate()
                    ?: return Color.TRANSPARENT
                drawable.state = background.state
                drawable.bounds = Rect(0, 0, 400, 200)
            }
            val bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(bitmap)
                canvas.translate(-drawable.bounds.exactCenterX(), -drawable.bounds.exactCenterY())
                drawable.draw(canvas)
                return bitmap.getPixel(0, 0)
            } finally {
                bitmap.recycle()
            }
        }

        private fun find(activity: Activity, name: String): View? {
            val id = activity.resources.getIdentifier(name, "id", activity.packageName)
            return if (id == 0) null else activity.findViewById(id)
        }

        /** [color], which can be translucent, over an opaque [background]. */
        private fun over(color: Int, background: Int): Int {
            val alpha = Color.alpha(color) / 255f
            fun mix(channel: (Int) -> Int) = (channel(color) * alpha + channel(background) * (1 - alpha) + 0.5f).toInt()
            return Color.rgb(mix(Color::red), mix(Color::green), mix(Color::blue))
        }

        /** Black or white, for a text over [color]. */
        fun textOn(color: Int): Int =
            if (contrast(color, Color.WHITE) > contrast(color, Color.BLACK)) Color.WHITE else Color.BLACK

        private fun contrast(first: Int, second: Int): Double {
            val a = Color.luminance(first) + 0.05
            val b = Color.luminance(second) + 0.05
            return max(a, b) / min(a, b)
        }
    }
}
