package io.github.tiaxter.extension.whatsposed.unread

import android.app.Activity
import android.content.SharedPreferences
import android.content.res.Resources
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.tiaxter.extension.whatsposed.live.ThemeColor
import io.github.tiaxter.extension.whatsposed.live.WhatsPosedBridge
import io.github.tiaxter.extension.whatsposed.live.WindowColors
import io.github.tiaxter.extension.whatsposed.string
import io.github.tiaxter.extension.whatsposed.summary.SummaryClient
import io.github.tiaxter.extension.whatsposed.summary.SummaryModel
import io.github.tiaxter.extension.whatsposed.summary.SummaryPrompt
import io.github.tiaxter.extension.whatsposed.summary.SummaryProtocol
import java.util.Locale
import kotlin.concurrent.thread

/** Summarizes the unread messages of the chat that is selected in the list, without opening it. */
@Suppress("unused")
internal class UnreadSummary private constructor(
    private val activity: Activity,
    private val chat: String,
    private val contacts: Contacts,
    private val messages: UnreadMessages,
    private val model: SummaryModel,
    private val knownStringId: Int,
    private val accent: (Activity) -> Int
) {
    private val main = Handler(Looper.getMainLooper())
    private val client = SummaryClient.get(activity, knownStringId)
    private val language = Resources.getSystem().configuration.locales[0].getDisplayLanguage(Locale.ENGLISH)

    // Everything below is used on the main thread
    private var dialog: UnreadDialog? = null
    private var isClosed = false
    private var request: Long? = null
    private var mayDownload = false

    private fun start() = thread(name = TAG, isDaemon = true) {
        try {
            val found = messages.find(chat)
            val name = contacts.name(chat)
            val conversation = Conversation(found?.let(messages::load).orEmpty(), name, contacts::name)
            main.post { guard { open(name, conversation) } }
        } catch (e: Exception) {
            Log.e(TAG, "Cannot read the messages", e)
        }
    }

    private fun open(name: String?, conversation: Conversation) {
        if (activity.isFinishing || activity.isDestroyed) return
        val dialog = UnreadDialog(
            activity, WindowColors.overList(activity, accent(activity)), name ?: text("summary_title")
        ) {
            isClosed = true
            request?.let(client::cancel)
        }
        this.dialog = dialog
        dialog.setNote(
            listOfNotNull(
                when (val count = conversation.texts) {
                    0 -> null
                    1 -> text("unread_read_one")
                    else -> text("unread_read", count)
                },
                conversation.voices.takeIf { it > 0 }?.let { text("unread_voices", it) },
                conversation.others.takeIf { it > 0 }?.let { text("unread_others", it) }
            ).joinToString("\n")
        )
        if (conversation.texts == 0) dialog.showMessage(text("unread_nothing"))
        // One message alone is the news, even if it is a joke
        else if (model.findsJokes && conversation.texts in 2..MAX_TEXTS) findJokes(conversation)
        else summarize(Conversation.split(conversation.lines()), SummaryProtocol.KIND_CHAT)
    }

    /** What is left is then summarized. If that is nothing, the summary only says what they joke about. */
    private fun findJokes(
        conversation: Conversation, parts: List<String> = Conversation.split(conversation.numbered()),
        done: Int = 0, jokes: Set<Int> = emptySet()
    ) {
        if (done == parts.size) {
            val isSerious = conversation.isSerious(jokes)
            val lines = conversation.lines(if (isSerious) jokes else emptySet())
            summarize(Conversation.split(lines), if (isSerious) SummaryProtocol.KIND_CHAT else SummaryProtocol.KIND_FUN)
            return
        }
        ask(parts[done], SummaryProtocol.KIND_JOKES, progress(done, parts), { findJokes(conversation, parts, done, jokes) }) {
            findJokes(conversation, parts, done + 1, jokes + SummaryPrompt.jokes(it))
        }
    }

    private fun progress(done: Int, parts: List<String>) =
        if (parts.size > 1) text("unread_part", done + 1, parts.size) else null

    /** One part at a time. If there are more, their summaries are then summarized in the same way. */
    private fun summarize(parts: List<String>, kind: Int, done: List<String> = emptyList()) {
        if (done.size == parts.size) {
            if (done.size == 1) dialog?.showResult(done.single())
            else summarize(Conversation.split(done.flatMap { it.lines() }), SummaryProtocol.KIND_PARTS)
            return
        }
        val part = parts[done.size]
        val namesTopics = kind == SummaryProtocol.KIND_CHAT && model.namesTopics && SummaryPrompt.isLong(part)
        ask(part, if (namesTopics) SummaryProtocol.KIND_TOPICS else kind, progress(done.size, parts), { summarize(parts, kind, done) }) {
            summarize(parts, kind, done + it)
        }
    }

    private fun ask(messages: String, kind: Int, progress: String?, retry: () -> Unit, onDone: (String) -> Unit) {
        fun show(status: String, percent: Int? = null, written: String = "") =
            dialog?.showProgress(listOfNotNull(progress, status).joinToString(" · "), percent, written)

        show(text("summary_preparing"))
        val title = if (mayDownload) text("summary_download_title", model.name) else null
        request = client.summarize(model, messages, language, title, kind) { what, data ->
            if (isClosed) return@summarize
            guard {
                // These are only numbers
                if (what == SummaryProtocol.WRITING && kind == SummaryProtocol.KIND_JOKES) show(text("unread_reading"))
                else onAnswer(what, data, ::show, retry, onDone)
            }
        }
    }

    private fun onAnswer(
        what: Int, data: Bundle, show: (status: String, percent: Int?, written: String) -> Unit,
        retry: () -> Unit, onDone: (String) -> Unit
    ) {
        val text = data.getString(SummaryProtocol.TEXT).orEmpty()
        when (what) {
            SummaryProtocol.NEEDS_DOWNLOAD -> {
                val size = String.format(Locale.getDefault(), "%.1f", model.megabytes / 1000f)
                val warning = if (data.getBoolean(SummaryProtocol.LOW_MEMORY)) {
                    "\n\n" + text("summary_low_memory", model.minimumMemoryGb)
                } else ""
                dialog?.showMessage(
                    text("summary_download_question", model.name, size) + warning,
                    text("summary_download") to {
                        mayDownload = true
                        retry()
                    }
                )
            }

            SummaryProtocol.DOWNLOADING -> {
                val percent = data.getInt(SummaryProtocol.PERCENT)
                if (percent < 0) show(text("summary_waiting_wifi"), null, "")
                else show(text("summary_downloading", model.name, percent), percent, "")
            }

            SummaryProtocol.PREPARING -> show(text("summary_preparing"), null, "")
            SummaryProtocol.WRITING -> show(text("unread_writing"), null, "$text…")
            SummaryProtocol.DONE -> onDone(text)
            SummaryProtocol.FAILED -> {
                Log.w(TAG, "No summary: $text ${data.getString(SummaryProtocol.DETAIL)}")
                dialog?.showMessage(text(text), text("unread_retry") to retry)
            }
        }
    }

    private fun text(name: String, vararg arguments: Any) =
        activity.string(knownStringId, name, *arguments).orEmpty()

    companion object {
        private const val TAG = "UnreadSummary"

        /** With more, finding the jokes takes too long. */
        private const val MAX_TEXTS = 100

        /** An error here must not reach WhatsApp. */
        private fun guard(action: () -> Unit) {
            try {
                action()
            } catch (e: Throwable) {
                Log.e(TAG, "Unread summary failed", e)
            }
        }

        /** Called when WhatsPosed starts in WhatsApp, like the one of VoiceSummary. */
        @JvmStatic
        fun install(feature: Any, loader: ClassLoader, preferences: SharedPreferences, knownStringId: Int) {
            try {
                val model = SummaryModel.active(preferences)
                if (model == null) {
                    Log.i(TAG, "The summaries are turned off, or have no model")
                    return
                }
                val bridge = WhatsPosedBridge(feature)
                SummaryClient.configure(preferences, bridge)
                val contacts = Contacts(feature)
                // The context is only known with the first activity
                var messages: UnreadMessages? = null
                val accent = { activity: Activity -> ThemeColor.of(activity, bridge, preferences) }
                ChatMenu(
                    bridge,
                    title = { activity ->
                        activity.string(knownStringId, "unread_summarize") ?: "Summarize unread messages"
                    },
                    isOffered = { activity, chat ->
                        val reader = messages ?: UnreadMessages(activity.applicationContext).also { messages = it }
                        reader.find(chat) != null
                    },
                    onClick = { activity, chat ->
                        messages?.let {
                            UnreadSummary(activity, chat, contacts, it, model, knownStringId, accent).start()
                        }
                    }
                ).observe()
            } catch (e: Throwable) {
                // The rest of WhatsPosed must work anyway
                Log.e(TAG, "Summaries of unread messages are not available", e)
            }
        }
    }
}
