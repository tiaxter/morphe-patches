package io.github.tiaxter.extension.whatsposed.summary

import android.util.Log
import android.view.ViewGroup
import android.widget.TextView
import io.github.tiaxter.extension.whatsposed.live.WhatsPosedBridge
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method

/** The voice messages in the open chat and their transcripts. The patch checks what is used of WhatsPosed. */
internal class VoiceMessages(private val bridge: WhatsPosedBridge, feature: Any, private val loader: ClassLoader) {

    class Message(val id: Long, val transcript: String)

    private val unobfuscator = Class.forName(UNOBFUSCATOR, true, feature.javaClass.classLoader)
    private val wrapper = Class.forName(MESSAGE, true, feature.javaClass.classLoader)
        .getConstructor(Any::class.java)
    private val rowId = wrapper.declaringClass.getMethod("getRowId")

    /** The field of the transcript, in the object that a voice message has in [media]. */
    private val transcript = (find("loadTranscriptionTextField") as Field).apply { isAccessible = true }
    private val messageType = (find("loadTranscriptionRequestConstructor") as Constructor<*>).parameterTypes.first()
    private val media = generateSequence<Class<*>>(messageType) { it.superclass }
        .flatMap { it.declaredFields.asSequence() }
        .first { it.type == transcript.declaringClass }
        .apply { isAccessible = true }

    /** Calls [onRows] on the main thread with the list or the row that WhatsApp has just filled. */
    fun observe(onRows: (ViewGroup) -> Unit) {
        // The row that is returned is not known here, but it is in the list right after
        bridge.hook(find("loadConversationAdapterGetViewMethod") as Method, isBefore = false) { _, arguments ->
            (arguments.lastOrNull { it is ViewGroup } as ViewGroup?)?.let(onRows)
        }
        // Not essential: a transcript that arrives later is also seen when the row is filled again
        try {
            bridge.hook(find("loadRefreshConversationMethod") as Method, isBefore = false) { _, arguments ->
                (arguments.firstOrNull() as? ViewGroup)?.let(onRows)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Updates of the rows are not available", e)
        }
    }

    /** The voice message in [row], if it is one with a transcript. */
    fun of(row: ViewGroup): Message? {
        val message = getMessage(row)?.invoke(row) ?: return null
        if (!messageType.isInstance(message)) return null
        val text = media.get(message)?.let { transcript.get(it) as String? }
        if (text.isNullOrBlank()) return null
        return Message(rowId.invoke(wrapper.newInstance(message)) as Long, text.trim())
    }

    fun isRow(view: ViewGroup) = getMessage(view) != null

    private val getters = HashMap<Class<*>, Method?>()

    private fun getMessage(view: ViewGroup): Method? = getters.getOrPut(view.javaClass) {
        generateSequence<Class<*>>(view.javaClass) { it.superclass }
            .flatMap { it.declaredMethods.asSequence() }
            .firstOrNull { it.name == "getFMessage" && it.parameterCount == 0 }
            ?.apply { isAccessible = true }
    }

    private fun find(name: String): Any =
        unobfuscator.getMethod(name, ClassLoader::class.java).invoke(null, loader)!!

    companion object {
        private const val TAG = "VoiceSummary"
        private const val UNOBFUSCATOR = "com.wmods.wppenhacer.xposed.core.devkit.Unobfuscator"
        private const val MESSAGE = "com.wmods.wppenhacer.xposed.core.components.FMessageWpp"

        // WhatsApp can shorten the transcript, or show it in parts
        private const val COMPARED_LENGTH = 24

        /** The view in [row] that shows [transcript]. */
        fun findTranscript(row: ViewGroup, transcript: String): TextView? {
            val start = normalize(transcript).take(COMPARED_LENGTH)
            val views = ArrayDeque<ViewGroup>().apply { add(row) }
            while (views.isNotEmpty()) {
                val group = views.removeFirst()
                for (i in 0 until group.childCount) {
                    val child = group.getChildAt(i)
                    if (child is TextView && child.isShown && normalize(child.text).startsWith(start)) return child
                    if (child is ViewGroup) views += child
                }
            }
            return null
        }

        private fun normalize(text: CharSequence) =
            text.toString().trim().trimStart('"', '“').replace(Regex("\\s+"), " ")
    }
}
