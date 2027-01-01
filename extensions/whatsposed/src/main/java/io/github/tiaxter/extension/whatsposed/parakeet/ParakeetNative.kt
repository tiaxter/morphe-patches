package io.github.tiaxter.extension.whatsposed.parakeet

/** JNI bridge to Parakeet and sherpa-onnx (native/parakeet). One call at a time for each handle. */
internal object ParakeetNative {

    init {
        // The linker finds the libraries that these two need by their names, but only if they are loaded already
        System.loadLibrary("onnxruntime")
        System.loadLibrary("sherpa-onnx-c-api")
        System.loadLibrary("parakeet_jni")
    }

    /** [directory] is the path of the files of the model, in UTF-8. */
    external fun load(directory: ByteArray, threads: Int): Long
    external fun free(handle: Long)

    /**
     * Transcribes the beginning of [audio], where there must be 30 seconds unless it is the end. Returns lines in UTF-8:
     * how many samples were used, and then the start, the end, the probability and the text of each word. The times are in
     * seconds, from [offset].
     */
    external fun transcribe(handle: Long, audio: FloatArray, size: Int, offset: Float): ByteArray
}
