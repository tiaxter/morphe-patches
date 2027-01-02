package io.github.tiaxter.extension.whatsposed.speech

import org.json.JSONObject
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln1p

/**
 * Finds when each word was said, from what the encoder of Cohere hears. A port of the CohereAlignment of onnx-asr (MIT).
 * [json] is the alignment.json of the model.
 */
internal class CohereAlignment(json: String) {

    private val labels = HashMap<String, Int>()
    private val ranks = HashMap<Pair<String, String>, Int>()
    private val blank: Int
    private val radius: Int
    private val cost: Double
    private val duration: Int

    init {
        val config = JSONObject(json)
        val vocabulary = config.getJSONObject("vocab")
        for (label in vocabulary.keys()) labels[label] = vocabulary.getInt(label)
        val merges = config.getJSONArray("merges")
        for (i in 0 until merges.length()) {
            val merge = merges.getJSONArray(i)
            ranks[merge.getString(0) to merge.getString(1)] = i
        }
        blank = config.getInt("blank_id")
        radius = config.getInt("word_boundary_window_frames")
        cost = config.getDouble("word_boundary_penalty")
        duration = config.getInt("word_boundary_min_duration_frames")
    }

    /**
     * The start and the end of each of [words] in seconds, or null if they do not fit. [scores] has a row of labels for each
     * 80 ms, and [boundaries] the scores of the start and of the end of a word for each 10 ms. A word without letters has
     * the times of the one before.
     */
    fun align(words: List<String>, scores: FloatArray, boundaries: FloatArray): List<Pair<Float, Float>>? {
        val length = boundaries.size / 2
        if (length == 0) return null
        val frames = (length - 1) / SUBSAMPLING + 1
        val width = scores.size / frames

        val labelled = mutableListOf<Int>()
        val ids = mutableListOf<Int>()
        val offsets = mutableListOf(0)
        words.forEachIndexed { i, word ->
            val wordIds = labelsOf(word)
            if (wordIds.isEmpty()) return@forEachIndexed
            labelled += i
            ids += wordIds
            offsets += ids.size
        }
        // The same label twice needs a blank between
        val required = ids.size + ids.zipWithNext().count { (a, b) -> a == b }
        if (ids.isEmpty() || required > 2 * frames) return null
        // Each frame counts as two if there are too few
        val factor = if (required > frames) 2 else 1
        val (starts, ends) = viterbi(ids, frames * factor) { frame, label -> scores[frame / factor * width + label] }
            ?: return null

        val anchors = IntArray(labelled.size * 2)
        for (i in labelled.indices) {
            anchors[2 * i] = starts[offsets[i]] * SUBSAMPLING / factor
            anchors[2 * i + 1] = ends[offsets[i + 1] - 1] * SUBSAMPLING / factor
        }
        val times = refine(anchors, boundaries) ?: IntArray(anchors.size) { minOf(anchors[it], length) }
        var owner = 0
        return words.indices.map { i ->
            if (owner + 1 < labelled.size && labelled[owner + 1] <= i) owner++
            times[2 * owner] / 100f to times[2 * owner + 1] / 100f
        }
    }

    private fun labelsOf(word: String): List<Int> {
        val parts = mutableListOf<String>()
        for (point in (SPACE + normalize(word).replace(' ', SPACE)).codePoints().toArray()) {
            val character = String(Character.toChars(point))
            if (character in labels) parts += character
            else character.toByteArray().mapTo(parts) { "<0x%02X>".format(it) }
        }
        while (parts.size > 1) {
            val i = (0 until parts.size - 1).minByOrNull { ranks[parts[it] to parts[it + 1]] ?: Int.MAX_VALUE }!!
            if ((parts[i] to parts[i + 1]) !in ranks) break
            parts[i] += parts.removeAt(i + 1)
        }
        // A word without letters is only the space
        return parts.takeIf { it != listOf(SPACE.toString()) }.orEmpty().map(labels::getValue).filter { it != blank }
    }

    /** The likeliest frames for [ids] in order, with blanks in between: the first of each, and the one after its last. */
    private inline fun viterbi(ids: List<Int>, frames: Int, score: (Int, Int) -> Float): Pair<IntArray, IntArray>? {
        val states = ids.size * 2 + 1
        val labels = IntArray(states) { if (it % 2 == 0) blank else ids[it / 2] }
        var scores = FloatArray(states) { if (it < 2) score(0, labels[it]) else Float.NEGATIVE_INFINITY }
        val steps = Array(frames) { ByteArray(states) }
        for (frame in 1 until frames) {
            val next = FloatArray(states)
            for (state in 0 until states) {
                var best = scores[state]
                var step = 0
                if (state >= 1 && scores[state - 1] > best) {
                    best = scores[state - 1]
                    step = 1
                }
                // A blank can only be skipped between different labels
                if (state >= 2 && labels[state] != labels[state - 2] && scores[state - 2] > best) {
                    best = scores[state - 2]
                    step = 2
                }
                next[state] = best + score(frame, labels[state])
                steps[frame][state] = step.toByte()
            }
            scores = next
        }
        var state = if (scores[states - 1] > scores[states - 2]) states - 1 else states - 2
        if (!scores[state].isFinite()) return null
        // The first frame that is at or after each state
        val first = IntArray(states + 1) { frames }
        for (frame in frames - 1 downTo 0) {
            val before = state - steps[frame][state]
            for (passed in (if (frame == 0) 0 else before + 1)..state) first[passed] = frame
            state = before
        }
        return IntArray(ids.size) { first[2 * it + 1] } to IntArray(ids.size) { first[2 * it + 2] }
    }

