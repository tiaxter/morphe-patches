package io.github.tiaxter.patches.whatsposed

import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.resourceXml

private const val RESOURCES = "whatsposed/onnx-asr"

/** Where the libraries of Parakeet are too, because the same script builds them. */
private const val ARCHITECTURE = "arm64-v8a"
private const val LIBRARIES = "whatsposed/parakeet/lib/$ARCHITECTURE"

/** The names of the providers, in the order of the settings. */
private val PROVIDERS = listOf("cohere", "gigaam")

private val onnxAsrResourcePatch = resourcePatch {
    // Brings ONNX Runtime and the service, and checks the architecture. Its provider comes first
    dependsOn(parakeetResourcePatch)

    execute {
        addLibraries(LIBRARIES, ARCHITECTURE, listOf("libonnx_asr_jni.so"), "native/build-parakeet.sh")
        resourceXml("res/values/arrays.xml").use { arrays ->
            for (provider in PROVIDERS) {
                arrays.resource("transcription_provider_values").appendChild("item") { text = provider }
                arrays.resource("transcription_provider_entries")
                    .appendChild("item") { text = "@string/${provider}_provider" }
            }
        }
        addStrings(RESOURCES)
    }
}

@Suppress("unused")
val onnxAsrPatch = patch(
    name = "Cohere and GigaAM transcription",
    description = "Adds two transcription providers that work on the device and make fewer mistakes than Parakeet: " +
        "Cohere Transcribe 2 Nano (490 MB, 14 languages) and GigaAM Multilingual v2 (800 MB, 21 languages). The model " +
        "is downloaded after choosing it. Needs a 64-bit phone.",
    default = true
) {
    compatibleWith(COMPATIBILITY_WHATSPOSED, COMPATIBILITY_WHATSPOSED_BUSINESS)

    // Runs the models in the service of Parakeet
    dependsOn(parakeetPatch, onnxAsrResourcePatch)
}
