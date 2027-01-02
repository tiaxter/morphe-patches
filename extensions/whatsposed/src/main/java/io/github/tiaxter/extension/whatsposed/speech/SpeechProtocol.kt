package io.github.tiaxter.extension.whatsposed.speech

/** The messages between WhatsApp and [SpeechService], which run in different apps. */
internal object SpeechProtocol {

    /** Transcribes what can be read from [AUDIO]. */
    const val TRANSCRIBE = 1

    /** The number that WhatsApp gave to the request, in every message. */
    const val REQUEST = "request"

    /** The end of a pipe to read, with 16-bit samples, mono at 16 kHz and in the order of the processor. */
    const val AUDIO = "audio"

    /** The name of the [SpeechModel]. */
    const val MODEL = "model"

    /** One or more of these languages are spoken, and the model knows all of them. */
    const val LANGUAGES = "languages"

    /** True to answer [DOWNLOADING] without starting a download if the model is not there. */
    const val ONLY_IF_INSTALLED = "only_if_installed"

    // Answers, one for each request
    /** The words are in [WORDS]. */
    const val DONE = 10

    /** The model is on its way, and [PERCENT] of it is there. */
    const val DOWNLOADING = 11

    /** [DETAIL] is for the log. */
    const val FAILED = 12

    /**
     * A line for each word in UTF-8, because a message cannot be large: start and end in seconds, probability and
     * text, which begins with the space before it.
     */
    const val WORDS = "words"
    const val PERCENT = "percent"
    const val DETAIL = "detail"
}
