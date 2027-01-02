package io.github.tiaxter.extension.whatsposed

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Resources
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.wmods.wppenhacer.xposed.utils.tinyasr.AudioPcmDecoder
import com.wmods.wppenhacer.xposed.utils.tinyasr.TinyAsr
import com.wmods.wppenhacer.xposed.utils.tinyasr.TinyAsrModels
import io.github.tiaxter.extension.whatsposed.speech.LocalSpeech
import io.github.tiaxter.extension.whatsposed.speech.SpeechModel
import io.github.tiaxter.extension.whatsposed.replay.SavedWordTimes
import io.github.tiaxter.extension.whatsposed.replay.WordTimes
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.lang.ref.WeakReference
import java.text.Collator
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException

/** What the "tinyasr transcription" patch calls from the code of WhatsPosed. */
@Suppress("unused")
object TinyAsrPatch {

    private const val TAG = "TinyAsrPatch"

    private const val PREF_PROVIDER = "transcription_provider"
    private const val PREF_LANGUAGES = "tinyasr_languages"
    private const val PREF_UPDATES = "tinyasr_updates"
    internal const val PROVIDER = "tinyasr"

    private const val BYTES_IN_MEGABYTE = 1_000_000L

    // The small detection models are not worth a message
    private const val MIN_ANNOUNCED_DOWNLOAD = 10 * BYTES_IN_MEGABYTE

    /** Told the files that could not be transcribed, or have no words. */
    @Volatile
    var onFailure: ((File) -> Unit)? = null

    /** Each reason for not using the chosen model is told once, until WhatsApp is restarted. */
    private val toldReasons = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var preferences: SharedPreferences? = null

    @Volatile
    private var application: Application? = null

    private var languagesPreference = WeakReference<Any>(null)

    // region Transcription, in the WhatsApp process

    /** Replaces the check that turns transcription off without an API key, which the models on the device do not need. */
    @JvmStatic
    fun isApiKeyMissing(missing: Boolean, preferences: SharedPreferences): Boolean {
        this.preferences = preferences
        return missing && !isSelected(preferences.getString(PREF_PROVIDER, null))
    }

    /** Called before any transcription. */
    @JvmStatic
    fun setApplication(application: Application?) {
        this.application = application
    }

    /** Saves the times of the words in the [result] of the providers of WhatsPosed, and adds the name of the model. */
    @JvmStatic
    fun addModel(result: JSONObject?): JSONObject? {
        val preferences = preferences
        if (result == null || preferences == null) return result
        val model = TranscriptModel.nameOf(preferences.getString(PREF_PROVIDER, null))
        // Groq gives seconds
        return finish(result, model, preferences, unit = if (model == TranscriptModel.GROQ) 1000 else 1)
    }

    @JvmStatic
    fun isSelected(provider: String?): Boolean = provider == PROVIDER || SpeechModel.of(provider) != null

    /**
     * Transcribes [file] and returns the result in the format of AssemblyAI, the one that WhatsPosed expects
     * from a provider it does not know: "text" and "words", with times in milliseconds and "confidence".
     *
     * [knownStringId] is any string of the module, see [string].
     */
    @JvmStatic
    fun transcribe(
        file: File,
        preferences: SharedPreferences,
        application: Application,
        knownStringId: Int
    ): JSONObject {
        val languages = TinyAsrModels.resolveSelection(
            preferences.getStringSet(PREF_LANGUAGES, null),
            Resources.getSystem().configuration.locales[0]
        )
        val onDownload = { bytes: Long ->
            if (bytes >= MIN_ANNOUNCED_DOWNLOAD) {
                val megabytes = (bytes / BYTES_IN_MEGABYTE).toInt()
                application.string(knownStringId, "tinyasr_downloading", megabytes)?.let {
                    toast(application, it, Toast.LENGTH_LONG)
                }
            }
        }
        var reason: LocalSpeech.Unavailable? = null
        SpeechModel.of(preferences.getString(PREF_PROVIDER, null))?.let { model ->
            try {
                val result = LocalSpeech.transcribe(model, file, languages, application, knownStringId, onDownload)
                // GigaAM sometimes writes nothing for a voice that tinyasr hears
                if (result.getString("text").isNotBlank()) {
                    return finish(toMilliseconds(result), model.title, preferences)
                }
            } catch (e: LocalSpeech.Unavailable) {
                reason = e
            }
        }
        val updates = TinyAsr.Updates(
            isAllowed = {
                val manager = application.getSystemService(ConnectivityManager::class.java)
                manager.activeNetwork != null && !manager.isActiveNetworkMetered
            },
            onUpdated = {
                application.string(knownStringId, "tinyasr_updated")?.let {
                    toast(application, it, Toast.LENGTH_SHORT)
                }
            },
            onError = { Log.w(TAG, "Update check failed", it) }
        ).takeIf { preferences.getBoolean(PREF_UPDATES, true) }

        // tinyasr must always run on its own thread
        val result = try {
            TinyAsr.executor.submit(Callable {
                TinyAsr.transcribe(
                    filesDir = application.filesDir,
                    languages = languages,
                    onDownload = onDownload,
                    updates = updates,
                    context = ChatNames.of(file, application),
                    decode = { onAudio -> AudioPcmDecoder.decode(file, TinyAsr.SAMPLE_RATE, onAudio) }
                )
            }).get()
        } catch (e: ExecutionException) {
            onFailure?.invoke(file)
            // WhatsPosed chooses its error message by the type of the exception
            throw e.cause ?: e
        }
        if (reason != null && toldReasons.add(reason.message + reason.arguments.first())) {
            application.string(knownStringId, reason.message, *reason.arguments)?.let {
                toast(application, it, Toast.LENGTH_LONG)
            }
        }
        if (result.getString("text").isBlank()) onFailure?.invoke(file)
        return finish(toMilliseconds(result), TranscriptModel.TINYASR, preferences)
    }