    /**
     * Moves the starts and the ends of the words in [anchors], one after the other, where [boundaries] hears them. Null if
     * the words would overlap.
     */
    private fun refine(anchors: IntArray, boundaries: FloatArray): IntArray? {
        val length = boundaries.size / 2
        // One more, for what goes on until the end
        fun score(frame: Int, side: Int): Double {
            val x = -boundaries[2 * minOf(frame, length - 1) + side].toDouble()
            return -(if (x > 0) x + ln1p(exp(-x)) else ln1p(exp(x)))
        }

        val firsts = IntArray(anchors.size)
        val traces = ArrayList<IntArray>(anchors.size)
        var before = DoubleArray(0)
        for (i in anchors.indices) {
            val first = maxOf(0, anchors[i] - radius)
            val count = (minOf(length + 1, anchors[i] + radius + 1) - first).coerceAtLeast(0)
            val side = i % 2
            val values = DoubleArray(count) { score(first + it, side) - cost * abs(first + it - anchors[i]) }
            val trace = IntArray(count)
            if (i > 0) {
                // The best of those before that are early enough. The last one, if they are the same
                var best = -1
                var next = 0
                for (k in 0 until count) {
                    val limit = first + k - side * duration
                    while (next < before.size && firsts[i - 1] + next <= limit) {
                        if (best < 0 || before[next] >= before[best]) best = next
                        next++
                    }
                    values[k] += if (best < 0) Double.NEGATIVE_INFINITY else before[best]
                    trace[k] = best
                }
            }
            if (values.none(Double::isFinite)) return null
            firsts[i] = first
            traces += trace
            before = values
        }
        var k = before.indices.maxByOrNull { before[it] }!!
        val times = IntArray(anchors.size)
        for (i in anchors.indices.reversed()) {
            times[i] = firsts[i] + k
            k = traces[i][k]
        }
        return times
    }

    companion object {
        private const val SUBSAMPLING = 8

        /**
         * The [tokens] of each word. In Chinese and Japanese, which have no spaces, each token is one. If [language] is
         * null, this depends on the letters.
         */
        fun groups(tokens: List<String>, language: String?): List<IntRange> {
            val isSeparate = if (language != null) language == "zh-Hans" || language == "ja" else {
                val letters = tokens.joinToString("").codePoints().filter(Character::isLetter).toArray()
                2 * letters.count(::isIdeographOrKana) > letters.size
            }
            val groups = mutableListOf<IntRange>()
            var start = 0
            tokens.forEachIndexed { i, token ->
                // A piece of a character belongs to the token that completes it
                if (token.isEmpty()) return@forEachIndexed
                if (isSeparate || groups.isEmpty() || token.startsWith(" ")) groups += start..i
                else groups[groups.lastIndex] = groups.last().first..i
                start = i + 1
            }
            return groups
        }

        internal fun isIdeographOrKana(point: Int) = when (Character.UnicodeScript.of(point)) {
            Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> true
            else -> false
        }

        /** Only what is heard, in lower case. */
        internal fun normalize(word: String): String {
            val text = Normalizer.normalize(word, Normalizer.Form.NFKC).codePoints()
                .map { Character.toLowerCase(Character.toUpperCase(it)) }.toArray()
            val clean = StringBuilder()
            text.forEachIndexed { i, point ->
                val isDecimal = (point == '.'.code || point == 0x66b) && isNumber(text.getOrNull(i - 1)) &&
                    isNumber(text.getOrNull(i + 1))
                when {
                    isDecimal -> clean.append('.')
                    Character.isWhitespace(point) -> clean.append(' ')
                    point == 'ß'.code -> clean.append("ss")
                    !isSilent(point) -> clean.appendCodePoint(point)
                }
            }
            return clean.split(' ').filter { it.isNotEmpty() }.joinToString(" ")
        }

        private fun isNumber(point: Int?) = point != null && when (Character.getType(point).toByte()) {
            Character.DECIMAL_DIGIT_NUMBER, Character.OTHER_NUMBER -> true
            else -> false
        }

        /** Control characters, punctuation and symbols. */
        private fun isSilent(point: Int) = when (Character.getType(point).toByte()) {
            Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED,
            Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION,
            Character.END_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION,
            Character.OTHER_PUNCTUATION, Character.MATH_SYMBOL, Character.CURRENCY_SYMBOL, Character.MODIFIER_SYMBOL,
            Character.OTHER_SYMBOL -> true

            else -> false
        }
    }
}
