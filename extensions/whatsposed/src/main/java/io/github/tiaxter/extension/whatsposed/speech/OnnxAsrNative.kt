package io.github.tiaxter.extension.whatsposed.speech

/** JNI bridge to ONNX Runtime (native/onnx-asr). One call at a time for each handle. The paths are in UTF-8. */
internal object OnnxAsrNative {

    init {
        // The linker finds it by its name, but only if it is loaded already
        System.loadLibrary("onnxruntime")
        System.loadLibrary("onnx_asr_jni")
    }

    external fun loadGigaam(encoder: ByteArray, decoder: ByteArray, joiner: ByteArray, threads: Int): Long
    external fun freeGigaam(handle: Long)

    /**
     * Returns the tokens (IntArray), the logarithms of their probabilities (FloatArray) and the frame of 40 ms of each
     * (IntArray). [languages] are the slots of the ones that can be spoken.
     */
    external fun runGigaam(handle: Long, audio: FloatArray, size: Int, languages: IntArray): Array<Any>

    external fun loadCohere(encoder: ByteArray, decoder: ByteArray, threads: Int): Long
    external fun freeCohere(handle: Long)

    /**
     * Goes on from the tokens of [prompt] until [end]. Returns the tokens (IntArray), the logarithms of their
     * probabilities (FloatArray) and what [CohereAlignment.align] takes: the scores of the labels and of the boundaries
     * (FloatArray).
     */
    external fun runCohere(handle: Long, audio: FloatArray, size: Int, prompt: IntArray, end: Int): Array<Any>
}
