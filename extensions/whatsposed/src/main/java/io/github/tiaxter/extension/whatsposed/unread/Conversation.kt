package io.github.tiaxter.extension.whatsposed.unread

import io.github.tiaxter.extension.whatsposed.summary.SummaryPrompt

/**
 * The messages as the model reads them: one line for all those that a person wrote in a row, after the name. A reply
 * starts a new line, with what it answers.
 */
internal class Conversation(messages: List<UnreadMessages.Message>, chatName: String?, name: (jid: String) -> String?) {

    private val names = HashMap<String, String>()
    private val find = name

    /** How many messages have a text. */
    val texts = messages.count { !it.text.isNullOrBlank() }

    /** Voice messages, which are not read yet. */
    val voices = messages.count { it.type == UnreadMessages.TYPE_VOICE && it.text.isNullOrBlank() }

    /** Photos without a caption, stickers and so on. */
    val others = messages.size - texts - voices

    val lines: List<String>

    init {
        val people = messages.flatMap { listOf(it.sender, it.quote?.sender) }.filterNotNull().distinct().map(::nameOf)
        fun short(name: String): String {
            // "Anna Rossi" is only "Anna", but not if there is another one. Longer names may not start with a name
            val words = name.split(' ')
            return words.first().takeIf { words.size == 2 && people.count { it.startsWith(words.first()) } == 1 } ?: name
        }

        fun nameIn(sender: String?) = sender?.let(::nameOf)?.let(::short) ?: chatName ?: "Sender"

        val turns = mutableListOf<Pair<String, StringBuilder>>()
        for (message in messages) {
            val media = when (message.type) {
                UnreadMessages.TYPE_VOICE -> "[voice message]"
                UnreadMessages.TYPE_FILE -> "[file]"
                // Models make up what is in a photo, a video or a sticker
                else -> null
            }
            val text = listOfNotNull(media, message.text?.let(::clean)?.ifEmpty { null }).joinToString(" ")
            if (text.isEmpty()) continue
            val sender = nameIn(message.sender)
            val quote = message.quote
            if (quote != null) {
                val quoted = clean(quote.text).let { if (it.length > MAX_QUOTE) it.take(MAX_QUOTE) + "…" else it }
                turns += sender to if (quote.isMine) {
                    StringBuilder("${SummaryPrompt.READER}: $quoted\n$sender: $text")
                } else {
                    StringBuilder("$sender (answering ${nameIn(quote.sender)}: \"$quoted\"): $text")
                }
            } else if (turns.lastOrNull()?.first == sender) {
                turns.last().second.append(" / ").append(text)
            } else {
                turns += sender to StringBuilder("$sender: $text")
            }
        }
        lines = turns.map { it.second.toString() }
    }

    private fun clean(text: String) =
        text.replace(spaces, " ").trim().replace(mention) { "@" + mentioned(it.groupValues[1]) }

    private fun nameOf(jid: String) = names.getOrPut(jid) { find(jid) ?: "Participant ${names.size + 1}" }

    /** WhatsApp saves a number instead of the name. */
    private fun mentioned(number: String) = find("$number@lid") ?: find("$number@s.whatsapp.net") ?: "someone"

    companion object {
        private val spaces = Regex("\\s+")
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
