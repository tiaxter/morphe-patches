package io.github.tiaxter.patches.whatsposed

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.readXml
import app.morphe.patcher.patch.resourceFile
import app.morphe.patcher.patch.resourceXml
import app.morphe.patcher.xml.ResourceXml
import app.morphe.patcher.xml.XmlElement
import java.io.InputStream

private val KEY_ATTRIBUTES = listOf("app:key", "android:key")

/** Adds the strings in [directory] of the patches file, or replaces those that exist. */
internal fun addStrings(directory: String) {
    for (values in listOf("values", "values-it")) {
        readXml(bundled("$directory/$values/strings.xml")).use { source ->
            resourceXml("res/$values/strings.xml").use { strings ->
                source.root.children.forEach { added ->
                    val existing = strings.resourceOrNull(added.attribute("name")!!)
                    if (existing == null) strings.root.appendCopy(added) else existing.text = added.text
                }
            }
        }
    }
}

/** The group of the settings for the transcription, which [addTranscriptionPreferences] makes. */
private const val TRANSCRIPTION_GROUP = "transcription_settings"

/** What is in that group, in this order, with the settings of WhatsPosed. Others that patches add come before these. */
private val TRANSCRIPTION_KEYS = listOf(
    "audio_transcription",
    "transcription_provider",
    "assemblyai_key",
    "groq_api_key",
    "tinyasr_languages",
    "tinyasr_updates",
    "auto_transcription",
    "transcript_replay",
    "transcript_uncertain",
    "live_transcription",
    "transcription_model",
)

/** Adds the preferences in [directory] of the patches file to the group of the transcription, in the media settings. */
internal fun addTranscriptionPreferences(directory: String) {
    readXml(bundled("$directory/xml/preferences.xml")).use { source ->
        resourceXml("res/xml/fragment_media.xml").use { screen ->
            val group = screen.preferenceOrNull(TRANSCRIPTION_GROUP) ?: screen.addTranscriptionGroup()
            source.root.children.forEach { group.appendCopy(it) }
            // Moves each one to the end, so they end up in the order of the list
            for (preference in TRANSCRIPTION_KEYS.mapNotNull(screen::preferenceOrNull)) {
                group.appendCopy(preference)
                preference.remove()
            }
            // WhatsPosed chooses the icons from words in the titles, which not all of these have
            group.children.forEach { it.setAttribute("app:icon", "@drawable/ic_media") }
            // The chosen one, instead of what the setting is for
            screen.preferenceOrNull("transcription_provider")!!.setAttribute("app:summary", "%s")
        }
    }
}

/** Adds the groups of preferences in [directory] of the patches file below the one of the transcription. */
internal fun addPreferenceGroups(directory: String) {
    readXml(bundled("$directory/xml/preferences.xml")).use { source ->
        resourceXml("res/xml/fragment_media.xml").use { screen ->
            val transcription = screen.preferenceOrNull(TRANSCRIPTION_GROUP)
                ?: throw PatchException("The settings of the transcription are missing")
            source.root.children.forEachIndexed { offset, group ->
                screen.root.insertCopy(transcription.index + 1 + offset, group)
            }
        }
    }
}

private fun ResourceXml.addTranscriptionGroup(): XmlElement {
    val provider = preferenceOrNull("transcription_provider")
        ?: throw PatchException("WhatsPosed has no setting for the transcription provider")
    // The group of the audio settings
    val audio = generateSequence(provider) { it.parent }.first { it.parent == root }
    return root.insertChild(audio.index + 1, "PreferenceCategory") {
        setAttribute("app:key", TRANSCRIPTION_GROUP)
        setAttribute("app:title", "@string/transcription_settings")
        setAttribute("app:icon", "@drawable/ic_media")
    }
}

private fun ResourceXml.preferenceOrNull(key: String): XmlElement? =
    elements().firstOrNull { element -> KEY_ATTRIBUTES.any { element.attribute(it) == key } }

/** Adds to the APK the libraries [names] in [directory] of the patches file, which [script] builds. */
internal fun addLibraries(directory: String, architecture: String, names: List<String>, script: String) {
    for (name in names) {
        val path = "$directory/$name"
        if (!hasBundled(path)) {
            throw PatchException("$name is not in the patches file: run $script before building it")
        }
        val library = resourceFile("lib/$architecture/$name", false)
        library.parentFile.mkdirs()
        bundled(path).use { input -> library.outputStream().use { input.copyTo(it) } }
    }
}

private object Bundle

internal fun hasBundled(path: String) = Bundle::class.java.classLoader.getResource(path) != null

internal fun bundled(path: String): InputStream =
    Bundle::class.java.classLoader.getResourceAsStream(path)
        ?: throw PatchException("$path is missing from the patches file")
