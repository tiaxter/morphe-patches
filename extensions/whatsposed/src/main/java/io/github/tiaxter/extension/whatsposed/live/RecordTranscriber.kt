package io.github.tiaxter.extension.whatsposed.live

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Resources
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.wmods.wppenhacer.xposed.utils.tinyasr.TinyAsrModels
import io.github.tiaxter.extension.whatsposed.ChatNames
import io.github.tiaxter.extension.whatsposed.TinyAsrPatch
import io.github.tiaxter.extension.whatsposed.speech.SpeechModel
import io.github.tiaxter.extension.whatsposed.string
import java.io.IOException
import java.text.Collator
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Shows the transcript of a voice message while it is being recorded, and can send it as text instead.
 *
 * Everything but the hooks runs on the main thread.
 */
@Suppress("unused")
internal class RecordTranscriber private constructor(
    private val bridge: WhatsPosedBridge,
    private val preferences: SharedPreferences,
    private val knownStringId: Int
) : RecorderHook.Listener {

    private val main = Handler(Looper.getMainLooper())
    private var recording: Recording? = null

    override fun onStarted(recorder: Any, input: RecorderHook.Input) = post { start(recorder, input) }

    override fun onPaused(recorder: Any) = post { recording?.takeIf { it.recorder === recorder }?.pause() }

    override fun onStopped(recorder: Any) = post { recording?.takeIf { it.recorder === recorder }?.end() }

    override fun onReleased(recorder: Any) = post {
        // A paused recording can lose its recorder and go on with another one: the window follows the bar instead
        recording?.takeIf { it.recorder === recorder && !it.isPaused }?.end()
    }

    private fun post(action: () -> Unit) {
        main.post {
            try {
                action()
            } catch (e: Throwable) {
                Log.e(TAG, "Live transcription failed", e)
                runCatching { recording?.end() }
                recording = null
            }
        }
    }

    private fun start(recorder: Any, input: RecorderHook.Input) {
        // Null for what is not a chat, such as a voice status
        val activity = bridge.currentConversation() ?: return
        recording?.let {
            if (it.recorder === recorder && !it.isPaused) return
            if (it.isPaused && it.activity === activity) {
                it.resume(recorder, input)
                return
            }
            it.end()
        }
        recording = Recording(activity, recorder).also { it.begin(input) }
    }

    private inner class Recording(val activity: Activity, var recorder: Any) {

        private val context: Application = activity.application
        private val recipient = bridge.currentRecipient()
        private val options = Options(preferences, context, string("live_transcription_auto"), ::chatName)

        private val history = AudioHistory()
        private var capture: MicrophoneCapture? = null
        private var transcriber: LiveTranscriber? = null
        private var language = options.initial()

        private val merger = TranscriptMerger()

        // Whether the text has parts that the history cannot give back
        private var isTextKept = false
        private var sentPieces = 0
        private var ended = false
        private var sending = false

        /** The transcriber gave up, see [LiveTranscriber.Listener.onError]. */
        private var failed = false
        private var isRetry = false

        private var check: SecondPass? = null

        /** What is being sent does not need [check], or already had it. */
        private var isChecked = false

        /** Whether [transcriber] was told that nothing follows. */
        private var isFinished = false

        var isPaused = false
            private set

        private val window = TranscriptWindow(
            activity,
            WindowColors.of(activity, ThemeColor.of(activity, bridge, preferences)),
            TranscriptWindow.Texts(
                listening = string("live_transcription_listening"),
                send = string("live_transcription_send"),
                sending = string("live_transcription_sending"),
                language = string("live_transcription_language")
            ),
            options.languages,
            onLanguage = { guard { changeLanguage(it) } },
            onSend = { guard { send() } }
        )

        private val checkBar = object : Runnable {
            override fun run() {
                if (ended) return
                // Sending or discarding a paused recording does not always stop it
                val isGone = activity.isDestroyed || activity.isFinishing || (isPaused && !window.isLocked())
                if (isGone) end() else main.postDelayed(this, CHECK_BAR_MS)
            }
        }

        private fun chatName() = recipient?.let { ChatNames.find(it.toString()) }

        fun begin(input: RecorderHook.Input) {
            window.show(language)
            transcribe()
            listen(input)
            main.postDelayed(checkBar, CHECK_BAR_MS)
        }

        fun pause() {
            isPaused = true
            capture?.stop()
            capture = null
            // After the audio that is already on its way here
            onMain { if (isPaused && !sending) check() }
        }

        fun resume(recorder: Any, input: RecorderHook.Input) {
            this.recorder = recorder
            isPaused = false
            listen(input)
        }

        fun end() {
            if (ended) return
            ended = true
            capture?.stop()
            transcriber?.close()
            stopCheck()
            main.removeCallbacks(checkBar)
            window.dismiss()
            if (recording === this) recording = null
        }

        private fun listen(input: RecorderHook.Input) {
            capture?.stop()
            capture = MicrophoneCapture(
                input.source,
                input.rate,
                onAudio = { audio -> onMain { onAudio(audio) } },
                onError = { e -> onMain { showError(e) } }
            ).also { it.start() }
        }

        private fun onAudio(audio: FloatArray) {
            history.add(audio)
            if (!sending) transcriber?.push(audio)
        }

        /** Starts with the audio in the history. */
        private fun transcribe() {
            transcriber?.close()
            failed = false
            var current: LiveTranscriber? = null
            fun update(action: () -> Unit) = onMain { if (transcriber === current) action() }
            val listener = object : LiveTranscriber.Listener {
                override fun onText(text: String) = update {
                    window.setStatus(null)
                    window.update(merger.merge(window.text, text))
                }

                override fun onDownload(bytes: Long) = update {
                    if (bytes >= MIN_ANNOUNCED_DOWNLOAD) {
                        window.setStatus(string("tinyasr_downloading", (bytes / BYTES_IN_MEGABYTE).toInt()))
                    }
                }

                override fun onReady() = update { window.setStatus(null) }

                override fun onError(error: Throwable, fatal: Boolean) = update {
                    if (fatal) failed = true
                    when {
                        !fatal || !sending -> showError(error)
                        // Twice in a row, and the user wrote what is missing
                        isRetry && window.isEdited && window.text.isNotBlank() -> sendText()
                        else -> {
                            stopSending()
                            redo()
                            showError(error)
                        }
                    }
                }

                override fun onFinished(text: String) = update {
                    window.update(merger.merge(window.text, text, isFinal = true))
                    if (isChecked || !check()) sendText()
                }
            }
            current = options.createTranscriber(language, listener)
            transcriber = current
            history.pieces().forEach(current::push)
        }

        private fun changeLanguage(chosen: TranscriptWindow.Language) {
            if (sending || chosen.code == language.code) return
            stopCheck()
            language = chosen
            options.save(chosen)
            window.setStatus(null)
            if (isTextKept || window.isEdited || history.isIncomplete) {
                // The new language is for what comes next
                isTextKept = true
                history.clear()
                transcriber?.pending()?.takeIf { it.isNotEmpty() }?.let(history::add)
            } else {
                window.update("")
            }
            merger.reset()
            transcribe()
        }

        /** Transcribes the same audio again, after an error. */
        private fun redo() {
            stopCheck()
            if (history.isIncomplete) {
                isTextKept = true
                history.clear()
                merger.reset()
            } else {
                merger.catchUp()
            }
            transcribe()
        }

        /**
         * Transcribes what was said so far with the chosen model, which makes fewer mistakes than tinyasr. Returns
         * false if it cannot.
         */
        private fun check(): Boolean {
            stopCheck()
            val count = if (sending) sentPieces else history.count
            val samples = history.samples(count)
            val spoken = language.code ?: transcriber?.spoken
            if (samples < LiveTranscriber.SAMPLE_RATE) return false
            val model = options.checker ?: return false
            val languages = spoken?.let(::listOf) ?: options.selected
            if (!model.languages.containsAll(languages)) return false
            // The user wrote something else
            if (window.text.isBlank() || merger.correct(window.text, "") == null) return false
            window.setStatus(string("live_transcription_checking", model.title))
            var current: SecondPass? = null
            val pass = SecondPass(
                context, context.resources.getResourcePackageName(knownStringId), model, languages, count
            ) { text ->
                onMain { if (check === current) onChecked(count, text) }
            }
            current = pass
            check = pass
            pass.start(history.first(count), samples)
            return true
        }

        private fun stopCheck() {
            if (check == null) return
            check?.close()
            check = null
            window.setStatus(null)
        }

        /** [transcript] is of the first [count] pieces, or null if there is none. */
        private fun onChecked(count: Int, transcript: String?) {
            stopCheck()
            // The history is emptied if it gets too long
            val text = transcript?.takeIf { it.isNotBlank() && history.count >= count }
                ?.let { merger.correct(window.text, it) }
            if (text != null) {
                window.update(text)
                merger.reset()
                if (!sending) {
                    // tinyasr goes on with what was said meanwhile
                    isTextKept = true
                    history.removeFirst(count)
                    transcribe()
                }
            }
            if (!sending) return
            isChecked = true
            // It was sent while paused, before tinyasr finished
            if (text == null && !isFinished) finish() else sendText()
        }

        private fun finish() {
            isFinished = true
            transcriber?.finish()
        }

        private fun send() {
            if (sending) return
            if (recipient == null) {
                toast("live_transcription_send_failed")
                return
            }
            // While the button is held, letting it go would send the voice message too
            if (!window.isLocked()) {
                toast("live_transcription_lock_first")
                return
            }
            sending = true
            window.setSending(true)
            // Tries again, with all that was said
            isRetry = failed
            if (failed) redo()
            // What is said from now on is only needed if the text is not sent
            sentPieces = history.count
            isChecked = false
            isFinished = false
            when {
                // All of it was checked while paused
                isTextKept && sentPieces == 0 && !history.isIncomplete -> sendText()
                // It is being checked, for the same reason
                check?.count == sentPieces -> Unit
                else -> {
                    stopCheck()
                    finish()
                }
            }
        }

        private fun stopSending() {
            sending = false
            window.setSending(false)
        }

        /** The recording is only discarded now that its text is certain. */
        private fun sendText() {
            val text = window.text.trim()
            val discard = window.discardButton()
            if (text.isEmpty() || discard == null) {
                toast(if (text.isEmpty()) "live_transcription_empty" else "live_transcription_send_failed")
                stopSending()
                // Goes on with what was said meanwhile: the rest is already in the text
                isTextKept = true
                history.removeFirst(sentPieces)
                merger.reset()
                transcribe()
                return
            }
            discard.performClick()
            waitForDiscard(text, DISCARD_CHECKS)
        }

        // Not a method that stops with the recording, which ends here
        private fun waitForDiscard(text: String, checks: Int) {
            main.postDelayed({
                guard {
                    when {
                        !window.isLocked() -> {
                            end()
                            deliver(text)
                        }

                        checks > 0 -> waitForDiscard(text, checks - 1)
                        // Never both the voice message and the text
                        else -> toast("live_transcription_send_failed").also { end() }
                    }
                }
            }, DISCARD_CHECK_MS)
        }

        private fun deliver(text: String) {
            thread(name = "WAE-LiveSend", isDaemon = true) {
                val sent = try {
                    bridge.send(recipient!!, text)
                } catch (e: Throwable) {
                    Log.e(TAG, "Cannot send the text", e)
                    false
                }
                if (!sent) main.post { guard { keepText(text) } }
            }
        }

        /** The recording is gone, so its text must not be. */
        private fun keepText(text: String) {
            val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText(null, text))
            toast("live_transcription_copied")
        }

        private fun showError(error: Throwable) {
            Log.w(TAG, "Transcription error", error)
            window.setStatus(
                when {
                    error is CloudProvider.MissingKeyException -> string("live_transcription_no_key")
                    error is CloudProvider.HttpException && error.isAuthError -> string("live_transcription_bad_key")
                    error is CloudProvider.HttpException && error.code == 429 -> string("live_transcription_quota")
                    else -> string("live_transcription_error", error.message ?: error.javaClass.simpleName)
                }
            )
        }

        /** Nothing is shown for a recording that ended. */
        private fun onMain(action: () -> Unit) {
            main.post { if (!ended) guard(action) }
        }

        private fun guard(action: () -> Unit) {
            try {
                action()
            } catch (e: Throwable) {
                Log.e(TAG, "Live transcription failed", e)
                end()
            }
        }

        private fun string(name: String, vararg arguments: Any) =
            context.string(knownStringId, name, *arguments).orEmpty()

        private fun toast(name: String) = Toast.makeText(context, string(name), Toast.LENGTH_LONG).show()
    }

    /** The provider chosen in WhatsPosed and the languages it can be told to use. */
    private class Options(
        private val preferences: SharedPreferences,
        private val context: Context,
        automaticName: String,
        private val chatName: () -> String?
    ) {
        private val provider = preferences.getString("transcription_provider", null) ?: ASSEMBLY_AI
        // The other models on the device are too slow to write while someone speaks
        private val isLocal = TinyAsrPatch.isSelected(provider)
        private val locale: Locale = Resources.getSystem().configuration.locales[0]
        private val automatic = TranscriptWindow.Language(null, automaticName)
        private val saved = context.getSharedPreferences("whatsposed_live_transcription", Context.MODE_PRIVATE)
        private val key = if (isLocal) "language_tinyasr" else "language"

        val selected = TinyAsrModels.resolveSelection(
            preferences.getStringSet("tinyasr_languages", null), locale
        )

        val languages: List<TranscriptWindow.Language> = if (isLocal) {
            // Those of the models that are already used: the others would need a download, and removing it later
            val others = selected.mapNotNull { TinyAsrModels.modelFor(it, selected) }.flatMap { it.languages }
            listOfNotNull(automatic.takeIf { selected.size > 1 }) + selected.map(::local) +
                (others.distinct() - selected.toSet()).map(::local).sorted()
        } else {
            listOf(automatic) + CloudProvider.LANGUAGES.map {
                TranscriptWindow.Language(it, capitalized(Locale.forLanguageTag(it).getDisplayLanguage(locale)))
            }.sorted()
        }

        fun initial(): TranscriptWindow.Language {
            val code = saved.getString(key, null)
            return languages.firstOrNull { it.code != null && it.code == code } ?: languages.first()
        }

        /** The model of [SecondPass], if one of those was chosen. */
        val checker = SpeechModel.of(provider)

        fun save(language: TranscriptWindow.Language) = saved.edit().putString(key, language.code).apply()

        fun createTranscriber(
            language: TranscriptWindow.Language,
            listener: LiveTranscriber.Listener
        ): LiveTranscriber = when {
            isLocal -> TinyAsrLive(context.filesDir, selected, language.code, chatName, listener)
            provider == GROQ -> CloudLive(CloudProvider.Groq(secret("groq_api_key")), language.code, listener)
            provider == ASSEMBLY_AI -> CloudLive(CloudProvider.AssemblyAi(secret("assemblyai_key")), language.code, listener)
            else -> throw IOException("Unknown provider: $provider")
        }

        private fun secret(key: String) = preferences.getString(key, null).orEmpty().trim()

        private fun local(code: String) = TranscriptWindow.Language(code, TinyAsrModels.displayName(code, locale))

        private fun capitalized(name: String) = name.replaceFirstChar { it.titlecase(locale) }

        private fun List<TranscriptWindow.Language>.sorted() =
            sortedWith(compareBy(Collator.getInstance(locale)) { it.name })
    }

    companion object {
        private const val TAG = "LiveTranscription"

        private const val GROQ = "groq"
        private const val ASSEMBLY_AI = "assemblyai"

        private const val CHECK_BAR_MS = 400L
        private const val DISCARD_CHECK_MS = 150L
        private const val DISCARD_CHECKS = 14
        private const val BYTES_IN_MEGABYTE = 1_000_000L
        private const val MIN_ANNOUNCED_DOWNLOAD = 10 * BYTES_IN_MEGABYTE

        /**
         * Called when WhatsPosed starts in WhatsApp. [feature] is any of its features, whose hooks are used, and
         * [knownStringId] any string of the module.
         */
        @JvmStatic
        fun install(feature: Any, loader: ClassLoader, preferences: SharedPreferences, knownStringId: Int) {
            try {
                if (!preferences.getBoolean("audio_transcription", false)) return
                if (!preferences.getBoolean("live_transcription", true)) return
                val bridge = WhatsPosedBridge(feature)
                RecorderHook(bridge, RecordTranscriber(bridge, preferences, knownStringId)).install(loader)
            } catch (e: Throwable) {
                // The rest of WhatsPosed must work anyway
                Log.e(TAG, "Live transcription is not available", e)
            }
        }
    }
}
