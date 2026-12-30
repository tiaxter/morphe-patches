package io.github.tiaxter.patches.hinge

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.resourceId
import app.morphe.patcher.util.addMethod
import app.morphe.patcher.util.getMutableMethod
import app.morphe.patcher.util.getReference
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

internal const val EXTENSION = "Lio/github/tiaxter/extension/hinge"
internal const val HISTORY_CLASS = "$EXTENSION/HistoryPatch;"
internal const val BRIDGE_CLASS = "$EXTENSION/HingeBridge;"
internal const val OBJECT = "Ljava/lang/Object;"
private const val LIKED_CONTENT = "Lco/hinge/domain/ApiLikedContent;"

/** What both patches need: the profile on the screen, and the code of Hinge that the extension calls. */
internal val hingeBridgePatch = patch {
    compatibleWith(COMPATIBILITY_HINGE)

    extendWith("extensions/hinge.mpe")

    execute {
        val profileMethod = findProfileMethod()

        bridgeModels()
        bridgeCompose()

        // Before super.onCreate(), which can already draw a profile
        AppActivityFingerprint.method.addInstructions(
            0, "invoke-static/range { p0 .. p0 }, $HISTORY_CLASS->onActivityCreated(Landroid/app/Activity;)V"
        )
        ClearDatabaseFingerprint.method.addInstructions(
            0, "invoke-static { }, $HISTORY_CLASS->onLogout()V"
        )
        // Without an action, Hinge does not show the like buttons
        profileMethod.addInstructions(
            0,
            """
                invoke-static/range { p0 .. p7 }, $HISTORY_CLASS->onProfileDrawn(${OBJECT.repeat(5)}Z${OBJECT.repeat(2)})$OBJECT
                move-result-object p6
                check-cast p6, $FUNCTION1
            """
        )
    }
}

/**
 * Writes [method], which draws a round button like "skip". [action] puts what it does in v0, and [size] puts its size
 * in v3. [modifier] puts its modifier in v3, or is null for none. They can use v0 to v7. [label] and [icon] are methods
 * of the extension.
 */
internal fun bridgeButton(
    method: String, action: String, size: String, modifier: String?, composer: String, label: String, icon: String
) {
    val buttons = ProfileButtonsFingerprint.originalMethod
    val button = ProfileButtonsFingerprint.instructionMatches.last().methodReference!!
    val parameters = button.parameterTypes.map(CharSequence::toString)
    val sizeType = buttons.parameterList[1]
    // The flags are those of the "skip" button, which has the same parameters. 8 is the default modifier
    val defaults = if (modifier == null) "0x1f8" else "0x1f0"
    bridge(
        method,
        """
            $size
            check-cast v3, $sizeType
            new-instance v2, ${parameters[2]}
            invoke-direct { v2, v3 }, ${parameters[2]}-><init>($sizeType)V
            ${modifier ?: "const/4 v3, 0x0"}
            $action
            check-cast v0, $FUNCTION0
            invoke-static { }, $HISTORY_CLASS->$label()Ljava/lang/String;
            move-result-object v1
            const/4 v4, 0x0
            const/4 v5, 0x0
            const/4 v6, 0x0
            const/4 v7, 0x0
            invoke-static { }, $HISTORY_CLASS->$icon()Ljava/lang/Object;
            move-result-object v8
            check-cast v8, ${parameters[8]}
            move-object/from16 v9, $composer
            check-cast v9, ${buttons.parameterList[8]}
            const/high16 v10, 0x30000000
            const/16 v11, $defaults
            invoke-static/range { v0 .. v11 }, $button
            return-void
        """
    )
}

/** Draws the drawable of Hinge that has the versions [icon]_small, _medium and _large. */
internal fun bridgeIcon(method: String, icon: String) {
    val iconType = IconFingerprint.originalMethod.returnType
    val drawIcon = DrawIconFingerprint.originalMethod
    val composer = ProfileButtonsFingerprint.originalMethod.parameterList[8]
    val (small, medium, large) = listOf("small", "medium", "large").map {
        "0x%x".format(resourceId(ResourceType.DRAWABLE, "${icon}_$it"))
    }
    bridge(
        method,
        """
            move-object/from16 v0, p0
            check-cast v0, ${drawIcon.parameterList[0]}
            new-instance v1, $iconType
            const/4 v2, 0x1
            const v3, $small
            const v4, $medium
            const v5, $large
            invoke-direct { v1, v2, v3, v4, v5 }, $iconType-><init>(ZIII)V
            const/4 v2, 0x0
            const/4 v3, 0x0
            move-object/from16 v4, p1
            check-cast v4, $composer
            and-int/lit8 v5, p2, 0xe
            const/4 v6, 0x6
            invoke-static/range { v0 .. v6 }, $drawIcon
            return-void
        """
    )
}

