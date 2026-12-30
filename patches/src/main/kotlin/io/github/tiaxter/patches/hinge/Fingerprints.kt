package io.github.tiaxter.patches.hinge

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterWithin
import app.morphe.patcher.InstructionLocation.MatchFirst
import app.morphe.patcher.StringComparisonType
import app.morphe.patcher.checkCast
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resourceLiteral
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method

// Hinge is obfuscated. Classes are found by what their toString() writes, and the rest from their types.

internal const val FUNCTION0 = "Lkotlin/jvm/functions/Function0;"
internal const val FUNCTION1 = "Lkotlin/jvm/functions/Function1;"
internal const val FUNCTION2 = "Lkotlin/jvm/functions/Function2;"
internal const val COMPOSE_VIEW = "Landroidx/compose/ui/platform/ComposeView;"
internal const val STRING = "Ljava/lang/String;"

internal const val DISCOVER = "Discover"

internal val Method.parameterList get() = parameterTypes.map(CharSequence::toString)

/** A person, with everything that the profile shows. */
internal object SubjectProfileFingerprint : Fingerprint(
    name = "toString",
    strings = listOf("SubjectProfile(profile="),
)

/** The details of a person: id, name and answers. */
internal object ProfileFingerprint : Fingerprint(
    name = "toString",
    strings = listOf("Profile(userId="),
)

internal object SubjectMediaFingerprint : Fingerprint(
    name = "toString",
    strings = listOf("SubjectMedia(id="),
)

/** A like, a skip or another rating that Hinge has to send. */
internal object PendingRatingFingerprint : Fingerprint(
    name = "toString",
    strings = listOf("PendingRating(id="),
)

/** The kinds of answer that a prompt takes. An enum has no toString(). */
private object ContentTypeFingerprint : Fingerprint(
    name = "<clinit>",
    strings = listOf("DateIdeas", "endorsement"),
)

private class ModelFingerprint(string: String) : Fingerprint(name = "toString", strings = listOf(string))

/**
 * The obfuscated classes that a profile can have. The history saves them by these names, which must not change:
 * it could no longer read what it saved.
 */
internal val MODELS: Map<String, Fingerprint> = mapOf(
    "Profile" to ProfileFingerprint,
    "SubjectMedia" to SubjectMediaFingerprint,
    "Bounds" to ModelFingerprint("Bounds(x1="),
    "PromptAndAnswer" to ModelFingerprint("PromptAndAnswer(prompt="),
    "Prompt" to ModelFingerprint("Prompt(id="),
    "SubjectAnswer" to ModelFingerprint("SubjectAnswer(id="),
    "LikedContent" to ModelFingerprint("LikedContent(id="),
    "SecondChanceData" to ModelFingerprint("SecondChanceData(userId="),
    "PassingThought" to ModelFingerprint("DbSubjectPassingThought(id="),
    "ActivePrompt" to ModelFingerprint("Active(promptId="),
    "PendingPrompt" to ModelFingerprint("Pending(promptId="),
    "PhotoAnswer" to ModelFingerprint("Photo(contentId="),
    "TextAnswer" to ModelFingerprint("Text(contentId="),
    "VideoAnswer" to ModelFingerprint("Video(contentId="),
    "VoiceAnswer" to ModelFingerprint("Voice(contentId="),
    "ConversationTip" to ModelFingerprint("ConversationTip(subjectId="),
    "ContentType" to ContentTypeFingerprint,
)

/** The name of the person, or an empty text if Hinge has the text "null". */
internal object ProfileNameFingerprint : Fingerprint(
    classFingerprint = SubjectProfileFingerprint,
    returnType = STRING,
    parameters = listOf(),
    filters = listOf(
        fieldAccess(opcode = Opcode.IGET_OBJECT, definingClass = "this"),
        fieldAccess(opcode = Opcode.IGET_OBJECT, type = STRING),
        string("null"),
    )
)

/** The SQL that adds a [PendingRatingFingerprint] to the database. */
internal object InsertRatingSqlFingerprint : Fingerprint(
    returnType = STRING,
    parameters = listOf(),
    strings = listOf(
        string("INSERT INTO `pending_ratings` (", StringComparisonType.STARTS_WITH)
    ),
)

/** Adds a rating to the database, before Hinge sends it: continuation, rating. */
internal object InsertRatingFingerprint : Fingerprint(
    returnType = "Ljava/lang/Object;",
    parameters = listOf("L", "Ljava/lang/Object;"),
    filters = listOf(checkCast({ PendingRatingFingerprint.originalClassDef.type }, MatchFirst())),
    custom = { _, classDef ->
        classDef.fields.any { it.type == InsertRatingSqlFingerprint.originalClassDef.type }
    }
)

/** The whole profile as in Discover, with a default for most of what it needs. */
internal object ProfileScreenFingerprint : Fingerprint(
    isStatic = true,
    returnType = "V",
    // profile, viewModel, callback, ..., contentPadding, ..., composer, flags, flags
    parameters = {
        listOf(
            SubjectProfileFingerprint.originalClassDef.type, "L", FUNCTION1, "L", "L", "L", "L", "L",
            FUNCTION2, FUNCTION2, "L", "L", "L", "I", "I",
        )
    },
)

/** Gets the view model of the profile: screen, composer. */
internal object ProfileViewModelFingerprint : Fingerprint(
    isStatic = true,
    returnType = { ProfileScreenFingerprint.originalMethod.parameterList[1] },
    parameters = listOf("L", "L"),
    custom = { method, _ ->
        // The composer is the last object of every composable
        method.parameterList[1] == ProfileScreenFingerprint.originalMethod.parameterList[12]
    }
)

