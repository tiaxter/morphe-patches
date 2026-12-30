package io.github.tiaxter.patches.hinge

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.patch

private const val BACKUP_CLASS = "$EXTENSION/Backup;"

@Suppress("unused")
val backupPatch = patch(
    name = "Back up history and statistics",
    description = "Saves what \"Profile history\" and \"Profile statistics\" collect in Download/Hinge each time you " +
        "leave Hinge, so that it is not lost if you uninstall it, and adds a button to their screens to export it, to " +
        "restore it or to turn the automatic backup off. The file is not encrypted and is not deleted on logout. " +
        "Hinge may detect a modified app and limit the account.",
    default = true
) {
    compatibleWith(COMPATIBILITY_HINGE)

    dependsOn(hingeBridgePatch)

    execute {
        enable("isBackupEnabled")

        AppActivityFingerprint.method.addInstructions(
            0, "invoke-static/range { p0 .. p0 }, $BACKUP_CLASS->onActivityCreated(Landroid/app/Activity;)V"
        )
    }
}
