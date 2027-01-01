package io.github.tiaxter.patches.whatsposed

import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourcePatch

private const val EXTENSION_CLASS = "Lio/github/tiaxter/extension/whatsposed/live/RecordTranscriber;"
private const val RESOURCES = "whatsposed/live"

private val liveTranscriptionResourcePatch = resourcePatch {
    // Its settings come first
    dependsOn(tinyAsrResourcePatch)

    execute {
        addStrings(RESOURCES)
        addTranscriptionPreferences(RESOURCES)
    }
}

@Suppress("unused")
val liveTranscriptionPatch = patch(
    name = "Live transcription while recording",
    description = "While a voice message is being recorded in WhatsApp, shows its text in a small window, with " +
        "buttons to send it as text instead and to choose the language. It uses the transcription provider " +
        "selected in WhatsPosed.",
    default = true
) {
    compatibleWith(COMPATIBILITY_WHATSPOSED, COMPATIBILITY_WHATSPOSED_BUSINESS)

    // Also brings the extension, and tinyasr for live audio
    dependsOn(tinyAsrPatch, liveTranscriptionResourcePatch)

    execute {
        checkReflection()
        installWithTranscription(EXTENSION_CLASS)
    }
}
