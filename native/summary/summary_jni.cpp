// JNI bridge between SummaryNative.kt and llama.cpp.
#include <jni.h>

#include <algorithm>
#include <atomic>
#include <cstdio>
#include <memory>
#include <stdexcept>
#include <string>
#include <vector>

#include "llama.h"

#ifdef __ANDROID__
#include <android/log.h>
#endif

namespace {

constexpr int BATCH = 256;

struct Summarizer {
    llama_model *model = nullptr;
    int threads = 4;
    std::atomic<bool> cancelled{false};

    // What the model has in memory after reading the instructions, which are the same for every summary
    std::vector<llama_token> instructions;
    std::vector<uint8_t> instructionsState;

    ~Summarizer() {
        if (model) llama_model_free(model);
    }
};

struct Cancelled {};

using Context = std::unique_ptr<llama_context, decltype(&llama_free)>;
using Sampler = std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)>;

std::string toString(JNIEnv *env, jbyteArray bytes) {
    std::string result(env->GetArrayLength(bytes), '\0');
    env->GetByteArrayRegion(bytes, 0, static_cast<jsize>(result.size()), reinterpret_cast<jbyte *>(&result[0]));
    return result;
}

jbyteArray toBytes(JNIEnv *env, const std::string &text) {
    jbyteArray result = env->NewByteArray(static_cast<jsize>(text.size()));
    if (result) {
        env->SetByteArrayRegion(
            result, 0, static_cast<jsize>(text.size()), reinterpret_cast<const jbyte *>(text.data()));
    }
    return result;
}

/** With special, "<|im_start|>" and the like are control tokens instead of text. */
void tokenize(const llama_vocab *vocab, const std::string &text, bool special, std::vector<llama_token> &out) {
    const int length = static_cast<int>(text.size());
    std::vector<llama_token> tokens(text.size() + 8);
    const int count = llama_tokenize(
        vocab, text.data(), length, tokens.data(), static_cast<int>(tokens.size()), false, special);
    if (count < 0) throw std::runtime_error("Cannot tokenize the text");
    out.insert(out.end(), tokens.begin(), tokens.begin() + count);
}

std::string piece(const llama_vocab *vocab, llama_token token) {
    std::string result(64, '\0');
    int size = llama_token_to_piece(vocab, token, &result[0], static_cast<int>(result.size()), 0, false);
    if (size < 0) {
        result.resize(-size);
        size = llama_token_to_piece(vocab, token, &result[0], static_cast<int>(result.size()), 0, false);
    }
    result.resize(std::max(size, 0));
    return result;
}

/** The length of text without a character that is still incomplete at its end. */
size_t completeLength(const std::string &text) {
    size_t start = text.size();
    for (int i = 0; i < 4 && start > 0; i++) {
        const auto byte = static_cast<unsigned char>(text[--start]);
        if ((byte & 0xC0) == 0x80) continue;
        const size_t size = byte < 0x80 ? 1 : byte >= 0xF0 ? 4 : byte >= 0xE0 ? 3 : 2;
        return start + size > text.size() ? start : text.size();
    }
    return text.size();
}

void decode(Summarizer &summarizer, llama_context *context, llama_token *tokens, int count) {
    const int result = llama_decode(context, llama_batch_get_one(tokens, count));
    if (summarizer.cancelled) throw Cancelled();
    if (result != 0) throw std::runtime_error("llama_decode failed: " + std::to_string(result));
}

void decodeAll(Summarizer &summarizer, llama_context *context, std::vector<llama_token> &tokens) {
    for (size_t i = 0; i < tokens.size(); i += BATCH) {
        decode(summarizer, context, &tokens[i], static_cast<int>(std::min<size_t>(BATCH, tokens.size() - i)));
    }
}

std::vector<llama_token> instructionTokens(const llama_vocab *vocab, const std::string &before) {
    std::vector<llama_token> tokens;
    if (llama_vocab_get_add_bos(vocab)) tokens.push_back(llama_vocab_bos(vocab));
    tokenize(vocab, before, true, tokens);
    return tokens;
}

Context newContext(Summarizer &summarizer, int size) {
    auto parameters = llama_context_default_params();
    parameters.n_ctx = size;
    parameters.n_batch = BATCH;
    parameters.n_ubatch = BATCH;
    parameters.n_threads = summarizer.threads;
    parameters.n_threads_batch = summarizer.threads;
    parameters.no_perf = true;
    parameters.abort_callback = [](void *data) { return static_cast<Summarizer *>(data)->cancelled.load(); };
    parameters.abort_callback_data = &summarizer;
    Context context(llama_init_from_model(summarizer.model, parameters), llama_free);
    if (!context) throw std::runtime_error("Not enough memory for the model");
    return context;
}

/** Makes the model read the instructions, or restores what it had in memory after them. */
void readInstructions(Summarizer &summarizer, llama_context *context, std::vector<llama_token> &tokens) {
    auto &state = summarizer.instructionsState;
    if (!state.empty() && summarizer.instructions == tokens) {
        if (llama_state_seq_set_data(context, state.data(), state.size(), 0) == state.size()) return;
        llama_memory_clear(llama_get_memory(context), true);
    }
    state.clear();
    decodeAll(summarizer, context, tokens);

    std::vector<uint8_t> data(llama_state_seq_get_size(context, 0));
    // Without it the summary is only slower the next time
    if (data.empty() || llama_state_seq_get_data(context, data.data(), data.size(), 0) != data.size()) return;
    state = std::move(data);
    summarizer.instructions = tokens;
}