/** Tells the extension that a patch was applied. */
internal fun enable(flag: String) = bridge(flag, "const/4 v0, 0x1\nreturn v0")

/** The function that draws every profile, which [ProfileScreenFingerprint] calls. */
private fun findProfileMethod() = ProfileScreenFingerprint.originalMethod.let { screen ->
    val profile = screen.parameterList.first()
    val reference = screen.instructions.firstNotNullOfOrNull { instruction ->
        instruction.getReference<MethodReference>()?.takeIf {
            it.definingClass == screen.definingClass && it.parameterTypes.size > screen.parameterTypes.size &&
                it.parameterTypes.first().toString() == profile
        }
    } ?: throw PatchException("$screen does not draw the profile")
    val parameters = reference.parameterTypes.map(CharSequence::toString)
    // The extension uses the action of the like buttons, 6, and the screen, 7
    if (parameters[5] != "Z" || parameters[6] != FUNCTION1) throw PatchException("$reference has other parameters")
    enumConstant(parameters[7], DISCOVER)
    reference.getMutableMethod()
}

/** The classes that Hinge keeps the profiles and the ratings in. */
private fun bridgeModels() {
    val subject = SubjectProfileFingerprint.originalClassDef
    val constructor = subject.methods.single { it.name == "<init>" }
    val subjectFields = constructorFields(subject, constructor.parameterTypes.size)
    val profile = ProfileFingerprint.originalClassDef
    val profileField = subjectFields.firstOrNull { it.type == profile.type }
        ?: throw PatchException("$subject has no $profile")
    val media = SubjectMediaFingerprint.originalClassDef
    // id, userId, position, cdnId, photoUrl, thumbnailUrl, width, height, videoUrl
    val mediaFields = constructorFields(media, 9)
    val photoUrl = mediaFields[4]
    val videoUrl = mediaFields[8]
    val rating = PendingRatingFingerprint.originalClassDef
    // id, subjectId, sessionId, rating, origin, source, token, hasPairing, created, content, initiatedWith,
    // topPhotoContentId, data, sentTime, ratingId
    val ratingFields = constructorFields(rating, 15)
    val kind = ratingFields[3]
    if (kind.type != "Lco/hinge/domain/entities/PendingRating\$Rating;") throw PatchException("$rating has no kind")
    for (name in listOf("Like", "Note")) enumConstant(kind.type, name)

    bridge(
        "getId",
        """
            check-cast p0, ${subject.type}
            iget-object p0, p0, $profileField
            iget-object p0, p0, ${constructorFields(profile, 1).single()}
            return-object p0
        """
    )
    bridge(
        "getName",
        """
            check-cast p0, ${subject.type}
            invoke-virtual { p0 }, ${ProfileNameFingerprint.originalMethod}
            move-result-object p0
            return-object p0
        """
    )
    bridge("getProfileClass", "const-class v0, ${subject.type}\nreturn-object v0")
    bridge("getProfileFields", "const-string v0, \"${subjectFields.joinToString(",") { it.name }}\"\nreturn-object v0")
    val models = MODELS.map { (name, fingerprint) -> "$name=${fingerprint.originalClassDef.type.javaName}" }
    bridge("getModels", "const-string v0, \"${models.joinToString(",")}\"\nreturn-object v0")
    bridge("getMediaClass", "const-class v0, ${media.type}\nreturn-object v0")
    bridge("getPhotoUrl", "check-cast p0, ${media.type}\niget-object p0, p0, $photoUrl\nreturn-object p0")
    bridge("getVideoUrl", "check-cast p0, ${media.type}\niget-object p0, p0, $videoUrl\nreturn-object p0")
    bridge("getRatedId", "check-cast p0, ${rating.type}\niget-object p0, p0, ${ratingFields[1]}\nreturn-object p0")
    bridge("getRatingKind", "check-cast p0, ${rating.type}\niget-object p0, p0, $kind\nreturn-object p0")
    bridge("getRatingId", "check-cast p0, ${rating.type}\niget-object p0, p0, ${ratingFields[14]}\nreturn-object p0")
    bridgeLikedContent(rating.type, ratingFields[9])
}

