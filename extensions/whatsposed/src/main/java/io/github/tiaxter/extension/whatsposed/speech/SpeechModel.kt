package io.github.tiaxter.extension.whatsposed.speech

import java.io.File

/**
 * The speech recognition models that run in [SpeechService]. [provider] is in the preference of the transcription
 * provider, and also the name of their directory. [title] is for the user.
 */
internal enum class SpeechModel(
    val provider: String,
    val title: String,
    /** The ones it knows, with the codes of tinyasr. */
    val languages: Set<String>,
    val commit: String,
    repository: String,
    val parts: List<Part>,
    val load: (directory: File, threads: Int) -> SpeechEngine
) {
    /** By NVIDIA (CC BY 4.0), converted by the authors of sherpa-onnx. */
    PARAKEET(
        "parakeet",
        "Parakeet",
        setOf(
            "bg", "hr", "cs", "da", "nl", "en", "et", "fi", "fr", "de", "el", "hu", "it", "lv", "lt", "mt", "pl", "pt",
            "ro", "sk", "sl", "es", "sv", "ru", "uk"
        ),
        "1b9656b62082e659d631466eedad15e7fa75b2e0",
        "csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8",
        listOf(
            Part("encoder.int8.onnx", 653312901, "75746d7d8c3c386eb12e4a853f97bc821c577f2635aba078777ed3466c5dfd2f"),
            Part("decoder.int8.onnx", 11845274, "0222a86147299d4dee90edf95b6d13827edb42ad8b7c9cf0b2582f030937c0b5"),
            Part("joiner.int8.onnx", 6355277, "cbd02f3696e9944970111fb439d9c3fd365a80374565f13f2b9c7007d253fc98"),
            Part("tokens.txt", 93939, "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d")
        ),
        ::ParakeetEngine
    ),

    /** By Cohere (Apache 2.0), converted by the author of onnx-asr. */
    COHERE(
        "cohere",
        "Cohere Nano",
        CohereEngine.LANGUAGES.keys,
        "973ca64d832712b3f731cf6c3aa6e36235400fe4",
        "istupakov/cohere-transcribe-2.0-nano-onnx",
        listOf(
            Part(CohereEngine.ENCODER, 395566171, "6dbf416a67c1fd426b4b14af46351da7ab04d6068db56160cd56c5e515dd9534"),
            Part(CohereEngine.DECODER, 93081543, "294c0e8cbedd6e4a1dca5b35fb9a01e76ece91e398ca434f2ac2cbeef1a88598"),
            Part(CohereEngine.VOCABULARY, 207432, "21ab6cd6f8e45f78021764f2e904e66434ff3a82508463a7f0a218eada320899"),
            Part(CohereEngine.ALIGNMENT, 527544, "af2ca2afb9121c20ec68ab6c82aab44f810937f1923c6a45be3977443e9c12b2")
        ),
        ::CohereEngine
    ),

    /** By SberDevices (MIT), converted by the author of onnx-asr. */
    GIGAAM(
        "gigaam",
        "GigaAM v2",
        GigaamEngine.LANGUAGES.keys,
        "39b9977f675ece233cb98c6a6aad03262bc47165",
        "istupakov/gigaam-multilingual-v2-onnx",
        listOf(
            Part(GigaamEngine.ENCODER, 796124069, "dc27136594f12c6584ce9f71e24a09c915056586fb4fdcf124044fd237e3b5cf"),
            Part(GigaamEngine.DECODER, 5999257, "962c905310387da180527fc46c5ede8b603faf8877a30a7f5e1a60236dfdb52e"),
            Part(GigaamEngine.JOINER, 1775018, "67cbbafbd22625012f25bce351add925f62cff7bfb7b73238676a5a57374cd92"),
            Part(GigaamEngine.VOCABULARY, 40401, "0d6873073f5ba056dcd2ecd57654f27ff84c2474c7b399b6d39a9dfecdf533f1")
        ),
        ::GigaamEngine
    );

    class Part(val name: String, val size: Long, val sha256: String)

    val url = "https://huggingface.co/$repository/resolve/$commit"

    companion object {
        fun of(provider: String?) = entries.firstOrNull { it.provider == provider }
    }
}
