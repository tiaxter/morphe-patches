package io.github.tiaxter.extension.whatsposed.summary

import android.content.Context
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import io.github.tiaxter.extension.whatsposed.live.Icon

/** The box in the bubble with the summary, or with what is going on. */
internal class SummaryPanel(context: Context, textColor: Int) : LinearLayout(context) {

    private val title = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER_VERTICAL
        compoundDrawablePadding = dp(6)
        includeFontPadding = false
    }
    private val body = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
        setLineSpacing(0f, 1.15f)
        setTextColor(textColor)
        includeFontPadding = false
    }
    private val details = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        setTextColor(textColor)
        alpha = 0.65f
        includeFontPadding = false
        visibility = View.GONE
    }
    private var style: Pair<Int, Boolean>? = null

    init {
        orientation = VERTICAL
        setPadding(dp(12), dp(10), dp(12), dp(10))
        addView(title, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(7) })
        addView(details, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            .apply { setMargins(dp(10), dp(6), dp(10), dp(6)) }
    }

    /** Without a [text] there is only the [label]. [note] is shown below, smaller. */
    fun show(label: String, text: String?, accent: Int, isError: Boolean, note: String? = null) {
        // Without these checks, every update would lay out the whole chat again
        if (title.text.toString() != label) title.text = label
        body.showIfPresent(text)
        details.showIfPresent(note)

        if (style == accent to isError) return
        style = accent to isError
        title.setTextColor(accent)
        title.setCompoundDrawablesRelativeWithIntrinsicBounds(
            Icon(dp(16), accent, if (isError) Icon.warning() else Icon.sparkles()), null, null, null
        )
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(accent and 0xFFFFFF or (0x1F shl 24))
        }
    }

    private fun TextView.showIfPresent(text: String?) {
        if (text != null && this.text.toString() != text) this.text = text
        val visibility = if (text == null) View.GONE else View.VISIBLE
        if (this.visibility != visibility) this.visibility = visibility
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
