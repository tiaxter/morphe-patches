package io.github.tiaxter.patches.hinge

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.patch

@Suppress("unused")
val profileHistoryPatch = patch(
    name = "Profile history",
    description = "Adds a button above \"save for later\" that shows the profiles seen before in Discover, and " +
        "whether they were liked. The history stays on the device and is deleted on logout. " +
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
        addProfileButton("composeButton", action = "getOpenAction", label = "getButtonLabel", icon = "getIcon")
    }
}
