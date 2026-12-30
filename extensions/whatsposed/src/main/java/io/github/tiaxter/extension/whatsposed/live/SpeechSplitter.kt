package io.github.tiaxter.extension.whatsposed.live

import kotlin.math.max
import kotlin.math.sqrt

/**
 * Decides where to cut the audio for providers that only take whole files: in pauses, so that no word is split,
 * and not too often, because every request counts towards the quota.
 */
internal object SpeechSplitter {

    private const val FRAME = LiveTranscriber.SAMPLE_RATE / 50

    private const val MIN_FRAMES = 3 * 50
    private const val MAX_FRAMES = 12 * 50
    private const val PAUSE_FRAMES = 20
    private const val MIN_SPEECH_FRAMES = 10
    private const val SEARCH_FRAMES = 3 * 50

    private const val MIN_THRESHOLD = 0.004f
    private const val PEAK_RATIO = 0.12f

    /** How many of the first [size] samples of [audio] to transcribe now; 0 to wait for more. */
    fun cut(audio: FloatArray, size: Int): Int {
        val levels = levels(audio, size)
        if (levels.size < MIN_FRAMES) return 0
        val threshold = threshold(levels)

        // The last pause, so that audio that piled up goes in one request
        var quiet = 0
        for (i in levels.indices.reversed()) {
            if (levels[i] >= threshold) {
                quiet = 0
                continue
            }
            quiet++
            if (quiet == PAUSE_FRAMES) {
                val middle = i + PAUSE_FRAMES / 2
                if (middle >= MIN_FRAMES) return middle * FRAME
                break
            }
        }
        if (levels.size < MAX_FRAMES) return 0

        // Nobody pauses: the quietest point near the end
        val quietest = (levels.size - SEARCH_FRAMES until levels.size - 2).minBy {
            levels[it] + levels[it + 1] + levels[it + 2]
        }
        return (quietest + 1) * FRAME
    }

    /** Speech recognition makes up words when there are none. */
    fun hasSpeech(audio: FloatArray, size: Int): Boolean {
        val levels = levels(audio, size)
        val threshold = threshold(levels)
        return levels.count { it >= threshold } >= MIN_SPEECH_FRAMES
    }

    private fun threshold(levels: FloatArray) = max(MIN_THRESHOLD, (levels.maxOrNull() ?: 0f) * PEAK_RATIO)

    private fun levels(audio: FloatArray, size: Int) = FloatArray(size / FRAME) { frame ->
        var sum = 0f
        for (i in frame * FRAME until (frame + 1) * FRAME) sum += audio[i] * audio[i]
        sqrt(sum / FRAME)
    }
}
