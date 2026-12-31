package io.github.tiaxter.extension.whatsposed.live

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

/** A line icon on a 24x24 grid, drawn here because the extension has no resources of its own. */
internal class Icon(private val size: Int, color: Int, private val path: Path) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = 1.8f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    override fun draw(canvas: Canvas) {
        canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width() / GRID, bounds.height() / GRID)
        canvas.drawPath(path, paint)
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

        fun chevronUp() = Path().apply {
            moveTo(6f, 15f)
            lineTo(12f, 9f)
            lineTo(18f, 15f)
        }
    }
}
