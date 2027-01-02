// The log-mel spectrograms that the models take, as onnx-asr (MIT) computes them. No JNI here, so that it can also be
// tried on a computer.
#pragma once

#include <algorithm>
#include <cmath>
#include <complex>
#include <cstddef>
#include <cstdint>
#include <vector>

namespace onnx_asr {

constexpr int SAMPLE_RATE = 16000;
constexpr int HOP = SAMPLE_RATE / 100;

/** One row for each mel band, one after the other. */
struct Features {
    std::vector<float> values;
    int64_t bands;
    int64_t frames;
};

/** The power spectrum of frames of size samples. Any even size works, but it is fast if it has few odd factors. */
class Spectrum {
public:
    explicit Spectrum(int size) : size(size), input(size), output(size) {
        for (int i = 0; i < size; i++) roots.push_back(std::polar(1.0, -2 * M_PI * i / size));
    }

    void compute(const std::vector<double> &frame, std::vector<float> &power) {
        for (int i = 0; i < size; i++) input[i] = frame[i];
        transform(input.data(), output.data(), size, 1);
        power.resize(size / 2 + 1);
        for (int i = 0; i <= size / 2; i++) power[i] = static_cast<float>(std::norm(output[i]));
    }

private:
    using Complex = std::complex<double>;
    const int size;
    std::vector<Complex> roots, input, output;

    void transform(const Complex *in, Complex *out, int length, int step) {
        if (length % 2 != 0) {
            for (int i = 0; i < length; i++) {
                out[i] = 0;
                for (int j = 0; j < length; j++) out[i] += in[j * step] * roots[i * j % length * step];
            }
            return;
        }
        const int half = length / 2;
        transform(in, out, half, step * 2);
        transform(in + step, out + half, half, step * 2);
        for (int i = 0; i < half; i++) {
            const Complex odd = out[i + half] * roots[i * step];
            out[i + half] = out[i] - odd;
            out[i] += odd;
        }
    }
};

/** Triangular filters, from 0 to half of the sample rate. */
class MelFilters {
public:
    enum class Scale { HTK, SLANEY };

    MelFilters(int spectrumSize, int bands, Scale scale) {
        const double top = toMel(SAMPLE_RATE / 2.0, scale);
        std::vector<double> points;
        for (int i = 0; i < bands + 2; i++) points.push_back(toHz(top * i / (bands + 1), scale));
        for (int band = 0; band < bands; band++) {
            const double low = points[band], middle = points[band + 1], high = points[band + 2];
            Filter filter{0, {}};
            for (int i = 0; i <= spectrumSize / 2; i++) {
                const double hz = static_cast<double>(i) * SAMPLE_RATE / spectrumSize;
                double weight = std::min((hz - low) / (middle - low), (high - hz) / (high - middle));
                if (weight <= 0) continue;
                if (scale == Scale::SLANEY) weight *= 2 / (high - low);
                if (filter.weights.empty()) filter.first = i;
                filter.weights.push_back(static_cast<float>(weight));
            }
            filters.push_back(filter);
        }
    }

    float apply(int band, const std::vector<float> &power) const {
        const Filter &filter = filters[band];
        float sum = 0;
        for (size_t i = 0; i < filter.weights.size(); i++) sum += filter.weights[i] * power[filter.first + i];
        return sum;
    }

private:
    struct Filter {
        int first;
        std::vector<float> weights;
    };

    std::vector<Filter> filters;

    static double toMel(double hz, Scale scale) {
        if (scale == Scale::HTK) return 2595 * std::log10(1 + hz / 700);
        return hz < 1000 ? 3 * hz / 200 : 15 + 27 * std::log(hz / 1000) / std::log(6.4);
    }

    static double toHz(double mel, Scale scale) {
        if (scale == Scale::HTK) return 700 * (std::pow(10.0, mel / 2595) - 1);
        return mel < 15 ? 200 * mel / 3 : 1000 * std::pow(6.4, (mel - 15) / 27);
    }
};

/** For GigaAM v3 and newer: only whole windows, and nothing is normalized. */
inline Features gigaamFeatures(const float *audio, size_t size) {
    constexpr int WINDOW = SAMPLE_RATE / 50, BANDS = 64;
    static const MelFilters filters(WINDOW, BANDS, MelFilters::Scale::HTK);
    std::vector<double> window(WINDOW);
    for (int i = 0; i < WINDOW; i++) window[i] = 0.5 - 0.5 * std::cos(2 * M_PI * i / WINDOW);

    const int64_t frames = size < WINDOW ? 0 : static_cast<int64_t>((size - WINDOW) / HOP + 1);
    Features features{std::vector<float>(BANDS * frames), BANDS, frames};
    Spectrum spectrum(WINDOW);
    std::vector<double> frame(WINDOW);
    std::vector<float> power;
    for (int64_t t = 0; t < frames; t++) {
        for (int i = 0; i < WINDOW; i++) frame[i] = audio[t * HOP + i] * window[i];
        spectrum.compute(frame, power);
        for (int band = 0; band < BANDS; band++) {
            features.values[band * frames + t] = std::log(std::clamp(filters.apply(band, power), 1e-9f, 1e9f));
        }
    }
    return features;
}

/** For Cohere, like NVIDIA NeMo: the high sounds are made louder, and each band has mean 0 and deviation 1. */
inline Features nemoFeatures(const float *audio, size_t size) {
    constexpr int WINDOW = 400, SPECTRUM = 512, BANDS = 128;
    static const MelFilters filters(SPECTRUM, BANDS, MelFilters::Scale::SLANEY);
    std::vector<double> window(SPECTRUM);
    for (int i = 0; i < WINDOW; i++) {
        window[(SPECTRUM - WINDOW) / 2 + i] = 0.5 - 0.5 * std::cos(2 * M_PI * i / (WINDOW - 1));
    }

    const int64_t used = static_cast<int64_t>(size / HOP);
    // The last one is empty: the model is told how many there are, but has always seen one more
    const int64_t frames = used + 1;
    Features features{std::vector<float>(BANDS * frames), BANDS, frames};
    Spectrum spectrum(SPECTRUM);
    std::vector<double> frame(SPECTRUM);
    std::vector<float> power;
    const auto sample = [&](int64_t i) -> double {
        if (i < 0 || i >= static_cast<int64_t>(size)) return 0;
        return i == 0 ? audio[0] : audio[i] - 0.97 * audio[i - 1];
    };
    for (int64_t t = 0; t < used; t++) {
        for (int i = 0; i < SPECTRUM; i++) frame[i] = window[i] * sample(t * HOP + i - SPECTRUM / 2);
        spectrum.compute(frame, power);
        for (int band = 0; band < BANDS; band++) {
            features.values[band * frames + t] = std::log(filters.apply(band, power) + std::ldexp(1.f, -24));
        }
    }
    for (int band = 0; band < BANDS; band++) {
        float *row = features.values.data() + band * frames;
        double mean = 0, variance = 0;
        for (int64_t t = 0; t < used; t++) mean += row[t];
        mean /= static_cast<double>(used);
        for (int64_t t = 0; t < used; t++) variance += (row[t] - mean) * (row[t] - mean);
        const double deviation = std::sqrt(variance / static_cast<double>(used - 1)) + 1e-5;
        for (int64_t t = 0; t < used; t++) row[t] = static_cast<float>((row[t] - mean) / deviation);
    }
    return features;
}

} // namespace onnx_asr
