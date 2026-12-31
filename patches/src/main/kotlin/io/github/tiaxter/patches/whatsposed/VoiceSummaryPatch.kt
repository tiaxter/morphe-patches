package io.github.tiaxter.patches.whatsposed

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.listApkEntries
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.readXml
import app.morphe.patcher.patch.resourceFile
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.resourceXml

private const val EXTENSION_PACKAGE = "io.github.tiaxter.extension.whatsposed.summary"
private const val EXTENSION_CLASS = "Lio/github/tiaxter/extension/whatsposed/summary/VoiceSummary;"
private const val RESOURCES = "whatsposed/summary"

// llama.cpp is too slow on 32-bit processors, and their apps cannot use enough memory
private const val ARCHITECTURE = "arm64-v8a"
private val LIBRARIES = listOf(
    "libsummary_jni.so", "libsummary_i8mm_jni.so",
    // LiteRT-LM, for the models on the graphics processor
    "liblitertlm_jni.so", "libLiteRt.so", "libLiteRtClGlAccelerator.so"
)

/** Of the phone, for the graphics processor. */
private val SYSTEM_LIBRARIES = listOf("libOpenCL.so", "libvndksupport.so")

private const val UNOBFUSCATOR = "Lcom/wmods/wppenhacer/xposed/core/devkit/Unobfuscator;"
private const val MESSAGE = "Lcom/wmods/wppenhacer/xposed/core/components/FMessageWpp;"
private const val CLASS_LOADER = "Ljava/lang/ClassLoader;"

private val voiceSummaryResourcePatch = resourcePatch {
    execute {
        val architectures = listApkEntries("lib/").map { it.split('/')[1] }.distinct()
        if (ARCHITECTURE !in architectures) {
            throw PatchException("Summaries need an APK for $ARCHITECTURE, but this one is for $architectures")
        }
        for (name in LIBRARIES) {
            val path = "$RESOURCES/lib/$ARCHITECTURE/$name"
            if (!hasBundled(path)) {
                throw PatchException("$name is not in the patches file: run native/build-summary.sh before building it")
            }
            val library = resourceFile("lib/$ARCHITECTURE/$name", false)
            library.parentFile.mkdirs()
            bundled(path).use { input -> library.outputStream().use { input.copyTo(it) } }
        }

        addStrings(RESOURCES)
        readXml(bundled("$RESOURCES/values/arrays.xml")).use { source ->
            resourceXml("res/values/arrays.xml").use { arrays ->
                source.root.children.forEach { arrays.root.appendCopy(it) }
            }
        }
        addTranscriptionPreferences(RESOURCES)

        resourceXml("AndroidManifest.xml").use { manifest ->
            val application = manifest.root.children("application").single()
            val declared = application.children("uses-native-library").mapNotNull { it.attribute("android:name") }
            for (name in SYSTEM_LIBRARIES - declared.toSet()) {
                application.appendChild("uses-native-library") {
                    setAttribute("android:name", name)
                    setAttribute("android:required", "false")
                }
            }
            application.appendChild("service") {
                setAttribute("android:name", "$EXTENSION_PACKAGE.SummaryService")
                // WhatsApp uses it. It answers to no other app
                setAttribute("android:exported", "true")
                // Android can close it when the memory of the model is needed, without closing anything else
                setAttribute("android:process", ":summary")
            }
        }
    }
}

@Suppress("unused")
val voiceSummaryPatch = patch(
    name = "Voice message summary",
    description = "Adds two buttons next to voice messages, to transcribe them and to summarize them on the device. " +
        "The model is chosen in the settings of WhatsPosed and downloaded the first time (0.5 to 5 GB). " +
        "Needs a 64-bit phone with at least 4 GB of memory, or 8 GB for the best model.",
    default = true
) {
    compatibleWith(COMPATIBILITY_WHATSPOSED, COMPATIBILITY_WHATSPOSED_BUSINESS)

    // Also brings the extension
    dependsOn(tinyAsrPatch, voiceSummaryResourcePatch)

    execute {
        checkReflection()
        checkMethod(
            UNOBFUSCATOR, "loadConversationAdapterGetViewMethod", listOf(CLASS_LOADER), "Ljava/lang/reflect/Method;"
        )
        checkMethod(UNOBFUSCATOR, "loadTranscriptionTextField", listOf(CLASS_LOADER), "Ljava/lang/reflect/Field;")
        checkMethod(
            UNOBFUSCATOR, "loadTranscriptionRequestConstructor", listOf(CLASS_LOADER),
            "Ljava/lang/reflect/Constructor;"
        )
        checkMethod(
            UNOBFUSCATOR, "loadTranscriptionEligibleMethod", listOf(CLASS_LOADER), "Ljava/lang/reflect/Method;"
        )
        checkMethod(
            UNOBFUSCATOR, "loadTranscriptionEnqueueMethod", listOf(CLASS_LOADER), "Ljava/lang/reflect/Method;"
        )
        checkMethod(MESSAGE, "getMediaFile", listOf(), "Ljava/io/File;")
        checkMethod(MESSAGE, "<init>", listOf("Ljava/lang/Object;"))
        checkMethod(MESSAGE, "getRowId", listOf(), "J")

        installWithTranscription(EXTENSION_CLASS)

        MediaFragmentFingerprint.let {
            val findPreference = it.instructionMatches.last().methodReference!!
            it.method.addInstructions(
                it.instructionMatches.first().index,
                """
                    const-string t0, "summary_model"
                    invoke-virtual { p0, t0 }, $findPreference
                    move-result-object t0
                    invoke-static { t0 }, $EXTENSION_CLASS->removeUnusedModels(Ljava/lang/Object;)V
                """
            )
        }
    }
}
