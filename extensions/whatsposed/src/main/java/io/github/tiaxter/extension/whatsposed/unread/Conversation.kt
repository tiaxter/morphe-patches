package io.github.tiaxter.extension.whatsposed.unread

import io.github.tiaxter.extension.whatsposed.summary.SummaryPrompt

/** The messages as the model reads them. */
internal class Conversation(messages: List<UnreadMessages.Message>, chatName: String?, name: (jid: String) -> String?) {

    private val names = HashMap<String, String>()
    private val find = name

    /** How many messages have a text. */
    val texts = messages.count { !it.text.isNullOrBlank() }

    /** Voice messages, which are not read yet. */
    val voices = messages.count { it.type == UnreadMessages.TYPE_VOICE && it.text.isNullOrBlank() }

    /** Photos without a caption, stickers and so on. */
    val others = messages.size - texts - voices

    private class Turn(val sender: String, val text: String, val quote: Quote?)
    private class Quote(val sender: String, val isMine: Boolean, val text: String)

    private val turns: List<Turn>

    init {
        val people = messages.flatMap { listOf(it.sender, it.quote?.sender) }.filterNotNull().distinct().map(::nameOf)
        fun short(name: String): String {
            // "Anna Rossi" is only "Anna", but not if there is another one. Longer names may not start with a name
            val words = name.split(' ')
            return words.first().takeIf { words.size == 2 && people.count { it.startsWith(words.first()) } == 1 } ?: name
        }

        fun nameIn(sender: String?) = sender?.let(::nameOf)?.let(::short) ?: chatName ?: "Sender"

        turns = messages.mapNotNull { message ->
            val media = when (message.type) {
                UnreadMessages.TYPE_VOICE -> "[voice message]"
                UnreadMessages.TYPE_FILE -> "[file]"
                // Models make up what is in a photo, a video or a sticker
                else -> null
            }
            val text = listOfNotNull(media, message.text?.let(::clean)?.ifEmpty { null }).joinToString(" ")
            if (text.isEmpty()) null
            else Turn(nameIn(message.sender), text, message.quote?.let { Quote(nameIn(it.sender), it.isMine, clean(it.text)) })
        }
    }

    /** One line for each message, with its number, to find the [jokes]. */
    fun numbered(): List<String> = turns.mapIndexed { index, turn ->
        val answered = turn.quote?.let { quote ->
            val number = turns.subList(0, index).indexOfLast {
                !quote.isMine && it.sender == quote.sender && it.text == quote.text
            } + 1
            if (number > 0) "$number" else "\"${short(quote.text)}\""
        }
        "${index + 1}. ${turn.sender}${if (answered != null) " (answering $answered)" else ""}: ${turn.text}"
    }

    /** Whether there is something else than the messages with the numbers in [jokes]. */
    fun isSerious(jokes: Set<Int>) = without(jokes).any { turn -> turn.text.any(Char::isLetterOrDigit) }

    /** Small models take some serious messages for jokes, so those that [fact] finds are kept whatever they say. */
    private fun without(jokes: Set<Int>) = turns.filterIndexed { index, turn ->
        (index + 1 !in jokes || fact.containsMatchIn(turn.text)) && !laugh.matches(turn.text)
    }

    /**
     * One line for all the messages that a person wrote in a row, after the name, without those with the numbers in
     * [jokes]. A reply starts a new line, with what it answers.
     */
    fun lines(jokes: Set<Int> = emptySet()): List<String> {
        val lines = mutableListOf<Pair<String, StringBuilder>>()
        for (turn in without(jokes).ifEmpty { turns }) {
            val quote = turn.quote
            if (quote != null) {
                lines += turn.sender to if (quote.isMine) {
                    StringBuilder("${SummaryPrompt.READER}: ${short(quote.text)}\n${turn.sender}: ${turn.text}")
                } else {
                    StringBuilder("${turn.sender} (answering ${quote.sender}: \"${short(quote.text)}\"): ${turn.text}")
                }
            } else if (lines.lastOrNull()?.first == turn.sender) {
                lines.last().second.append(" / ").append(turn.text)
            } else {
                lines += turn.sender to StringBuilder("${turn.sender}: ${turn.text}")
            }
        }
        return lines.map { it.second.toString() }
    }

    private fun short(text: String) = if (text.length > MAX_QUOTE) text.take(MAX_QUOTE) + "…" else text

    private fun clean(text: String) =
        text.replace(spaces, " ").trim().replace(mention) { "@" + mentioned(it.groupValues[1]) }

    private fun nameOf(jid: String) = names.getOrPut(jid) { find(jid) ?: "Participant ${names.size + 1}" }

    /** WhatsApp saves a number instead of the name. */
    private fun mentioned(number: String) = find("$number@lid") ?: find("$number@s.whatsapp.net") ?: "someone"

    companion object {
        private val spaces = Regex("\\s+")
        private val laugh = Regex("([😂🤣😅😆\\s!.]|[ah]{2,})+", RegexOption.IGNORE_CASE)

        /** A question, a time or an amount: losing one of them is worse than telling a joke. */
        private val fact = Regex(
            "\\?|\\d[.:]\\d\\d|[€$£]|\\b(euro|eur|alle|at)\\s*\\d|\\d\\s*(€|euro|am\\b|pm\\b)", RegexOption.IGNORE_CASE
        )
        private val mention = Regex("@(\\d{6,})")

        private const val MAX_QUOTE = 120

        // About half of what the model can read at once, because some languages need more
        private const val MAX_SIZE = 10_000

        /** Joins [lines] in as few texts as the model can read one at a time. */
        fun split(lines: List<String>, maxSize: Int = MAX_SIZE): List<String> {
            val parts = mutableListOf<String>()
            val part = StringBuilder()
            var size = 0
            for (line in lines.flatMap { cut(it, maxSize) }) {
                val added = sizeOf(line) + 1
                if (part.isNotEmpty() && size + added > maxSize) {
                    parts += part.toString()
                    part.clear()
                    size = 0
                }
                if (part.isNotEmpty()) part.append('\n')
                part.append(line)
                size += added
            }
            if (part.isNotEmpty()) parts += part.toString()
            return parts
        }

        /** Only for a message that is too long by itself. */
        private fun cut(line: String, maxSize: Int) =
            if (sizeOf(line) < maxSize) listOf(line) else line.chunked(maxSize / 2 - 1)

        /** Outside the Latin alphabet, a character takes more of what the model can read. */
        private fun sizeOf(text: String) = text.sumOf { (if (it.code < 0x250) 1 else 2).toInt() }
    }
}
