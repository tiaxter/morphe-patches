package io.github.tiaxter.extension.whatsposed.summary

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.LruCache
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import io.github.tiaxter.extension.whatsposed.live.ThemeColor
import io.github.tiaxter.extension.whatsposed.live.WhatsPosedBridge
import io.github.tiaxter.extension.whatsposed.string
import java.util.Locale
import java.util.WeakHashMap

/** Adds a button below the transcript of the voice messages, which becomes their summary. */
@Suppress("unused")
internal class VoiceSummary private constructor(
    private val bridge: WhatsPosedBridge,
    private val messages: VoiceMessages,
    private val preferences: SharedPreferences,
    private val knownStringId: Int
) {
    private sealed interface State {
        object Idle : State
        class Working(val label: String) : State
        class Writing(val text: String) : State
        class Done(val text: String) : State
        class Failed(val label: String) : State
    }

    private val main = Handler(Looper.getMainLooper())

    // Everything below is used on the main thread. Summaries are forgotten when WhatsApp is closed
    private val states = LruCache<Long, State>(MAX_SUMMARIES)
    private val requests = HashMap<Long, Long>()
    private val buttons = WeakHashMap<TextView, VoiceMessages.Message>()
    private val changed = LinkedHashSet<ViewGroup>()
    private var client: SummaryClient? = null
    private var isLayoutReported = false

    private fun observe() = messages.observe { rows ->
        // WhatsApp fills many rows at once, and only then puts them in the list
        if (changed.isEmpty()) main.post(::updateRows)
        changed += rows
    }

    private fun updateRows() {
        val views = changed.toList()
        changed.clear()
        for (view in views) {
            if (messages.isRow(view)) {
                guard { update(view) }
            } else {
                for (i in 0 until view.childCount) (view.getChildAt(i) as? ViewGroup)?.let { guard { update(it) } }
            }
        }
    }

    private fun update(row: ViewGroup) {
        // Rows are used again for other messages
        val old = row.findViewWithTag<TextView>(TAG)
        val message = messages.of(row)?.takeIf { it.transcript.length >= MIN_LENGTH && selectedModel() != null }
        val transcript = message?.let { VoiceMessages.findTranscript(row, it.transcript) }
        val position = transcript?.let { position(it, row) }
        if (message == null || transcript == null || position == null) {
            if (transcript != null) reportLayout(transcript, row)
            old?.let { (it.parent as ViewGroup).removeView(it) }
            return
        }
        val (parent, index) = position
        val button = if (old != null && old.parent === parent) {
            old
        } else {
            old?.let { (it.parent as ViewGroup).removeView(it) }
            createButton(transcript).also { parent.addView(it, index) }
        }
        buttons[button] = message
        render(button, message)
    }

    /** Where to add the button: right after [transcript], or the closest view with it that is in a column. */
    private fun position(transcript: TextView, row: ViewGroup): Pair<LinearLayout, Int>? {
        var view: View = transcript
        while (view !== row) {
            val parent = view.parent as? ViewGroup ?: return null
            if (parent !== row && parent is LinearLayout && parent.orientation == LinearLayout.VERTICAL) {
                return parent to parent.indexOfChild(view) + 1
            }
            view = parent
        }
        return null
    }

    /** For the log, to support a version of WhatsApp with another layout. */
    private fun reportLayout(transcript: TextView, row: ViewGroup) {
        if (isLayoutReported) return
        isLayoutReported = true
        val path = generateSequence<View>(transcript) { if (it === row) null else it.parent as? View }
            .joinToString(" < ") { view ->
                val id = runCatching { view.resources.getResourceEntryName(view.id) }.getOrDefault("-")
                "${view.javaClass.name}#$id"
            }
        Log.w(TAG, "No place for the button: $path")
    }

    private fun createButton(transcript: TextView) = TextView(transcript.context).apply {
        tag = TAG
        val activity = activityOf(context)
        val accent = if (activity != null) ThemeColor.of(activity, bridge, preferences) else transcript.currentTextColor
        setTextColor(transcript.currentTextColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setPadding(dp(12), dp(7), dp(12), dp(7))
        background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(accent and 0xFFFFFF or (0x1F shl 24))
            setStroke(dp(1), accent)
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(dp(6), dp(4), dp(6), dp(6)) }
        setOnClickListener { guard { buttons[this]?.let { message -> onClick(this, message) } } }
        setOnLongClickListener {
            val summary = buttons[this]?.let { message -> states[message.id] } as? State.Done
            if (summary != null) copy(context, summary.text)
            summary != null
        }
    }

    private fun render(button: TextView, message: VoiceMessages.Message) {
        val context = button.context
        val title = context.text("summary_title")
        val text = when (val state = states[message.id] ?: State.Idle) {
            is State.Idle -> "✨ " + context.text("summary_button")
            is State.Working -> "✨ ${state.label}"
            is State.Writing -> "✨ $title\n${state.text}…"
            is State.Done -> "✨ $title\n${state.text}"
            is State.Failed -> "⚠️ ${state.label}"
        }
        // Without this, every update would lay out the whole chat again
        if (button.text.toString() != text) button.text = text
    }

    private fun set(id: Long, state: State) {
        states.put(id, state)
        buttons.entries.toList().forEach { (button, message) ->
            if (message.id == id && button.isAttachedToWindow) render(button, message)
        }
    }

    private fun onClick(button: TextView, message: VoiceMessages.Message) {
        when (states[message.id]) {
            is State.Done -> return
            is State.Working, is State.Writing -> {
                requests.remove(message.id)?.let { client?.cancel(it) }
                set(message.id, State.Idle)
            }

            else -> start(button.context, message, mayDownload = false)
        }
    }

    private fun start(context: Context, message: VoiceMessages.Message, mayDownload: Boolean) {
        val model = selectedModel() ?: return
        val application = context.applicationContext
        val client = client ?: SummaryClient(
            application, application.resources.getResourcePackageName(knownStringId)
        ).also { client = it }
        val language = Resources.getSystem().configuration.locales[0].getDisplayLanguage(Locale.ENGLISH)
        val title = if (mayDownload) application.text("summary_download_title", model.name) else null

        set(message.id, State.Working(application.text("summary_preparing")))
        requests[message.id] = client.summarize(model, message.transcript, language, title) { what, data ->
            guard { onAnswer(context, message, model, what, data) }
        }
    }

    private fun onAnswer(
        context: Context, message: VoiceMessages.Message, model: SummaryModel, what: Int, data: Bundle
    ) {
        val text = data.getString(SummaryProtocol.TEXT).orEmpty()
        when (what) {
            SummaryProtocol.NEEDS_DOWNLOAD -> {
                set(message.id, State.Idle)
                askToDownload(context, message, model, data.getBoolean(SummaryProtocol.LOW_MEMORY))
            }

            SummaryProtocol.DOWNLOADING -> {
                val percent = data.getInt(SummaryProtocol.PERCENT)
                set(
                    message.id, State.Working(
                        if (percent < 0) context.text("summary_waiting_wifi")
                        else context.text("summary_downloading", model.name, percent)
                    )
                )
            }

            SummaryProtocol.PREPARING -> set(message.id, State.Working(context.text("summary_preparing")))
            SummaryProtocol.WRITING -> set(message.id, State.Writing(text))
            SummaryProtocol.DONE -> set(message.id, State.Done(text))
            SummaryProtocol.FAILED -> {
                Log.w(TAG, "No summary: $text ${data.getString(SummaryProtocol.DETAIL)}")
                set(message.id, State.Failed(context.text(text)))
            }
        }
    }

    private fun askToDownload(
        context: Context, message: VoiceMessages.Message, model: SummaryModel, isMemoryLow: Boolean
    ) {
        val activity = activityOf(context)?.takeIf { !it.isFinishing && !it.isDestroyed } ?: return
        val isDark = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        val size = String.format(Locale.getDefault(), "%.1f", model.megabytes / 1000f)
        val question = activity.text("summary_download_question", model.name, size)
        val warning = if (isMemoryLow) "\n\n" + activity.text("summary_low_memory", model.minimumMemoryGb) else ""
        AlertDialog.Builder(
            activity,
            if (isDark) android.R.style.Theme_DeviceDefault_Dialog_Alert
            else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
        )
            .setTitle(activity.text("summary_download_title", model.name))
            .setMessage(question + warning)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(activity.text("summary_download")) { _, _ ->
                guard { start(context, message, mayDownload = true) }
            }
            .show()
    }

    private fun copy(context: Context, summary: String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, summary))
    }

    private fun selectedModel() = SummaryModel.find(preferences.getString(PREF_MODEL, null))

    private fun Context.text(name: String, vararg arguments: Any) = string(knownStringId, name, *arguments).orEmpty()

    private fun View.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    /** An error here must not reach WhatsApp. */
    private fun guard(action: () -> Unit) {
        try {
            action()
        } catch (e: Throwable) {
            Log.e(TAG, "Voice summary failed", e)
        }
    }

    companion object {
        private const val TAG = "VoiceSummary"
        private const val PREF_MODEL = "summary_model"
        private const val MAX_SUMMARIES = 200

        // About half a minute of speech: less is read faster than it is summarized
        private const val MIN_LENGTH = 400

        private fun activityOf(context: Context): Activity? =
            generateSequence(context) { (it as? ContextWrapper)?.baseContext }.firstNotNullOfOrNull { it as? Activity }

        /** Called when WhatsPosed starts in WhatsApp, like the one of RecordTranscriber. */
        @JvmStatic
        fun install(feature: Any, loader: ClassLoader, preferences: SharedPreferences, knownStringId: Int) {
            try {
                if (!preferences.getBoolean("audio_transcription", false)) return
                if (SummaryModel.find(preferences.getString(PREF_MODEL, null)) == null) return
                val bridge = WhatsPosedBridge(feature)
                VoiceSummary(bridge, VoiceMessages(bridge, feature, loader), preferences, knownStringId).observe()
            } catch (e: Throwable) {
                // The rest of WhatsPosed must work anyway
                Log.e(TAG, "Summaries are not available", e)
            }
        }

        /**
         * Called when the settings are opened: the models that are no longer chosen are deleted. [preference] is any
         * preference of the screen, which knows the context.
         */
        @JvmStatic
        fun removeUnusedModels(preference: Any?) {
            if (preference == null) return
            Thread({
                try {
                    val field = generateSequence<Class<*>>(preference.javaClass) { it.superclass }
                        .flatMap { it.declaredFields.asSequence() }
                        .first { it.type == Context::class.java }
                        .apply { isAccessible = true }
                    val application = (field.get(preference) as Context).applicationContext
                    val preferences = application.getSharedPreferences(
                        "${application.packageName}_preferences", Context.MODE_PRIVATE
                    )
                    ModelFiles(application).removeAllExcept(SummaryModel.find(preferences.getString(PREF_MODEL, null)))
                } catch (e: Exception) {
                    Log.w(TAG, "Cannot remove the unused models", e)
                }
            }, TAG).start()
        }
    }
}
