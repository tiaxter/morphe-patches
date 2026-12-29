package io.github.tiaxter.patches.whatsposed

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.listApkEntries
import app.morphe.patcher.patch.readXml
import app.morphe.patcher.patch.resourceFile
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.resourceXml
import java.io.InputStream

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

        for (directory in listOf("values", "values-it")) {
            readXml(bundled("$directory/strings.xml")).use { source ->
                resourceXml("res/$directory/strings.xml").use { strings ->
                    source.root.children.forEach { added ->
                        val existing = strings.resourceOrNull(added.attribute("name")!!)
                        if (existing == null) strings.root.appendCopy(added) else existing.text = added.text
                    }
                }
            }
        }

        readXml(bundled("xml/preferences.xml")).use { source ->
            resourceXml("res/xml/fragment_media.xml").use { screen ->
                val provider = screen.elements().first { element ->
                    KEY_ATTRIBUTES.any { element.attribute(it) == "transcription_provider" }
                }
                source.root.children.forEachIndexed { offset, preference ->
                    provider.parent!!.insertCopy(provider.index + 1 + offset, preference)
                }
            }
        }

        val architectures = listApkEntries("lib/").map { it.split('/')[1] }.distinct()
        val supported = architectures.filter { hasBundled("lib/$it/$LIBRARY") }
        if (supported.isEmpty()) {
            throw PatchException("No native library of tinyasr for the architectures of the APK: $architectures")
        }
        supported.forEach { architecture ->
            val library = resourceFile("lib/$architecture/$LIBRARY", false)
            library.parentFile.mkdirs()
            bundled("lib/$architecture/$LIBRARY").use { input ->
                library.outputStream().use { input.copyTo(it) }
            }
        }
    }
}

private val KEY_ATTRIBUTES = listOf("app:key", "android:key")

private object Bundle

private fun hasBundled(path: String) = Bundle::class.java.classLoader.getResource("$RESOURCES/$path") != null

private fun bundled(path: String): InputStream =
    Bundle::class.java.classLoader.getResourceAsStream("$RESOURCES/$path")
        ?: throw PatchException("$path is missing from the patches file")