/** What a like is about, and the message with it: [content] of a rating, which is null if there is none. */
private fun bridgeLikedContent(rating: String, content: FieldReference) {
    if (content.type != LIKED_CONTENT) throw PatchException("$rating has no $LIKED_CONTENT")
    val comment = jsonField(LIKED_CONTENT, "comment")
    if (comment.type != STRING) throw PatchException("$comment is not a text")
    bridge(
        "getComment",
        """
            check-cast p0, $rating
            iget-object v0, p0, $content
            if-eqz v0, :none
            iget-object v0, v0, $comment
            return-object v0
            :none
            const/4 v0, 0x0
            return-object v0
        """
    )

    // A like is about one of these. The others have no such text or photo
    fun bridgeFirst(name: String, vararg paths: Pair<String, String>) {
        val reads = paths.mapIndexed { i, (kind, value) ->
            val liked = jsonField(LIKED_CONTENT, kind)
            val field = jsonField(liked.type, value)
            if (field.type != STRING) throw PatchException("$field is not a text")
            """
                iget-object v1, v0, $liked
                if-eqz v1, :next_$i
                iget-object v1, v1, $field
                return-object v1
                :next_$i
            """.trimIndent()
        }
        bridge(
            name,
            "check-cast p0, $rating\niget-object v0, p0, $content\nif-eqz v0, :none\n" +
                reads.joinToString("\n") + "\n:none\nconst/4 v0, 0x0\nreturn-object v0"
        )
    }
    bridgeFirst(
        "getLikedPhoto",
        "photo" to "url", "video" to "thumbnail", "videoPrompt" to "thumbnailUrl", "ephemeralAnswer" to "photoUrl",
    )
    bridgeFirst(
        "getLikedQuestion",
        "prompt" to "question", "voicePrompt" to "question", "endorsement" to "promptText",
        "ephemeralAnswer" to "promptText",
    )
    bridgeFirst(
        "getLikedAnswer",
        "prompt" to "answer", "promptPoll" to "selectedOption", "dateIdea" to "selectedIdea",
        "endorsement" to "textContent", "ephemeralAnswer" to "answerText",
    )
}

/** The field of a class that Hinge writes to JSON, by its name there: the class that writes it is not obfuscated. */
private fun jsonField(type: String, name: String): FieldReference {
    val adapter = "${type.removeSuffix(";")}JsonAdapter;"
    val instructions = classDefByOrNull(adapter)?.methods?.singleOrNull { it.name == "toJson" }?.instructions?.toList()
        ?: throw PatchException("$adapter does not write JSON")
    val index = instructions.indexOfFirst { it.getReference<StringReference>()?.string == name }
    if (index < 0) throw PatchException("$type has no $name")
    return instructions.drop(index).firstNotNullOfOrNull { instruction ->
        instruction.getReference<FieldReference>()?.takeIf { it.definingClass == type }
    } ?: throw PatchException("$type has no field for $name")
}

private fun bridgeCompose() {
    val buttons = ProfileButtonsFingerprint.originalMethod
    val button = ProfileButtonsFingerprint.instructionMatches.last().methodReference!!
    val buttonParameters = button.parameterTypes.map(CharSequence::toString)
    val sizeType = buttons.parameterList[1]
    val composer = buttons.parameterList[8]
    val iconLambda = buttonParameters[8]
    requireConstructor(buttonParameters[2], sizeType)

    val composeView = ComposeViewFingerprint.originalMethod
    val composable = composeView.parameterList[1]
    requireConstructor(composable, "Ljava/lang/Object;", "I", "Z")

    // What Hinge expects each lambda of the extension to be
    for ((name, type) in listOf(
        "OpenHistory" to FUNCTION0, "DownloadMedia" to FUNCTION0, "NoAction" to FUNCTION1,
        "ProfileContent" to FUNCTION2, "HistoryIcon" to iconLambda, "DownloadIcon" to iconLambda
    )) {
        implementLambda(name, type)
    }

    bridge(
        "createComposable",
        """
            new-instance v0, $composable
            const/4 v1, 0x1
            invoke-direct { v0, p0, p1, v1 }, $composable-><init>(Ljava/lang/Object;IZ)V
            return-object v0
        """
    )

    val screen = ProfileScreenFingerprint.originalMethod
    val viewModel = ProfileViewModelFingerprint.originalMethod
    val viewModelScreen = viewModel.parameterList[0]
    val padding = classDefBy { type ->
        screen.parameterList[6] in type.interfaces && type.methods.any {
            it.name == "<init>" && it.parameterList == listOf("F", "F", "F", "F")
        }
    }
    // Hinge replaces what is null here with its defaults, as long as the flags are 0
    bridge(
        "composeProfile",
        """
            move-object/from16 v12, p2
            check-cast v12, $composer
            sget-object v1, ${enumConstant(viewModelScreen, DISCOVER)}
            invoke-static { v1, v12 }, $viewModel
            move-result-object v1
            move-object/from16 v0, p0
            check-cast v0, ${screen.parameterList[0]}
            move-object/from16 v2, p1
            check-cast v2, $FUNCTION1
            const/4 v3, 0x0
            new-instance v6, ${padding.type}
            invoke-direct { v6, v3, v3, v3, v3 }, ${padding.type}-><init>(FFFF)V
            const/4 v4, 0x0
            const/4 v5, 0x0
            const/4 v7, 0x0
            const/4 v8, 0x0
            const/4 v9, 0x0
            const/4 v10, 0x0
            const/4 v11, 0x0
            const/4 v13, 0x0
            const/4 v14, 0x0
            invoke-static/range { v0 .. v14 }, $screen
            return-void
        """
    )

    // The default parameters are those that every screen of Hinge uses
    bridge(
        "createComposeView",
        """
            check-cast p1, $composable
            const/4 v0, 0x7
            invoke-static { p0, p1, v0 }, $composeView
            move-result-object p0
            return-object p0
        """
    )
    bridge(
        "disposeComposeView",
        """
            check-cast p0, $COMPOSE_VIEW
            invoke-virtual { p0 }, ${DisposeComposeViewFingerprint.originalMethod}
            return-void
        """
    )
}

