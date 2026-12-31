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
import android.util.Log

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
            service = Messenger(binder).also { service -> waiting.forEach { deliver(service, it) } }
            waiting.clear()
        }

        // The process was closed, usually because there is not enough memory
        override fun onServiceDisconnected(name: ComponentName) = failAll("summary_no_memory")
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

    /** [kind] is one of those of [SummaryProtocol]. */
    fun summarize(
        model: SummaryModel, text: String, language: String, download: String?, kind: Int, listener: Listener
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
            putString(SummaryProtocol.LANGUAGE, language)
            putBoolean(SummaryProtocol.MAY_DOWNLOAD, download != null)
            putString(SummaryProtocol.DOWNLOAD_TITLE, download)
        }
        send(message)
        return id
    }

    /** Loads [model] for a summary that is asked for soon, so that it starts at once. */
    fun preload(model: SummaryModel, language: String) {
        val message = Message.obtain(null, SummaryProtocol.PRELOAD)
        message.data = Bundle().apply {
            putString(SummaryProtocol.MODEL, model.id)
            putBoolean(SummaryProtocol.MAY_DRAFT, mayDraft)
            putString(SummaryProtocol.LANGUAGE, language)
        }
        send(message)
        unbindLater()
    }

    private fun send(message: Message) {
        val service = service
        if (service != null) {
            deliver(service, message)
        } else {
            waiting += message
            if (!isBound) {
                bind()
                main.postDelayed(wakeUp, WAKE_UP_MS)
                main.postDelayed(giveUp, GIVE_UP_MS)
            }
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
        if (listeners.isEmpty()) unbindLater()
    }

    private fun unbindLater() {
        main.removeCallbacks(unbindIfIdle)
        main.postDelayed(unbindIfIdle, UNBIND_MS)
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

        /** Reads the settings that are the same for all the summaries. */
        fun configure(preferences: SharedPreferences) {
            mayDraft = preferences.getBoolean("summary_drafter", false)
        }

        private const val TAG = "VoiceSummary"
        private const val FORCE_START = "com.wmods.wppenhacer.activities.ForceStartActivity"
        private val LAST_ANSWERS =
            setOf(SummaryProtocol.NEEDS_DOWNLOAD, SummaryProtocol.DONE, SummaryProtocol.FAILED)

        private const val WAKE_UP_MS = 3_000L
        private const val GIVE_UP_MS = 10_000L

        // The next summary does not have to load the model again
        private const val UNBIND_MS = 60_000L
    }
}
