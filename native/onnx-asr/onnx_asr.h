// Runs the models of onnx-asr (MIT) with ONNX Runtime. What to do with the tokens is up to the caller. No JNI here, so
// that it can also be tried on a computer.
#pragma once

#include <algorithm>
#include <array>
#include <cmath>
#include <stdexcept>
#include <string>
#include <vector>

#include "mel.h"
#include "onnxruntime_cxx_api.h"

namespace onnx_asr {

inline Ort::Env &environment() {
    static Ort::Env env(ORT_LOGGING_LEVEL_WARNING, "onnx-asr");
    return env;
}

inline Ort::Session open(const std::string &path, int threads) {
    Ort::SessionOptions options;
    options.SetIntraOpNumThreads(threads);
    options.SetInterOpNumThreads(1);
    return Ort::Session(environment(), path.c_str(), options);
}

/** The tensor uses values, which must outlive it. */
template <typename T>
Ort::Value tensor(std::vector<T> &values, const std::vector<int64_t> &shape) {
    static const auto memory = Ort::MemoryInfo::CreateCpu(OrtArenaAllocator, OrtMemTypeDefault);
    return Ort::Value::CreateTensor<T>(memory, values.data(), values.size(), shape.data(), shape.size());
}

inline std::vector<Ort::Value> run(
    Ort::Session &session, const std::vector<const char *> &inputs, const std::vector<Ort::Value> &values,
    const std::vector<const char *> &outputs
) {
    return session.Run(
        Ort::RunOptions{nullptr}, inputs.data(), values.data(), values.size(), outputs.data(), outputs.size());
}

/** The likeliest of count scores, with the logarithm of its probability. */
inline std::pair<int, float> best(const float *scores, size_t count) {
    const float *top = std::max_element(scores, scores + count);
    double sum = 0;
    for (size_t i = 0; i < count; i++) sum += std::exp(static_cast<double>(scores[i] - *top));
    return {static_cast<int>(top - scores), static_cast<float>(-std::log(sum))};
}

// Less than this has too few frames
constexpr size_t MIN_SAMPLES = SAMPLE_RATE / 10;

/** GigaAM Multilingual v2: a transducer. */
class Gigaam {
public:
    struct Token {
        int id;
        /** Of 40 ms. */
        int frame;
        float logProbability;
    };

    Gigaam(const std::string &encoder, const std::string &decoder, const std::string &joiner, int threads)
        : encoder(open(encoder, threads)), decoder(open(decoder, 1)), joiner(open(joiner, 1)) {}

    /** languages are the slots of those that can be spoken. */
    std::vector<Token> transcribe(const float *audio, size_t size, const std::vector<int> &languages) {
        std::vector<Token> tokens;
        if (size < MIN_SAMPLES) return tokens;
        Features features = gigaamFeatures(audio, size);
        std::vector<int64_t> length{features.frames};
        std::vector<float> language(LANGUAGE_SLOTS);
        for (const int slot : languages) language.at(slot) += 1.f / static_cast<float>(languages.size());
        std::vector<Ort::Value> inputs;
        inputs.push_back(tensor(features.values, {1, features.bands, features.frames}));
        inputs.push_back(tensor(length, {1}));
        inputs.push_back(tensor(language, {1, LANGUAGE_SLOTS}));
        const auto encoded =
            run(encoder, {"audio_signal", "length", "language_vector"}, inputs, {"encoded", "encoded_len"});
        const auto shape = encoded[0].GetTensorTypeAndShapeInfo().GetShape();
        const int64_t channels = shape[1], width = shape[2];
        const int64_t frames = std::min<int64_t>(width, encoded[1].GetTensorData<int32_t>()[0]);
        const auto *values = encoded[0].GetTensorData<float>();

        std::vector<float> h(STATE), c(STATE), frame(channels);
        std::vector<int64_t> last{-1};
        std::vector<Ort::Value> predicted;
        for (int64_t t = 0; t < frames; t++) {
            for (int64_t i = 0; i < channels; i++) frame[i] = values[i * width + t];
            for (int count = 0; count < MAX_TOKENS_PER_FRAME; count++) {
                // It only depends on the tokens before
                if (predicted.empty()) predicted = predict(last[0], h, c);
                std::vector<float> state(
                    predicted[0].GetTensorData<float>(), predicted[0].GetTensorData<float>() + STATE);
                std::vector<Ort::Value> joined;
                joined.push_back(tensor(frame, {1, channels, 1}));
                joined.push_back(tensor(state, {1, STATE, 1}));
                const auto scores = run(joiner, {"enc", "dec"}, joined, {"joint"});
                const size_t vocabulary = scores[0].GetTensorTypeAndShapeInfo().GetElementCount();
                const auto [id, logProbability] = best(scores[0].GetTensorData<float>(), vocabulary);
                // The blank is the last one
                if (id == static_cast<int>(vocabulary) - 1) break;
                tokens.push_back({id, static_cast<int>(t), logProbability});
                last[0] = id;
                std::copy_n(predicted[1].GetTensorData<float>(), STATE, h.begin());
                std::copy_n(predicted[2].GetTensorData<float>(), STATE, c.begin());
                predicted.clear();
            }
        }
        return tokens;
    }

private:
    static constexpr int LANGUAGE_SLOTS = 32;
    static constexpr int STATE = 320;
    static constexpr int MAX_TOKENS_PER_FRAME = 3;
    static constexpr int BLANK = 4026;

