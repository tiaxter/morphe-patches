package io.github.tiaxter.patches.whatsposed

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.listApkEntries
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.resourceXml

private const val EXTENSION_PACKAGE = "io.github.tiaxter.extension.whatsposed.parakeet"
private const val EXTENSION_CLASS = "Lio/github/tiaxter/extension/whatsposed/parakeet/Parakeet;"
private const val RESOURCES = "whatsposed/parakeet"
private const val PROVIDER = "parakeet"

// The model needs almost a gigabyte of memory
private const val ARCHITECTURE = "arm64-v8a"
private val LIBRARIES = listOf("libparakeet_jni.so", "libsherpa-onnx-c-api.so", "libonnxruntime.so")

private val parakeetResourcePatch = resourcePatch {
    // Its provider comes first
    dependsOn(tinyAsrResourcePatch)

    execute {
        val architectures = listApkEntries("lib/").map { it.split('/')[1] }.distinct()
        if (ARCHITECTURE !in architectures) {
            throw PatchException("Parakeet needs an APK for $ARCHITECTURE, but this one is for $architectures")
        }
        addLibraries("$RESOURCES/lib/$ARCHITECTURE", ARCHITECTURE, LIBRARIES, "native/build-parakeet.sh")

        resourceXml("res/values/arrays.xml").use { arrays ->
            arrays.resource("transcription_provider_values").appendChild("item") { text = PROVIDER }
            arrays.resource("transcription_provider_entries")
                .appendChild("item") { text = "@string/parakeet_provider" }
        }
        addStrings(RESOURCES)

        resourceXml("AndroidManifest.xml").use { manifest ->
            manifest.root.children("application").single().appendChild("service") {
                setAttribute("android:name", "$EXTENSION_PACKAGE.ParakeetService")
                // WhatsApp uses it. It answers to no other app
                setAttribute("android:exported", "true")
                // Android can close it when the memory of the model is needed, without closing anything else
                setAttribute("android:process", ":parakeet")
            }
        }
    }
}

@Suppress("unused")
val parakeetPatch = patch(
    name = "Parakeet transcription",
    description = "Adds Parakeet by NVIDIA as a transcription provider: it works on the device like tinyasr, and makes " +
        "fewer mistakes, but its model is larger (670 MB, downloaded after choosing it). Knows 25 European languages. " +
        "Needs a 64-bit phone.",
    default = true
) {
    compatibleWith(COMPATIBILITY_WHATSPOSED, COMPATIBILITY_WHATSPOSED_BUSINESS)

    // Also brings the extension, and transcribes when Parakeet cannot
    dependsOn(tinyAsrPatch, parakeetResourcePatch)

    execute {
        MediaFragmentFingerprint.let {
            val findPreference = it.instructionMatches.last().methodReference!!
            it.method.addInstructions(
                it.instructionMatches.first().index,
                """
                    const-string t0, "transcription_provider"
                    invoke-virtual { p0, t0 }, $findPreference
                    move-result-object t0
                    invoke-static { t0 }, $EXTENSION_CLASS->removeUnusedModel(Ljava/lang/Object;)V
                """
            )
        }
    }
}
