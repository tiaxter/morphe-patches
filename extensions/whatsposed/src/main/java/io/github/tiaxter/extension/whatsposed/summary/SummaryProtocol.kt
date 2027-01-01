package io.github.tiaxter.extension.whatsposed.summary

/** The messages between WhatsApp and [SummaryService], which run in different apps. */
internal object SummaryProtocol {

    // Requests
    const val SUMMARIZE = 1
    const val CANCEL = 2

    /** Loads the model, if it is there, for the summary of a voice message that comes soon. It has no answers. */
    const val PRELOAD = 3

    /** The number that WhatsApp gave to the request, in every message. */
    const val REQUEST = "request"
    const val MODEL = "model"
    const val LANGUAGE = "language"
    const val DOWNLOAD_TITLE = "download_title"

    /** What the text is: the transcript of a voice message, messages of a chat or summaries of parts of them. */
    /** One of [SummaryPrompt.Length], for voice messages. */
    const val LENGTH = "length"

    /** How many times another summary was asked for. */
    const val ATTEMPT = "attempt"
    const val KIND = "kind"
    const val KIND_VOICE = 0
    const val KIND_CHAT = 1
    const val KIND_PARTS = 2

    /** The answer says for each message whether it is only a joke. */
    const val KIND_JOKES = 3

    /** A chat with nothing but jokes. */
    const val KIND_FUN = 4

    /** Like [KIND_CHAT], but the model first names the topics. */
    const val KIND_TOPICS = 5

    /** Whether the user agreed to download the model. */
    const val MAY_DOWNLOAD = "may_download"

    // Answers. After those marked with *, there are no others for the same request
    /** * The model is not there: ask again with [MAY_DOWNLOAD]. [LOW_MEMORY] tells if the phone may be too small. */
    const val NEEDS_DOWNLOAD = 10

    /** [PERCENT] of the download, or -1 while it waits for Wi-Fi. */
    const val DOWNLOADING = 11

    /** Checking the download or loading the model. */
    const val PREPARING = 12

    /** The beginning of the summary, in [TEXT]. */
    const val WRITING = 13

    /** * The whole summary, in [TEXT], with [IS_ON_GPU], [HAS_DRAFTER], [LOADING_MS] and [TOTAL_MS]. */
    const val DONE = 14

    /** * [TEXT] is the name of a string, and [DETAIL] is for the log. */
    const val FAILED = 15

    const val TEXT = "text"

    /** Whether a model can use its drafter, if it has one. */
    const val MAY_DRAFT = "may_draft"
    const val PERCENT = "percent"
    const val LOW_MEMORY = "low_memory"
    const val DETAIL = "detail"
    const val IS_ON_GPU = "is_on_gpu"
    const val HAS_DRAFTER = "has_drafter"

    /** How long the request waited for the model, which is part of [TOTAL_MS]. Downloads do not count. */
    const val LOADING_MS = "loading_ms"
    const val TOTAL_MS = "total_ms"
}
