package io.github.tiaxter.extension.whatsposed.replay

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.media.MediaMetadataRetriever
import android.os.Handler
import android.os.Looper
import android.text.Spanned
import android.text.style.ClickableSpan
import android.util.Log
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import io.github.tiaxter.extension.whatsposed.live.ThemeColor
import io.github.tiaxter.extension.whatsposed.live.WhatsPosedBridge
import io.github.tiaxter.extension.whatsposed.string
import io.github.tiaxter.extension.whatsposed.summary.VoiceMessages
import java.util.WeakHashMap
import kotlin.concurrent.thread

/** Plays a voice message from the sentence of its transcript that is tapped. */
@Suppress("unused")
internal class VoiceReplay private constructor(
    private val bridge: WhatsPosedBridge,
    private val messages: VoiceMessages,
    private val preferences: SharedPreferences,
    private val knownStringId: Int
) {
    private val main = Handler(Looper.getMainLooper())

    // Everything below is used on the main thread
    private val listeners = WeakHashMap<TextView, Listener>()
    private var isLoading = false

    /** Of the sentence that is played, in any message. */
    private var playing: SentenceHighlight? = null

    private fun observe() = ChangedRows(messages) { guard { update(it) } }.observe()

    private fun update(row: ViewGroup) {
        val message = messages.of(row)
        // Rows are used again for other messages
        listeners.values.filter { it.row === row }.forEach { it.onMessage(message?.id) }
        val transcript = message?.transcript ?: return
        if (!isLoading) {
            isLoading = true
            SavedWordTimes.load(row.context.applicationContext)
        }
        val view = VoiceMessages.findTranscript(row, transcript) ?: return
        // WhatsApp can put the same view in another row
        if (listeners[view]?.row !== row) listeners[view] = Listener(row, view)
        view.setOnTouchListener(listeners[view])
    }

    /** What the touch of [view] does is only decided when it starts, because the message in the row changes. */
    private inner class Listener(val row: ViewGroup, private val view: TextView) : View.OnTouchListener {

        private var message: VoiceMessages.Message? = null
        private var pressed: WordTimes.Sentence? = null
        private var highlight: SentenceHighlight? = null
        private var playingHere: SentenceHighlight? = null
        private var highlightedId: Long? = null

        /** The view takes the touch by itself, with its own taps. */
        private var isOwn = false

        private val detector = GestureDetector(view.context, object : GestureDetector.SimpleOnGestureListener() {
            // A little after the start, so that it does not blink when the chat is scrolled
            override fun onShowPress(event: MotionEvent) = guard { press(event) }

            override fun onSingleTapUp(event: MotionEvent): Boolean {
                guard { onTap(event) }
                return true
            }

            // The row does not get the touches that the text takes
            override fun onLongPress(event: MotionEvent) {
                release()
                if (!isOwn) parents().any { it.performLongClick() }
            }
        }, main)

        override fun onTouch(touched: View, event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                message = null
                pressed = null
                guard { message = messages.of(row)?.takeIf { hasTimes(it) && !isLink(event) } }
                isOwn = view.isClickable || view.isLongClickable
            }
            if (message == null) return false
            detector.onTouchEvent(event)
            val action = event.actionMasked
            // After a tap it is already released
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) release()
            return !isOwn
        }

        private fun hasTimes(message: VoiceMessages.Message) =
            message.transcript?.let { SavedWordTimes.find(it) } != null

        private fun isLink(event: MotionEvent): Boolean {
            val text = view.text as? Spanned ?: return false
            val offset = view.getOffsetForPosition(event.x, event.y)
            return text.getSpans(offset, offset, ClickableSpan::class.java).isNotEmpty()
        }

        /** Lights up the sentence under the finger. It is the one that a tap plays, even if the finger moves a little. */
        private fun press(event: MotionEvent) {
            val message = message ?: return
            val transcript = message.transcript ?: return
            if (isSelecting()) return
            val index = indexIn(transcript, view.text, view.getOffsetForPosition(event.x, event.y)) ?: return
            pressed = SavedWordTimes.find(transcript)?.sentenceAt(transcript, index) ?: return
            pressed?.let { highlight(transcript, it.text, message.id) }
        }

        private fun release() {
            pressed = null
            highlight?.release()
            highlight = null
        }

        private fun onTap(event: MotionEvent) {
            val message = message ?: return
            if (isSelecting()) {
                if (!isOwn) parents().any { it.performClick() }
                return
            }
            if (pressed == null) press(event)
            val sentence = pressed ?: return
            val highlight = highlight ?: return
            // It stays until the sentence ends, and not until the finger is lifted
            pressed = null
            this.highlight = null
            playing?.release()
            playing = highlight
            playingHere = highlight
            play(row, message, sentence, highlight)
        }

        private fun highlight(transcript: String, sentence: IntRange, id: Long) {
            val activity = activityOf(view.context) ?: return
            // What is shown can have other spaces, and quotes around it
            val first = firstIndex(view.text)
            val skipped = WordTimes.place(transcript, firstIndex(transcript))
            fun shown(index: Int) =
                first + WordTimes.indexOf(view.text.drop(first), WordTimes.place(transcript, index) - skipped)
            highlight?.remove()
            highlightedId = id
            highlight = SentenceHighlight(
                view, shown(sentence.first), shown(sentence.last) + 1, ThemeColor.of(activity, bridge, preferences)
            ).also { it.show() }
        }

        /** Called when the row is filled again, maybe with another message. */
        fun onMessage(id: Long?) {
            if (id == highlightedId) return
            highlight?.remove()
            playingHere?.remove()
            highlight = null
            playingHere = null
            highlightedId = null
        }

        private fun parents() = generateSequence(view.parent as? View) { if (it === row) null else it.parent as? View }

        /** If messages are being selected, a tap selects this one too. */
        private fun isSelecting(): Boolean {
            val activity = activityOf(view.context) ?: return false
            val id = view.resources.getIdentifier(ACTION_MODE, "id", view.context.packageName)
            return id != 0 && activity.findViewById<View>(id)?.isShown == true
        }
    }

    /** Plays [sentence] while [highlight] is on, and turns it off at the end. */
    private fun play(
        row: ViewGroup, message: VoiceMessages.Message, sentence: WordTimes.Sentence, highlight: SentenceHighlight
    ) {
        val context = row.context.applicationContext
        thread(name = TAG, isDaemon = true) {
            val duration = try {
                messages.file(message)?.path?.let(::durationOf)
            } catch (e: Exception) {
                Log.w(TAG, "Cannot tell how long a message is", e)
                null
            }
            main.post {
                guard {
                    fun isWanted() =
                        !highlight.isReleased && row.isAttachedToWindow && messages.of(row)?.id == message.id
                    if (!isWanted()) return@guard highlight.release()
                    val player = VoicePlayer.find(row)
                    if (player == null || duration == null) {
                        Log.w(TAG, "Cannot play: player ${player != null}, duration $duration")
                        context.string(knownStringId, "transcript_replay_failed")
                            ?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                        highlight.release()
                    } else {
                        player.play(sentence, duration, ::isWanted, highlight::release)
                    }
                }
            }
        }
    }

    private fun durationOf(path: String): Int? {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(path)
            return retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toIntOrNull()?.takeIf { it > 0 }
        } finally {
            retriever.release()
        }
    }

    private inline fun guard(action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            // An error must not close WhatsApp
            Log.e(TAG, "Replay failed", e)
        }
    }

    companion object {
        private const val TAG = "VoiceReplay"
        private const val PREFERENCE = "transcript_replay"

        // Name of WhatsApp: the bar at the top with the number of selected messages
        private const val ACTION_MODE = "action_mode_bar"

        /**
         * The place in [transcript] of the character at [offset] of what is [shown], that can have other spaces and
         * quotes around it. Returns null after the end, where the name of the model is.
         */
        fun indexIn(transcript: String, shown: CharSequence, offset: Int): Int? {
            val start = firstIndex(shown)
            val skipped = firstIndex(transcript)
            var left = if (offset <= start) 0 else WordTimes.place(shown.subSequence(start, offset), offset - start)
            for (i in skipped until transcript.length) {
                if (transcript[i].isWhitespace()) continue
                if (left-- == 0) return i
            }
            return null
        }

        /** Without the spaces and the quotes at the beginning. */
        private fun firstIndex(text: CharSequence) =
            text.indexOfFirst { !it.isWhitespace() && it != '"' && it != '“' }.coerceAtLeast(0)

        private fun activityOf(context: Context): Activity? =
            generateSequence(context) { (it as? ContextWrapper)?.baseContext }.firstNotNullOfOrNull { it as? Activity }

        /** Called when WhatsPosed starts in WhatsApp, like the one of RecordTranscriber. */
        @JvmStatic
        fun install(feature: Any, loader: ClassLoader, preferences: SharedPreferences, knownStringId: Int) {
            try {
                if (!preferences.getBoolean("audio_transcription", false)) return
                if (!preferences.getBoolean(PREFERENCE, true)) return
                val bridge = WhatsPosedBridge(feature)
                VoiceReplay(bridge, VoiceMessages(bridge, feature, loader), preferences, knownStringId).observe()
            } catch (e: Throwable) {
                // The rest of WhatsPosed must work anyway
                Log.e(TAG, "Replay is not available", e)
            }
        }
    }
}
