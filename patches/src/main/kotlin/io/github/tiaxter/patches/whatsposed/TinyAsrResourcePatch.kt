package io.github.tiaxter.patches.whatsposed

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.listApkEntries
import app.morphe.patcher.patch.resourceFile
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.resourceXml

private const val RESOURCES = "whatsposed/tinyasr"
private const val PROVIDER = "tinyasr"
private const val LIBRARY = "libtinyasr_jni.so"

/** Adds the settings, the strings and the native library of tinyasr. */
internal val tinyAsrResourcePatch = resourcePatch {
    execute {
        resourceXml("res/values/arrays.xml").use { arrays ->
            val values = arrays.resource("transcription_provider_values")
            if (values.children.any { it.text == PROVIDER }) {
                throw PatchException("This version of WhatsPosed already includes tinyasr: the patch is not needed")
            }
            values.appendChild("item") { text = PROVIDER }
            arrays.resource("transcription_provider_entries")
                .appendChild("item") { text = "@string/tinyasr_provider" }
        }

        addStrings(RESOURCES)
        addTranscriptionPreferences(RESOURCES)

        val architectures = listApkEntries("lib/").map { it.split('/')[1] }.distinct()
        val supported = architectures.filter { hasBundled("$RESOURCES/lib/$it/$LIBRARY") }
        if (supported.isEmpty()) {
            throw PatchException("No native library of tinyasr for the architectures of the APK: $architectures")
        }
        supported.forEach { architecture ->
            val library = resourceFile("lib/$architecture/$LIBRARY", false)
            library.parentFile.mkdirs()
            bundled("$RESOURCES/lib/$architecture/$LIBRARY").use { input ->
                library.outputStream().use { input.copyTo(it) }
            }
        }
    }
}
