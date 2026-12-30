package io.github.tiaxter.extension.whatsposed.live

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** The small window above the recording bar of a chat. Only for the main thread. */
@SuppressLint("ViewConstructor", "SetTextI18n")
internal class TranscriptWindow(
    private val activity: Activity,
    private val texts: Texts,
    private val languages: List<Language>,
    private val onLanguage: (Language) -> Unit,
    private val onSend: () -> Unit
) {

    /** [code] is null when the language is detected. */
    class Language(val code: String?, val name: String)

    class Texts(val listening: String, val send: String, val sending: String, val language: String)

    private val isDark = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES
    private val surface = if (isDark) 0xFF1F2C34.toInt() else Color.WHITE
    private val primary = if (isDark) 0xFFE9EDEF.toInt() else 0xFF111B21.toInt()
    private val secondary = if (isDark) 0xFF8696A0.toInt() else 0xFF667781.toInt()

    private val languageName = label(15f).apply { maxLines = 1 }
    private val languageButton = pill(Icon.globe(), languageName, Icon.chevronUp()).apply {
        contentDescription = texts.language
        setOnClickListener { toggleLanguages() }
    }
    private val sendLabel = label(15f).apply { text = texts.send }
    private val sendButton = pill(Icon.message(), sendLabel, null).apply { setOnClickListener { onSend() } }

    private val transcript = label(19f).apply { setPadding(dp(18), dp(14), dp(18), dp(14)) }
    private val transcriptScroll = LimitedScrollView(activity, dp(150)).apply { addView(transcript) }
    private val status = label(13f).apply {
        setTextColor(secondary)
        setPadding(dp(18), 0, dp(18), dp(12))
        visibility = View.GONE
    }
    private val languageList = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val languageScroll = LimitedScrollView(activity, dp(240)).apply {
        addView(languageList)
        visibility = View.GONE
    }

    private val view = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
        addView(LinearLayout(activity).apply {
            clipChildren = false
            clipToPadding = false
            addView(languageButton)
            addView(sendButton, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(8) })
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(surface, 24).apply { setStroke(dp(2), ACCENT) }
            clipToOutline = true
            elevation = dp(6).toFloat()
            // The green glow
            outlineAmbientShadowColor = ACCENT
            outlineSpotShadowColor = ACCENT
            addView(transcriptScroll, LinearLayout.LayoutParams(MATCH, WRAP))
            addView(status, LinearLayout.LayoutParams(MATCH, WRAP))
            addView(languageScroll, LinearLayout.LayoutParams(MATCH, WRAP))
            // Touches do not go through to the messages
            isClickable = true
        }, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    private val container = activity.window.decorView as ViewGroup
    private val onLayout = ViewTreeObserver.OnGlobalLayoutListener { place() }

    fun show(language: Language) {
        languageName.text = language.name
        languages.forEach { item ->
            languageList.addView(label(16f).apply {
                text = item.name
                setPadding(dp(18), dp(11), dp(18), dp(11))
                background = RippleDrawable(ColorStateList.valueOf(RIPPLE), null, rounded(Color.WHITE, 0))
                setOnClickListener {
                    toggleLanguages()
                    languageName.text = item.name
                    onLanguage(item)
                }
            }, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        setText("")
        container.addView(view, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        container.viewTreeObserver.addOnGlobalLayoutListener(onLayout)
        place()
        view.alpha = 0f
        view.translationY = dp(12).toFloat()
        view.animate().alpha(1f).translationY(0f).setDuration(ANIMATION_MS).start()
    }

    fun dismiss() {
        container.viewTreeObserver.removeOnGlobalLayoutListener(onLayout)
        view.animate().cancel()
        container.removeView(view)
    }

    fun setText(text: String) {
        transcript.text = text.ifEmpty { texts.listening }
        transcript.setTextColor(if (text.isEmpty()) secondary else primary)
        transcriptScroll.post { transcriptScroll.fullScroll(View.FOCUS_DOWN) }
    }

    fun setStatus(text: String?) {
        status.text = text
        status.visibility = if (text == null || languageScroll.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    }

    fun setSending(sending: Boolean) {
        sendLabel.text = if (sending) texts.sending else texts.send
        listOf(sendButton, languageButton).forEach {
            it.isEnabled = !sending
            it.alpha = if (sending) 0.6f else 1f
        }
    }

    private fun toggleLanguages() {
        val show = languageScroll.visibility != View.VISIBLE
        languageScroll.visibility = if (show) View.VISIBLE else View.GONE
        transcriptScroll.visibility = if (show) View.GONE else View.VISIBLE
        status.visibility = if (show || status.text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    /** Keeps the window right above the bar, which moves with the keyboard and changes once it is locked. */
    private fun place() {
        val params = view.layoutParams as? FrameLayout.LayoutParams ?: return
        val top = BAR_IDS.mapNotNull(::visibleBounds).minOfOrNull { it.top } ?: return
        val bottom = container.height - top + dp(8)
        // While the button is held, the lock slides up along the end of the bar
        val end = dp(if (isLocked()) 12 else 84)
        if (params.bottomMargin == bottom && params.marginEnd == end) return
        params.bottomMargin = bottom
        params.marginStart = dp(12)
        params.marginEnd = end
        view.layoutParams = params
    }

    private fun visibleBounds(name: String): Rect? {
        val bar = find(name)?.takeIf { it.isShown && it.height > 0 } ?: return null
        val position = IntArray(2).also(bar::getLocationInWindow)
        val bounds = Rect(position[0], position[1], position[0] + bar.width, position[1] + bar.height)
        // A bar, and not something that fills the screen
        return bounds.takeIf { it.top > container.height / 4 }
    }

    /** Whether WhatsApp shows the bar with the button to discard the recording: recording goes on by itself. */
    fun isLocked() = discardButton() != null

    fun discardButton(): View? = DISCARD_IDS.firstNotNullOfOrNull { name -> find(name)?.takeIf { it.isShown } }

    @SuppressLint("DiscouragedApi")
    private fun find(name: String): View? {
        val id = activity.resources.getIdentifier(name, "id", activity.packageName)
        return if (id == 0) null else activity.findViewById(id)
    }

    private fun pill(icon: Path, label: TextView, trailing: Path?) =
        LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(40)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = RippleDrawable(ColorStateList.valueOf(RIPPLE), rounded(surface, 20), rounded(Color.WHITE, 20))
            elevation = dp(3).toFloat()
            fun add(path: Path, start: Int, end: Int) = addView(
                View(activity).apply { background = Icon(dp(20), primary, path) },
                LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                    marginStart = dp(start)
                    marginEnd = dp(end)
                }
            )
            add(icon, 0, 8)
            addView(label)
            if (trailing != null) add(trailing, 6, 0)
        }

    private fun label(size: Float) = TextView(activity).apply {
        setTextColor(primary)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density + 0.5f).toInt()

    private class LimitedScrollView(context: Context, private val maxHeight: Int) : ScrollView(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = super.onMeasure(
            widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST)
        )
    }

    private companion object {
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val ACCENT = 0xFF25D366.toInt()
        private const val RIPPLE = 0x3325D366
        private const val ANIMATION_MS = 180L

        // Views of WhatsApp. The first ones are only there while recording
        private val BAR_IDS = listOf("voice_note_draft_layout_v2", "voice_note_layout", "input_layout", "footer")
        private val DISCARD_IDS = listOf("voice_note_cancel_btn_v2", "voice_note_draft_delete_btn")
    }
}
