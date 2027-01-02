package io.github.tiaxter.patches.whatsposed

import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourcePatch

private const val EXTENSION_CLASS = "Lio/github/tiaxter/extension/whatsposed/replay/UncertainWords;"
private const val RESOURCES = "whatsposed/uncertain"

private val uncertainWordsResourcePatch = resourcePatch {
    // Its settings come first
    dependsOn(tinyAsrResourcePatch)

    execute {
        addStrings(RESOURCES)
        addTranscriptionPreferences(RESOURCES)
    }
}

@Suppress("unused")
val uncertainWordsPatch = patch(
    name = "Underline uncertain words",
    description = "Underlines the words in the transcript of a voice message that may be wrong. " +
        "Works with the models on the device and AssemblyAI, for the messages transcribed after adding it.",
    default = true
) {
    compatibleWith(COMPATIBILITY_WHATSPOSED, COMPATIBILITY_WHATSPOSED_BUSINESS)

    // Also brings the extension, and saves which words are uncertain
    dependsOn(tinyAsrPatch, uncertainWordsResourcePatch)

    execute {
        checkReflection()
        checkVoiceMessages()
        installWithTranscription(EXTENSION_CLASS)
    }
}
