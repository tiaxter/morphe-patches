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
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import io.github.tiaxter.extension.whatsposed.TinyAsrPatch
import io.github.tiaxter.extension.whatsposed.live.ThemeColor
import io.github.tiaxter.extension.whatsposed.live.WhatsPosedBridge
import io.github.tiaxter.extension.whatsposed.string
import java.io.File
import java.util.Locale
import java.util.WeakHashMap
import kotlin.concurrent.thread

/**
 * Adds buttons to the voice messages to transcribe and to summarize them, and shows the summary below the transcript.
 */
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
        class Done(val text: String, val details: String) : State
        class Failed(val label: String) : State
    }

    /** A transcript that WhatsApp was asked for. */
    private class Transcription(val message: VoiceMessages.Message, val context: Context, val isForSummary: Boolean) {
        val deadline = SystemClock.elapsedRealtime() + TRANSCRIPTION_TIMEOUT_MS

        /** To know if it failed. */
        var file: File? = null
    }

    private val main = Handler(Looper.getMainLooper())

    // Everything below is used on the main thread
    private val states = LruCache<Long, State>(MAX_SUMMARIES)
    private val requests = HashMap<Long, Long>()
    private val writers = HashMap<Long, Typewriter>()
    private val transcriptions = HashMap<Long, Transcription>()
    private val rows = WeakHashMap<ViewGroup, VoiceMessages.Message>()

    /** What was chosen with the buttons. At first the transcript is shown, as WhatsApp does. */
    private enum class Shown { TRANSCRIPT, SUMMARY, NOTHING }

    private val choices = HashMap<Long, Shown>()
    private val hidden = WeakHashMap<ViewGroup, List<HiddenView>>()
    private val changed = LinkedHashSet<ViewGroup>()
    private var client: SummaryClient? = null
    private var saved: SavedSummaries? = null
    private var application: Context? = null
    private var isLayoutReported = false

    /** Messages that the model was already loaded for. */
    private val seen = HashSet<Long>()
    private val loadAhead = Runnable { guard { loadAheadIfNeeded() } }

    private fun observe() {
        if (SummaryClient.memory?.load != ModelMemory.Load.ON_REQUEST) {
            SummaryClient.screen?.onChange { activity ->
                seen.clear()
                main.removeCallbacks(loadAhead)
                // WhatsApp also starts without being seen, to receive messages
                if (SummaryClient.screen?.isOn == true) {
                    application = activity.applicationContext
                    loadAheadSoon()
                }
            }
        }
        messages.observe { rows ->
            // WhatsApp fills many rows at once, and only then puts them in the list
            if (changed.isEmpty()) main.post(::updateRows)
            changed += rows
        }
        TinyAsrPatch.onFailure = { file ->
            main.post {
                transcriptions.filterValues { it.file == file }.keys.toList().forEach(::failTranscription)
            }
        }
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
        val message = messages.of(row)?.takeIf { selectedModel() != null }
        // Rows are used again for other messages
        hidden.remove(row)?.forEach { it.show() }
        if (message == null) {
            rows.remove(row)
            row.findViewWithTag<View>(PANEL)?.let { (it.parent as ViewGroup).removeView(it) }
            row.findViewWithTag<View>(BUTTONS)?.visibility = View.GONE
            return
        }
        rows[row] = message
        application = row.context.applicationContext
        restore(row.context, message)
        val buttons = MessageButtons.find(row) ?: addButtons(row)
        // Without the buttons there is no way to see the transcript again
        val isTranscriptShown = buttons == null || isTranscriptShown(message)
        buttons?.show(isTranscriptShown, isSummaryShown = states[message.id] is State.Done && isPanelShown(message.id))
        updatePanel(row, message, buttons)
        if (SummaryClient.memory?.load == ModelMemory.Load.ON_VOICE_MESSAGE && needsModel(message)) loadAheadSoon()
        if (!isTranscriptShown) {
            message.transcript?.let { VoiceMessages.findTranscript(row, it) }?.let { transcript ->
                // Before the transcript is hidden, and with their space, because the time can be next to them
                val notes = VoiceMessages.findNotes(row, transcript)
                hidden[row] = notes.map { HiddenView(it, keepsSpace = true) } +
                    HiddenView(transcriptBlock(transcript, row))
            }
        }
    }

    private fun restore(context: Context, message: VoiceMessages.Message) {
        val saved = saved ?: SavedSummaries(context.applicationContext) {
            rows.keys.filter { it.isAttachedToWindow }.forEach { guard { update(it) } }
        }.also { saved = it }
        if (states[message.id] != null) return
        val model = selectedModel() ?: return
        val transcript = message.transcript ?: return
        val summary = saved.find(message.id, source(model, transcript)) ?: return
        states.put(message.id, State.Done(summary.text, summary.details))
        if (message.id !in choices) {
            choices[message.id] = Shown.entries.firstOrNull { it.name == summary.shown } ?: Shown.SUMMARY
        }
    }

    /**
     * What a summary depends on: with another model or other instructions, a new one can be made. The transcript is there
     * also because WhatsApp can give the same id to another message, after a backup is restored.
     */
    private fun source(model: SummaryModel, transcript: String) =
        listOf(model.id, SummaryPrompt.instructions(SummaryProtocol.KIND_VOICE, language()), transcript).hashCode()

    private fun shown(id: Long) = choices[id] ?: Shown.TRANSCRIPT

    private fun isTranscriptShown(message: VoiceMessages.Message) = message.transcript != null &&
        when (shown(message.id)) {
            Shown.TRANSCRIPT -> true
            Shown.SUMMARY -> !hasSummary(message.id)
            Shown.NOTHING -> false
        }

    private fun isPanelShown(id: Long) = when (states[id] ?: State.Idle) {
        is State.Idle -> false
        is State.Working, is State.Writing -> true
        is State.Done -> shown(id) == Shown.SUMMARY
        is State.Failed -> shown(id) != Shown.NOTHING
    }

    /** If the summary of [id] is there or on its way, and not only its transcript. */
    private fun hasSummary(id: Long) = when (states[id]) {
        is State.Writing, is State.Done -> true
        is State.Working -> transcriptions[id]?.isForSummary != false
        else -> false
    }

    /** [transcript] with what WhatsApp shows around it, but not the rest of the message. */
    private fun transcriptBlock(transcript: TextView, row: ViewGroup): View {
        var block: View = transcript
        while (true) {
            val parent = block.parent as? ViewGroup ?: return block
            if (parent === row || MessageButtons.isMessage(parent) || parent.findViewWithTag<View>(PANEL) != null) {
                return block
            }
            block = parent
        }
    }

    private fun addButtons(row: ViewGroup): MessageButtons? {
        val activity = activityOf(row.context) ?: return null
        return MessageButtons.add(
            row, ThemeColor.of(activity, bridge, preferences),
            row.context.text("summary_transcribe"), row.context.text("summary_button"),
            onTranscribe = { guard { messages.of(row)?.let { onTranscribe(row.context, it) } } },
            onSummarize = { guard { messages.of(row)?.let { onSummarize(row.context, it) } } }
        )
    }

    /** The panel has the summary and what is going on. Without [buttons] it is also the button. */
    private fun updatePanel(row: ViewGroup, message: VoiceMessages.Message, buttons: MessageButtons?) {
        // Rows are used again for other messages
        val old = row.findViewWithTag<SummaryPanel>(PANEL)
        val transcript = message.transcript?.let { VoiceMessages.findTranscript(row, it) }
        val isNeeded = isPanelShown(message.id) ||
            (buttons == null && (message.transcript?.length ?: 0) >= MIN_LENGTH)
        val position = if (isNeeded) transcript?.let { position(it, row) } ?: buttons?.below() else null
        if (position == null) {
            if (isNeeded && transcript != null) reportLayout(transcript, row)
            old?.let { (it.parent as ViewGroup).removeView(it) }
            return
        }
        val (parent, index) = position
        val panel = if (old != null && old.parent === parent && parent.indexOfChild(old) == index) {
            old
        } else {
            old?.let { (it.parent as ViewGroup).removeView(it) }
            // The old one could be before the new place
            val place = (transcript?.let { position(it, row) } ?: buttons?.below() ?: position).second
            createPanel(row, transcript).also { parent.addView(it, place) }
        }
        render(panel, row, message)
    }

    /** Where to add the panel: right after [transcript], or the closest view with it that is in a column. */
    private fun position(transcript: TextView, row: ViewGroup) =
        // Outside what is hidden with the transcript, if possible
        positionAfter(transcriptBlock(transcript, row), row) ?: positionAfter(transcript, row)

    private fun positionAfter(start: View, row: ViewGroup): Pair<LinearLayout, Int>? {
        var view = start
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
        Log.w(TAG, "No place for the summary: $path")
    }

    private fun createPanel(row: ViewGroup, transcript: TextView?): SummaryPanel {
        val context = row.context
        return SummaryPanel(context, transcript?.currentTextColor ?: defaultTextColor(context)).apply {
            tag = PANEL
            setOnClickListener {
                guard {
                    // While it only transcribes, a tap here does not ask for a summary,
                    // and a tap on the summary does not hide it
                    messages.of(row)
                        ?.takeIf { transcriptions[it.id]?.isForSummary != false && states[it.id] !is State.Done }
                        ?.let { onSummarize(context, it) }
                }
            }
            setOnLongClickListener {
                val summary = rows[row]?.let { message -> states[message.id] } as? State.Done
                if (summary != null) copy(context, summary.text)
                summary != null
            }
        }
    }

    private fun defaultTextColor(context: Context) =
        if (isDark(context)) 0xFFE9EDEF.toInt() else 0xFF111B21.toInt()

    private fun isDark(context: Context) =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    private fun render(panel: SummaryPanel, row: ViewGroup, message: VoiceMessages.Message) {
        val context = panel.context
        val activity = activityOf(context)
        val theme = if (activity != null) ThemeColor.of(activity, bridge, preferences) else defaultTextColor(context)
        val accent = MessageButtons.find(row)?.readable(theme) ?: theme
        val title = context.text("summary_title")
        when (val state = states[message.id] ?: State.Idle) {
            is State.Idle -> panel.show(context.text("summary_button"), null, accent, isError = false)
            is State.Working -> panel.show(state.label, null, accent, isError = false)
            is State.Writing -> panel.show(context.text("summary_writing"), state.text, accent, isError = false)
            is State.Done -> panel.show(
                title, state.text, accent, isError = false,
                note = state.details.takeIf { preferences.getBoolean(PREF_DETAILS, false) }
            )
            is State.Failed -> panel.show(state.label, null, accent, isError = true)
        }
    }

    private fun set(id: Long, state: State) {
        val old = states.put(id, state)
        for ((row, message) in rowsOf(id)) {
            val panel = row.findViewWithTag<SummaryPanel>(PANEL)
            // The words arrive quickly, and only the text changes
            if (panel != null && old is State.Writing && state is State.Writing) render(panel, row, message)
            else guard { update(row) }
        }
    }

    private fun choose(id: Long, shown: Shown) {
        choices[id] = shown
        saved?.setShown(id, shown.name)
        refresh(id)
    }

    private fun refresh(id: Long) = rowsOf(id).forEach { (row, _) -> guard { update(row) } }

    private fun rowsOf(id: Long) = rows.entries
        .filter { (row, message) -> message.id == id && row.isAttachedToWindow }
        .map { it.key to it.value }

    private fun onTranscribe(context: Context, message: VoiceMessages.Message) {
        if (message.transcript == null) {
            if (message.id !in transcriptions) transcribe(context, message, isForSummary = false)
        } else {
            choose(message.id, if (isTranscriptShown(message)) Shown.NOTHING else Shown.TRANSCRIPT)
        }
    }

    private fun onSummarize(context: Context, message: VoiceMessages.Message) {
        val transcription = transcriptions[message.id]
        val wasShown = shown(message.id) == Shown.SUMMARY
        choices[message.id] = Shown.SUMMARY
        when {
            // Only the transcript was asked for until now
            transcription != null && !transcription.isForSummary -> {
                transcriptions[message.id] = Transcription(message, context, isForSummary = true)
                    .also { it.file = transcription.file }
                refresh(message.id)
                preload(context)
            }

            states[message.id] is State.Done ->
                choose(message.id, if (wasShown) Shown.NOTHING else Shown.SUMMARY)

            // The transcript was chosen in the meantime
            hasSummary(message.id) && !wasShown -> refresh(message.id)
            states[message.id] is State.Working || states[message.id] is State.Writing -> {
                transcriptions.remove(message.id)
                requests.remove(message.id)?.let { client?.cancel(it) }
                writers.remove(message.id)?.stop()
                choices.remove(message.id)
                set(message.id, State.Idle)
            }

            message.transcript == null -> transcribe(context, message, isForSummary = true)
            else -> start(context, message, mayDownload = false)
        }
    }

    private fun transcribe(context: Context, message: VoiceMessages.Message, isForSummary: Boolean) {
        val transcription = Transcription(message, context, isForSummary)
        transcriptions[message.id] = transcription
        set(message.id, State.Working(context.text("summary_transcribing")))
        if (isForSummary) preload(context)
        thread(name = TAG, isDaemon = true) {
            val error = try {
                val file = messages.file(message)
                main.post { transcriptions[message.id]?.file = file }
                when {
                    file == null -> "summary_no_audio"
                    messages.transcribe(message) -> null
                    else -> "summary_transcription_failed"
                }
            } catch (e: Exception) {
                Log.e(TAG, "Cannot transcribe", e)
                "summary_transcription_failed"
            }
            main.post { if (error == null) waitForTranscript(message.id) else failTranscription(message.id, error) }
        }
    }

    private fun waitForTranscript(id: Long) {
        val transcription = transcriptions[id] ?: return
        guard {
            // WhatsApp can also put the transcript in a new object for the same message
            val sources = rows.values.filter { it.id == id }.map { it.source } + transcription.message.source
            val source = sources.firstOrNull { messages.transcriptOf(it) != null }
            if (source != null) {
                transcriptions.remove(id)
                set(id, State.Idle)
                if (transcription.isForSummary) {
                    val message = VoiceMessages.Message(id, messages.transcriptOf(source), source)
                    start(transcription.context, message, mayDownload = false)
                }
            } else if (SystemClock.elapsedRealtime() > transcription.deadline) {
                failTranscription(id)
            }
        }
        if (id in transcriptions) main.postDelayed({ waitForTranscript(id) }, TRANSCRIPT_CHECK_MS)
    }

    private fun failTranscription(id: Long) = failTranscription(id, "summary_transcription_failed")

    private fun failTranscription(id: Long, reason: String) {
        val transcription = transcriptions.remove(id) ?: return
        set(id, State.Failed(transcription.context.text(reason)))
    }

    private fun start(context: Context, message: VoiceMessages.Message, mayDownload: Boolean) {
        val model = selectedModel() ?: return
        val transcript = message.transcript ?: return
        val application = context.applicationContext
        val title = if (mayDownload) application.text("summary_download_title", model.name) else null

        set(message.id, State.Working(application.text("summary_preparing")))
        requests[message.id] = client(context).summarize(
            model, transcript, language(), title, SummaryProtocol.KIND_VOICE
        ) { what, data ->
            guard { onAnswer(context, message, model, what, data) }
        }
    }

    /** The model gets ready while the message is transcribed. */
    private fun preload(context: Context) = guard {
        selectedModel()?.let { client(context).preload(it, language()) }
    }

    private fun needsModel(message: VoiceMessages.Message) = states[message.id] == null && message.id !in seen

    /** Not at once, because WhatsApp and its chats must open quickly. */
    private fun loadAheadSoon() {
        main.removeCallbacks(loadAhead)
        main.postDelayed(loadAhead, LOAD_AHEAD_DELAY_MS)
    }

    private fun loadAheadIfNeeded() {
        val context = application ?: return
        val model = selectedModel() ?: return
        if (SummaryClient.memory?.load == ModelMemory.Load.ON_VOICE_MESSAGE) {
            // Until then, the message can have a summary. The rows are updated after that
            if (saved?.isLoaded != true) return
            val messages = rows.filter { (row, message) -> row.isShown && needsModel(message) }.values
            if (messages.isEmpty() || !client(context).loadAhead(model, language())) return
            seen += messages.map { it.id }
        } else {
            client(context).loadAhead(model, language())
        }
    }

    private fun client(context: Context) = client ?: SummaryClient.get(context, knownStringId).also { client = it }

    private fun language() = Resources.getSystem().configuration.locales[0].getDisplayLanguage(Locale.ENGLISH)

    private fun onAnswer(
        context: Context, message: VoiceMessages.Message, model: SummaryModel, what: Int, data: Bundle
    ) {
        val text = data.getString(SummaryProtocol.TEXT).orEmpty()
        if (what != SummaryProtocol.WRITING) writers.remove(message.id)?.stop()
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
            SummaryProtocol.WRITING ->
                writers.getOrPut(message.id) { Typewriter { set(message.id, State.Writing(it)) } }.write(text)

            SummaryProtocol.DONE -> {
                choices[message.id] = Shown.SUMMARY
                val details = details(context, model, data)
                message.transcript?.let {
                    saved?.save(
                        message.id, SavedSummaries.Saved(source(model, it), text, details, Shown.SUMMARY.name)
                    )
                }
                set(message.id, State.Done(text, details))
            }

            SummaryProtocol.FAILED -> {
                Log.w(TAG, "No summary: $text ${data.getString(SummaryProtocol.DETAIL)}")
                set(message.id, State.Failed(context.text(text)))
            }
        }
    }

    /** How the summary was written: "Gemma 4 E2B · CPU · 6.2 s (2.1 s to load)". */
    private fun details(context: Context, model: SummaryModel, data: Bundle): String {
        val processor = when {
            data.getBoolean(SummaryProtocol.HAS_DRAFTER) -> context.text("summary_details_drafter")
            data.getBoolean(SummaryProtocol.IS_ON_GPU) -> "GPU"
            model.usesGpu -> context.text("summary_details_no_gpu")
            else -> "CPU"
        }
        fun seconds(key: String) = String.format(Locale.getDefault(), "%.1f", data.getLong(key) / 1000f)
        val time = context.text(
            "summary_details_time", seconds(SummaryProtocol.TOTAL_MS), seconds(SummaryProtocol.LOADING_MS)
        )
        return "${model.name.removeSuffix(" (GPU)")} · $processor · $time"
    }

    private fun askToDownload(
        context: Context, message: VoiceMessages.Message, model: SummaryModel, isMemoryLow: Boolean
    ) {
        val activity = activityOf(context)?.takeIf { !it.isFinishing && !it.isDestroyed } ?: return
        val size = String.format(Locale.getDefault(), "%.1f", model.megabytes / 1000f)
        val question = activity.text("summary_download_question", model.name, size)
        val warning = if (isMemoryLow) "\n\n" + activity.text("summary_low_memory", model.minimumMemoryGb) else ""
        AlertDialog.Builder(
            activity,
            if (isDark(activity)) android.R.style.Theme_DeviceDefault_Dialog_Alert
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
        private const val PANEL = "VoiceSummaryPanel"
        const val BUTTONS = "VoiceSummaryButtons"
        private const val PREF_MODEL = "summary_model"
        private const val PREF_DETAILS = "summary_details"
        private const val MAX_SUMMARIES = 200
        private const val LOAD_AHEAD_DELAY_MS = 1500L

        // Only for the button below the transcript: less is read faster than it is summarized
        private const val MIN_LENGTH = 400

        private const val TRANSCRIPT_CHECK_MS = 400L

        // The failures of tinyasr are known at once, those of the other providers are not
        private const val TRANSCRIPTION_TIMEOUT_MS = 5 * 60_000L

        private fun activityOf(context: Context): Activity? =
            generateSequence(context) { (it as? ContextWrapper)?.baseContext }.firstNotNullOfOrNull { it as? Activity }

        /** Called when WhatsPosed starts in WhatsApp, like the one of RecordTranscriber. */
        @JvmStatic
        fun install(feature: Any, loader: ClassLoader, preferences: SharedPreferences, knownStringId: Int) {
            try {
                if (!preferences.getBoolean("audio_transcription", false)) return
                if (SummaryModel.find(preferences.getString(PREF_MODEL, null)) == null) return
                val bridge = WhatsPosedBridge(feature)
                SummaryClient.configure(preferences, bridge)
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
