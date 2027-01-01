package io.github.tiaxter.extension.whatsposed.replay

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.text.style.LineBackgroundSpan
import android.widget.TextView
import java.lang.ref.WeakReference

/**
 * A thin grey wave under the characters of [view] from [first] to [last], which is not included. Android has none that other
 * apps can use. It does not change the size of the text.
 */
internal class WavyUnderline(view: TextView, private val first: Int, private val last: Int) : LineBackgroundSpan {

    // The text can outlive the view
    private val view = WeakReference(view)
    private val path = Path()
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    /** Called for each line that has some of the characters. */
    override fun drawBackground(
        canvas: Canvas, paint: Paint, left: Int, right: Int, top: Int, baseline: Int, bottom: Int, text: CharSequence,
        start: Int, end: Int, lineNumber: Int
    ) {
        val view = view.get() ?: return
        val layout = view.layout ?: return
        val from = maxOf(first, start)
        var to = minOf(last, end)
        while (to > from && text[to - 1].isWhitespace()) to--
        if (from >= to || end > layout.text.length) return
        val a = layout.getPrimaryHorizontal(from)
        // At the end of a line, the next character is on the line below
        val b = if (to < end) layout.getPrimaryHorizontal(to) else {
            if (layout.getParagraphDirection(lineNumber) > 0) layout.getLineRight(lineNumber)
            else layout.getLineLeft(lineNumber)
        }

        val size = view.textSize
        val height = size * HEIGHT
        val step = size * STEP
        val stop = maxOf(a, b)
        var x = minOf(a, b)
        val y = baseline + size * DISTANCE
        path.rewind()
        path.moveTo(x, y)
        var isUp = true
        while (x < stop) {
            val next = minOf(x + step, stop)
            path.quadTo((x + next) / 2, if (isUp) y - height else y + height, next, y)
            isUp = !isUp
            x = next
        }
        pen.strokeWidth = size * THICKNESS
        // The colour of the text, lighter: grey on the light and dark bubbles, also with a theme
        pen.color = (view.currentTextColor and 0xFFFFFF) or (ALPHA shl 24)
        canvas.drawPath(path, pen)
    }

    private companion object {
        private const val ALPHA = 0x8C

        // Compared to the size of the text
        private const val DISTANCE = 0.19f
        private const val HEIGHT = 0.11f
        private const val STEP = 0.16f
        private const val THICKNESS = 0.07f
    }
}
