package io.github.tiaxter.extension.whatsposed.live

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.drawable.Drawable

/** A line icon on a 24x24 grid, drawn here because the extension has no resources of its own. */
internal class Icon(
    private val size: Int, private val color: Int, private val path: Path, private val isSlashed: Boolean = false
) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = this@Icon.color
        style = Paint.Style.STROKE
        strokeWidth = 1.8f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val eraser = Paint(paint).apply {
        strokeWidth = 5.5f
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }

    override fun draw(canvas: Canvas) {
        // The space around the slash is erased from the icon only, not from what is behind it
        if (isSlashed) canvas.saveLayer(RectF(bounds), null) else canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width() / GRID, bounds.height() / GRID)
        canvas.drawPath(path, paint)
        if (isSlashed) for (line in listOf(eraser, paint)) canvas.drawLine(3f, 3f, 21f, 21f, line)
        canvas.restore()
    }

    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(filter: ColorFilter?) {
        paint.colorFilter = filter
    }

    /** Menus give their colour to the icons with this, and the default one does nothing. */
    override fun setTintList(tint: ColorStateList?) {
        paint.color = tint?.defaultColor ?: color
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        private const val GRID = 24f

        fun globe() = Path().apply {
            addCircle(12f, 12f, 9f, Path.Direction.CW)
            addOval(8f, 3f, 16f, 21f, Path.Direction.CW)
            moveTo(3f, 12f)
            lineTo(21f, 12f)
        }

        fun message() = Path().apply {
            moveTo(7f, 4f)
            lineTo(17f, 4f)
            quadTo(21f, 4f, 21f, 8f)
            lineTo(21f, 13f)
            quadTo(21f, 17f, 17f, 17f)
            lineTo(10f, 17f)
            lineTo(5.5f, 20.5f)
            lineTo(5.5f, 16.8f)
            quadTo(3f, 16f, 3f, 13f)
            lineTo(3f, 8f)
            quadTo(3f, 4f, 7f, 4f)
            close()
        }

        /** An exclamation mark in a circle. */
        fun warning() = Path().apply {
            addCircle(12f, 12f, 9f, Path.Direction.CW)
            moveTo(12f, 7.5f)
            lineTo(12f, 12.5f)
            moveTo(12f, 16f)
            lineTo(12f, 16.1f)
        }

        /** Lines of text. */
        fun transcript() = Path().apply {
            for ((y, end) in listOf(6f to 20f, 10f to 20f, 14f to 20f, 18f to 13f)) {
                moveTo(4f, y)
                lineTo(end, y)
            }
        }

        /** A large and a small star. */
        fun sparkles() = Path().apply {
            star(10f, 13f, 7.5f)
            star(18.5f, 5.5f, 3f)
        }

        private fun Path.star(x: Float, y: Float, radius: Float) {
            val inner = radius * 0.2f
            moveTo(x, y - radius)
            quadTo(x + inner, y - inner, x + radius, y)
            quadTo(x + inner, y + inner, x, y + radius)
            quadTo(x - inner, y + inner, x - radius, y)
            quadTo(x - inner, y - inner, x, y - radius)
            close()
        }

        /** Two sheets, one behind the other. */
        fun copy() = Path().apply {
            addRoundRect(8f, 8f, 20f, 20f, 2.5f, 2.5f, Path.Direction.CW)
            moveTo(4.8f, 15.8f)
            quadTo(4f, 15.3f, 4f, 14f)
            lineTo(4f, 6.5f)
            quadTo(4f, 4f, 6.5f, 4f)
            lineTo(14f, 4f)
            quadTo(15.3f, 4f, 15.8f, 4.8f)
        }

        /** An arrow that goes around. */
        fun again() = Path().apply {
            addArc(4.5f, 4.5f, 19.5f, 19.5f, -20f, -310f)
            moveTo(19.5f, 4.5f)
            lineTo(19.5f, 9.5f)
            lineTo(14.5f, 9.5f)
        }

        fun close() = Path().apply {
            moveTo(6f, 6f)
            lineTo(18f, 18f)
            moveTo(18f, 6f)
            lineTo(6f, 18f)
        }

        fun check() = Path().apply {
            moveTo(5f, 12.5f)
            lineTo(10f, 17.5f)
            lineTo(19f, 7f)
        }

        fun chevronUp() = Path().apply {
            moveTo(6f, 15f)
            lineTo(12f, 9f)
            lineTo(18f, 15f)
        }
    }
}
