package io.github.tiaxter.extension.whatsposed.summary

import android.content.Context
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.tiaxter.extension.whatsposed.live.Icon

/** The box in the bubble with the transcript or the summary, or with what is going on. */
internal class SummaryPanel(
    context: Context, textColor: Int, private val icon: Path = Icon.sparkles()
) : LinearLayout(context) {

    private val title = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER_VERTICAL
        compoundDrawablePadding = dp(6)
        includeFontPadding = false
    }
    /** Only the text, without the title. */
    val body = TextView(context).apply {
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
    private val again = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER
        visibility = View.GONE
    }
    private var style: Pair<Int, Boolean>? = null

    init {
        orientation = VERTICAL
        setPadding(dp(12), dp(10), dp(12), dp(10))
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            // Larger than what is seen, to be easy to tap, without making the panel taller
            addView(again, LayoutParams(dp(40), dp(36)).apply { setMargins(0, -dp(10), -dp(12), -dp(10)) })
            clipChildren = false
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(7) })
        addView(details, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            .apply { setMargins(dp(10), dp(6), dp(10), dp(6)) }
    }

    /**
     * As wide as what is above it, the player. A bubble that is as wide as its content measures the panel wider first, and
     * then makes it narrower without more lines for the text, that would be cut.
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        var width = widthMeasureSpec
        val parent = parent as? ViewGroup
        if (MeasureSpec.getMode(width) == MeasureSpec.AT_MOST && parent != null) {
            val above = (0 until parent.indexOfChild(this)).map(parent::getChildAt)
                .filter { it.visibility == View.VISIBLE && it !is SummaryPanel }
                .maxOfOrNull { it.measuredWidth } ?: 0
            val margins = (layoutParams as? MarginLayoutParams)?.let { it.leftMargin + it.rightMargin } ?: 0
            if (above - margins in 1 until MeasureSpec.getSize(width)) {
                width = MeasureSpec.makeMeasureSpec(above - margins, MeasureSpec.EXACTLY)
            }
        }
        super.onMeasure(width, heightMeasureSpec)
    }

    /** Adds a button in the corner, that is there only with a summary. */
    fun onAgain(description: String, action: () -> Unit) {
        again.contentDescription = description
        again.setOnClickListener { action() }
    }

    /** Without a [text] there is only the [label]. [note] is shown below, smaller. */
    fun show(
        label: String, text: String?, accent: Int, isError: Boolean, note: String? = null, isDone: Boolean = false
    ) {
        // Without these checks, every update would lay out the whole chat again
        if (title.text.toString() != label) title.text = label
        body.showIfPresent(text)
        details.showIfPresent(note)
        val visibility = if (isDone) View.VISIBLE else View.GONE
        if (again.visibility != visibility) again.visibility = visibility

        if (style == accent to isError) return
        style = accent to isError
        title.setTextColor(accent)
        again.setImageDrawable(Icon(dp(16), accent, Icon.again()))
        title.setCompoundDrawablesRelativeWithIntrinsicBounds(
            Icon(dp(16), accent, if (isError) Icon.warning() else icon), null, null, null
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
