package io.github.tiaxter.extension.whatsposed.replay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.widget.TextView

/**
 * Lights up the characters of [view] from [start] to before [end]. It is drawn over the text, which is not
 * changed because it belongs to WhatsApp.
 */
internal class SentenceHighlight(
    private val view: TextView, private val start: Int, private val end: Int, private val color: Int
) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = view.resources.displayMetrics.density
    private var strength = 0f

    private var animator: ValueAnimator? = null

    var isReleased = false
        private set

    /** Lights it up until [release]. */
    fun show() {
        setBounds(0, 0, view.width, view.height)
        view.overlay.add(this)
        animateTo(1f, FADE_IN_MS)
    }

    /** Fades out. */
    fun release() {
        if (isReleased) return
        isReleased = true
        animateTo(0f, FADE_OUT_MS)
    }

    /** At once, if the text is now another one. */
    fun remove() {
        isReleased = true
        animator?.cancel()
        view.overlay.remove(this)
    }

    private fun animateTo(target: Float, duration: Long) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(strength, target).apply {
            this.duration = duration
            addUpdateListener {
                strength = it.animatedValue as Float
                invalidateSelf()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (target == 0f) view.overlay.remove(this@SentenceHighlight)
                }
            })
            start()
        }
    }

    override fun draw(canvas: Canvas) {
        // The text can have been laid out again
        val layout = view.layout ?: return
        val end = end.coerceAtMost(layout.text.length)
        if (start >= end) return
        paint.color = color and 0xFFFFFF or ((MAX_ALPHA * strength).toInt() shl 24)
        val x = view.totalPaddingLeft.toFloat()
        val y = view.totalPaddingTop.toFloat()
        val margin = MARGIN_DP * density
        val radius = RADIUS_DP * density
        for (line in layout.getLineForOffset(start)..layout.getLineForOffset(end - 1)) {
            val from = if (start > layout.getLineStart(line)) layout.getPrimaryHorizontal(start) else null
            val to = if (end < layout.getLineVisibleEnd(line)) layout.getPrimaryHorizontal(end) else null
            val isRightToLeft = layout.getParagraphDirection(line) < 0
            val left = (if (isRightToLeft) to else from) ?: layout.getLineLeft(line)
            val right = (if (isRightToLeft) from else to) ?: layout.getLineRight(line)
            canvas.drawRoundRect(
                x + left - margin, y + layout.getLineTop(line), x + right + margin, y + layout.getLineBottom(line),
                radius, radius, paint
            )
        }
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        private const val FADE_IN_MS = 100L
        private const val FADE_OUT_MS = 300L
        private const val MAX_ALPHA = 0x66
        private const val MARGIN_DP = 2f
        private const val RADIUS_DP = 4f
    }
}
