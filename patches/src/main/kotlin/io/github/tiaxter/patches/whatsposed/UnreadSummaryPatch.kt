package io.github.tiaxter.patches.whatsposed

import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourcePatch

private const val EXTENSION_CLASS = "Lio/github/tiaxter/extension/whatsposed/unread/UnreadSummary;"
private const val COMPONENTS = "Lcom/wmods/wppenhacer/xposed/core/components"
private const val USER_JID = "$COMPONENTS/FMessageWpp\$UserJid;"
private const val CONTACT = "$COMPONENTS/WaContactWpp;"

private val unreadSummaryResourcePatch = resourcePatch {
    execute { addStrings("whatsposed/unread") }
}

@Suppress("unused")
val unreadSummaryPatch = patch(
    name = "Unread messages summary",
    description = "Adds \"Summarize unread messages\" to the menu of a chat selected in the list of WhatsApp, if it " +
        "shows the number of unread messages. The text messages are summarized on the device, without opening the " +
        "chat, by the model chosen for the voice message summaries.",
    default = true
) {
    compatibleWith(COMPATIBILITY_WHATSPOSED, COMPATIBILITY_WHATSPOSED_BUSINESS)

    // Brings the model, its service and its settings
    dependsOn(voiceSummaryPatch, unreadSummaryResourcePatch)

    execute {
        checkReflection()
        checkMethod(USER_JID, "<init>", listOf("Ljava/lang/String;"))
        checkMethod(CONTACT, "getWaContactFromJid", listOf(USER_JID), CONTACT)
        checkMethod(CONTACT, "getDisplayName", listOf(), "Ljava/lang/String;")
        checkMethod(CONTACT, "getWaName", listOf(), "Ljava/lang/String;")

        installWithTranscription(EXTENSION_CLASS)
    }
}
