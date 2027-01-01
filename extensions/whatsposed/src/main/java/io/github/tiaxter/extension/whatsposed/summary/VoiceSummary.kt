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
import io.github.tiaxter.extension.whatsposed.contextOf
import io.github.tiaxter.extension.whatsposed.live.Icon
import io.github.tiaxter.extension.whatsposed.live.ThemeColor
import io.github.tiaxter.extension.whatsposed.live.WhatsPosedBridge
import io.github.tiaxter.extension.whatsposed.string
import java.io.File
import java.util.Locale
import java.util.WeakHashMap
import kotlin.concurrent.thread

/**
 * Adds buttons to the voice messages to transcribe and to summarize them, and shows the transcript or the summary in a
 * panel, instead of the transcript of WhatsApp.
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
    private class Transcription(
        val message: VoiceMessages.Message, val context: Context, val isForSummary: Boolean,
        val isAutomatic: Boolean = false
    ) {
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

    /** The messages where the time needs the line of the notes, even when nothing else is shown below the player. */
    private val crowded = HashSet<Long>()
    private var client: SummaryClient? = null
    private var saved: SavedSummaries? = null
    private var application: Context? = null
    private var isLayoutReported = false

    /** Messages that the model was already loaded for. */
    private val seen = HashSet<Long>()
    private val loadAhead = Runnable { guard { loadAheadIfNeeded() } }

    /** How many times a message was summarized again, and what it showed before. */
    private val attempts = HashMap<Long, Int>()
    private val previous = HashMap<Long, State.Done>()

    // Those that are summarized without being asked
    private val automatic = LongMessages.minutes(preferences)
    private var longMessages: LongMessages? = null
    private val checked = HashSet<Long>()
    private val summarizeNext = Runnable { guard { summarizeNextLong() } }

    private fun observe() {
        if (SummaryClient.memory?.load != ModelMemory.Load.ON_REQUEST || automatic != null) {
            SummaryClient.screen?.onChange { activity ->
                seen.clear()
                checked.clear()
                main.removeCallbacks(loadAhead)
                main.removeCallbacks(summarizeNext)
                // WhatsApp also starts without being seen, to receive messages
                if (SummaryClient.screen?.isOn == true) {
                    application = activity.applicationContext
                    loadAheadSoon()
                    summarizeNextSoon()
                }
            }
        }
        // Before WhatsApp fills a row again, it gets back its views as they were
        messages.observe(onReuse = { row -> guard { showOriginal(row) } }) { rows ->
            // WhatsApp fills many rows at once, and only then puts them in the list
            if (changed.isEmpty()) {
                main.post(::updateRows)
                // The original transcript must not be seen for a moment while the chat is scrolled
                rows.beforeDraw { guard(::updateRows) }
            }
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
        if (message == null) {
            showOriginal(row)
            rows.remove(row)
            listOf(PANEL, VoiceMessages.TRANSCRIPT_PANEL).forEach { removePanel(row, it) }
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
        val original = message.transcript?.let { VoiceMessages.findOriginal(row, it, isVisible(row)) }
        val hasPanel = updateTranscript(row, message, original.takeIf { isTranscriptShown && buttons != null })
        updatePanel(row, message, buttons, original)
        if (SummaryClient.memory?.load == ModelMemory.Load.ON_VOICE_MESSAGE && needsModel(message)) loadAheadSoon()
        if (states[message.id] == null && message.id !in checked) summarizeNextSoon()
        if (message.transcript == null) {
            // The button does the same, and the panel says the same. It stays if WhatsApp transcribes by itself
            val request = if (messages.canTranscribe) buttons?.below()?.let { (bubble, index) ->
                VoiceMessages.findRequest(bubble, index, all = isPanelShown(message.id))
            } else null
            hide(row, request.orEmpty().associateWith<View, Boolean> { true })
        } else if (original != null && (hasPanel || !isTranscriptShown)) {
            val isEmpty = !hasPanel && !isPanelShown(message.id)
            // The time can be next to them
            val keepsSpace = !isEmpty || message.id in crowded
            val notes = VoiceMessages.findNotes(row, original, isVisible(row))
            hide(row, notes.associateWith<View, Boolean> { keepsSpace } + (transcriptBlock(original, row) to false))
            if (notes.isNotEmpty() && !keepsSpace) row.beforeDraw { guard { checkTime(row, message.id) } }
        } else {
            showOriginal(row)
        }
    }

    /** Puts back the line of the notes of message [id], if the time now covers something. */
    private fun checkTime(row: ViewGroup, id: Long) {
        if (rows[row]?.id != id || shown(id) != Shown.NOTHING || row.isLayoutRequested) return
        if (MessageButtons.find(row)?.isTimeClear() == false && crowded.add(id)) update(row)
    }

    /** What WhatsApp shows in [row], even if it is hidden here. */
    private fun isVisible(row: ViewGroup): (View) -> Boolean {
        val views = hidden[row].orEmpty().map { it.view }
        return { it.visibility == View.VISIBLE || it in views }
    }

    /** Hides only [views] in [row], and keeps the space of those with true. What does not change is not laid out again. */
    private fun hide(row: ViewGroup, views: Map<View, Boolean>) {
        val (same, others) = hidden[row].orEmpty().partition { views[it.view] == it.keepsSpace }
        others.forEach { it.show() }
        val old = same.map { it.view }
        hidden[row] = same + views.filterKeys { it !in old }.map { (view, keepsSpace) -> HiddenView(view, keepsSpace) }
    }

    private fun showOriginal(row: ViewGroup) {
        hidden.remove(row)?.forEach { it.show() }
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
        listOf(model.id, instructions(model), transcript)
            // Not for the normal one, to keep the summaries that were saved before there was a choice
            .let { if (SummaryClient.length == SummaryPrompt.Length.NORMAL) it else it + SummaryClient.length.value }
            .hashCode()

    private fun instructions(model: SummaryModel) =
        SummaryPrompt.instructions(SummaryProtocol.KIND_VOICE, language(), !model.copiesExample)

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
            if (parent === row || MessageButtons.isMessage(parent) || hasPanels(parent)) {
                return block
            }
            block = parent
        }
    }

    private fun hasPanels(view: View) =
        listOf(PANEL, VoiceMessages.TRANSCRIPT_PANEL).any { view.findViewWithTag<View>(it) != null }

    private fun removePanel(row: ViewGroup, tag: String) {
        row.findViewWithTag<View>(tag)?.let { (it.parent as ViewGroup).removeView(it) }
    }

    /**
     * Shows the whole transcript in a panel like the one of the summary, in the place of [original], or removes it if that
     * is null. Returns false if there is no panel.
     */
    private fun updateTranscript(row: ViewGroup, message: VoiceMessages.Message, original: TextView?): Boolean {
        val place = original?.let { position(it, row) ?: MessageButtons.find(row)?.below() }
        if (place == null) {
            removePanel(row, VoiceMessages.TRANSCRIPT_PANEL)
            return false
        }
        val (parent, index) = place
        val old = row.findViewWithTag<SummaryPanel>(VoiceMessages.TRANSCRIPT_PANEL)
        // Taps and long presses on it reach the row, as those on the text of WhatsApp
        val panel = old ?: SummaryPanel(row.context, original.currentTextColor, Icon.transcript()).apply {
            tag = VoiceMessages.TRANSCRIPT_PANEL
            parent.addView(this, index)
        }
        val before = if (old == null) null else panel.body.text.toString()
        val context = row.context
        panel.show(
            context.text("summary_transcript"), message.transcript, accent(row), isError = false,
            note = messages.modelOf(message.source)
        )
        if (before != message.transcript) VoiceMessages.onPanelChanged(row)
        return true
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
    private fun updatePanel(
        row: ViewGroup, message: VoiceMessages.Message, buttons: MessageButtons?, transcript: TextView?
    ) {
        // Rows are used again for other messages
        val old = row.findViewWithTag<SummaryPanel>(PANEL)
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
        row.findViewWithTag<View>(VoiceMessages.TRANSCRIPT_PANEL)?.let { positionAfter(it, row) }
        // Outside what is hidden with the transcript, if possible
            ?: positionAfter(transcriptBlock(transcript, row), row) ?: positionAfter(transcript, row)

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
            onAgain(context.text("summary_again")) { guard { messages.of(row)?.let { onAgain(context, it) } } }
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

    private fun accent(row: ViewGroup): Int {
        val activity = activityOf(row.context)
        val theme = if (activity != null) ThemeColor.of(activity, bridge, preferences) else defaultTextColor(row.context)
        return MessageButtons.find(row)?.readable(theme) ?: theme
    }

    private fun render(panel: SummaryPanel, row: ViewGroup, message: VoiceMessages.Message) {
        val context = panel.context
        val accent = accent(row)
        val title = context.text("summary_title")
        when (val state = states[message.id] ?: State.Idle) {
            is State.Idle -> panel.show(context.text("summary_button"), null, accent, isError = false)
            is State.Working -> panel.show(state.label, null, accent, isError = false)
            is State.Writing -> panel.show(context.text("summary_writing"), state.text, accent, isError = false)
            is State.Done -> panel.show(
                title, state.text, accent, isError = false,
                note = state.details.takeIf { preferences.getBoolean(PREF_DETAILS, false) }, isDone = true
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
                val old = previous.remove(message.id)
                if (old == null) choices.remove(message.id)
                set(message.id, old ?: State.Idle)
            }

            message.transcript == null -> transcribe(context, message, isForSummary = true)
            else -> start(context, message, mayDownload = false)
        }
    }

    /** Writes another summary, if the one that is shown is not good. */
    private fun onAgain(context: Context, message: VoiceMessages.Message) {
        val old = states[message.id] as? State.Done ?: return
        if (message.transcript == null) return
        previous[message.id] = old
        attempts[message.id] = (attempts[message.id] ?: 0) + 1
        start(context, message, mayDownload = false)
    }

    /** Not at once, for the same reason as [loadAheadSoon]. */
    private fun summarizeNextSoon() {
        if (automatic == null) return
        main.removeCallbacks(summarizeNext)
        main.postDelayed(summarizeNext, LOAD_AHEAD_DELAY_MS)
    }

    /** One at a time, among the messages on the screen and from the last one. */
    private fun summarizeNextLong() {
        val context = application ?: return
        val isBusy = states.snapshot().values.any { it is State.Working || it is State.Writing }
        if (isBusy || saved?.isLoaded != true || !client(context).mayWorkAhead()) return
        val message = rows.entries
            .filter { (row, message) -> row.isShown && states[message.id] == null && message.id !in checked }
            .maxByOrNull { it.value.id }?.value ?: return
        checked += message.id
        val long = longMessages ?: LongMessages(context, automatic ?: return).also { longMessages = it }
        thread(name = TAG, isDaemon = true) {
            val isWanted = try {
                long.contains(message.id) && messages.file(message) != null
            } catch (e: Exception) {
                Log.w(TAG, "Cannot tell how long a message is", e)
                false
            }
            main.post {
                guard {
                    if (!isWanted || states[message.id] != null) summarizeNextLong()
                    else if (message.transcript == null) transcribe(context, message, true, isAutomatic = true)
                    else start(context, message, mayDownload = false, isAutomatic = true)
                }
            }
        }
    }

    /** What was not asked for fails without a word. */
    private fun forget(id: Long) {
        states.remove(id)
        refresh(id)
    }

    private fun transcribe(
        context: Context, message: VoiceMessages.Message, isForSummary: Boolean, isAutomatic: Boolean = false
    ) {
        val transcription = Transcription(message, context, isForSummary, isAutomatic)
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
                    start(transcription.context, message, mayDownload = false, transcription.isAutomatic)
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
        summarizeNextSoon()
        if (transcription.isAutomatic) return forget(id)
        set(id, State.Failed(transcription.context.text(reason)))
    }

    private fun start(
        context: Context, message: VoiceMessages.Message, mayDownload: Boolean, isAutomatic: Boolean = false
    ) {
        val model = selectedModel() ?: return
        val transcript = message.transcript ?: return
        val application = context.applicationContext
        val title = if (mayDownload) application.text("summary_download_title", model.name) else null

        set(message.id, State.Working(application.text("summary_preparing")))
        requests[message.id] = client(context).summarize(
            model, transcript, language(), title, SummaryProtocol.KIND_VOICE, attempts[message.id] ?: 0, isAutomatic
        ) { what, data ->
            guard {
                val isRefused = what == SummaryProtocol.NEEDS_DOWNLOAD || what == SummaryProtocol.FAILED
                if (isAutomatic && isRefused) {
                    writers.remove(message.id)?.stop()
                    forget(message.id)
                } else {
                    onAnswer(context, message, model, what, data)
                }
                if (isRefused || what == SummaryProtocol.DONE) summarizeNextSoon()
            }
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
                previous.remove(message.id)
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

    private fun selectedModel() = SummaryModel.active(preferences)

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
                if (SummaryModel.active(preferences) == null) return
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
                    val application = contextOf(preference).applicationContext
                    val preferences = application.getSharedPreferences(
                        "${application.packageName}_preferences", Context.MODE_PRIVATE
                    )
                    ModelFiles(application).removeAllExcept(SummaryModel.chosen(preferences))
                } catch (e: Exception) {
                    Log.w(TAG, "Cannot remove the unused models", e)
                }
            }, TAG).start()
        }
    }
}
