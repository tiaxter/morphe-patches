package io.github.tiaxter.extension.whatsposed.live

import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/** The providers of WhatsPosed that transcribe a file, with the same endpoints and models that it uses. */
internal sealed class CloudProvider(private val apiKey: String) {

    class HttpException(val code: Int, message: String) : IOException(message) {
        val isAuthError get() = code == 401 || code == 403
    }

    class MissingKeyException : IOException("API key not provided")

    /**
     * The text of [wav]. [language] is an ISO 639-1 code, or null to detect it; [context] is the text that comes
     * before. Blocks.
     */
    @Throws(IOException::class, JSONException::class, InterruptedException::class)
    abstract fun transcribe(wav: ByteArray, language: String?, context: String): String

    @Throws(MissingKeyException::class)
    fun checkKey() {
        if (apiKey.isBlank()) throw MissingKeyException()
    }

    protected fun request(
        url: String,
        authorization: String = apiKey,
        contentType: String? = null,
        body: ByteArray? = null
    ): JSONObject {
        checkKey()
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("Authorization", authorization)
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", contentType)
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                val error = connection.errorStream?.use { it.readBytes().decodeToString() }.orEmpty()
                throw HttpException(code, "HTTP $code ${error.take(MAX_ERROR_LENGTH)}")
            }
            return JSONObject(connection.inputStream.use { it.readBytes().decodeToString() })
        } finally {
            connection.disconnect()
        }
    }

    class Groq(private val apiKey: String) : CloudProvider(apiKey) {

        override fun transcribe(wav: ByteArray, language: String?, context: String): String {
            val boundary = UUID.randomUUID().toString()
            val body = ByteArrayOutputStream()
            fun write(text: String) = body.write(text.toByteArray())
            fun field(name: String, value: String) =
                write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n")
            field("model", "whisper-large-v3-turbo")
            field("response_format", "json")
            field("temperature", "0")
            if (language != null) field("language", language)
            if (context.isNotBlank()) field("prompt", context.takeLast(MAX_CONTEXT_LENGTH))
            write(
                "--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"\r\n" +
                    "Content-Type: audio/wav\r\n\r\n"
            )
            body.write(wav)
            write("\r\n--$boundary--\r\n")
            return request(
                "https://api.groq.com/openai/v1/audio/transcriptions",
                "Bearer $apiKey",
                "multipart/form-data; boundary=$boundary",
                body.toByteArray()
            ).getString("text")
        }
    }

    class AssemblyAi(apiKey: String) : CloudProvider(apiKey) {

        override fun transcribe(wav: ByteArray, language: String?, context: String): String {
            val audioUrl = request("$URL/upload", contentType = "application/octet-stream", body = wav)
                .getString("upload_url")
            val options = JSONObject().put("audio_url", audioUrl)
            if (language != null) options.put("language_code", language) else options.put("language_detection", true)
            val id = request(
                "$URL/transcript", contentType = "application/json", body = options.toString().toByteArray()
            ).getString("id")
            repeat(MAX_POLLS) {
                Thread.sleep(POLL_DELAY_MS)
                val result = request("$URL/transcript/$id")
                when (result.getString("status")) {
                    "completed" -> return if (result.isNull("text")) "" else result.getString("text")
                    "error" -> {
                        val error = result.optString("error")
                        // Noise that looked like speech
                        if ("no spoken audio" in error) return ""
                        throw IOException(error)
                    }
                }
            }
            throw IOException("Timed out waiting for AssemblyAI")
        }

        private companion object {
            private const val URL = "https://api.assemblyai.com/v2"
            private const val POLL_DELAY_MS = 700L
            private const val MAX_POLLS = 90
        }
    }

    companion object {
        private const val TIMEOUT_MS = 20_000
        private const val MAX_ERROR_LENGTH = 200
        private const val MAX_CONTEXT_LENGTH = 200
        private const val WAV_HEADER = 44

        /** Languages that both providers recognize. */
        val LANGUAGES = listOf(
            "af", "ar", "az", "be", "bg", "bs", "ca", "cs", "cy", "da", "de", "el", "en", "es", "et", "fa", "fi",
            "fr", "gl", "he", "hi", "hr", "hu", "hy", "id", "is", "it", "ja", "kk", "kn", "ko", "lt", "lv", "mk",
            "mr", "ms", "ne", "nl", "no", "pl", "pt", "ro", "ru", "sk", "sl", "sr", "sv", "sw", "ta", "th", "tl",
            "tr", "uk", "ur", "vi", "zh"
        )

        /** The first [size] samples of [audio] as a 16-bit WAV file. */
        fun toWav(audio: FloatArray, size: Int): ByteArray {
            val rate = LiveTranscriber.SAMPLE_RATE
            val wav = ByteBuffer.allocate(WAV_HEADER + size * 2).order(ByteOrder.LITTLE_ENDIAN)
            wav.put("RIFF".toByteArray()).putInt(WAV_HEADER - 8 + size * 2).put("WAVE".toByteArray())
            wav.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            wav.putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
            wav.put("data".toByteArray()).putInt(size * 2)
            for (i in 0 until size) wav.putShort((audio[i] * 32767f).coerceIn(-32768f, 32767f).toInt().toShort())
            return wav.array()
        }
    }
}
