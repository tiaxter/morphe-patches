package io.github.tiaxter.extension.whatsposed.speech

import java.io.File

/** Parakeet TDT 0.6B v3. It finds out by itself which language is spoken. */
internal class ParakeetEngine(directory: File, threads: Int) : SpeechEngine {

    private val handle = ParakeetNative.load(directory.path.toByteArray(), threads)

    override fun transcribe(audio: FloatArray, size: Int, languages: List<String>): List<SpokenWord> =
        String(ParakeetNative.transcribe(handle, audio, size)).lines().filter { it.isNotEmpty() }.map { line ->
            val (start, end, probability, text) = line.split(' ', limit = 4)
            SpokenWord(text, start.toFloat(), end.toFloat(), probability.toFloat())
        }

    override fun close() = ParakeetNative.free(handle)
}
