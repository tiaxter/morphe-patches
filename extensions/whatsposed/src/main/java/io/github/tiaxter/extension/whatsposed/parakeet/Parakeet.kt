package io.github.tiaxter.extension.whatsposed.parakeet

import android.app.Application
import android.content.Context
import android.util.Log
import com.wmods.wppenhacer.xposed.utils.tinyasr.AudioPcmDecoder
import io.github.tiaxter.extension.whatsposed.contextOf
import org.json.JSONObject
import java.io.File

/** The "Parakeet transcription" patch. */
object Parakeet {

    /** In the preference of the transcription provider. */
    internal const val PROVIDER = "parakeet"

    private const val TAG = "Parakeet"

    /** Why tinyasr has to transcribe instead. [message] is the name of a string, which takes [arguments]. */
    internal class Unavailable(override val message: String, vararg val arguments: Any) : Exception(message)

    /** Returns the result in the format of tinyasr. Blocks. */
    internal fun transcribe(
        file: File, languages: List<String>, application: Application, title: String, knownStringId: Int
    ): JSONObject {
        // It cannot be told which language to expect, and writes nonsense for those that it does not know
        if (!ParakeetFiles.LANGUAGES.containsAll(languages)) throw Unavailable("parakeet_language")
        try {
            val client = ParakeetClient.get(application, application.resources.getResourcePackageName(knownStringId))
            return client.transcribe(title) { onAudio ->
                AudioPcmDecoder.decode(file, PieceReader.SAMPLE_RATE, onAudio)
            }
        } catch (e: ParakeetClient.NotReady) {
            throw Unavailable("parakeet_downloading", e.percent)
        } catch (e: Exception) {
            Log.e(TAG, "No transcript", e)
            throw Unavailable("parakeet_unavailable")
        }
    }

    /**
     * Called when the settings are opened: the model is deleted if another provider was chosen. [preference] is any
     * preference of the screen, which knows the context.
     */
    @JvmStatic
    @Suppress("unused")
    fun removeUnusedModel(preference: Any?) {
        if (preference == null) return
        Thread({
            try {
                val application = contextOf(preference).applicationContext
                val provider = application
                    .getSharedPreferences("${application.packageName}_preferences", Context.MODE_PRIVATE)
                    .getString("transcription_provider", null)
                if (provider != PROVIDER) ParakeetFiles(application).removeAll()
            } catch (e: Exception) {
                Log.w(TAG, "Cannot remove the model", e)
            }
        }, TAG).start()
    }
}
