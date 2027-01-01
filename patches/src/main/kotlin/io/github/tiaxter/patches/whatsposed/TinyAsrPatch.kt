package io.github.tiaxter.patches.whatsposed

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.resourceId
import app.morphe.patcher.util.addMethod
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

private const val EXTENSION_CLASS = "Lio/github/tiaxter/extension/whatsposed/TinyAsrPatch;"
private const val UTILS_CLASS = "Lcom/wmods/wppenhacer/xposed/utils/Utils;"
private const val MULTI_SELECT_CLASS = "Landroidx/preference/MultiSelectListPreference;"

@Suppress("unused")
val tinyAsrPatch = patch(
    name = "tinyasr transcription",
    description = "Adds tinyasr as a transcription provider: voice messages are transcribed on the device, " +
        "with no API key and without sending the audio anywhere.",
    default = true
) {
    compatibleWith(COMPATIBILITY_WHATSPOSED, COMPATIBILITY_WHATSPOSED_BUSINESS)

    dependsOn(tinyAsrResourcePatch)

    extendWith("extensions/whatsposed.mpe")

    execute {
        // Any string of the module tells the extension the package of its resources.
        val knownStringId = "0x%x".format(resourceId(ResourceType.STRING, "transcription_provider"))

        // Without an API key, transcription is still on when the provider is tinyasr.
        val preferencesField = ApiKeyCheckFingerprint.let {
            val field = it.instructionMatches.first().fieldReference!!
            val moveResult = it.instructionMatches.last()
            val register = moveResult.getInstruction<OneRegisterInstruction>().registerA
            it.method.addInstructions(
                moveResult.index + 1,
                """
                    iget-object t0, p0, $field
                    invoke-static { v$register, t0 }, $EXTENSION_CLASS->isApiKeyMissing(ZLandroid/content/SharedPreferences;)Z
                    move-result v$register
                """
            )
            field
        }

        addModelName()

        requireMethod(UTILS_CLASS, "getApplication", "Landroid/app/Application;")
        TranscribeAudioFingerprint.method.addInstructions(
            0,
            """
                invoke-static { }, $UTILS_CLASS->getApplication()Landroid/app/Application;
                move-result-object t0
                invoke-static { t0 }, $EXTENSION_CLASS->setApplication(Landroid/app/Application;)V
                invoke-static { p2 }, $EXTENSION_CLASS->isSelected(Ljava/lang/String;)Z
                move-result t0
                if-eqz t0, :other_provider
                iget-object t0, p0, $preferencesField
                invoke-static { }, $UTILS_CLASS->getApplication()Landroid/app/Application;
                move-result-object t1
                const t2, $knownStringId
                invoke-static { p1, t0, t1, t2 }, $EXTENSION_CLASS->transcribe(Ljava/io/File;Landroid/content/SharedPreferences;Landroid/app/Application;I)Lorg/json/JSONObject;
                move-result-object t0
                return-object t0
                :other_provider
                nop
            """
        )

        addLanguagesSetting(knownStringId)
    }
}

/** Shows the model below the transcripts of the providers of WhatsPosed. The extension does it for the other ones. */
private fun addModelName() {
    val method = TranscribeAudioFingerprint.method
    val returns = method.implementation!!.instructions.withIndex()
        .filter { it.value.opcode == Opcode.RETURN_OBJECT }
        .map { it.index to (it.value as OneRegisterInstruction).registerA }
    if (returns.isEmpty()) throw PatchException("$method returns nothing")
    // From the last one, because what is added moves those after it. The return is replaced to keep the jumps to it
    for ((index, register) in returns.asReversed()) {
        method.replaceInstruction(
            index,
            "invoke-static/range { v$register .. v$register }, " +
                "$EXTENSION_CLASS->addModel(Lorg/json/JSONObject;)Lorg/json/JSONObject;"
        )
        method.addInstructions(
            index + 1,
            """
                move-result-object v$register
                return-object v$register
            """
        )
    }
}

private fun addLanguagesSetting(knownStringId: String) {
    MediaFragmentFingerprint.let {
        val findPreference = it.instructionMatches.last().methodReference!!
        it.method.addInstructions(
            it.instructionMatches.first().index,
            """
                const-string t0, "tinyasr_languages"
                invoke-virtual { p0, t0 }, $findPreference
                move-result-object t0
                invoke-static { t0 }, $EXTENSION_CLASS->setUpLanguages(Ljava/lang/Object;)V
            """
        )
    }

    // The entries are set by the extension, by the name of these fields.
    val multiSelect = mutableClassDefBy(MULTI_SELECT_CLASS)
    for (name in listOf("mEntries", "mEntryValues")) {
        if (multiSelect.fields.none { it.name == name && it.type == "[Ljava/lang/CharSequence;" }) {
            throw PatchException("$MULTI_SELECT_CLASS has no field $name")
        }
    }
    val values = multiSelect.fields.firstOrNull { it.name == "mValues" }
        ?: throw PatchException("$MULTI_SELECT_CLASS has no field mValues")
    requireMethod("Landroidx/preference/Preference;", "getSummary", "Ljava/lang/CharSequence;")
    val context = classDefByOrNull("Landroidx/preference/Preference;")!!.fields
        .firstOrNull { it.type == "Landroid/content/Context;" }
        ?: throw PatchException("Preference has no Context")
    if (multiSelect.methods.any { it.name == "getSummary" }) {
        throw PatchException("$MULTI_SELECT_CLASS already has getSummary")
    }
    // R8 removed setSummaryProvider, so the summary is overridden instead.
    multiSelect.addMethod(
        name = "getSummary",
        returnType = "Ljava/lang/CharSequence;",
        smali = """
            invoke-super { p0 }, Landroidx/preference/Preference;->getSummary()Ljava/lang/CharSequence;
            move-result-object v0
            iget-object v1, p0, $values
            iget-object v2, p0, $context
            const v3, $knownStringId
            invoke-static { p0, v0, v1, v2, v3 }, $EXTENSION_CLASS->getSummary(Ljava/lang/Object;Ljava/lang/CharSequence;Ljava/util/Set;Landroid/content/Context;I)Ljava/lang/CharSequence;
            move-result-object v0
            return-object v0
        """
    )
}

private fun requireMethod(type: String, name: String, returnType: String) {
    val exists = classDefByOrNull(type)?.methods?.any {
        it.name == name && it.parameterTypes.isEmpty() && it.returnType == returnType
    }
    if (exists != true) throw PatchException("$type->$name()$returnType not found")
}
