package io.github.tiaxter.extension.whatsposed.replay

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.text.Spannable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.util.Log
import android.view.ViewGroup
import android.widget.TextView
import io.github.tiaxter.extension.whatsposed.live.WhatsPosedBridge
import io.github.tiaxter.extension.whatsposed.summary.VoiceMessages
import java.util.Collections
import java.util.WeakHashMap

/** Highlights the words of a transcript that the provider was not sure of. They do nothing when they are tapped. */
@Suppress("unused")
internal class UncertainWords private constructor(private val messages: VoiceMessages) {

    private val main = Handler(Looper.getMainLooper())

    // Everything below is used on the main thread
    private var isLoaded = false

    /** The rows that were filled before the words could be read. Null once they are being read. */
    private var waiting: MutableSet<ViewGroup>? = null

    private fun observe() = ChangedRows(messages) { guard { update(it) } }.observe()

    private fun update(row: ViewGroup) {
        val transcript = messages.of(row)?.transcript ?: return
        if (!isLoaded) {
            waiting?.let { it += row } ?: load(row)
            return
        }
        val view = VoiceMessages.findTranscript(row, transcript) ?: return
        highlight(view, SavedWordTimes.find(transcript)?.uncertain.orEmpty(), transcript)
    }

    private fun load(row: ViewGroup) {
        waiting = Collections.newSetFromMap(WeakHashMap<ViewGroup, Boolean>()).apply { add(row) }
        SavedWordTimes.load(row.context.applicationContext) {
            main.post {
                isLoaded = true
                waiting?.toList()?.forEach { guard { update(it) } }
                waiting = null
            }
        }
    }

    private fun highlight(view: TextView, words: List<IntRange>, transcript: String) {
        val text = view.text
        // WhatsApp can show a message again without changing its text
        (text as? Spannable)?.let { old -> old.getSpans(0, old.length, Highlight::class.java).forEach(old::removeSpan) }
        val ranges = rangesIn(text, transcript, words)
        if (ranges.isEmpty()) return
        val target = text as? Spannable ?: SpannableString(text)
        for (range in ranges) {
            target.setSpan(Highlight(), range.first, range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (target !== text) view.setText(target, TextView.BufferType.SPANNABLE)
    }

    private inline fun guard(action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            // An error must not close WhatsApp
            Log.e(TAG, "Highlighting failed", e)
        }
    }

    private class Highlight : BackgroundColorSpan(COLOR)

    companion object {
        private const val TAG = "UncertainWords"
        private const val PREFERENCE = "transcript_uncertain"

        /** Amber, that lets the text be read on the light and dark bubbles of WhatsApp. */
        private const val COLOR = 0x66FFB300

        private fun isIgnored(char: Char) = char.isWhitespace() || char == '"' || char == '“'

        /**
         * Where the characters of [transcript] at [places] are in what is [shown], that can have other spaces and quotes
         * around it or only the beginning. Without the punctuation around the words, and with those in a row together.
         */
        fun rangesIn(shown: CharSequence, transcript: String, places: List<IntRange>): List<IntRange> {
            if (places.isEmpty()) return emptyList()
            // Where each character of the transcript is shown, without its spaces
            val indexes = ArrayList<Int>()
            var index = shown.indexOfFirst { !isIgnored(it) }
            if (index < 0) return emptyList()
            var isStart = true
            for (char in transcript) {
                if (char.isWhitespace()) continue
                if (isStart && isIgnored(char)) {
                    indexes += -1
                    continue
                }
                isStart = false
                while (index < shown.length && shown[index].isWhitespace()) index++
                // Shortened, or not the same text
                if (index >= shown.length || shown[index] != char) break
                indexes += index++
            }
            val ranges = ArrayList<IntRange>()
            for (place in places) {
                val word = place.mapNotNull(indexes::getOrNull).filter { it >= 0 }
                val first = word.firstOrNull { shown[it].isLetterOrDigit() } ?: continue
                val last = word.last { shown[it].isLetterOrDigit() }
                val previous = ranges.lastOrNull()
                if (previous != null && (previous.last + 1 until first).all { shown[it] == ' ' }) {
                    ranges[ranges.lastIndex] = previous.first..last
                } else {
                    ranges += first..last
                }
            }
            return ranges
        }

        /** Called when WhatsPosed starts in WhatsApp, like the one of RecordTranscriber. */
        @JvmStatic
        fun install(feature: Any, loader: ClassLoader, preferences: SharedPreferences, knownStringId: Int) {
            try {
                if (!preferences.getBoolean("audio_transcription", false)) return
                if (!preferences.getBoolean(PREFERENCE, true)) return
                UncertainWords(VoiceMessages(WhatsPosedBridge(feature), feature, loader)).observe()
            } catch (e: Throwable) {
                // The rest of WhatsPosed must work anyway
                Log.e(TAG, "Uncertain words are not available", e)
            }
        }
    }
}
