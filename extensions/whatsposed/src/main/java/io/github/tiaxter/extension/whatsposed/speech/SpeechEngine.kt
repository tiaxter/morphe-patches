package io.github.tiaxter.extension.whatsposed.speech

import java.io.Closeable
import java.io.File

/** A model in memory. Used by one thread at a time. */
internal interface SpeechEngine : Closeable {

    /**
     * Returns the words in the first [size] samples of [audio], which are at most [PieceReader.MAX_PIECE]. One of
     * [languages] is spoken, and the model knows all of them. The times are in seconds, from the start of [audio].
     */
    fun transcribe(audio: FloatArray, size: Int, languages: List<String>): List<SpokenWord>
}

/** [probability] is the one of its least sure part. [isJoined] if there is no space before it. */
internal class SpokenWord(
    val text: String, val start: Float, val end: Float, val probability: Float, val isJoined: Boolean = false
)

/** Joins the parts of the words, which models write one at a time. */
internal class WordBuilder(val start: Float, private val isJoined: Boolean) {

    private val text = StringBuilder()
    private var end = start
    private var probability = 1f

    fun add(part: String, end: Float, probability: Float) {
        text.append(part)
        this.end = maxOf(this.end, end)
        // Punctuation is often unsure, and nobody hears it
        if (part.any(Char::isLetterOrDigit)) this.probability = minOf(this.probability, probability)
    }

    fun build(start: Float = this.start, end: Float = this.end) =
        SpokenWord(text.toString(), start, end, probability, isJoined)
}

/** The tokens of a model of onnx-asr, in lines with the text and the number. */
internal fun readVocabulary(file: File): Map<Int, String> = file.useLines { lines ->
    lines.filter { ' ' in it }.associate { it.substringAfterLast(' ').toInt() to it.substringBeforeLast(' ') }
}

/** What the vocabularies have instead of a space. */
internal const val SPACE = '\u2581'
