package io.github.tiaxter.extension.whatsposed.summary

import android.content.SharedPreferences

/** A model that can be chosen in the settings, where [id] is the value of "summary_model". */
internal class SummaryModel(
    val id: String,
    val name: String,
    repository: String,
    commit: String,
    val file: String,
    /** Of the whole file: a download that does not match is not used. */
    val sha256: String,
    /** Rounded up: only to tell the user, and to check the free space. */
    val megabytes: Int,
    /** With less memory than this, the phone may close the other apps or not load the model at all. */
    val minimumMemoryGb: Int,
    private val format: Format,
    /** The file is for LiteRT-LM, which can use the graphics processor, instead of llama.cpp. */
    val usesGpu: Boolean = false,
    /** In how many messages it can find the jokes. With more it takes too long, or takes serious ones for jokes. */
    val findsJokesIn: Int = 0,
    /** It leaves out fewer things in a long chat if it names them first. The others leave out more. */
    val namesTopics: Boolean = false,
    /** In a group it takes the "you" in a message for the reader, if it is not told that it is someone else. */
    val mistakesYou: Boolean = false,
    /** The SHA-256 of an older file with the same name, which is removed when this one is downloaded. */
    val replaced: String? = null
) {
    val url = "https://huggingface.co/$repository/resolve/$commit/$file?download=true"

    /** What comes before and after the text of the user, see the chat templates of the models. */
    enum class Format(val system: String, val user: String, val answer: String) {
        GEMMA("<|turn>system\n", "<turn|>\n<|turn>user\n", "<turn|>\n<|turn>model\n")
    }

    fun before(instructions: String) = format.system + instructions + format.user
    fun after() = format.answer

    companion object {
        /** In the order in which the settings show them. */
        val all = listOf(
            SummaryModel(
                "gemma-4-e4b-gpu", "Gemma 4 E4B (GPU)",
                "litert-community/gemma-4-E4B-it-litert-lm", "b36a48015f01c40eb6f973fc4dd3b7e67d1f734e",
                "gemma-4-E4B-it.litertlm",
                "5fe10535721076d52470ace26f54952b1648fbbaf5e56f707e5432a74dc5bd1d",
                megabytes = 3490, minimumMemoryGb = 12, Format.GEMMA, usesGpu = true,
                findsJokesIn = 100, namesTopics = true,
                replaced = "0b2a8980ce155fd97673d8e820b4d29d9c7d99b8fa6806f425d969b145bd52e0"
            ),
            SummaryModel(
                "gemma-4-e2b-gpu", "Gemma 4 E2B (GPU)",
                "litert-community/gemma-4-E2B-it-litert-lm", "c6a1202a829ddd234650c1adaebfa7215c935c8b",
                "gemma-4-E2B-it.litertlm",
                "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415",
                megabytes = 2490, minimumMemoryGb = 8, Format.GEMMA, usesGpu = true,
                findsJokesIn = 15, mistakesYou = true,
                replaced = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c"
            ),
            SummaryModel(
                "gemma-4-e4b", "Gemma 4 E4B",
                "unsloth/gemma-4-E4B-it-GGUF", "bfc15c382204943c3a8fff0c750b94ae2364d7a3",
                "gemma-4-E4B-it-Q4_K_M.gguf",
                "85a896a047553e842f25297ee5b031d64ff30147d9c4af17b1e4b394cd1fab87",
                megabytes = 4980, minimumMemoryGb = 12, Format.GEMMA, findsJokesIn = 100, namesTopics = true
            ),
            SummaryModel(
                "gemma-4-e2b", "Gemma 4 E2B",
                "unsloth/gemma-4-E2B-it-GGUF", "0314792d7f1f7e229411f620751375812bb9faf2",
                "gemma-4-E2B-it-Q4_K_M.gguf",
                "740185b21d22ceb83a11c3aa62ad5842ef32c70f6096d756bbee85a1e4ec34b8",
                megabytes = 3110, minimumMemoryGb = 8, Format.GEMMA,
                findsJokesIn = 15, mistakesYou = true
            )
        )

        /** The files of the models that are no longer offered, and their SHA-256: they are deleted if they are there. */
        val removed = mapOf(
            "LFM2.5-8B-A1B-Q4_K_M.gguf" to "4923ec14f06b968b74d663e5949867d2d9c3bf13a20b8be1a9f9af39989b2bb0",
            "LFM3-1.7B-Q4_K_M.gguf" to "3793e1e6e2266919d6e015287221b41100175a98eddaba92e111aed3b05c93c4",
            "Qwen3.5-4B-Q4_K_M.gguf" to "00fe7986ff5f6b463e62455821146049db6f9313603938a70800d1fb69ef11a4",
            "Qwen3.5-2B-Q4_K_M.gguf" to "aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223",
            "Qwen3.5-0.8B-Q4_K_M.gguf" to "bd258782e35f7f458f8aced1adc053e6e92e89bc735ba3be89d38a06121dc517"
        )

        private const val PREF_ENABLED = "summary_enabled"
        private const val PREF_MODEL = "summary_model"

        fun find(id: String?): SummaryModel? = all.firstOrNull { it.id == id }

        /** The one chosen in the settings, even if the summaries are turned off. */
        fun chosen(preferences: SharedPreferences) = find(preferences.getString(PREF_MODEL, null))

        /** The one to summarize with, or null if there are no summaries. */
        fun active(preferences: SharedPreferences) =
            if (preferences.getBoolean(PREF_ENABLED, true)) chosen(preferences) else null
    }
}
