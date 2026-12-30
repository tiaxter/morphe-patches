package io.github.tiaxter.patches.hinge

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

private const val EXPORT_CLASS = "$EXTENSION/ChatExport;"
private const val ARRAY_LIST = "Ljava/util/ArrayList;"

@Suppress("unused")
val exportChatsPatch = patch(
    name = "Export chats",
    description = "Adds \"Export chat\" to the menu of a chat, to save that chat or all of them as text in " +
        "Download/Hinge. Only the messages that Hinge has on the device are exported. " +
        "Hinge may detect a modified app and limit the account.",
    default = true
) {
    compatibleWith(COMPATIBILITY_HINGE)

    dependsOn(hingeBridgePatch)

    execute {
        bridgeMenuItem()

        ChatHeaderFingerprint.method.addInstructions(
            0, "invoke-static/range { p1 .. p1 }, $EXPORT_CLASS->onChatDrawn(Ljava/lang/String;)V"
        )

        ChatHeaderStateConstructorFingerprint.method.let {
            // Every parameter before the entries takes one register, and p0 is the state itself
            val parameters = it.parameterList
            val items = parameters.indexOf(ARRAY_LIST)
            if (parameters.take(items).any { type -> type == "J" || type == "D" }) {
                throw PatchException("$it has other parameters")
            }
            val register = "p${items + 1}"
            it.addInstructions(
                0, "invoke-static/range { $register .. $register }, $EXPORT_CLASS->onMenuCreated($ARRAY_LIST)V"
            )
        }

        // Hinge throws an exception for an entry that is not its own, so this returns before that
        ChatMenuClickFingerprint.let {
            val match = it.instructionMatches.first()
            val item = match.getInstruction<OneRegisterInstruction>().registerA
            it.method.addInstructionsWithLabels(
                match.index + 1,
                """
                    invoke-static/range { v$item .. v$item }, $EXPORT_CLASS->onMenuItemClicked($OBJECT)$OBJECT
                    move-result-object v$item
                    if-nez v$item, :hinge
                    return-object v$item
                    :hinge
                    check-cast v$item, ${ChatMenuItemFingerprint.originalClassDef.type}
                """
            )
        }
    }
}

/** An entry has a title, which is a text of Hinge, and whether it is red. */
private fun bridgeMenuItem() {
    val item = ChatMenuItemFingerprint.originalClassDef.type
    val text = RawTextFingerprint.originalClassDef
    requireConstructor(text.type, "Ljava/lang/String;")
    requireConstructor(item, text.superclass!!, "Z")
    bridge(
        "createMenuItem",
        """
            new-instance v0, ${text.type}
            invoke-direct { v0, p0 }, ${text.type}-><init>(Ljava/lang/String;)V
            new-instance v1, $item
            const/4 v2, 0x0
            invoke-direct { v1, v0, v2 }, $item-><init>(${text.superclass}Z)V
            return-object v1
        """
    )
}
