// Transcribes audio with Parakeet TDT and sherpa-onnx. No JNI here, so that it can also be tried on a computer.
#pragma once

#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstring>
#include <memory>
#include <stdexcept>
#include <string>
#include <vector>

#include "sherpa-onnx/c-api/c-api.h"

namespace parakeet {

constexpr int SAMPLE_RATE = 16000;

struct Word {
    std::string text;
    float start;
    float end;
    /** The logarithm of the probability of its least sure token with a letter or digit. */
    float logProbability;
};

class Recognizer {
public:
    /** The files are those of sherpa-onnx, in directory. */
    Recognizer(const std::string &directory, int threads) {
        const std::string encoder = directory + "/encoder.int8.onnx";
        const std::string decoder = directory + "/decoder.int8.onnx";
        const std::string joiner = directory + "/joiner.int8.onnx";
        const std::string tokens = directory + "/tokens.txt";
        SherpaOnnxOfflineRecognizerConfig config;
        memset(&config, 0, sizeof config);
        config.feat_config.sample_rate = SAMPLE_RATE;
        config.feat_config.feature_dim = 80;
        config.model_config.transducer.encoder = encoder.c_str();
        config.model_config.transducer.decoder = decoder.c_str();
        config.model_config.transducer.joiner = joiner.c_str();
        config.model_config.tokens = tokens.c_str();
        config.model_config.num_threads = threads;
        config.model_config.provider = "cpu";
        config.model_config.model_type = "nemo_transducer";
        config.decoding_method = "greedy_search";
        recognizer = SherpaOnnxCreateOfflineRecognizer(&config);
        if (!recognizer) throw std::runtime_error("Cannot load the model");
    }

    ~Recognizer() { SherpaOnnxDestroyOfflineRecognizer(recognizer); }

    Recognizer(const Recognizer &) = delete;
    Recognizer &operator=(const Recognizer &) = delete;

    /** The times of the words are in seconds, from the start of audio, which is mono at SAMPLE_RATE. */
    std::vector<Word> transcribe(const float *audio, size_t size) {
        using Stream = std::unique_ptr<const SherpaOnnxOfflineStream, decltype(&SherpaOnnxDestroyOfflineStream)>;
        using Result = std::unique_ptr<
            const SherpaOnnxOfflineRecognizerResult, decltype(&SherpaOnnxDestroyOfflineRecognizerResult)>;
        std::vector<Word> words;
        // Less than this has no frames at all
        if (size < SAMPLE_RATE / 10) return words;
        Stream stream(SherpaOnnxCreateOfflineStream(recognizer), SherpaOnnxDestroyOfflineStream);
        if (!stream) throw std::runtime_error("Cannot create a stream");
        SherpaOnnxAcceptWaveformOffline(stream.get(), SAMPLE_RATE, audio, static_cast<int32_t>(size));
        SherpaOnnxDecodeOfflineStream(recognizer, stream.get());
        Result result(SherpaOnnxGetOfflineStreamResult(stream.get()), SherpaOnnxDestroyOfflineRecognizerResult);
        if (!result) return words;

        bool isFirst = true;
        for (int i = 0; i < result->count; i++) {
            std::string token = result->tokens_arr[i];
            bool isStart = isFirst;
            for (const char *space : {" ", "\u2581"}) {
                const size_t length = strlen(space);
                if (token.compare(0, length, space) == 0) {
                    token.erase(0, length);
                    isStart = true;
                }
            }
            const float start = result->timestamps ? result->timestamps[i] : 0;
            const float end = start + (result->durations ? result->durations[i] : 0.08f);
            if (isStart && (words.empty() || !words.back().text.empty())) words.push_back({"", start, end, 0});
            words.back().text += token;
            if (result->ys_log_probs && hasLetter(token)) {
                words.back().logProbability = std::min(words.back().logProbability, result->ys_log_probs[i]);
            }
            words.back().end = std::max(words.back().end, end);
            isFirst = false;
        }
        while (!words.empty() && words.back().text.empty()) words.pop_back();
        return words;
    }

private:
    const SherpaOnnxOfflineRecognizer *recognizer;

    /** Punctuation is often unsure, and nobody hears it. Anything that is not ASCII counts as a letter. */
    static bool hasLetter(const std::string &token) {
        return std::any_of(token.begin(), token.end(), [](unsigned char c) { return c >= 0x80 || std::isalnum(c); });
    }
};

} // namespace parakeet
