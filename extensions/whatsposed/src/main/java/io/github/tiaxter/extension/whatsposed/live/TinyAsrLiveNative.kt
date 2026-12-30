package io.github.tiaxter.extension.whatsposed.live

/** JNI bridge to the live sessions of tinyasr (native/live_jni.cpp). Handles are not thread-safe. */
internal object TinyAsrLiveNative {

    init {
        System.loadLibrary("tinyasr_jni")
    }

    /** [model] comes from TinyAsrNative.loadModel, and must be freed after the session. */
    external fun open(model: Long, language: String): Long

    /** What changed in the text: a JSON array of events in UTF-8, see tinyasr.h. */
    external fun push(session: Long, pcm: FloatArray, length: Int): ByteArray?
    external fun finish(session: Long): ByteArray?
    external fun close(session: Long)
}
