package io.github.tiaxter.patches.hinge

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.Opcode

private const val STATS_CLASS = "$EXTENSION/StatsPatch;"

/** The buttons above the user's own profile: scope, row scope, onPreferences, onSettings, composer, flags. */
private object ProfileHeaderFingerprint : Fingerprint(
    isStatic = true,
    returnType = "V",
    parameters = listOf("L", "L", FUNCTION0, FUNCTION0, "L", "I"),
    filters = listOf(
        string("HeaderDatingPreferencesButton"),
        // scope, onClick, label, modifier, ..., enabled, style, icon, composer, flags, default parameters
        methodCall(
            opcode = Opcode.INVOKE_STATIC_RANGE,
            parameters = listOf(
                "L", FUNCTION0, "Ljava/lang/String;", "L", FUNCTION1, "Z", "L", "L", "L", "I", "I",
            ),
            returnType = "V",
        ),
        string("HeaderSettingsButton"),
    )
)

/** The likes that the user received, as the server sends them. */
private object LikesResponseFingerprint : Fingerprint(
    definingClass = "Lco/hinge/domain/models/likesyou/LikesResponse;",
    name = "<init>",
)

/** Converts a match that the server sent to what the database saves. */
private object ConvertMatchFingerprint : Fingerprint(
    isStatic = true,
    parameters = listOf("Lco/hinge/domain/models/subjects/Match;", "Ljava/time/Clock;"),
)

@Suppress("unused")
val profileStatisticsPatch = patch(
    name = "Profile statistics",
    description = "Adds a button above your own profile that shows when you receive likes, how many people reply to " +
        "you, and which photos and prompts bring matches. The statistics stay on the device and are deleted on " +
        "logout. Hinge may detect a modified app and limit the account.",
    default = true
) {
    compatibleWith(COMPATIBILITY_HINGE)

    dependsOn(hingeBridgePatch)

    execute {
        AppActivityFingerprint.method.addInstructions(
            0, "invoke-static/range { p0 .. p0 }, $STATS_CLASS->onActivityCreated(Landroid/app/Activity;)V"
        )
        ClearDatabaseFingerprint.method.addInstructions(0, "invoke-static { }, $STATS_CLASS->onLogout()V")
        // Hinge deletes likes and matches from its database, so they are copied each time that it gets them
        for (fingerprint in listOf(LikesResponseFingerprint, ConvertMatchFingerprint)) {
            fingerprint.method.addInstructions(0, "invoke-static { }, $STATS_CLASS->onSync()V")
        }
        addHeaderButton()
    }
}

private fun addHeaderButton() {
    val header = ProfileHeaderFingerprint.originalMethod
    val button = ProfileHeaderFingerprint.instructionMatches[1].methodReference!!
    val parameters = button.parameterTypes.map(CharSequence::toString)
    if (parameters[0] != header.parameterList[0] || parameters[8] != header.parameterList[4]) {
        throw PatchException("$button is not a button of $header")
    }

    implementLambda("OpenStats", FUNCTION0)
    implementLambda("StatsIcon", parameters[7])
    // Vertical bars. Hinge has no icon of a chart
    bridgeIcon("composeStatsIcon", "ic_sound_wave")
    // The flags of a button of Hinge that has no modifier: it replaces the nulls with its defaults
    bridge(
        "composeHeaderButton",
        """
            move-object/from16 v0, p0
            check-cast v0, ${parameters[0]}
            invoke-static { }, $STATS_CLASS->getOpenAction()Ljava/lang/Object;
            move-result-object v1
            check-cast v1, $FUNCTION0
            invoke-static { }, $STATS_CLASS->getButtonLabel()Ljava/lang/String;
            move-result-object v2
            const/4 v3, 0x0
            const/4 v4, 0x0
            const/4 v5, 0x0
            const/4 v6, 0x0
            invoke-static { }, $STATS_CLASS->getIcon()Ljava/lang/Object;
            move-result-object v7
            check-cast v7, ${parameters[7]}
            move-object/from16 v8, p4
            check-cast v8, ${parameters[8]}
            const/4 v9, 0x0
            const/16 v10, 0x7fc
            invoke-static/range { v0 .. v10 }, $button
            return-void
        """
    )
    ProfileHeaderFingerprint.method.addInstructions(
        ProfileHeaderFingerprint.instructionMatches.first().index,
        "invoke-static/range { p0 .. p4 }, $BRIDGE_CLASS->composeHeaderButton(${OBJECT.repeat(5)})V"
    )
}
