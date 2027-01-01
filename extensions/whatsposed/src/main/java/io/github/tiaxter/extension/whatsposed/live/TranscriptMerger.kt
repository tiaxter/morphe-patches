package io.github.tiaxter.extension.whatsposed.live

/**
 * Brings what is being transcribed into a text that the user can edit at the same time.
 *
 * The transcriber keeps correcting its last words. Corrections are applied as long as the user has not touched
 * those words; what the user wrote is never changed, and new words go at the end.
 */
internal class TranscriptMerger {

    // The transcript that the text already contains
    private var merged = emptyList<String>()
    private var isCatchingUp = false

    /** The next transcript is of new audio only: the text so far stays as it is. */
    fun reset() {
        merged = emptyList()
        isCatchingUp = false
    }

    /** The next transcript starts again from the same audio: nothing changes until it gets as far as before. */
    fun catchUp() {
        isCatchingUp = true
    }

    /** Returns [text] with [transcript] in it. With [isFinal], nothing follows. */
    fun merge(text: String, transcript: String, isFinal: Boolean = false): String {
        val new = split(transcript)
        if (isCatchingUp && !isFinal && new.size < merged.size) return text
        isCatchingUp = false
        val same = merged.zip(new).takeWhile { (a, b) -> a == b }.size
        val before = merged.drop(same)
        val after = new.drop(same)
        merged = new

        val replaced = before.joinToString("")
        // The user did not touch the words that changed
        if (text.endsWith(replaced)) return append(text.dropLast(replaced.length), after, same == 0)
        val end = alignedEnd(before, after)
        return append(text, after.drop(end), same + end == 0)
    }

    /**
     * Returns [text] with [transcript] instead of the one that is in it, or null if the user touched the words that
     * change. Call [reset] before the next [merge].
     */
    fun correct(text: String, transcript: String): String? {
        val replaced = merged.joinToString("")
        // The space before it may be of the user
        val old = listOf(replaced, replaced.trimStart()).firstOrNull(text::endsWith) ?: return null
        return append(text.dropLast(old.length), split(transcript), true)
    }

    /** With [isStart], [words] are the first of a transcript, which has no space before them. */
    private fun append(text: String, words: List<String>, isStart: Boolean): String {
        val added = words.joinToString("")
        return when {
            text.isEmpty() || text.last().isWhitespace() -> text + added.trimStart()
            isStart && added.isNotEmpty() && !(isUnspaced(text.last()) && isUnspaced(added.first())) -> "$text $added"
            else -> text + added
        }
    }

    /** How many words of [after] say the same as all of [before], corrected: the rest was said later. */
    private fun alignedEnd(before: List<String>, after: List<String>): Int {
        // Edit distance between the first words of both, one row for each word of before
        var row = IntArray(after.size + 1) { it }
        for (word in before) {
            val next = IntArray(row.size)
            next[0] = row[0] + 1
            for (i in 1 until row.size) {
                val change = if (plain(word) == plain(after[i - 1])) 0 else 1
                next[i] = minOf(row[i - 1] + change, row[i] + 1, next[i - 1] + 1)
            }
            row = next
        }
        // The longest of the best, so that a corrected word does not come back after the user deleted it
        val best = row.min()
        return row.indexOfLast { it == best }
    }

    private fun isUnspaced(char: Char) = char in '\u3000'..'\u9fff' || char in '\uff00'..'\uffef'

    private fun plain(word: String) = word.filter(Char::isLetterOrDigit).lowercase()

    private companion object {
        // Words with the space before them. Chinese and Japanese are not separated by spaces
        private const val UNSPACED = "\\u3000-\\u9fff\\uff00-\\uffef"
        private val WORD = Regex("\\s*(?:[$UNSPACED]|[^\\s$UNSPACED]+)")

        private fun split(text: String) = WORD.findAll(text).map { it.value }.toList()
    }
}
