package io.github.tiaxter.extension.whatsposed.unread

/** The messages as the model reads them: one for each line, after the name of who wrote it. */
internal class Conversation(messages: List<UnreadMessages.Message>, chatName: String?, name: (jid: String) -> String?) {

    private val names = HashMap<String, String>()
    private val find = name

    val lines = messages.mapNotNull { message ->
        val text = message.text?.replace(spaces, " ")?.trim()?.ifEmpty { null } ?: return@mapNotNull null
        val sender = message.sender?.let(::nameOf) ?: chatName ?: "Sender"
        "$sender: ${text.replace(mention) { "@" + mentioned(it.groupValues[1]) }}"
    }

    /** Voice messages, which are not read yet. */
    val voices = messages.count { it.type == UnreadMessages.TYPE_VOICE && it.text.isNullOrBlank() }

    /** Photos without a caption, stickers and so on. */
    val others = messages.size - lines.size - voices

    private fun nameOf(jid: String) = names.getOrPut(jid) { find(jid) ?: "Participant ${names.size + 1}" }

    /** WhatsApp saves a number instead of the name. */
    private fun mentioned(number: String) = find("$number@lid") ?: find("$number@s.whatsapp.net") ?: "someone"

    companion object {
        private val spaces = Regex("\\s+")
        private val mention = Regex("@(\\d{6,})")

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
