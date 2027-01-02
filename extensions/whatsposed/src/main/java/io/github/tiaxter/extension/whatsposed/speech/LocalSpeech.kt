package io.github.tiaxter.extension.whatsposed.speech

import android.app.Application
import android.content.Context
import android.util.Log
import com.wmods.wppenhacer.xposed.utils.tinyasr.AudioPcmDecoder
import com.wmods.wppenhacer.xposed.utils.tinyasr.TinyAsr
import io.github.tiaxter.extension.whatsposed.contextOf
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Callable

/** The transcription providers of the "Parakeet transcription" and "Cohere and GigaAM transcription" patches. */
object LocalSpeech {

    private const val TAG = "LocalSpeech"

    /** Why tinyasr has to transcribe instead. [message] is the name of a string, which takes [arguments]. */
    internal class Unavailable(override val message: String, vararg val arguments: Any) : Exception(message)

    /**
     * Returns the result of [model] in the format of tinyasr. Blocks. If [languages] include some that it does not know,
     * tinyasr finds out first which one is spoken; [onDownload] is for its model.
     */
    internal fun transcribe(
        model: SpeechModel, file: File, languages: List<String>, application: Application, knownStringId: Int,
        onDownload: (Long) -> Unit
    ): JSONObject {
        val known = languages.filter(model.languages::contains)
        // Models write nonsense for the languages that they do not know
        if (known.isEmpty()) throw Unavailable("speech_language", model.title)
        try {
            var spoken = known
            if (known.size < languages.size) {
                // Null when nobody speaks
                val language = TinyAsr.executor.submit(Callable {
                    TinyAsr.detectLanguage(application.filesDir, languages, onDownload) { onAudio ->
                        AudioPcmDecoder.decode(file, TinyAsr.SAMPLE_RATE, onAudio)
                    }
                }).get()
                if (language != null && language !in known) throw Unavailable("speech_language", model.title)
                if (language != null) spoken = listOf(language)
            }
            val client = SpeechClient.get(application, application.resources.getResourcePackageName(knownStringId))
            return client.transcribe(model, spoken, mayDownload = true) { onAudio ->
                AudioPcmDecoder.decode(file, PieceReader.SAMPLE_RATE, onAudio)
            }
        } catch (e: Unavailable) {
            throw e
        } catch (e: SpeechClient.NotReady) {
            throw Unavailable("speech_downloading", model.title, e.percent)
        } catch (e: Exception) {
            Log.e(TAG, "No transcript", e)
            throw Unavailable("speech_unavailable", model.title)
        }
    }

    /**
     * Called when the settings are opened: the models of the providers that are not chosen are deleted. [preference] is
     * any preference of the screen, which knows the context.
     */
    @JvmStatic
    @Suppress("unused")
    fun removeUnusedModels(preference: Any?) {
        if (preference == null) return
        Thread({
            try {
                val application = contextOf(preference).applicationContext
                val provider = application
                    .getSharedPreferences("${application.packageName}_preferences", Context.MODE_PRIVATE)
                    .getString("transcription_provider", null)
                for (model in SpeechModel.entries) {
                    if (model.provider != provider) SpeechFiles(application, model).removeAll()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Cannot remove the models", e)
            }
        }, TAG).start()
    }
}
