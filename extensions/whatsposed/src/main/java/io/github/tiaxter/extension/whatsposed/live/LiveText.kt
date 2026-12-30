package io.github.tiaxter.extension.whatsposed.live

import org.json.JSONArray

/** The text of a live tinyasr session, put together from its events (see tinyasr.h). */
internal class LiveText {

    private val committed = StringBuilder()
    private var partial = JSONArray()
    private var tail = JSONArray()

    /** Returns whether the text changed. */
    fun apply(events: JSONArray): Boolean {
        val before = toString()
        for (i in 0 until events.length()) {
            val event = events.getJSONObject(i)
            when (event.getString("type")) {
                "commit" -> {
                    committed.appendWords(event.getJSONArray("words"))
                    // Now final, or listed again by the next "partial"
                    clearPartial()
                }

                "replace" -> {
                    committed.setLength(0)
                    committed.appendWords(event.getJSONArray("words"))
                    clearPartial()
                }

                "partial" -> {
                    partial = event.optJSONArray("open") ?: JSONArray()
                    tail = event.optJSONArray("tail") ?: JSONArray()
                }
            }
        }
        return toString() != before
    }

    private fun clearPartial() {
        partial = JSONArray()
        tail = JSONArray()
    }

    override fun toString(): String =
        StringBuilder(committed).appendWords(partial).appendWords(tail).toString()

    private fun StringBuilder.appendWords(words: JSONArray): StringBuilder {
        for (i in 0 until words.length()) {
            val word = words.getJSONObject(i)
            // "join": written without a space before, as in Chinese
            if (isNotEmpty() && !word.optBoolean("join")) append(' ')
            append(word.getString("text"))
        }
        return this
    }
}
