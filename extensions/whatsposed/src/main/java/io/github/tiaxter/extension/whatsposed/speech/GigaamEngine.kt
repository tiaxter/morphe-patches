package io.github.tiaxter.extension.whatsposed.speech

import java.io.File
import kotlin.math.exp

/** GigaAM Multilingual v2. */
internal class GigaamEngine(directory: File, threads: Int) : SpeechEngine {

    private val vocabulary = readVocabulary(File(directory, VOCABULARY))
    private val handle = OnnxAsrNative.loadGigaam(
        File(directory, ENCODER).path.toByteArray(),
        File(directory, DECODER).path.toByteArray(),
        File(directory, JOINER).path.toByteArray(),
        threads
    )

    override fun transcribe(audio: FloatArray, size: Int, languages: List<String>): List<SpokenWord> {
        val slots = languages.map(LANGUAGES::getValue).toIntArray()
        val (tokens, logProbabilities, frames) = OnnxAsrNative.runGigaam(handle, audio, size, slots)
        return toWords(
            (tokens as IntArray).map { vocabulary[it].orEmpty() },
            (logProbabilities as FloatArray).map { exp(it) },
            (frames as IntArray).map { it * FRAME_SECONDS }
        )
    }

    override fun close() = OnnxAsrNative.freeGigaam(handle)

    companion object {
        const val ENCODER = "multilingual_v2_rnnt_encoder.int8.onnx"
        const val DECODER = "multilingual_v2_rnnt_e2e_decoder.int8.onnx"
        const val JOINER = "multilingual_v2_rnnt_e2e_joint.int8.onnx"
        const val VOCABULARY = "multilingual_v2_rnnt_e2e_vocab.txt"

        private const val FRAME_SECONDS = 0.04f

        /** The places of the languages in the vector that the model takes. */
        val LANGUAGES = mapOf(
            "ru" to 1, "en" to 2, "kk" to 3, "ky" to 4, "uz-Latn" to 5, "be" to 6, "fr" to 7, "es" to 8, "ba" to 9, "ka" to 10,
            "hy" to 11, "ro" to 12, "tk" to 13, "az" to 14, "tg" to 15, "de" to 16, "it" to 17, "nl" to 18, "pl" to 19,
            "pt" to 20, "tt" to 21
        )

        internal fun toWords(
            tokens: List<String>, probabilities: List<Float>, times: List<Float>
        ): List<SpokenWord> {
            val words = mutableListOf<WordBuilder>()
            for (i in tokens.indices) {
                if (words.isEmpty() || tokens[i].startsWith(SPACE)) words += WordBuilder(times[i], isJoined = false)
                words.last().add(tokens[i].replace(SPACE.toString(), ""), times[i] + FRAME_SECONDS, probabilities[i])
            }
            return words.map { it.build() }.filter { it.text.isNotEmpty() }
        }
    }
}
