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
    /** It writes what the example in [SummaryPrompt] says as if it were in the transcript. */
    val copiesExample: Boolean = false,
    /** It can tell which messages of a chat are only jokes. The others take serious messages for jokes too. */
    val findsJokes: Boolean = false
) {
    val url = "https://huggingface.co/$repository/resolve/$commit/$file?download=true"

    /** What comes before and after the text of the user, see the chat templates of the models. */
    enum class Format(val system: String, val user: String, val answer: String) {
        GEMMA("<|turn>system\n", "<turn|>\n<|turn>user\n", "<turn|>\n<|turn>model\n"),
        // The empty thoughts make the model answer at once
        QWEN(CHATML_SYSTEM, CHATML_USER, "$CHATML_ANSWER<think>\n\n</think>\n\n"),
        LFM(CHATML_SYSTEM, CHATML_USER, "$CHATML_ANSWER<think></think>")
    }

    fun before(instructions: String) = format.system + instructions + format.user
    fun after() = format.answer

    companion object {
        private const val CHATML_SYSTEM = "<|im_start|>system\n"
        private const val CHATML_USER = "<|im_end|>\n<|im_start|>user\n"
        private const val CHATML_ANSWER = "<|im_end|>\n<|im_start|>assistant\n"

        /** In the order in which the settings show them. */
        val all = listOf(
            SummaryModel(
                "gemma-4-e4b-gpu", "Gemma 4 E4B (GPU)",
                "litert-community/gemma-4-E4B-it-litert-lm", "f254b5ba6e36f7d89cc7892e268e9877bc20f0a0",
                "gemma-4-E4B-it.litertlm",
                "0b2a8980ce155fd97673d8e820b4d29d9c7d99b8fa6806f425d969b145bd52e0",
                megabytes = 3660, minimumMemoryGb = 12, Format.GEMMA, usesGpu = true,
                findsJokes = true
            ),
            SummaryModel(
                "gemma-4-e2b-gpu", "Gemma 4 E2B (GPU)",
                "litert-community/gemma-4-E2B-it-litert-lm", "2d74ac41a33d7da82f39f7d5720a04c68514a103",
                "gemma-4-E2B-it.litertlm",
                "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c",
                megabytes = 2590, minimumMemoryGb = 8, Format.GEMMA, usesGpu = true
            ),
            SummaryModel(
                "gemma-4-e4b", "Gemma 4 E4B",
                "unsloth/gemma-4-E4B-it-GGUF", "bfc15c382204943c3a8fff0c750b94ae2364d7a3",
                "gemma-4-E4B-it-Q4_K_M.gguf",
                "85a896a047553e842f25297ee5b031d64ff30147d9c4af17b1e4b394cd1fab87",
                megabytes = 4980, minimumMemoryGb = 12, Format.GEMMA, findsJokes = true
            ),
            SummaryModel(
                "gemma-4-e2b", "Gemma 4 E2B",
                "unsloth/gemma-4-E2B-it-GGUF", "0314792d7f1f7e229411f620751375812bb9faf2",
                "gemma-4-E2B-it-Q4_K_M.gguf",
                "740185b21d22ceb83a11c3aa62ad5842ef32c70f6096d756bbee85a1e4ec34b8",
                megabytes = 3110, minimumMemoryGb = 8, Format.GEMMA
            ),
            SummaryModel(
                "qwen3.5-4b", "Qwen3.5 4B",
                "unsloth/Qwen3.5-4B-GGUF", "e87f176479d0855a907a41277aca2f8ee7a09523",
                "Qwen3.5-4B-Q4_K_M.gguf",
                "00fe7986ff5f6b463e62455821146049db6f9313603938a70800d1fb69ef11a4",
                megabytes = 2750, minimumMemoryGb = 8, Format.QWEN
            ),
            SummaryModel(
                "qwen3.5-2b", "Qwen3.5 2B",
                "unsloth/Qwen3.5-2B-GGUF", "802854bfd388ed92748de119df31327962811548",
                "Qwen3.5-2B-Q4_K_M.gguf",
                "aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223",
                megabytes = 1280, minimumMemoryGb = 6, Format.QWEN
            ),
            SummaryModel(
                "qwen3.5-0.8b", "Qwen3.5 0.8B",
                "unsloth/Qwen3.5-0.8B-GGUF", "ed4bdcdbcce9f095bb49e8759176c64e45fa294b",
                "Qwen3.5-0.8B-Q4_K_M.gguf",
                "bd258782e35f7f458f8aced1adc053e6e92e89bc735ba3be89d38a06121dc517",
                megabytes = 533, minimumMemoryGb = 4, Format.QWEN
            ),
            // A mixture of experts: it reads and writes with 1.5 of its 8.3 billion parameters at a time
            SummaryModel(
                "lfm2.5-8b-a1b", "LFM2.5 8B",
                "LiquidAI/LFM2.5-8B-A1B-GGUF", "49c14831707011e64d70b2ebd8462ba08d608434",
                "LFM2.5-8B-A1B-Q4_K_M.gguf",
                "4923ec14f06b968b74d663e5949867d2d9c3bf13a20b8be1a9f9af39989b2bb0",
                megabytes = 5160, minimumMemoryGb = 12, Format.LFM, copiesExample = true
            ),
            SummaryModel(
                "lfm3-1.7b", "LFM3 1.7B",
                "LiquidAI/LFM3-1.7B-GGUF", "b3f2ae5d73cd3c91bf40e8ba752c648aa05dffdf",
                "LFM3-1.7B-Q4_K_M.gguf",
                "3793e1e6e2266919d6e015287221b41100175a98eddaba92e111aed3b05c93c4",
                megabytes = 1100, minimumMemoryGb = 6, Format.LFM
            )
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
