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

    /**
     * Adds the words of the beginning of audio, mono at SAMPLE_RATE, and returns how many samples they are from. There
     * must be MAX_PIECE samples, unless they are the last ones. The times start from offset, in seconds.
     */
    size_t transcribe(const float *audio, size_t size, float offset, std::vector<Word> &words) {
        const size_t length = pieceLength(audio, size);
        recognize(audio, length, offset, words);
        return length;
    }

    // The memory and the time of the model grow faster than the audio
    static constexpr size_t MAX_PIECE = 30 * SAMPLE_RATE;

private:
    const SherpaOnnxOfflineRecognizer *recognizer;

    static constexpr size_t MIN_PIECE = 15 * SAMPLE_RATE;
    static constexpr size_t FRAME = SAMPLE_RATE / 50;
    static constexpr size_t PAUSE_FRAMES = 15;

    /** Cuts where it is quietest, so that no word is split. */
    static size_t pieceLength(const float *audio, size_t size) {
        if (size < MAX_PIECE) return size;
        std::vector<float> levels;
        for (size_t i = MIN_PIECE; i + FRAME <= MAX_PIECE; i += FRAME) {
            float sum = 0;
            for (size_t j = i; j < i + FRAME; j++) sum += audio[j] * audio[j];
            levels.push_back(sum);
        }
        size_t best = 0;
        float lowest = INFINITY;
        for (size_t i = 0; i + PAUSE_FRAMES <= levels.size(); i++) {
            float sum = 0;
            for (size_t j = i; j < i + PAUSE_FRAMES; j++) sum += levels[j];
            // The last one, if they are the same: with fewer pieces more is known around each word
            if (sum <= lowest) {
                lowest = sum;
                best = i;
            }
        }
        return MIN_PIECE + (best + PAUSE_FRAMES / 2) * FRAME;
    }

    /** Punctuation is often unsure, and nobody hears it. Anything that is not ASCII counts as a letter. */
    static bool hasLetter(const std::string &token) {
        return std::any_of(token.begin(), token.end(), [](unsigned char c) { return c >= 0x80 || std::isalnum(c); });
    }

    void recognize(const float *audio, size_t size, float offset, std::vector<Word> &words) {
        using Stream = std::unique_ptr<const SherpaOnnxOfflineStream, decltype(&SherpaOnnxDestroyOfflineStream)>;
        using Result = std::unique_ptr<
            const SherpaOnnxOfflineRecognizerResult, decltype(&SherpaOnnxDestroyOfflineRecognizerResult)>;
        // Less than this has no frames at all
        if (size < SAMPLE_RATE / 10) return;
        Stream stream(SherpaOnnxCreateOfflineStream(recognizer), SherpaOnnxDestroyOfflineStream);
        if (!stream) throw std::runtime_error("Cannot create a stream");
        SherpaOnnxAcceptWaveformOffline(stream.get(), SAMPLE_RATE, audio, static_cast<int32_t>(size));
        SherpaOnnxDecodeOfflineStream(recognizer, stream.get());
        Result result(SherpaOnnxGetOfflineStreamResult(stream.get()), SherpaOnnxDestroyOfflineRecognizerResult);
        if (!result) return;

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
            const float start = offset + (result->timestamps ? result->timestamps[i] : 0);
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
    }
};

} // namespace parakeet
