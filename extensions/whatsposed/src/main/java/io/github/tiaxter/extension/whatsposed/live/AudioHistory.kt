package io.github.tiaxter.extension.whatsposed.live

/** The audio of the recording, to transcribe it again in another language. In memory only, and not without limit. */
internal class AudioHistory {

    private var pieces = ArrayList<ShortArray>()
    private var size = 0

    /** Whether the recording is longer than what is kept: then its text so far cannot be redone. */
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

    fun pieces(): List<FloatArray> = pieces.map { piece -> FloatArray(piece.size) { piece[it] / 32768f } }

    fun clear() {
        pieces = ArrayList()
        size = 0
    }

    private companion object {
        // 20 MB
        private const val MAX_SAMPLES = 10 * 60 * LiveTranscriber.SAMPLE_RATE
    }
}
