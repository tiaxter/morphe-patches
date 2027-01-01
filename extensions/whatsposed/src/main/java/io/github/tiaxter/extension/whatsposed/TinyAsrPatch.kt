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
import io.github.tiaxter.extension.whatsposed.parakeet.Parakeet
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

    /** Each reason for not using Parakeet is told once, until WhatsApp is restarted. */
    private val toldReasons = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var preferences: SharedPreferences? = null

    private var languagesPreference = WeakReference<Any>(null)

    // region Transcription, in the WhatsApp process

    /** Replaces the check that turns transcription off without an API key, which tinyasr and Parakeet do not need. */
    @JvmStatic
    fun isApiKeyMissing(missing: Boolean, preferences: SharedPreferences): Boolean {
        this.preferences = preferences
        return missing && !isSelected(preferences.getString(PREF_PROVIDER, null))
    }

    /** Adds the name of the model to the [result] of the providers of WhatsPosed. */
    @JvmStatic
    fun addModel(result: JSONObject?): JSONObject? {
        val preferences = preferences
        if (result == null || preferences == null) return result
        return TranscriptModel.add(result, TranscriptModel.nameOf(preferences.getString(PREF_PROVIDER, null)), preferences)
    }

    @JvmStatic
    fun isSelected(provider: String?): Boolean = provider == PROVIDER || provider == Parakeet.PROVIDER

    /**
     * Transcribes [file] and returns the result in the format of AssemblyAI, the one that WhatsPosed expects
     * from a provider it does not know: "text" and "words", with times in milliseconds.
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
        var reason: Parakeet.Unavailable? = null
        if (preferences.getString(PREF_PROVIDER, null) == Parakeet.PROVIDER) {
            try {
                val result = Parakeet.transcribe(file, languages, application, "Parakeet", knownStringId)
                if (result.getString("text").isBlank()) onFailure?.invoke(file)
                return TranscriptModel.add(toMilliseconds(result), TranscriptModel.PARAKEET, preferences)
            } catch (e: Parakeet.Unavailable) {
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
                    onDownload = { bytes ->
                        if (bytes >= MIN_ANNOUNCED_DOWNLOAD) {
                            val megabytes = (bytes / BYTES_IN_MEGABYTE).toInt()
                            application.string(knownStringId, "tinyasr_downloading", megabytes)?.let {
                                toast(application, it, Toast.LENGTH_LONG)
                            }
                        }
                    },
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
        if (reason != null && toldReasons.add(reason.message)) {
            application.string(knownStringId, reason.message, *reason.arguments)?.let {
                toast(application, it, Toast.LENGTH_LONG)
            }
        }
        if (result.getString("text").isBlank()) onFailure?.invoke(file)
        return TranscriptModel.add(toMilliseconds(result), TranscriptModel.TINYASR, preferences)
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
