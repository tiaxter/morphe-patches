package io.github.tiaxter.extension.whatsposed.speech

import java.io.File
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import kotlin.math.exp
import kotlin.math.ln

/** Cohere Transcribe 2 Nano. */
internal class CohereEngine(directory: File, threads: Int) : SpeechEngine {

    private val vocabulary = readVocabulary(File(directory, VOCABULARY))
    private val ids = vocabulary.entries.associate { (id, token) -> token to id }
    private val alignment = CohereAlignment(File(directory, ALIGNMENT).readText())
    private val handle = OnnxAsrNative.loadCohere(
        File(directory, ENCODER).path.toByteArray(), File(directory, DECODER).path.toByteArray(), threads
    )

    override fun transcribe(audio: FloatArray, size: Int, languages: List<String>): List<SpokenWord> {
        if (size < MIN_SAMPLES) return emptyList()
        val language = languages.singleOrNull()
        val prompt = listOf(
            SPACE.toString(), "<|startofcontext|>", "<|startoftranscript|>", "<|pnc|>", "<|verbatim|>"
        ).map(ids::getValue) + (language?.let(LANGUAGES::getValue) ?: ids.getValue("<|unklang|>"))
        val (tokens, logProbabilities, labels, boundaries) =
            OnnxAsrNative.runCohere(handle, audio, size, prompt.toIntArray(), ids.getValue("<|endoftext|>"))

        val written = (tokens as IntArray).indices.filter { bytesOf(vocabulary[tokens[it]].orEmpty()) != null }
        val parts = decode(written.map { bytesOf(vocabulary.getValue(tokens[it]))!! })
        val probabilities = written.map { exp((logProbabilities as FloatArray)[it]) }
        val groups = CohereAlignment.groups(parts, language)
        val words = groups.mapIndexed { i, group ->
            val first = parts.subList(group.first, group.last + 1).first { it.isNotEmpty() }
            // What is before the first word is not known
            val isJoined = if (i == 0) CohereAlignment.isIdeographOrKana(first.codePointAt(0)) else first[0] != ' '
            WordBuilder(0f, isJoined).apply {
                for (token in group) add(parts[token].trim(), 0f, probabilities[token])
            }
        }
        val spoken = words.map { it.build() }
        if (isInvented(spoken)) return emptyList()
        val texts = spoken.map { it.text }
        val times = alignment.align(texts, labels as FloatArray, boundaries as FloatArray)
            ?: spread(texts, size.toFloat() / PieceReader.SAMPLE_RATE)
        return words.indices.map { words[it].build(times[it].first, times[it].second) }.filter { it.text.isNotEmpty() }
    }

    override fun close() = OnnxAsrNative.freeCohere(handle)

    companion object {
        const val ENCODER = "encoder-model.int8.onnx"
        const val DECODER = "decoder-model.int8.onnx"
        const val VOCABULARY = "vocab.txt"
        const val ALIGNMENT = "alignment.json"

        /** The tokens that tell the model which one is spoken. */
        val LANGUAGES = mapOf(
            "ar" to 28, "de" to 76, "el" to 77, "en" to 62, "es" to 169, "fr" to 69, "it" to 97, "ja" to 98, "ko" to 110,
            "nl" to 60, "pl" to 148, "pt" to 149, "vi" to 194, "zh-Hans" to 50
        )

        // It writes a greeting for anything shorter
        private const val MIN_SAMPLES = PieceReader.SAMPLE_RATE * 3 / 10

        private val BYTE = Regex("<0x([0-9A-F]{2})>")

        /** Null for the tokens that are not text. */
        private fun bytesOf(token: String): ByteArray? {
            BYTE.matchEntire(token)?.let { return byteArrayOf(it.groupValues[1].toInt(16).toByte()) }
            if (token.isEmpty() || token.startsWith("<|") || token == "<unk>" || token == "<pad>") return null
            return token.replace(SPACE, ' ').toByteArray()
        }

        /**
         * In silence and in some noises the model writes something anyway, but it starts unsure: the mean probability of the
         * first words was below 0.25 then, and above 0.65 in hundreds of messages with a voice. Later words do not help,
         * because it is sure of what it repeats.
         */
        internal fun isInvented(words: List<SpokenWord>): Boolean {
            val first = words.take(6)
            return first.isNotEmpty() && exp(first.map { ln(it.probability.coerceAtLeast(0.001f)) }.average()) < 0.4
        }

        /** A character can be split between tokens: it is given to the one with its end. */
        internal fun decode(tokens: List<ByteArray>): List<String> {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE).onUnmappableCharacter(CodingErrorAction.REPLACE)
            var left = ByteArray(0)
            return tokens.mapIndexed { i, token ->
                val input = ByteBuffer.wrap(left + token)
                val output = CharBuffer.allocate(input.remaining() + 1)
                decoder.decode(input, output, i == tokens.lastIndex)
                left = ByteArray(input.remaining()).also(input::get)
                output.flip()
                output.toString()
            }
        }

        /** Guesses the times by the length of the words, when they cannot be aligned. */
        internal fun spread(words: List<String>, seconds: Float): List<Pair<Float, Float>> {
            val total = words.sumOf { it.length + 1 }.coerceAtLeast(1)
            var before = 0
            return words.map { word ->
                val start = seconds * before / total
                before += word.length + 1
                start to seconds * before / total
            }
        }
    }
}
