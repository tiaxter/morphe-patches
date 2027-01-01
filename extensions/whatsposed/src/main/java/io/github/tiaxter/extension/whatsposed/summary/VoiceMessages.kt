package io.github.tiaxter.extension.whatsposed.summary

import android.text.Spanned
import android.text.style.ClickableSpan
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.tiaxter.extension.whatsposed.TranscriptModel
import io.github.tiaxter.extension.whatsposed.live.WhatsPosedBridge
import java.io.File
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method

/** The voice messages in the open chat, their transcripts and how to ask for one. The patch checks what is used. */
internal class VoiceMessages(private val bridge: WhatsPosedBridge, feature: Any, private val loader: ClassLoader) {

    /** [source] is the object of WhatsApp. [transcript] is only what was said, without the name of the model. */
    class Message(val id: Long, val transcript: String?, val source: Any)

    private val unobfuscator = Class.forName(UNOBFUSCATOR, true, feature.javaClass.classLoader)
    private val wrapper = Class.forName(MESSAGE, true, feature.javaClass.classLoader)
        .getConstructor(Any::class.java)
    private val rowId = wrapper.declaringClass.getMethod("getRowId")
    private val mediaFile = wrapper.declaringClass.getMethod("getMediaFile")

    /** The field of the transcript, in the object that a voice message has in [media]. */
    private val transcript = (find("loadTranscriptionTextField") as Field).apply { isAccessible = true }
    private val newRequest = (find("loadTranscriptionRequestConstructor") as Constructor<*>)
        .apply { isAccessible = true }
    private val messageType = newRequest.parameterTypes.first()
    private val media = generateSequence<Class<*>>(messageType) { it.superclass }
        .flatMap { it.declaredFields.asSequence() }
        .first { it.type == transcript.declaringClass }
        .apply { isAccessible = true }

    // Found now because WhatsPosed can only search the code of WhatsApp while it starts. Not essential: the transcripts
    // that are asked for in WhatsApp can be summarized anyway
    private val queue = try {
        Queue(find("loadTranscriptionEligibleMethod") as Method, find("loadTranscriptionEnqueueMethod") as Method)
    } catch (e: Exception) {
        Log.w(TAG, "Transcriptions cannot be started", e)
        null
    }

    /** What transcribes voice messages in WhatsApp. */
    private inner class Queue(private val isEligible: Method, private val enqueue: Method) {
        @Volatile
        private var instance: Any? = null

        init {
            isEligible.isAccessible = true
            enqueue.isAccessible = true
            enqueue.declaringClass.declaredConstructors.forEach { constructor ->
                bridge.hook(constructor, isBefore = false) { created, _ -> instance = created }
            }
        }

        fun add(message: Any): Boolean {
            if (isEligible.invoke(newInstance(isEligible.declaringClass), message, true) != true) return false
            val types = newRequest.parameterTypes
            val arguments = Array(types.size) { index ->
                when {
                    index == 0 -> message
                    // The last one tells that it is automatic
                    types[index] == Boolean::class.javaPrimitiveType -> index == types.lastIndex
                    types[index] == Int::class.javaPrimitiveType -> 0
                    else -> null
                }
            }
            enqueue.invoke(instance ?: newInstance(enqueue.declaringClass), newRequest.newInstance(*arguments))
            return true
        }

        private fun newInstance(type: Class<*>): Any =
            type.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
    }

    /** The audio of [message], or null if it was not downloaded. Blocks. */
    fun file(message: Message): File? =
        (mediaFile.invoke(wrapper.newInstance(message.source)) as File?)?.takeIf { it.exists() }

    /** Whether [transcribe] can work with this version of WhatsApp. */
    val canTranscribe get() = queue != null

    /**
     * Asks WhatsApp to transcribe [message], as WhatsPosed does for its automatic transcription. The transcript appears
     * in the message later, see [transcriptOf]. Returns false if WhatsApp does not allow it. Blocks.
     */
    fun transcribe(message: Message): Boolean = queue?.add(message.source) == true

    /** The transcript of a [source], if it has one now. */
    fun transcriptOf(source: Any): String? = savedTranscript(source)?.let(TranscriptModel::remove)

    /** What wrote the transcript of a [source], if it says it. */
    fun modelOf(source: Any): String? = savedTranscript(source)?.let(TranscriptModel::find)

    private fun savedTranscript(source: Any): String? =
        media.get(source)?.let { transcript.get(it) as String? }?.trim()?.ifEmpty { null }

