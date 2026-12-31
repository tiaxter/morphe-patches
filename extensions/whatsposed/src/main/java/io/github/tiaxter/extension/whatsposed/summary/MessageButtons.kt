package io.github.tiaxter.extension.whatsposed.summary

import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Path
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import io.github.tiaxter.extension.whatsposed.live.Icon

/** The two round buttons, one above the other, next to the bubble of a voice message. */
internal class MessageButtons private constructor(private val row: ViewGroup, private val column: LinearLayout) {

    fun show(canTranscribe: Boolean, canSummarize: Boolean) {
        column.visibility = View.VISIBLE
        listOf(canTranscribe, canSummarize).forEachIndexed { index, isEnabled ->
            val button = column.getChildAt(index) as ImageView
            button.isEnabled = isEnabled
            // The circle stays opaque, because the wallpaper is behind it
            button.imageAlpha = if (isEnabled) 255 else 90
        }
    }

    /** The place right below the player, in the bubble. */
    fun below(): Pair<LinearLayout, Int>? {
        val bubble = row.find(BUBBLE) as? LinearLayout ?: return null
        val picture = row.find(PICTURE) ?: return null
        if (bubble.orientation != LinearLayout.VERTICAL) return null
        val player = generateSequence(picture) { it.parent as? View }.firstOrNull { it.parent === bubble }
            ?: return null
        return bubble to bubble.indexOfChild(player) + 1
    }

    /**
     * Puts the buttons at the right of the bubble, or at its left if there is no room, as in sent messages. The row of
     * WhatsApp has a layout of its own that does not know them, so this is done after it.
     */
    private fun place() {
        val bubble = row.find(BUBBLE) ?: return
        val player = row.find(PICTURE)?.parent as? View ?: bubble
        val size = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        column.measure(size, size)
        val width = column.measuredWidth
        val height = column.measuredHeight
        val gap = row.dp(GAP)

        val bounds = bubble.boundsInRow()
        val left = when {
            bounds.right + gap + width <= row.width -> bounds.right + gap
            bounds.left - gap - width >= 0 -> bounds.left - gap - width
            else -> row.width - width
        }
        val top = (player.boundsInRow().centerY() - height / 2).coerceAtMost(row.height - height).coerceAtLeast(0)
        column.layout(left, top, left + width, top + height)
    }

    private fun View.boundsInRow() = Rect(0, 0, width, height).also { row.offsetDescendantRectToMyCoords(this, it) }

    companion object {
        private const val TAG = "VoiceSummary"

        // Names of WhatsApp. Only voice messages have the picture of who speaks, next to the player
        private const val BUBBLE = "main_layout"
        private const val PICTURE = "conversation_row_voice_note_profile_avatar"

        private const val SIZE = 26
        private const val ICON_SIZE = 15
        private const val GAP = 6
        private var isLayoutReported = false

        fun find(row: ViewGroup): MessageButtons? =
            row.findViewWithTag<LinearLayout>(VoiceSummary.BUTTONS)?.let { MessageButtons(row, it) }

        /** Returns null if [row] is not a voice message, or has another layout than the known one. */
        fun add(
            row: ViewGroup, accent: Int, transcribe: String, summarize: String,
            onTranscribe: () -> Unit, onSummarize: () -> Unit
        ): MessageButtons? {
            if (row.find(PICTURE) == null) return null
            if (row.find(BUBBLE) == null) {
                if (!isLayoutReported) Log.w(TAG, "No place for the buttons")
                isLayoutReported = true
                return null
            }

            val isDark = row.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
            fun button(icon: Path, description: String, onClick: () -> Unit) = ImageView(row.context).apply {
                val circle = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (isDark) 0xFF1F2C34.toInt() else 0xFFFFFFFF.toInt())
                    setStroke(dp(1), accent)
                }
                background = RippleDrawable(ColorStateList.valueOf(accent and 0xFFFFFF or (0x55 shl 24)), circle, null)
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(Icon(dp(ICON_SIZE), accent, icon))
                contentDescription = description
                setOnClickListener { onClick() }
            }

            val size = row.dp(SIZE)
            val column = LinearLayout(row.context).apply {
                tag = VoiceSummary.BUTTONS
                orientation = LinearLayout.VERTICAL
                addView(button(Icon.transcript(), transcribe, onTranscribe), LinearLayout.LayoutParams(size, size))
                addView(
                    button(Icon.sparkles(), summarize, onSummarize),
                    LinearLayout.LayoutParams(size, size).apply { topMargin = dp(GAP) }
                )
            }
            row.addView(column, ViewGroup.LayoutParams(size, size * 2 + row.dp(GAP)))
            val buttons = MessageButtons(row, column)
            row.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                try {
                    if (column.visibility == View.VISIBLE) buttons.place()
                } catch (e: Exception) {
                    Log.e(TAG, "Cannot place the buttons", e)
                }
            }
            return buttons
        }

        private fun View.find(name: String): View? =
            resources.getIdentifier(name, "id", context.packageName).takeIf { it != 0 }?.let { findViewById(it) }

        private fun View.dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    }
}