    Ort::Session encoder, decoder, joiner;

    std::vector<Ort::Value> predict(int64_t last, std::vector<float> &h, std::vector<float> &c) {
        std::vector<int64_t> token{last < 0 ? BLANK : last};
        std::vector<Ort::Value> inputs;
        inputs.push_back(tensor(token, {1, 1}));
        inputs.push_back(tensor(h, {1, 1, STATE}));
        inputs.push_back(tensor(c, {1, 1, STATE}));
        return run(decoder, {"x", "h.1", "c.1"}, inputs, {"dec", "h", "c"});
    }
};

/** Cohere Transcribe 2: writes like a language model, and tells apart when each word was said. */
class Cohere {
public:
    struct Result {
        std::vector<int> tokens;
        std::vector<float> logProbabilities;
        /** For each frame of 80 ms, the scores of the labels of the alignment. */
        std::vector<float> alignment;
        /** For each frame of 10 ms, the scores of the start and of the end of a word. */
        std::vector<float> boundaries;
    };

    Cohere(const std::string &encoder, const std::string &decoder, int threads)
        : encoder(open(encoder, threads)), decoder(open(decoder, threads)) {}

    /** The model goes on from prompt, until the token end. */
    Result transcribe(const float *audio, size_t size, const std::vector<int> &prompt, int end) {
        Result result;
        if (size < MIN_SAMPLES) return result;
        Features features = nemoFeatures(audio, size);
        const int64_t used = features.frames - 1;
        std::vector<int64_t> length{used};
        std::vector<Ort::Value> inputs;
        inputs.push_back(tensor(features.values, {1, features.bands, features.frames}));
        inputs.push_back(tensor(length, {1}));
        auto encoded = run(
            encoder, {"audio_signal", "length"}, inputs,
            {"encoder_embeddings", "encoder_mask", "alignment_logits", "word_boundary_logits"});
        copy(encoded[2], (used - 1) / SUBSAMPLING + 1, result.alignment);
        copy(encoded[3], used, result.boundaries);

        std::vector<int64_t> tokens(prompt.begin(), prompt.end());
        std::vector<float> none(1);
        static const auto memory = Ort::MemoryInfo::CreateCpu(OrtArenaAllocator, OrtMemTypeDefault);
        const std::array<int64_t, 4> empty{2 * LAYERS, 1, 0, STATE};
        std::vector<Ort::Value> values;
        values.push_back(tensor(tokens, {1, static_cast<int64_t>(tokens.size())}));
        values.push_back(std::move(encoded[0]));
        values.push_back(std::move(encoded[1]));
        values.push_back(Ort::Value::CreateTensor<float>(memory, none.data(), 0, empty.data(), empty.size()));
        for (size_t count = prompt.size(); count < MAX_TOKENS; count++) {
            auto outputs = run(
                decoder, {"input_ids", "encoder_embeddings", "encoder_mask", "decoder_mems"}, values,
                {"logits", "decoder_hidden_states"});
            const auto info = outputs[0].GetTensorTypeAndShapeInfo();
            const size_t vocabulary = static_cast<size_t>(info.GetShape().back());
            const auto [id, logProbability] =
                best(outputs[0].GetTensorData<float>() + info.GetElementCount() - vocabulary, vocabulary);
            if (id == end) break;
            result.tokens.push_back(id);
            result.logProbabilities.push_back(logProbability);
            tokens.assign(1, id);
            values[0] = tensor(tokens, {1, 1});
            values[3] = std::move(outputs[1]);
        }
        return result;
    }

private:
    static constexpr int SUBSAMPLING = 8;
    static constexpr int LAYERS = 4;
    static constexpr int STATE = 512;
    static constexpr size_t MAX_TOKENS = 512;

    Ort::Session encoder, decoder;

    /** The first rows of a tensor with one batch. */
    static void copy(const Ort::Value &value, int64_t rows, std::vector<float> &copied) {
        const auto shape = value.GetTensorTypeAndShapeInfo().GetShape();
        const auto *data = value.GetTensorData<float>();
        copied.assign(data, data + std::min(rows, shape[1]) * shape[2]);
    }
};

} // namespace onnx_asr
