package io.github.tiaxter.extension.whatsposed.live

import android.app.Activity
import android.util.Log
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Member
import java.lang.reflect.Proxy

/**
 * The code of WhatsPosed that the extension uses, by reflection: it is not there when the extension is compiled.
 * The patch checks that everything named here exists, so a change in WhatsPosed is an error when patching.
 */
internal class WhatsPosedBridge(private val feature: Any) {

    private val loader = feature.javaClass.classLoader!!

    private val function = load("kotlin.jvm.functions.Function1")
    private val unit = load("kotlin.Unit").getField("INSTANCE").get(null)

    private val hook = load("com.highcapable.yukihookapi.hook.param.PackageParam").let {
        it.getMethod("hook\$default", it, Member::class.java, function)
    }
    private val hooker = load("com.highcapable.yukihookapi.hook.core.YukiHookCreator\$ClassicMemberHooker")
    private val before = hooker.getMethod("before", function)
    private val after = hooker.getMethod("after", function)

    private val param = load("com.highcapable.yukihookapi.hook.param.HookParam").getField("param")
    private val instance = param.type.getField("instance")
    private val arguments = param.type.getField("args")

    private val core = load("com.wmods.wppenhacer.xposed.core.WppCore")
    private val currentConversation = core.getMethod("getCurrentConversation")
    private val currentUserJid = core.getMethod("getCurrentUserJid")
    private val sendMessage =
        core.getMethod("sendRawMessageSilent", String::class.java, String::class.java, Any::class.java)

    private val colors = load("com.wmods.wppenhacer.utils.IColors")
    private val replacements = colors.getField("colors")
    private val replaceColor = colors.getMethod("getFromIntColor", Int::class.java, HashMap::class.java)

    /** What the theme of WhatsPosed shows instead of a [color] of WhatsApp. */
    fun themedColor(color: Int): Int = replaceColor.invoke(null, color, replacements.get(null)) as Int

    /** The chat that is open, if any. */
    fun currentConversation(): Activity? = currentConversation.invoke(null) as Activity?

    /** The recipient of the messages of the open chat, for [send]. */
    fun currentRecipient(): Any? {
        val jid = currentUserJid.invoke(null) ?: return null
        return listOf("phoneJid", "userJid").firstNotNullOfOrNull { jid.javaClass.getField(it).get(jid) }
    }

    /** Sends a text message. Blocks, and must not be called on the main thread. */
    fun send(recipient: Any, text: String): Boolean =
        sendMessage.invoke(null, recipient.toString(), text, recipient) as Boolean

    /** Runs [callback] around every call of [member]. What it throws does not reach WhatsApp. */
    fun hook(member: Member, isBefore: Boolean, callback: (instance: Any?, arguments: Array<*>) -> Unit) {
        val onCall = function1 { param ->
            try {
                val call = this.param.get(param)
                callback(instance.get(call), arguments.get(call) as? Array<*> ?: emptyArray<Any?>())
            } catch (e: Throwable) {
                Log.e(TAG, "Error in the hook of $member", e)
            }
        }
        val setUp = function1 { hooker -> (if (isBefore) before else after).invoke(hooker, onCall) }
        try {
            hook.invoke(null, feature, member, setUp)
        } catch (e: InvocationTargetException) {
            throw e.targetException
        }
    }

    /** A Kotlin lambda of the app: the Kotlin library of the extension is another one. */
    private fun function1(action: (Any?) -> Unit): Any =
        Proxy.newProxyInstance(loader, arrayOf(function)) { proxy, method, arguments ->
            when (method.name) {
                "invoke" -> {
                    action(arguments[0])
                    unit
                }

                "equals" -> proxy === arguments[0]
                "hashCode" -> System.identityHashCode(proxy)
                else -> "RecordTranscriber"
            }
        }

    private fun load(name: String): Class<*> = Class.forName(name, true, loader)

    private companion object {
        private const val TAG = "LiveTranscription"
    }
}
