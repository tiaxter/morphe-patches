package io.github.tiaxter.extension.whatsposed.summary

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.os.SystemClock
import android.util.Log
import io.github.tiaxter.extension.whatsposed.live.WhatsPosedBridge

/** Asks [SummaryService] for summaries, from WhatsApp. Everything is on the main thread. */
internal class SummaryClient private constructor(private val context: Context, private val modulePackage: String) {

    fun interface Listener {
        /** [what] is an answer of [SummaryProtocol]. */
        fun onAnswer(what: Int, data: Bundle)
    }

    private val main = Handler(Looper.getMainLooper())
    private val listeners = LinkedHashMap<Long, Listener>()
    private val waiting = mutableListOf<Message>()
    private var lastRequest = 0L
    private var service: Messenger? = null
    private var isBound = false
    private var isWakeUpPlanned = false

    /** What the model was last needed for, which decides how long it stays loaded. */
    private enum class Use { SUMMARY, SOON, AHEAD }

    private var lastUse = Use.SUMMARY
    private var notAheadUntil = 0L

    init {
        screen?.onChange {
            // The others do not depend on the screen
            val depends = memory?.unload == ModelMemory.Unload.AFTER_CLOSING || lastUse == Use.AHEAD
            if (depends && memory?.unload != ModelMemory.Unload.WHEN_UNUSED && isBound && listeners.isEmpty()) {
                unbindLater()
            }
        }
    }

