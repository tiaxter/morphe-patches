package io.github.tiaxter.extension.whatsposed.live

/** The audio of the recording, to transcribe it again if needed. In memory only, and not without limit. */
internal class AudioHistory {

    private var pieces = ArrayList<ShortArray>()
    private var size = 0

    /** How many pieces there are, for [removeFirst]. */
    val count get() = pieces.size

    /** Whether there was more audio than what is kept: then nothing is, until [clear]. */
    var isIncomplete = false
        private set

    fun add(audio: FloatArray) {
        if (isIncomplete) return
        if (size + audio.size > MAX_SAMPLES) {
            clear()
            isIncomplete = true
            return
        }
        pieces.add(ShortArray(audio.size) { (audio[it] * 32767f).coerceIn(-32768f, 32767f).toInt().toShort() })
        size += audio.size
    }

    fun pieces(): List<FloatArray> = pieces.map(::toFloats)

    /** The first [count] pieces, as they are now. They are converted one at a time. */
    fun first(count: Int): Sequence<FloatArray> = pieces.take(count).asSequence().map(::toFloats)

    /** How many samples the first [count] pieces have. */
    fun samples(count: Int) = pieces.take(count).sumOf { it.size }

    fun removeFirst(count: Int) {
        val removed = pieces.subList(0, minOf(count, pieces.size))
        size -= removed.sumOf { it.size }
        removed.clear()
    }

    /** Starts again from here. */
    fun clear() {
        pieces = ArrayList()
        size = 0
        isIncomplete = false
    }

    private fun toFloats(piece: ShortArray) = FloatArray(piece.size) { piece[it] / 32768f }

    private companion object {
        // 20 MB
        private const val MAX_SAMPLES = 10 * 60 * LiveTranscriber.SAMPLE_RATE
    }
}
