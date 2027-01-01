package io.github.tiaxter.patches.whatsposed

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.resourceId

private const val YUKIHOOK = "Lcom/highcapable/yukihookapi"
private const val FUNCTION = "Lkotlin/jvm/functions/Function1;"
private const val HOOKER = "$YUKIHOOK/hook/core/YukiHookCreator\$ClassicMemberHooker;"
private const val PACKAGE_PARAM = "$YUKIHOOK/hook/param/PackageParam;"
private const val CORE = "Lcom/wmods/wppenhacer/xposed/core/WppCore;"
private const val COLORS = "Lcom/wmods/wppenhacer/utils/IColors;"
private const val USER_JID = "Lcom/wmods/wppenhacer/xposed/core/components/FMessageWpp\$UserJid;"
private const val UNOBFUSCATOR = "Lcom/wmods/wppenhacer/xposed/core/devkit/Unobfuscator;"
private const val MESSAGE = "Lcom/wmods/wppenhacer/xposed/core/components/FMessageWpp;"
private const val CLASS_LOADER = "Ljava/lang/ClassLoader;"

/** Calls `install` of [extensionClass] when WhatsPosed sets up the transcription in WhatsApp. */
internal fun installWithTranscription(extensionClass: String) {
    val knownStringId = "0x%x".format(resourceId(ResourceType.STRING, "transcription_provider"))
    val method = ApiKeyCheckFingerprint.method
    val feature = generateSequence(classDefByOrNull(method.definingClass)) { type ->
        type.superclass?.let(::classDefByOrNull)
    }.firstOrNull { type -> type.fields.any { it.type == "Landroid/content/SharedPreferences;" } }
        ?: throw PatchException("${method.definingClass} has no preferences")
    val loader = feature.fields.firstOrNull { it.type == "Ljava/lang/ClassLoader;" }
        ?: throw PatchException("$feature has no class loader")
    val preferences = feature.fields.first { it.type == "Landroid/content/SharedPreferences;" }

    method.addInstructions(
        0,
        """
            iget-object t0, p0, $loader
            iget-object t1, p0, $preferences
            const t2, $knownStringId
            invoke-static { p0, t0, t1, t2 }, $extensionClass->install(Ljava/lang/Object;Ljava/lang/ClassLoader;Landroid/content/SharedPreferences;I)V
        """
    )
}

/** What WhatsPosedBridge of the extension finds by name. */
internal fun checkReflection() {
    checkMethod(
        PACKAGE_PARAM, "hook\$default", listOf(PACKAGE_PARAM, "Ljava/lang/reflect/Member;", FUNCTION)
    )
    checkMethod(HOOKER, "before", listOf(FUNCTION))
    checkMethod(HOOKER, "after", listOf(FUNCTION))
    val invocation = checkField("$YUKIHOOK/hook/param/HookParam;", "param")
    checkField(invocation, "instance", "Ljava/lang/Object;")
    checkField(invocation, "args", "[Ljava/lang/Object;")

    checkField("Lkotlin/Unit;", "INSTANCE")
    checkMethod(FUNCTION, "invoke", listOf("Ljava/lang/Object;"), "Ljava/lang/Object;")

    checkMethod(CORE, "getCurrentConversation", listOf(), "Landroid/app/Activity;")
    checkMethod(CORE, "getCurrentUserJid", listOf(), USER_JID)
    checkMethod(
        CORE, "sendRawMessageSilent", listOf("Ljava/lang/String;", "Ljava/lang/String;", "Ljava/lang/Object;"), "Z"
    )
    checkField(USER_JID, "phoneJid", "Ljava/lang/Object;")
    checkField(USER_JID, "userJid", "Ljava/lang/Object;")

    checkField(COLORS, "colors", "Ljava/util/HashMap;")
    checkMethod(COLORS, "getFromIntColor", listOf("I", "Ljava/util/HashMap;"), "I")
}

/** What VoiceMessages of the extension finds by name. */
internal fun checkVoiceMessages() {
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
}

internal fun checkMethod(type: String, name: String, parameters: List<String>, returnType: String? = null) {
    val exists = classDefByOrNull(type)?.methods?.any {
        it.name == name && it.parameterTypes.map(CharSequence::toString) == parameters &&
            (returnType == null || it.returnType == returnType) && isPublic(it.accessFlags)
    }
    if (exists != true) throw PatchException("$type->$name(${parameters.joinToString("")}) not found")
}

/** Returns the type of the field. */
internal fun checkField(type: String, name: String, fieldType: String? = null): String =
    classDefByOrNull(type)?.fields?.firstOrNull {
        it.name == name && (fieldType == null || it.type == fieldType) && isPublic(it.accessFlags)
    }?.type ?: throw PatchException("$type->$name not found")

private fun isPublic(accessFlags: Int) = accessFlags and 1 != 0