    private val answers = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(message: Message) {
            val id = message.data.getLong(SummaryProtocol.REQUEST)
            val listener = listeners[id] ?: return
            if (message.what in LAST_ANSWERS) finish(id)
            listener.onAnswer(message.what, message.data)
        }
    })

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            main.removeCallbacks(giveUp)
            main.removeCallbacks(wakeUp)
            isWakeUpPlanned = false
            service = Messenger(binder).also { service -> waiting.forEach { deliver(service, it) } }
            waiting.clear()
        }

        // The process was closed, usually because there is not enough memory
        override fun onServiceDisconnected(name: ComponentName) {
            // Loading it again at once would only fill the memory again
            notAheadUntil = SystemClock.elapsedRealtime() + NOT_AHEAD_MS
            failAll("summary_no_memory")
        }
    }

    // Some phones do not start the service of an app that is closed
    private val wakeUp = Runnable {
        try {
            context.startActivity(
                Intent().setClassName(modulePackage, FORCE_START)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            )
        } catch (e: Exception) {
            Log.w(TAG, "Cannot start the module", e)
        }
        bind()
    }
    private val unbindIfIdle = Runnable { if (listeners.isEmpty()) unbind() }
    private val giveUp = Runnable { failAll("summary_no_service") }

    /**
     * [kind] is one of those of [SummaryProtocol]. If it [isAutomatic], WhatsPosed is not opened to start the service,
     * because that can be seen.
     */
    fun summarize(
        model: SummaryModel, text: String, language: String, download: String?, kind: Int, attempt: Int = 0,
        isAutomatic: Boolean = false, listener: Listener
    ): Long {
        val id = ++lastRequest
        listeners[id] = listener
        val message = Message.obtain(null, SummaryProtocol.SUMMARIZE)
        message.replyTo = answers
        message.data = Bundle().apply {
            putLong(SummaryProtocol.REQUEST, id)
            putString(SummaryProtocol.MODEL, model.id)
            putBoolean(SummaryProtocol.MAY_DRAFT, mayDraft)
            putString(SummaryProtocol.TEXT, text)
            putInt(SummaryProtocol.KIND, kind)
            putString(SummaryProtocol.LENGTH, length.value)
            putInt(SummaryProtocol.ATTEMPT, attempt)
            putString(SummaryProtocol.LANGUAGE, language)
            putBoolean(SummaryProtocol.MAY_DOWNLOAD, download != null)
            putString(SummaryProtocol.DOWNLOAD_TITLE, download)
        }
        send(message, mayWakeUp = !isAutomatic)
        return id
    }

    /** Loads [model] for a summary that is asked for soon, so that it starts at once. */
    fun preload(model: SummaryModel, language: String) = preload(model, language, Use.SOON)

    /** Like [preload], before anything is asked for. Returns whether the model is loaded or will be. */
    fun loadAhead(model: SummaryModel, language: String): Boolean {
        if (isBound) return true
        if (!mayWorkAhead()) return false
        preload(model, language, Use.AHEAD)
        return true
    }

    /** Whether something can be done now before it is asked for. */
    fun mayWorkAhead() = screen?.isOn == true && SystemClock.elapsedRealtime() >= notAheadUntil &&
        memory?.mayWorkAhead(context) == true

    private fun preload(model: SummaryModel, language: String, use: Use) {
        val message = Message.obtain(null, SummaryProtocol.PRELOAD)
        message.data = Bundle().apply {
            putString(SummaryProtocol.MODEL, model.id)
            putBoolean(SummaryProtocol.MAY_DRAFT, mayDraft)
            putString(SummaryProtocol.LANGUAGE, language)
        }
        // WhatsPosed is not opened only to load the model ahead, because that can be seen
        send(message, mayWakeUp = use != Use.AHEAD)
        lastUse = use
        unbindLater()
    }

    private fun send(message: Message, mayWakeUp: Boolean = true) {
        val service = service
        if (service != null) {
            deliver(service, message)
        } else {
            waiting += message
            if (mayWakeUp && !isWakeUpPlanned) {
                isWakeUpPlanned = true
                main.postDelayed(wakeUp, WAKE_UP_MS)
            }
            main.removeCallbacks(giveUp)
            main.postDelayed(giveUp, GIVE_UP_MS)
            if (!isBound) bind()
        }
    }

    fun cancel(id: Long) {
        if (id !in listeners) return
        val message = Message.obtain(null, SummaryProtocol.CANCEL)
        message.data = Bundle().apply { putLong(SummaryProtocol.REQUEST, id) }
        service?.let { deliver(it, message) }
        waiting.removeAll { it.data.getLong(SummaryProtocol.REQUEST) == id }
        finish(id)
    }

    private fun bind() {
        if (isBound) context.unbindService(connection)
        isBound = true
        val intent = Intent().setClassName(modulePackage, SummaryService::class.java.name)
        try {
            context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        } catch (e: SecurityException) {
            Log.e(TAG, "Cannot use the service", e)
        }
    }

    private fun deliver(service: Messenger, message: Message) {
        try {
            service.send(message)
        } catch (e: RemoteException) {
            // onServiceDisconnected follows
            Log.w(TAG, "The service is gone", e)
        }
    }

    private fun finish(id: Long) {
        listeners.remove(id)
        lastUse = Use.SUMMARY
        if (listeners.isEmpty()) unbindLater()
    }

    /** The service closes the model when nobody is bound to it. */
    private fun unbindLater() {
        main.removeCallbacks(unbindIfIdle)
        val isOnScreen = screen?.isOn == true
        val delay = when (memory?.unload) {
            ModelMemory.Unload.NEVER -> return
            ModelMemory.Unload.AFTER_CLOSING -> if (isOnScreen) return else AFTER_CLOSING_MS
            ModelMemory.Unload.WHEN_UNUSED -> WHEN_UNUSED_MS
            else -> when (lastUse) {
                Use.SUMMARY -> AFTER_SUMMARY_MS
                Use.SOON -> UNUSED_MS
                Use.AHEAD -> if (isOnScreen) return else UNUSED_MS
            }
        }
        main.postDelayed(unbindIfIdle, delay)
    }

    private fun failAll(reason: String) {
        val failed = listeners.values.toList()
        listeners.clear()
        waiting.clear()
        unbind()
        val data = Bundle().apply { putString(SummaryProtocol.TEXT, reason) }
        failed.forEach { it.onAnswer(SummaryProtocol.FAILED, data) }
    }

    private fun unbind() {
        main.removeCallbacks(wakeUp)
        main.removeCallbacks(giveUp)
        isWakeUpPlanned = false
        service = null
        if (isBound) context.unbindService(connection)
        isBound = false
    }

    companion object {
        private var instance: SummaryClient? = null

        /** One for all of WhatsApp, because the service knows a request only by its number. On the main thread. */
        fun get(context: Context, knownStringId: Int): SummaryClient = instance ?: context.applicationContext.let {
            SummaryClient(it, it.resources.getResourcePackageName(knownStringId))
        }.also { instance = it }

        private var mayDraft = false

        var length = SummaryPrompt.Length.NORMAL
            private set

        var memory: ModelMemory? = null
            private set

        /** Null if the settings do not need it. */
        var screen: Screen? = null
            private set

        /** Reads the settings that are the same for all the summaries. */
        fun configure(preferences: SharedPreferences, bridge: WhatsPosedBridge) {
            memory = ModelMemory(preferences)
            if (memory?.needsScreen == true && screen == null) screen = Screen(bridge)
            mayDraft = preferences.getBoolean("summary_drafter", false)
            length = SummaryPrompt.Length.of(preferences.getString("summary_length", null))
        }

        private const val TAG = "VoiceSummary"
        private const val FORCE_START = "com.wmods.wppenhacer.activities.ForceStartActivity"
        private val LAST_ANSWERS =
            setOf(SummaryProtocol.NEEDS_DOWNLOAD, SummaryProtocol.DONE, SummaryProtocol.FAILED)

        private const val WAKE_UP_MS = 3_000L
        private const val GIVE_UP_MS = 10_000L

        /** Enough to ask for another summary. */
        private const val AFTER_SUMMARY_MS = 10_000L

        /** If no summary is asked for in the end. */
        private const val UNUSED_MS = 60_000L
        private const val AFTER_CLOSING_MS = 5 * 60_000L
        private const val WHEN_UNUSED_MS = 5 * 60_000L
        private const val NOT_AHEAD_MS = 10 * 60_000L
    }
}
