package io.github.tiaxter.extension.whatsposed.replay

import org.json.JSONObject

/**
 * When each word of a transcript is said, and which ones are [uncertain]. The place of a word is how many characters
 * come before it without the spaces, because WhatsApp can show the same text with other spaces.
 */
internal class WordTimes(
    private val places: IntArray,
    private val milliseconds: IntArray,
    /** How many characters the words that are uncertain have, and 0 for the others. */
    private val uncertainLengths: IntArray
) {

    val isEmpty get() = places.isEmpty()

    /** The places of the characters of the words that may be wrong. */
    val uncertain: List<IntRange>
        get() = places.indices.filter { uncertainLengths[it] > 0 }
            .map { places[it] until places[it] + uncertainLengths[it] }

    /**
     * What is played from [start] to [end], in milliseconds, or to the end of the message if it is null. It is in [text]
     * of the transcript.
     */
    class Sentence(val start: Int, val end: Int?, val text: IntRange)

    /**
     * The sentence of [transcript] that has the character at [index]. If it is long, it starts closer to what was tapped.
     * Returns null if its time is not known.
     */
    fun sentenceAt(transcript: String, index: Int): Sentence? {
        val tapped = lastWordAt(place(transcript, index.coerceIn(0, transcript.length)))
        if (tapped < 0) return null
        val sentence = sentenceStart(transcript, index)
        var first = lastWordAt(place(transcript, sentence)).coerceAtLeast(0)
        // Words without a time are not here: this one can be from the sentence before
        if (places[first] < place(transcript, sentence) && first < tapped) first++
        var isCut = false
        while (first < tapped && milliseconds[tapped] - milliseconds[first] > MAX_BEFORE_MS) {
            first++
            isCut = true
        }
        val start = if (isCut) indexOf(transcript, places[first]) else sentence
        val end = sentenceEnd(transcript, index)
        val next = lastWordAt(place(transcript, end) - 1) + 1
        return Sentence(
            (milliseconds[first] - MARGIN_MS).coerceAtLeast(0),
            // Before the next one is heard
            milliseconds.getOrNull(next)?.let { (it - MARGIN_MS).coerceAtLeast(milliseconds[first] + MIN_LENGTH_MS) },
            start until end
        )
    }

    /** The word that is at [place] or before it, or -1. */
    private fun lastWordAt(place: Int): Int {
        val found = places.binarySearch(place)
        return if (found >= 0) found else -found - 2
    }

    /** To save it, see [parse]. */
    override fun toString() = places.indices.joinToString(",") {
        "${places[it]}:${milliseconds[it]}" + if (uncertainLengths[it] > 0) ":${uncertainLengths[it]}" else ""
    }

    companion object {
        private const val MAX_BEFORE_MS = 10_000

        // The first sound can come before the time of the word
        private const val MARGIN_MS = 150

        // If the times of the words are wrong, something is heard anyway
        private const val MIN_LENGTH_MS = 300

        private const val CLOSING = "\"'”’»)"

        fun parse(saved: String): WordTimes {
            val words = saved.split(',').filter { it.isNotEmpty() }.map { it.split(':') }
            return WordTimes(
                IntArray(words.size) { words[it][0].toInt() },
                IntArray(words.size) { words[it][1].toInt() },
                // Only some have it, and none of those saved by the first version
                IntArray(words.size) { words[it].getOrNull(2)?.toInt() ?: 0 }
            )
        }

        /**
         * Reads a [result] of any provider: "text", and "words" with their "start", that is in milliseconds if [unit] is
         * 1 and in seconds if it is 1000. Those with a "confidence" below [sureFrom] are uncertain.
         */
        fun of(result: JSONObject, unit: Int, sureFrom: Double): WordTimes {
            val text = result.optString("text").trim()
            val words = result.optJSONArray("words") ?: return WordTimes(IntArray(0), IntArray(0), IntArray(0))
            val places = ArrayList<Int>()
            val times = ArrayList<Int>()
            val lengths = ArrayList<Int>()
            var end = 0
            var place = 0
            for (i in 0 until words.length()) {
                val word = words.getJSONObject(i)
                val said = word.optString("text").ifEmpty { word.optString("word") }.trim()
                val start = word.optDouble("start")
                if (said.isEmpty() || start.isNaN()) continue
                val index = text.indexOf(said, end)
                // Far away it is another word, and those in between would be lost
                if (index < 0 || index - end > MAX_GAP) continue
                place += place(text.substring(end, index), index - end)
                places += place
                times += (start * unit).toInt()
                val length = place(said, said.length)
                lengths += if (word.optDouble("confidence", 1.0) < sureFrom) length else 0
                place += length
                end = index + said.length
            }
            return WordTimes(places.toIntArray(), times.toIntArray(), lengths.toIntArray())
        }

        private const val MAX_GAP = 80

        /** The characters before [index], without the spaces. */
        fun place(text: CharSequence, index: Int): Int = (0 until index).count { !text[it].isWhitespace() }

        /** The opposite of [place]: the character that has [place] others before it, or the end. */
        fun indexOf(text: CharSequence, place: Int): Int {
            var left = place
            for (i in text.indices) if (!text[i].isWhitespace() && left-- == 0) return i
            return text.length
        }

        /** Where the sentence with the character at [index] ends, without the space after it. */
        private fun sentenceEnd(text: String, index: Int): Int {
            var end = index.coerceIn(0, text.length)
            while (end < text.length && !isSentenceEnd(text, end)) end++
            return end
        }

        /** Where the sentence with the character at [index] starts. */
        fun sentenceStart(text: String, index: Int): Int {
            var start = index.coerceIn(0, text.length)
            while (start > 0 && !isSentenceEnd(text, start)) start--
            while (start < text.length && text[start].isWhitespace()) start++
            return start
        }

        /** If a sentence ends right before the space at [index]. */
        private fun isSentenceEnd(text: String, index: Int): Boolean {
            if (index >= text.length || !text[index].isWhitespace()) return false
            if (text[index] == '\n') return true
            var last = index - 1
            while (last > 0 && text[last] in CLOSING) last--
            return text[last] in ".!?…。？！"
        }
    }
}
