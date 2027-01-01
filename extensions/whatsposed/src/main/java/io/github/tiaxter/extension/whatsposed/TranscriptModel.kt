package io.github.tiaxter.extension.whatsposed

import android.content.SharedPreferences
import io.github.tiaxter.extension.whatsposed.parakeet.Parakeet
import org.json.JSONObject

/**
 * The line below a transcript with the model that wrote it, if it is turned on. WhatsApp saves it with the transcript, so
 * it stays when the setting or the provider change.
 */
internal object TranscriptModel {

    private const val PREFERENCE = "transcription_model"
    private const val SEPARATOR = "\n\n— "

    const val TINYASR = "tinyasr"
    const val PARAKEET = "Parakeet"
    private const val GROQ = "Whisper (Groq)"
    private const val ASSEMBLY_AI = "AssemblyAI"

    private val lines = listOf(TINYASR, PARAKEET, GROQ, ASSEMBLY_AI).map { SEPARATOR + it }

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
        Parakeet.PROVIDER -> PARAKEET
        else -> ASSEMBLY_AI
    }

    /** Only what was said. */
    fun remove(transcript: String): String =
        lines.firstOrNull(transcript::endsWith)?.let(transcript::removeSuffix) ?: transcript
}