    /**
     * Calls [onRows] on the main thread with the list or the row that WhatsApp has just filled, and [onReuse] with a row
     * before it is filled again.
     */
    fun observe(onReuse: ((ViewGroup) -> Unit)? = null, onRows: (ViewGroup) -> Unit) {
        if (onReuse != null) {
            bridge.hook(find("loadConversationAdapterGetViewMethod") as Method, isBefore = true) { _, arguments ->
                // The last one is the list
                arguments.filterIsInstance<ViewGroup>().dropLast(1).forEach(onReuse)
            }
        }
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

    /** The audio message in [row], if it is one. */
    fun of(row: ViewGroup): Message? {
        val message = getMessage(row)?.invoke(row) ?: return null
        if (!messageType.isInstance(message)) return null
        return Message(rowId.invoke(wrapper.newInstance(message)) as Long, transcriptOf(message), message)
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

        /** The tag of the panel with the transcript, that is shown instead of the one of WhatsApp. */
        const val TRANSCRIPT_PANEL = "VoiceTranscriptPanel"

        private val panelListeners = mutableListOf<(ViewGroup) -> Unit>()

        /** Calls [onRow] on the main thread with each row where a panel now shows another transcript. */
        fun observePanels(onRow: (ViewGroup) -> Unit) {
            panelListeners += onRow
        }

        fun onPanelChanged(row: ViewGroup) = panelListeners.forEach { it(row) }

        /** The view in [row] that shows [transcript]: in the panel, or the one of WhatsApp. */
        fun findTranscript(row: ViewGroup, transcript: String): TextView? =
            row.findViewWithTag<SummaryPanel>(TRANSCRIPT_PANEL)?.body?.takeIf { it.text.toString() == transcript }
                ?: findOriginal(row, transcript) { it.visibility == View.VISIBLE }

        /** The view of WhatsApp in [row] that shows [transcript], with all its parents [isVisible]. */
        fun findOriginal(row: ViewGroup, transcript: String, isVisible: (View) -> Boolean): TextView? {
            val start = normalize(transcript).take(COMPARED_LENGTH)
            val views = ArrayDeque<ViewGroup>().apply { add(row) }
            while (views.isNotEmpty()) {
                val group = views.removeFirst()
                for (i in 0 until group.childCount) {
                    val child = group.getChildAt(i)
                    if (child is SummaryPanel || !isVisible(child)) continue
                    if (child is TextView && normalize(child.text).startsWith(start)) return child
                    if (child is ViewGroup) views += child
                }
            }
            return null
        }

        /**
         * What WhatsApp writes below [transcript], such as the question if it was useful: the texts with links, and
         * those with words that come after it. The time of the message has numbers.
         */
        fun findNotes(row: ViewGroup, transcript: TextView, isVisible: (View) -> Boolean): List<TextView> {
            val notes = mutableListOf<TextView>()
            var isAfter = false
            fun isNote(view: TextView) = words.containsMatchIn(view.text) &&
                view.text.none { it.isDigit() } && (isAfter || hasLinks(view.text))

            fun visit(view: View) {
                when {
                    view === transcript -> isAfter = true
                    view is SummaryPanel || (view !== row && !isVisible(view)) -> return
                    view is ViewGroup -> for (i in 0 until view.childCount) visit(view.getChildAt(i))
                    view is TextView && isNote(view) -> notes += view
                }
            }
            visit(row)
            return notes
        }

        /**
         * What WhatsApp writes in [bubble] from the child at [index], while there is no transcript: the link to ask for
         * it, or that it is on its way. Without [all], only the link, that is one word.
         */
        fun findRequest(bubble: ViewGroup, index: Int, all: Boolean): List<TextView> {
            val notes = mutableListOf<TextView>()
            fun isRequest(text: CharSequence) = words.containsMatchIn(text) && text.none { it.isDigit() } &&
                (all || text.trim().none { it.isWhitespace() || it == '.' || it == '…' })

            fun visit(view: View) {
                when {
                    view is SummaryPanel -> return
                    view is ViewGroup -> for (i in 0 until view.childCount) visit(view.getChildAt(i))
                    view is TextView && view.isShown && isRequest(view.text) -> notes += view
                }
            }
            for (i in index until bubble.childCount) visit(bubble.getChildAt(i))
            return notes
        }

        private fun hasLinks(text: CharSequence) =
            text is Spanned && text.getSpans(0, text.length, ClickableSpan::class.java).isNotEmpty()

        private val words = Regex("\\p{L}{3}")

        private fun normalize(text: CharSequence) =
            text.toString().trim().trimStart('"', '“').replace(Regex("\\s+"), " ")
    }
}
