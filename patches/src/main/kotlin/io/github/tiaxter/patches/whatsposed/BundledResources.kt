package io.github.tiaxter.patches.whatsposed

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.readXml
import app.morphe.patcher.patch.resourceFile
import app.morphe.patcher.patch.resourceXml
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

/** Adds the preferences in [directory] of the patches file below the choice of the transcription provider. */
internal fun addTranscriptionPreferences(directory: String) {
    readXml(bundled("$directory/xml/preferences.xml")).use { source ->
        resourceXml("res/xml/fragment_media.xml").use { screen ->
            val provider = screen.elements().first { element ->
                KEY_ATTRIBUTES.any { element.attribute(it) == "transcription_provider" }
            }
            source.root.children.forEachIndexed { offset, preference ->
                provider.parent!!.insertCopy(provider.index + 1 + offset, preference)
            }
        }
    }
}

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
