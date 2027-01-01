package io.github.tiaxter.patches.whatsposed

import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourcePatch

private const val EXTENSION_CLASS = "Lio/github/tiaxter/extension/whatsposed/replay/VoiceReplay;"
private const val RESOURCES = "whatsposed/replay"

private val voiceReplayResourcePatch = resourcePatch {
    // Its settings come first
    dependsOn(tinyAsrResourcePatch)

    execute {
        addStrings(RESOURCES)
        addTranscriptionPreferences(RESOURCES)
    }
}

@Suppress("unused")
val voiceReplayPatch = patch(
    name = "Listen from the transcript",
    description = "A tap on a sentence in the transcript of a voice message plays the message from there. " +
        "Works with every transcription provider, for the messages transcribed after adding it.",
    default = true
) {
    compatibleWith(COMPATIBILITY_WHATSPOSED, COMPATIBILITY_WHATSPOSED_BUSINESS)

    // Also brings the extension, and saves the times of the words
    dependsOn(tinyAsrPatch, voiceReplayResourcePatch)

    execute {
        checkReflection()
        checkVoiceMessages()
        installWithTranscription(EXTENSION_CLASS)
    }
}
