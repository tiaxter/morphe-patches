package io.github.tiaxter.extension.whatsposed.summary

import java.text.Normalizer
import kotlin.math.abs

/**
 * Finds the numbers, times and names of a summary that are not in its [source]: the model made them up, or got them
 * wrong. It knows the numbers in Italian and English words, because a speech recognizer writes "sei e mezza" and the
 * model 18:30. In doubt it finds nothing, so that right details do not look wrong.
 */
internal class FactCheck(source: String, private val language: String) {

    private val numbers = HashSet<Int>()

    /** Hours of 12 and minutes, because "alle 6" can be 18. */
    private val times = HashSet<Pair<Int, Int>>()
    private val words: Set<String>

    init {
        val text = source.lowercase()
        for (match in number.findAll(text)) {
            val time = timeOf(match.value)
            if (time != null) {
                times += time
                continue
            }
            val value = valueOf(match.value) ?: continue
            numbers += value
            if (value > 24) continue
            times += value % 12 to 0
            val next = text.substring(match.range.last + 1)
            fraction.matchAt(next, 0)?.let { times += fractionOf(value, it.value) }
            // "Le tre e dieci"
            minutes.matchAt(next, 0)?.let { valueOf(it.groupValues[1]) }?.takeIf { it < 60 }?.let { times += value % 12 to it }
        }
        for (match in englishTime.findAll(text)) englishTimeOf(match)?.let { times += it }
        // "Diciotto euro e cinquanta" is 18,50
        for (match in cents.findAll(text)) {
            val (whole, part) = match.destructured
            numbers += (valueOf(whole) ?: continue) * 100 + (valueOf(part)?.takeIf { it < 100 } ?: continue)
        }
        val all = word.findAll(fold(source)).map { it.value }.toList()
        // A speech recognizer can split a name
        words = all.toSet() + all.zipWithNext { first, second -> first + second }
    }

    /** [summary] with a mark after each of them. */
    fun mark(summary: String) = unknown(summary).asReversed().fold(summary) { text, range ->
        text.replaceRange(range.last + 1, range.last + 1, MARK)
    }

    /** Where they are in [summary], in order. */
    fun unknown(summary: String) = (unknownNumbers(summary.lowercase()) + unknownNames(summary)).sortedBy { it.first }

    private fun unknownNumbers(summary: String): List<IntRange> {
        val unknown = mutableListOf<IntRange>()
        val english = englishTime.findAll(summary).toList()
        english.filter { match -> englishTimeOf(match)?.let { it !in times } == true }.mapTo(unknown) { it.range }
        for (match in number.findAll(summary)) {
            if (english.any { match.range.first in it.range }) continue
            val value = valueOf(match.value)
            val fraction = value?.takeIf { it <= 24 }?.let { fraction.matchAt(summary.substring(match.range.last + 1), 0) }
            val isKnown = when {
                timeOf(match.value) != null -> timeOf(match.value) in times
                value == null -> true
                fraction != null -> fractionOf(value, fraction.value) in times
                // "Un" and "due" are often not a count, and "sei" is also "you are"
                match.value[0].isLetter() && (value < 3 || match.value == "sei") -> true
                else -> value in numbers || value <= 24 && value % 12 to 0 in times
            }
            if (!isKnown) unknown += match.range.first..match.range.last + (fraction?.value?.length ?: 0)
        }
        return unknown
    }

    private fun unknownNames(summary: String): List<IntRange> {
        // All its nouns are capitalized
        if (language == "German") return emptyList()
        return name.findAll(summary).filter { found ->
            val before = summary.substring(0, found.range.first).trimEnd(' ').lastOrNull()
            val isInSentence = before != null && (before.isLetterOrDigit() || before in ",)'’")
            val name = fold(found.value)
            isInSentence && name !in calendar && words.none { isSame(name, it) }
        }.map { it.range }.toList()
    }

    /** The model may translate a place, or correct a name that the speech recognizer got wrong. */
    private fun isSame(name: String, word: String): Boolean {
        if (name == word || name.length >= 4 && word.startsWith(name.take(4))) return true
        val allowed = name.length * 2 / 5
        return abs(name.length - word.length) <= allowed && distance(name, word) <= allowed
    }