/** Makes a class of Lambdas implement [type], the interface that Hinge expects it to have. */
internal fun implementLambda(name: String, type: String) {
    val lambda = mutableClassDefBy("$EXTENSION/Lambdas\$$name;")
    val invoke = lambda.methods.single { it.name == "invoke" }
    val implemented = classDefByOrNull(type)?.methods?.any {
        it.name == invoke.name && it.parameterList == invoke.parameterList && it.returnType == invoke.returnType
    }
    if (implemented != true) throw PatchException("$type is not the interface of $name")
    lambda.interfaces.add(type)
}

/** The name that Class.forName() takes. */
private val String.javaName get() = removeSurrounding("L", ";").replace('/', '.')

private val PUT_OPCODES = setOf(Opcode.IPUT, Opcode.IPUT_BOOLEAN, Opcode.IPUT_OBJECT, Opcode.IPUT_WIDE)

/** Writes the body of a method of HingeBridge. */
internal fun bridge(name: String, smali: String) {
    val bridge = mutableClassDefBy(BRIDGE_CLASS)
    val stub = bridge.methods.single { it.name == name }
    bridge.methods.remove(stub)
    bridge.addMethod(
        name = name,
        accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
        returnType = stub.returnType,
        parameters = stub.parameterList,
        smali = smali
    )
}

/** The fields that the first [count] parameters of the longest constructor are saved in, in the same order. */
private fun constructorFields(type: ClassDef, count: Int): List<FieldReference> {
    val constructor = type.methods.filter { it.name == "<init>" && AccessFlags.PUBLIC.isSet(it.accessFlags) }
        .filterNot { AccessFlags.SYNTHETIC.isSet(it.accessFlags) }
        .maxBy { it.parameterTypes.size }
    val fields = constructor.instructions
        .filter { it.opcode in PUT_OPCODES }
        .mapNotNull { it.getReference<FieldReference>() }
        .filter { it.definingClass == type.type }
        .take(count)
    if (fields.map { it.type } != constructor.parameterList.take(count)) {
        throw PatchException("$constructor does not save its parameters in order")
    }
    return fields
}

/** The field of a constant of an enum, by the name that the source code of Hinge gives it. */
internal fun enumConstant(type: String, name: String): FieldReference {
    val initializer = classDefByOrNull(type)?.methods?.firstOrNull { it.name == "<clinit>" }
        ?: throw PatchException("$type is not an enum")
    val instructions = initializer.instructions.toList()
    val index = instructions.indexOfFirst { it.getReference<StringReference>()?.string == name }
    if (index < 0) throw PatchException("$type has no $name")
    return instructions.drop(index).firstNotNullOfOrNull { instruction ->
        instruction.getReference<FieldReference>()?.takeIf { it.type == type }
    } ?: throw PatchException("$type has no field for $name")
}

internal fun requireConstructor(type: String, vararg parameters: String) {
    val exists = classDefByOrNull(type)?.methods?.any {
        it.name == "<init>" && it.parameterList == parameters.toList() && AccessFlags.PUBLIC.isSet(it.accessFlags)
    }
    if (exists != true) throw PatchException("$type has no constructor with ${parameters.joinToString("")}")
}
