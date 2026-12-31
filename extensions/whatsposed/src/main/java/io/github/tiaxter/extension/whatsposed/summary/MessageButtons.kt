package io.github.tiaxter.extension.whatsposed.summary

import android.content.res.ColorStateList
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import io.github.tiaxter.extension.whatsposed.live.Icon

/** The two round buttons, one above the other, at the right of the player of a voice message. */
internal class MessageButtons private constructor(private val column: LinearLayout) {

    fun show(canTranscribe: Boolean, canSummarize: Boolean) {
        column.visibility = View.VISIBLE
        listOf(canTranscribe, canSummarize).forEachIndexed { index, isEnabled ->
            val button = column.getChildAt(index)
            button.isEnabled = isEnabled
            button.alpha = if (isEnabled) 1f else 0.4f
        }
    }

    /** The place right below the player. */
    fun below(): Pair<LinearLayout, Int> {
        val line = column.parent as View
        val layout = line.parent as LinearLayout
        return layout to layout.indexOfChild(line) + 1
    }

    companion object {
        private const val TAG = "VoiceSummary"
        private var isLayoutReported = false

        fun find(row: ViewGroup): MessageButtons? =
            row.findViewWithTag<LinearLayout>(VoiceSummary.BUTTONS)?.let(::MessageButtons)

        /** Returns null if [row] is not a voice message, or has another layout than the known one. */
        fun add(
            row: ViewGroup, accent: Int, transcribe: String, summarize: String,
            onTranscribe: () -> Unit, onSummarize: () -> Unit
        ): MessageButtons? {
            fun find(name: String): View? =
                row.resources.getIdentifier(name, "id", row.context.packageName).takeIf { it != 0 }
                    ?.let { row.findViewById(it) }

            // Only voice messages have the picture of who speaks
            val picture = find("conversation_row_voice_note_profile_avatar") ?: return null
            // The buttons go between the player and the column that WhatsApp has it in
            val layout = find("main_layout") as? LinearLayout
            val player = generateSequence(picture) { it.parent as? View }.firstOrNull { it.parent === layout }
            if (layout == null || layout.orientation != LinearLayout.VERTICAL || player == null) {
                if (!isLayoutReported) Log.w(TAG, "No place for the buttons: $layout")
                isLayoutReported = true
                return null
            }

            fun dp(value: Int) = (value * row.resources.displayMetrics.density).toInt()
            fun button(icon: Path, description: String, onClick: () -> Unit) = ImageView(row.context).apply {
                val circle = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(accent and 0xFFFFFF or (0x1F shl 24))
                    setStroke(dp(1), accent)
                }
                background = RippleDrawable(ColorStateList.valueOf(accent and 0xFFFFFF or (0x55 shl 24)), circle, null)
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(Icon(dp(18), accent, icon))
                contentDescription = description
                setOnClickListener { onClick() }
            }

            val column = LinearLayout(row.context).apply {
                tag = VoiceSummary.BUTTONS
                orientation = LinearLayout.VERTICAL
                addView(button(Icon.transcript(), transcribe, onTranscribe), LinearLayout.LayoutParams(dp(34), dp(34)))
                addView(
                    button(Icon.sparkles(), summarize, onSummarize),
                    LinearLayout.LayoutParams(dp(34), dp(34)).apply { topMargin = dp(6) }
                )
            }
            // The player gives some of its width to the buttons. Its new parameters have the same type as before
            val index = layout.indexOfChild(player)
            val parameters = player.layoutParams
            layout.removeView(player)
            val line = LinearLayout(row.context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(player, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(
                    column, LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { setMargins(dp(4), dp(4), dp(6), dp(4)) }
                )
            }
            layout.addView(line, index, parameters)
            return MessageButtons(column)
        }
    }
}