    companion object {
        const val MARK = " (?)"

        private val number = Regex("\\d+(?:[.,:]\\d+)*|\\p{L}+")
        private val clock = Regex("(\\d{1,2})[.:](\\d{2})")
        private val fraction = Regex(" (?:e mezz[ao]|e un quarto|e tre quarti|meno un quarto)\\b")
        private val minutes = Regex(" e (\\p{L}+|\\d{1,2})\\b")
        private val cents = Regex("(\\p{L}+|\\d+) (?:euro |€ ?|dollars |pounds )?(?:e|and) (\\p{L}+|\\d{1,2})\\b")
        private val englishTime = Regex("\\b(half|quarter) (past|to) (\\p{L}+|\\d{1,2})\\b")
        private val name = Regex("\\p{Lu}\\p{L}{2,}")
        private val word = Regex("\\p{L}+")
        private val accents = Regex("\\p{M}+")

        private fun fold(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(accents, "").lowercase()

        private fun timeOf(text: String): Pair<Int, Int>? {
            val (hour, minute) = clock.matchEntire(text)?.destructured ?: return null
            return if (hour.toInt() <= 24 && minute.toInt() < 60) hour.toInt() % 12 to minute.toInt() else null
        }

        private fun valueOf(text: String) =
            if (text[0].isLetter()) spoken[text] else text.filter(Char::isDigit).toIntOrNull()

        private fun fractionOf(hour: Int, text: String) = when {
            "meno" in text -> (hour + 11) % 12 to 45
            "mezz" in text -> hour % 12 to 30
            "tre" in text -> hour % 12 to 45
            else -> hour % 12 to 15
        }

        private fun englishTimeOf(match: MatchResult): Pair<Int, Int>? {
            val (part, direction, text) = match.destructured
            val hour = valueOf(text)?.takeIf { it <= 24 } ?: return null
            val minute = if (part == "half") 30 else 15
            return if (direction == "to") (hour + 11) % 12 to 60 - minute else hour % 12 to minute
        }

        private val calendar = (
            "monday tuesday wednesday thursday friday saturday sunday january february march april may june july august " +
                "september october november december"
            ).split(' ').toSet()

        /** The numbers in words, up to 999 in Italian and the most common ones in English. */
        private val spoken: Map<String, Int> = HashMap<String, Int>().apply {
            val units = "uno due tre quattro cinque sei sette otto nove dieci undici dodici tredici quattordici quindici sedici " +
                "diciassette diciotto diciannove"
            val small = units.split(' ').mapIndexed { index, text -> text to index + 1 }.toMutableList()
            "venti trenta quaranta cinquanta sessanta settanta ottanta novanta".split(' ').forEachIndexed { index, tens ->
                small += tens to (index + 2) * 10
                small.take(9).forEach { (unit, value) ->
                    small += (if (unit[0] in "uo") tens.dropLast(1) else tens) + unit to (index + 2) * 10 + value
                }
            }
            putAll(small)
            for (hundreds in 1..9) {
                val text = (if (hundreds == 1) "" else small[hundreds - 1].first) + "cento"
                put(text, hundreds * 100)
                small.forEach { (rest, value) ->
                    put(text + rest, hundreds * 100 + value)
                    // "Centotto", "centottanta"
                    if (rest[0] == 'o') put(text.dropLast(1) + rest, hundreds * 100 + value)
                }
            }
            keys.filter { it.endsWith("tre") && it != "tre" }.forEach { put(it.dropLast(1) + "é", getValue(it)) }
            putAll(listOf("un" to 1, "una" to 1, "mille" to 1000, "mezzogiorno" to 12, "mezzanotte" to 12))
            val english = "one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen " +
                "seventeen eighteen nineteen twenty"
            english.split(' ').forEachIndexed { index, text -> put(text, index + 1) }
            "thirty forty fifty sixty seventy eighty ninety".split(' ').forEachIndexed { index, text -> put(text, (index + 3) * 10) }
            putAll(listOf("noon" to 12, "midnight" to 12))
        }

        /** How many letters have to change. */
        private fun distance(first: String, second: String): Int {
            var row = IntArray(second.length + 1) { it }
            for (i in first.indices) {
                val next = IntArray(second.length + 1)
                next[0] = i + 1
                for (j in second.indices) {
                    next[j + 1] = minOf(row[j + 1] + 1, next[j] + 1, row[j] + if (first[i] == second[j]) 0 else 1)
                }
                row = next
            }
            return row[second.length]
        }
    }
}