/** The buttons next to a profile: "save for later", which can be hidden, and "skip". */
internal object ProfileButtonsFingerprint : Fingerprint(
    isStatic = true,
    returnType = "V",
    // showSnooze, size, onSnooze, tooltip, onSkip, snoozeLabel, skipLabel, modifier, composer, flags
    parameters = listOf("Z", "L", FUNCTION0, "L", FUNCTION0, STRING, STRING, "L", "L", "I"),
    filters = listOf(
        opcode(Opcode.IF_EQZ),
        string("discover_snooze_profile_button", MatchAfterWithin(5)),
        // onClick, label, size, modifier, ..., icon, composer, flags, default parameters
        methodCall(
            opcode = Opcode.INVOKE_STATIC_RANGE,
            parameters = listOf(FUNCTION0, STRING, "L", "L", FUNCTION1, STRING, STRING, "L", "L", "L", "I", "I"),
            returnType = "V",
        ),
    )
)

/** The clock of the "save for later" button. Only its type is used: the icons of the three sizes. */
internal object IconFingerprint : Fingerprint(
    isStatic = true,
    returnType = "L",
    parameters = listOf(),
    filters = listOf(resourceLiteral(ResourceType.DRAWABLE, "ic_clockclockwise_large")),
    custom = { method, _ ->
        classDefByOrNull(method.returnType)?.methods?.any {
            it.name == "<init>" && it.parameterList == listOf("Z", "I", "I", "I")
        } == true
    }
)

/** The profile of a match, next to the messages in a chat. */
internal object ChatProfileFingerprint : Fingerprint(
    isStatic = true,
    returnType = "V",
    // profile, ..., modifier, list state, padding, nudge, onNudge, ..., composer, flags
    parameters = {
        listOf(SubjectProfileFingerprint.originalClassDef.type, "Z", "L", "L", "L", "L", FUNCTION1, "L", "L", "I")
    },
)

/** What the top of a chat shows, with the entries of its menu. */
private object ChatHeaderStateFingerprint : Fingerprint(
    name = "toString",
    strings = listOf("ChatHeaderState(subjectFirstName="),
)

internal object ChatHeaderStateConstructorFingerprint : Fingerprint(
    definingClass = { ChatHeaderStateFingerprint.originalClassDef.type },
    name = "<init>",
    custom = { method, _ -> "Ljava/util/ArrayList;" in method.parameterList }
)

/** Draws the top of a chat: state, id of the person, entries of the menu, ..., composer, flags. */
internal object ChatHeaderFingerprint : Fingerprint(
    isStatic = true,
    returnType = "V",
    parameters = {
        listOf(ChatHeaderStateFingerprint.originalClassDef.type, STRING, "Ljava/util/List;", "L", "L", "L", "L", "I")
    },
)

/** An entry of the menu of a chat: title, whether it is red. */
internal object ChatMenuItemFingerprint : Fingerprint(
    name = "toString",
    strings = listOf("OverflowMenuItem(title="),
)

/** A text that is not in the resources. */
internal object RawTextFingerprint : Fingerprint(
    name = "toString",
    strings = listOf("Raw(rawString="),
)

/** What an entry of the menu of a chat does. The same method has other actions of Hinge, before and after it. */
internal object ChatMenuClickFingerprint : Fingerprint(
    name = "invoke",
    returnType = "Ljava/lang/Object;",
    parameters = listOf("Ljava/lang/Object;"),
    filters = listOf(
        checkCast({ ChatMenuItemFingerprint.originalClassDef.type }),
        string("No ChatMenuItem found for title: "),
    )
)

/** Draws a photo or a video of a profile, with its buttons. */
internal object PhotoCardFingerprint : Fingerprint(
    name = "invoke",
    returnType = "Ljava/lang/Object;",
    parameters = listOf("Ljava/lang/Object;", "Ljava/lang/Object;", "Ljava/lang/Object;"),
    strings = listOf("onLike", "onLike()V", "caption"),
)

/** Draws an icon in a button: scope, icon, modifier, color, composer, flags, default parameters. */
internal object DrawIconFingerprint : Fingerprint(
    isStatic = true,
    returnType = "V",
    parameters = {
        listOf(
            "L", IconFingerprint.originalMethod.returnType, ProfileButtonsFingerprint.originalMethod.parameterList[7], "L",
            ProfileScreenFingerprint.originalMethod.parameterList[12], "I", "I",
        )
    },
)

/** Creates a ComposeView with the theme of Hinge: context, content, default parameters. */
internal object ComposeViewFingerprint : Fingerprint(
    isStatic = true,
    returnType = COMPOSE_VIEW,
    parameters = listOf("Landroid/content/Context;", "L", "I"),
)

/** Stops the content of a ComposeView. */
internal object DisposeComposeViewFingerprint : Fingerprint(
    definingClass = { classDefBy(COMPOSE_VIEW).superclass!! },
    returnType = "V",
    parameters = listOf(),
    filters = listOf(methodCall(smali = "Landroid/view/View;->requestLayout()V")),
)

/** The database is only cleared when the user logs out. */
internal object ClearDatabaseFingerprint : Fingerprint(
    definingClass = "Lco/hinge/common/storage/db/Database_Impl;",
    name = "clearAllTables",
    returnType = "V",
    parameters = listOf(),
)

internal object AppActivityFingerprint : Fingerprint(
    definingClass = "Lco/hinge/app/ui/AppActivity;",
    name = "onCreate",
    returnType = "V",
    parameters = listOf("Landroid/os/Bundle;"),
)
