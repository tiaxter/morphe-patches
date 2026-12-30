package io.github.tiaxter.patches.hinge

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.getReference
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

@Suppress("unused")
val downloadPhotosPatch = patch(
    name = "Download photos",
    description = "Adds a button next to the like button of each photo and video in Discover, and to those of the " +
        "profiles in chats and \"Profile history\", to download it to the gallery. " +
        "Hinge may detect a modified app and limit the account.",
    default = true
) {
    compatibleWith(COMPATIBILITY_HINGE)

    dependsOn(hingeBridgePatch)

    execute {
        enable("isDownloadEnabled")

        val modifier = ProfileButtonsFingerprint.originalMethod.parameterList[7]
        val size = enumConstant(ProfileButtonsFingerprint.originalMethod.parameterList[1], "Medium")
        bridgeIcon("composeDownloadIcon", "ic_arrow_down")
        // The modifier already puts it in the corner. The space is at its end and below it, as for the like button
        bridgeButton(
            "composeDownloadButton",
            size = "sget-object v3, $size",
            modifier = """
                move-object/from16 v3, p2
                check-cast v3, $modifier
                const/4 v4, 0x0
                const/4 v5, 0x0
                move/from16 v6, p1
                const/high16 v7, 0x41200000
                invoke-static/range { v3 .. v7 }, ${findPadding(modifier)}
                move-result-object v3
            """,
            composer = "p3",
            action = "move-object/from16 v0, p0",
            label = "getDownloadLabel",
            icon = "getDownloadIcon"
        )
        addToPhotos(modifier)
        ChatProfileFingerprint.method.addInstructions(
            0, "invoke-static/range { p0 .. p0 }, $HISTORY_CLASS->onChatProfileDrawn($OBJECT)V"
        )
    }
}

/** Calls the extension after the like button of a photo, which Hinge also calls when it then shows none. */
private fun addToPhotos(modifier: String) {
    val media = SubjectMediaFingerprint.originalClassDef.superclass
    val composer = ProfileButtonsFingerprint.originalMethod.parameterList[8]
    val method = PhotoCardFingerprint.method
    // state, media, ..., modifier, composer, flags
    val likeButtons = method.instructions.withIndex().filter { (_, instruction) ->
        instruction.opcode == Opcode.INVOKE_STATIC_RANGE && instruction.getReference<MethodReference>()?.let {
            val parameters = it.parameterTypes.map(CharSequence::toString)
            // The caption has the same parameters, but its state is a boolean
            it.returnType == "V" && parameters.size == 6 && parameters[0] != "Z" && parameters[1] == media &&
                parameters[3] == modifier && parameters[4] == composer && parameters[5] == "I"
        } == true
    }
    val (index, instruction) = likeButtons.singleOrNull()
        ?: throw PatchException("$method has ${likeButtons.size} like buttons")
    // The extension reads the name of the state
    enumConstant(instruction.getReference<MethodReference>()!!.parameterTypes.first().toString(), "NonLikable")
    val first = (instruction as RegisterRangeInstruction).startRegister
    method.addInstructions(
        index + 1,
        "invoke-static/range { v$first .. v${first + 4} }, $HISTORY_CLASS->onMediaDrawn(${OBJECT.repeat(5)})V"
    )
}

/** Modifier.padding(start, top, end, bottom). Others have the same parameters, so it is found by what it creates. */
private fun findPadding(modifier: String): Method {
    fun createsPadding(method: Method) = method.instructionsOrEmpty().any { instruction ->
        instruction.opcode == Opcode.NEW_INSTANCE &&
            classDefByOrNull(instruction.getReference<TypeReference>()!!.type)?.methods?.any { constructor ->
                constructor.name == "<init>" && constructor.parameterList == listOf("F", "F", "F", "F", FUNCTION1) &&
                    constructor.instructionsOrEmpty().any {
                        it.getReference<StringReference>()?.string == "Padding must be non-negative"
                    }
            } == true
    }

    fun isPadding(method: Method) = AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == modifier &&
        method.parameterList == listOf(modifier, "F", "F", "F", "F") && createsPadding(method)

    return classDefBy { type -> type.methods.any(::isPadding) }.methods.single(::isPadding)
}

private fun Method.instructionsOrEmpty() = implementation?.instructions ?: emptyList()
