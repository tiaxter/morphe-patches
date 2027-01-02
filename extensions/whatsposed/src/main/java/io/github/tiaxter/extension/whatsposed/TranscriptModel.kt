package io.github.tiaxter.extension.whatsposed

import android.content.SharedPreferences
import io.github.tiaxter.extension.whatsposed.speech.SpeechModel
import org.json.JSONObject

/**
 * The line below a transcript with the model that wrote it, if it is turned on. WhatsApp saves it with the transcript, so
 * it stays when the setting or the provider change.
 */
internal object TranscriptModel {

    private const val PREFERENCE = "transcription_model"
    private const val SEPARATOR = "\n\n— "

    const val TINYASR = "tinyasr"
    const val GROQ = "Whisper (Groq)"
    private const val ASSEMBLY_AI = "AssemblyAI"

    private val lines = (SpeechModel.entries.map { it.title } + listOf(TINYASR, GROQ, ASSEMBLY_AI)).map { SEPARATOR + it }

    /** Adds the line to the "text" of [result]. The words have their place before it. */
    fun add(result: JSONObject, model: String, preferences: SharedPreferences): JSONObject {
        val text = result.optString("text").trim()
        // Without words, the transcription failed
        if (text.isNotEmpty() && preferences.getBoolean(PREFERENCE, false)) result.put("text", text + SEPARATOR + model)
        return result
    }

    /** The name of a [provider] of WhatsPosed. */
    fun nameOf(provider: String?) = when (provider) {
        "groq" -> GROQ
        TinyAsrPatch.PROVIDER -> TINYASR
        else -> SpeechModel.of(provider)?.title ?: ASSEMBLY_AI
    }

    /**
     * The words with a lower confidence are uncertain. With synthetic Italian voices, clean and with noise, 6-7 out
     * of 10 of those of Parakeet and 4-7 out of 10 of those of tinyasr were wrong. With real ones in noise, 5 out of 10
     * of Cohere and 6 out of 10 of GigaAM, which is less sure of everything. Not measured for AssemblyAI. Groq has no
     * confidence.
     */
    fun sureFrom(model: String) = when (model) {
        SpeechModel.PARAKEET.title -> 0.7
        SpeechModel.COHERE.title -> 0.6
        else -> 0.5
    }

    /** The name at the end of [transcript], if it is there. */
    fun find(transcript: String): String? = lines.firstOrNull(transcript::endsWith)?.removePrefix(SEPARATOR)

    /** Only what was said. */
    fun remove(transcript: String): String =
        lines.firstOrNull(transcript::endsWith)?.let(transcript::removeSuffix) ?: transcript
}
