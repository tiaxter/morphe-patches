package io.github.tiaxter.extension.whatsposed.unread

import android.util.Log

/** The names of people and groups, from the code of WhatsPosed. The patch checks what is used. */
internal class Contacts(feature: Any) {
    private val loader = feature.javaClass.classLoader
    private val jid = Class.forName(JID, true, loader).getConstructor(String::class.java)
    private val contact = Class.forName(CONTACT, true, loader)
    private val find = contact.getMethod("getWaContactFromJid", jid.declaringClass)
    private val displayName = contact.getMethod("getDisplayName")
    private val ownName = contact.getMethod("getWaName")

    /** The saved name of [rawJid], or the one that the person chose. Blocks. */
    fun name(rawJid: String): String? = try {
        find.invoke(null, jid.newInstance(rawJid))?.let { found ->
            listOf(displayName, ownName).firstNotNullOfOrNull { method ->
                (method.invoke(found) as String?)?.trim()?.ifEmpty { null }
            }
        }
    } catch (e: ReflectiveOperationException) {
        Log.w("UnreadSummary", "No name", e)
        null
    }

    private companion object {
        private const val JID = "com.wmods.wppenhacer.xposed.core.components.FMessageWpp\$UserJid"
        private const val CONTACT = "com.wmods.wppenhacer.xposed.core.components.WaContactWpp"
    }
}
