package io.github.tiaxter.extension.whatsposed.unread

import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import io.github.tiaxter.extension.whatsposed.live.Icon
import io.github.tiaxter.extension.whatsposed.live.LimitedScrollView
import io.github.tiaxter.extension.whatsposed.live.WindowColors
import kotlin.math.min

/** Shows the progress and then the summary in a card at the bottom, above the list of the chats. */
internal class UnreadDialog(
    private val activity: Activity,
    private val colors: WindowColors,
    label: String,
    /** The name of the chat, if known. */
    name: String?,
    onClosed: () -> Unit
) {
    private val screen = activity.resources.displayMetrics
    private val translucentAccent = colors.accent and 0xFFFFFF or (0x26 shl 24)

    private val note = text(13f, colors.secondaryText).apply { setLineSpacing(0f, 1.15f) }
    private val status = text(14f, colors.accent, isMedium = true)
    private val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
        progressTintList = ColorStateList.valueOf(colors.accent)
        indeterminateTintList = ColorStateList.valueOf(colors.accent)
        progressBackgroundTintList = ColorStateList.valueOf(colors.accent)
    }
    private val body = text(17f, colors.text).apply {
        setLineSpacing(0f, 1.25f)
        highlightColor = translucentAccent
    }
    private val scroll = LimitedScrollView(activity, screen.heightPixels / 2).apply {
        isVerticalFadingEdgeEnabled = true
        addView(body, ViewGroup.LayoutParams(MATCH, WRAP))
    }
    private val buttonIcon = ImageView(activity)
    private val buttonLabel = text(16f, WindowColors.textOn(colors.accent), isMedium = true)
    private val button = LinearLayout(activity).apply {
        gravity = Gravity.CENTER
        background = RippleDrawable(
            ColorStateList.valueOf(buttonLabel.currentTextColor and 0xFFFFFF or (0x33 shl 24)),
            rounded(colors.accent, 24), null
        )
        addView(buttonIcon, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(8) })
        addView(buttonLabel)
    }

    private val dialog = Dialog(activity, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)

    init {
        val outline = colors.text and 0xFFFFFF or (0x1A shl 24)
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(20))
            background = rounded(colors.surface, 28).apply {
                setStroke(dp(1), outline)
            }
            addView(header(label, name))
            add(status, 18)
            add(bar, 4)
            add(scroll, 16)
            add(note, 14)
            add(button, 20, dp(48))
        }
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(card)
        // A touch outside would throw away a summary that took time
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnDismissListener { onClosed() }
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(min(screen.widthPixels - dp(24), dp(560)), WRAP)
            setGravity(Gravity.BOTTOM)
            // Slides from the bottom
            setWindowAnimations(android.R.style.Animation_InputMethod)
            attributes = attributes.apply { y = dp(12) }
        }
        showMessage("")
        dialog.show()
    }

    private fun header(label: String, name: String?) = LinearLayout(activity).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(ImageView(activity).apply {
            scaleType = ImageView.ScaleType.CENTER
            background = rounded(translucentAccent, 22)
            setImageDrawable(Icon(dp(24), colors.accent, Icon.sparkles()))
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(19f, colors.text, isMedium = true).apply {
                text = name ?: label
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            if (name != null) addView(text(13f, colors.secondaryText).apply { text = label })
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply {
            marginStart = dp(14)
            marginEnd = dp(8)
        })
        addView(ImageView(activity).apply {
            scaleType = ImageView.ScaleType.CENTER
            background = RippleDrawable(
                ColorStateList.valueOf(translucentAccent), null, rounded(Color.WHITE, 22)
            )
            setImageDrawable(Icon(dp(22), colors.secondaryText, Icon.close()))
            contentDescription = activity.getText(android.R.string.cancel)
            setOnClickListener { dialog.dismiss() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
    }

    /** What was read and what was not. */
    fun setNote(text: String) {
        note.text = text
    }

    /** What is going on, with the [percent] if known, and what is [written] so far. */
    fun showProgress(status: String, percent: Int?, written: String) {
        this.status.change(status)
        if (bar.isIndeterminate != (percent == null)) bar.isIndeterminate = percent == null
        if (percent != null) bar.progress = percent
        show(isWorking = true, written, null, null)
    }

    /** [action] is a button with its label. */
    fun showMessage(text: String, action: Pair<CharSequence, () -> Unit>? = null) =
        show(isWorking = false, text, action, null)

    fun showResult(text: String) {
        body.setTextIsSelectable(true)
        show(isWorking = false, text, activity.getText(android.R.string.copy) to {
            activity.getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText(null, text))
        }, Icon(dp(20), buttonLabel.currentTextColor, Icon.copy()))
    }

    private fun show(isWorking: Boolean, text: String, action: Pair<CharSequence, () -> Unit>?, icon: Icon?) {
        status.showIf(isWorking)
        bar.showIf(isWorking)
        body.change(text)
        scroll.showIf(text.isNotEmpty())
        button.showIf(action != null)
        buttonIcon.showIf(icon != null)
        buttonIcon.setImageDrawable(icon)
        buttonLabel.text = action?.first
        button.setOnClickListener { action?.second?.invoke() }
    }

    private fun TextView.change(text: String) {
        if (this.text.toString() != text) this.text = text
    }

    private fun View.showIf(isShown: Boolean) {
        visibility = if (isShown) View.VISIBLE else View.GONE
    }

    private fun LinearLayout.add(view: View, top: Int, height: Int = WRAP) =
        addView(view, LinearLayout.LayoutParams(MATCH, height).apply { topMargin = dp(top) })

    private fun text(size: Float, color: Int, isMedium: Boolean = false) = TextView(activity).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(color)
        if (isMedium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(value: Int) = (value * screen.density + 0.5f).toInt()

    private companion object {
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}