    /** [unit] is how many milliseconds there are in a unit of the times of the words. */
    private fun finish(
        result: JSONObject, model: String, preferences: SharedPreferences, unit: Int = 1
    ): JSONObject {
        try {
            application?.let {
                val words = WordTimes.of(result, unit, TranscriptModel.sureFrom(model))
                SavedWordTimes.save(it, result.optString("text").trim(), words)
            }
        } catch (e: Exception) {
            Log.w(TAG, "No times of the words", e)
        }
        return TranscriptModel.add(result, model, preferences)
    }

    private fun toMilliseconds(result: JSONObject): JSONObject {
        val words = result.getJSONArray("words")
        val converted = JSONArray()
        for (i in 0 until words.length()) {
            val word = words.getJSONObject(i)
            converted.put(
                JSONObject()
                    .put("text", word.getString("text"))
                    .put("start", (word.getDouble("start") * 1000).toLong())
                    .put("end", (word.getDouble("end") * 1000).toLong())
                    .put("confidence", word.optDouble("p", 1.0))
            )
        }
        return JSONObject().put("text", result.getString("text")).put("words", converted)
    }

    private fun toast(context: Context, text: String, duration: Int) {
        Handler(Looper.getMainLooper()).post { Toast.makeText(context, text, duration).show() }
    }

    // endregion

    // region Settings, in the WhatsPosed app

    /**
     * Fills the list of languages. [preference] is the MultiSelectListPreference, whose setters R8 removes
     * from WhatsPosed; the patch checks that the fields exist.
     */
    @JvmStatic
    fun setUpLanguages(preference: Any?) {
        if (preference == null) return
        val locale = Resources.getSystem().configuration.locales[0]
        val languages = TinyAsrModels.languages
            .map { it to TinyAsrModels.displayName(it, locale) }
            .sortedWith(compareBy(Collator.getInstance(locale)) { it.second })
        setField(preference, "mEntries", languages.map { it.second }.toTypedArray<CharSequence>())
        setField(preference, "mEntryValues", languages.map { it.first }.toTypedArray<CharSequence>())
        languagesPreference = WeakReference(preference)
    }

    /** The summary of any MultiSelectListPreference: [summary], or the chosen languages for the one of tinyasr. */
    @JvmStatic
    fun getSummary(
        preference: Any,
        summary: CharSequence?,
        values: Set<String>?,
        context: Context,
        knownStringId: Int
    ): CharSequence? {
        if (languagesPreference.get() !== preference) return summary
        val locale = Resources.getSystem().configuration.locales[0]
        val names = TinyAsrModels.resolveSelection(values, locale)
            .joinToString { TinyAsrModels.displayName(it, locale) }
        return context.string(knownStringId, "tinyasr_languages_sum", names) ?: names
    }

    private fun setField(target: Any, name: String, value: Any) {
        val field = target.javaClass.getDeclaredField(name)
        field.isAccessible = true
        field.set(target, value)
    }

    // endregion
}
