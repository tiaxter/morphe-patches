package io.github.tiaxter.patches.hinge

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.patch

@Suppress("unused")
val profileHistoryPatch = patch(
    name = "Profile history",
    description = "Adds a button above \"save for later\" that shows the profiles seen before in Discover, and " +
        "whether they were liked and with what message. The history stays on the device and is deleted on logout. " +
        "Hinge may detect a modified app and limit the account.",
    default = true
) {
    compatibleWith(COMPATIBILITY_HINGE)

    dependsOn(hingeBridgePatch)

    execute {
        enable("isHistoryEnabled")

        InsertRatingFingerprint.method.addInstructions(
            0, "invoke-static/range { p2 .. p2 }, $HISTORY_CLASS->onRating($OBJECT)V"
        )
        bridgeIcon("composeIcon", "ic_list")
        bridgeButton(
            "composeButton",
            size = "move-object/from16 v3, p0",
            modifier = null,
            composer = "p7",
            action = """
                invoke-static { }, $HISTORY_CLASS->getOpenAction()Ljava/lang/Object;
                move-result-object v0
            """,
            label = "getButtonLabel",
            icon = "getIcon"
        )
        // Above the "save for later" button, and outside the condition that hides it
        ProfileButtonsFingerprint.let {
            it.method.addInstructions(
                it.instructionMatches.first().index,
                "invoke-static/range { p1 .. p8 }, $BRIDGE_CLASS->composeButton(" +
                    "${OBJECT.repeat(4)}Ljava/lang/String;Ljava/lang/String;${OBJECT.repeat(2)})V"
            )
        }
    }
}