std::string summarize(
    JNIEnv *env, Summarizer &summarizer, const std::string &before, const std::string &text,
    const std::string &after, int maxTokens, int maxContext, jobject listener, jmethodID onText
) {
    const llama_vocab *vocab = llama_model_get_vocab(summarizer.model);
    std::vector<llama_token> instructions = instructionTokens(vocab, before);
    std::vector<llama_token> prompt;
    // What people say must not be able to end their turn
    tokenize(vocab, text, false, prompt);
    tokenize(vocab, after, true, prompt);

    const int needed = static_cast<int>(instructions.size() + prompt.size()) + maxTokens;
    if (needed > maxContext) throw std::length_error("The text is too long");

    Context context = newContext(summarizer, needed);
    readInstructions(summarizer, context.get(), instructions);
    decodeAll(summarizer, context.get(), prompt);

    // Close to the most likely words, because a summary must not be creative
    Sampler sampler(llama_sampler_chain_init(llama_sampler_chain_default_params()), llama_sampler_free);
    llama_sampler_chain_add(
        sampler.get(), llama_sampler_init_penalties(llama_vocab_n_tokens(vocab), 64, 1.05f, 0, 0));
    llama_sampler_chain_add(sampler.get(), llama_sampler_init_top_k(40));
    llama_sampler_chain_add(sampler.get(), llama_sampler_init_top_p(0.9f, 1));
    llama_sampler_chain_add(sampler.get(), llama_sampler_init_temp(0.2f));
    llama_sampler_chain_add(sampler.get(), llama_sampler_init_dist(42));

    std::string summary;
    for (int i = 0; i < maxTokens; i++) {
        llama_token token = llama_sampler_sample(sampler.get(), context.get(), -1);
        if (llama_vocab_is_eog(vocab, token)) break;
        summary += piece(vocab, token);

        jbyteArray bytes = toBytes(env, summary.substr(0, completeLength(summary)));
        if (bytes) env->CallVoidMethod(listener, onText, bytes);
        if (env->ExceptionCheck()) return {};
        env->DeleteLocalRef(bytes);

        if (i + 1 < maxTokens) decode(summarizer, context.get(), &token, 1);
    }
    return summary.substr(0, completeLength(summary));
}

void throwJava(JNIEnv *env, const char *type, const char *message) {
    if (env->ExceptionCheck()) return;
    if (jclass exception = env->FindClass(type)) env->ThrowNew(exception, message);
}

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_io_github_tiaxter_extension_whatsposed_summary_SummaryNative_load(
    JNIEnv *env, jobject, jbyteArray path, jint threads
) {
    try {
        llama_log_set([](ggml_log_level level, const char *text, void *) {
            if (level != GGML_LOG_LEVEL_ERROR && level != GGML_LOG_LEVEL_WARN) return;
#ifdef __ANDROID__
            __android_log_write(
                level == GGML_LOG_LEVEL_ERROR ? ANDROID_LOG_ERROR : ANDROID_LOG_WARN, "VoiceSummary", text);
#else
            fputs(text, stderr);
#endif
        }, nullptr);
        llama_backend_init();
        auto summarizer = std::make_unique<Summarizer>();
        summarizer->threads = threads;
        auto parameters = llama_model_default_params();
        parameters.n_gpu_layers = 0;
        // The weights are rearranged for the processor: with a mapped file, the original ones would stay in memory too
        parameters.load_mode = LLAMA_LOAD_MODE_NONE;
        summarizer->model = llama_model_load_from_file(toString(env, path).c_str(), parameters);
        if (!summarizer->model) throw std::runtime_error("Cannot load the model");
        return reinterpret_cast<jlong>(summarizer.release());
    } catch (const std::exception &e) {
        throwJava(env, "java/lang/IllegalStateException", e.what());
        return 0;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_tiaxter_extension_whatsposed_summary_SummaryNative_free(JNIEnv *, jobject, jlong handle) {
    delete reinterpret_cast<Summarizer *>(handle);
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_tiaxter_extension_whatsposed_summary_SummaryNative_setCancelled(
    JNIEnv *, jobject, jlong handle, jboolean cancelled
) {
    reinterpret_cast<Summarizer *>(handle)->cancelled = cancelled;
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_tiaxter_extension_whatsposed_summary_SummaryNative_prepare(
    JNIEnv *env, jobject, jlong handle, jbyteArray before
) {
    try {
        auto &summarizer = *reinterpret_cast<Summarizer *>(handle);
        auto tokens = instructionTokens(llama_model_get_vocab(summarizer.model), toString(env, before));
        if (!summarizer.instructionsState.empty() && summarizer.instructions == tokens) return;
        Context context = newContext(summarizer, static_cast<int>(tokens.size()));
        readInstructions(summarizer, context.get(), tokens);
    } catch (const Cancelled &) {
        // The summary reads them again
    } catch (const std::exception &e) {
        throwJava(env, "java/lang/IllegalStateException", e.what());
    }
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_io_github_tiaxter_extension_whatsposed_summary_SummaryNative_summarize(
    JNIEnv *env, jobject, jlong handle, jbyteArray before, jbyteArray text, jbyteArray after, jint maxTokens,
    jint maxContext, jobject listener
) {
    try {
        jmethodID onText = env->GetMethodID(env->GetObjectClass(listener), "onText", "([B)V");
        if (!onText) return nullptr;
        const std::string summary = summarize(
            env, *reinterpret_cast<Summarizer *>(handle), toString(env, before), toString(env, text),
            toString(env, after), maxTokens, maxContext, listener, onText);
        return env->ExceptionCheck() ? nullptr : toBytes(env, summary);
    } catch (const Cancelled &) {
        return nullptr;
    } catch (const std::length_error &e) {
        throwJava(env, "java/lang/IllegalArgumentException", e.what());
    } catch (const std::exception &e) {
        throwJava(env, "java/lang/IllegalStateException", e.what());
    }
    return nullptr;
}
