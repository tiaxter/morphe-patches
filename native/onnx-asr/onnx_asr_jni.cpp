// JNI bridge between OnnxAsrNative.kt and onnx_asr.h.
#include <jni.h>

#include "onnx_asr.h"

#define ONNX_ASR_JNI(type, name) extern "C" JNIEXPORT type JNICALL \
    Java_io_github_tiaxter_extension_whatsposed_speech_OnnxAsrNative_##name

namespace {

/** Runs action, and makes its exceptions those of Java. */
template <typename T, typename Action>
T guard(JNIEnv *env, Action action) {
    try {
        return action();
    } catch (const std::exception &e) {
        if (!env->ExceptionCheck()) {
            if (jclass type = env->FindClass("java/lang/IllegalStateException")) env->ThrowNew(type, e.what());
        }
        return T{};
    }
}

std::string toString(JNIEnv *env, jbyteArray bytes) {
    std::string text(env->GetArrayLength(bytes), '\0');
    env->GetByteArrayRegion(bytes, 0, static_cast<jsize>(text.size()), reinterpret_cast<jbyte *>(&text[0]));
    return text;
}

std::vector<float> toSamples(JNIEnv *env, jfloatArray audio, jint size) {
    if (size < 0 || size > env->GetArrayLength(audio)) throw std::runtime_error("Invalid length");
    std::vector<float> samples(size);
    env->GetFloatArrayRegion(audio, 0, size, samples.data());
    return samples;
}

std::vector<int> toVector(JNIEnv *env, jintArray array) {
    std::vector<int> values(env->GetArrayLength(array));
    env->GetIntArrayRegion(array, 0, static_cast<jsize>(values.size()), values.data());
    return values;
}

jintArray toArray(JNIEnv *env, const std::vector<int> &values) {
    jintArray array = env->NewIntArray(static_cast<jsize>(values.size()));
    if (!array) throw std::runtime_error("No memory");
    env->SetIntArrayRegion(array, 0, static_cast<jsize>(values.size()), values.data());
    return array;
}

jfloatArray toArray(JNIEnv *env, const std::vector<float> &values) {
    jfloatArray array = env->NewFloatArray(static_cast<jsize>(values.size()));
    if (!array) throw std::runtime_error("No memory");
    env->SetFloatArrayRegion(array, 0, static_cast<jsize>(values.size()), values.data());
    return array;
}

jobjectArray toObjects(JNIEnv *env, const std::vector<jobject> &values) {
    jobjectArray array = env->NewObjectArray(
        static_cast<jsize>(values.size()), env->FindClass("java/lang/Object"), nullptr);
    if (!array) throw std::runtime_error("No memory");
    for (size_t i = 0; i < values.size(); i++) {
        env->SetObjectArrayElement(array, static_cast<jsize>(i), values[i]);
    }
    return array;
}

} // namespace

ONNX_ASR_JNI(jlong, loadGigaam)(
    JNIEnv *env, jobject, jbyteArray encoder, jbyteArray decoder, jbyteArray joiner, jint threads
) {
    return guard<jlong>(env, [&] {
        return reinterpret_cast<jlong>(new onnx_asr::Gigaam(
            toString(env, encoder), toString(env, decoder), toString(env, joiner), threads));
    });
}

ONNX_ASR_JNI(void, freeGigaam)(JNIEnv *, jobject, jlong handle) {
    delete reinterpret_cast<onnx_asr::Gigaam *>(handle);
}

ONNX_ASR_JNI(jobjectArray, runGigaam)(
    JNIEnv *env, jobject, jlong handle, jfloatArray audio, jint size, jintArray languages
) {
    return guard<jobjectArray>(env, [&] {
        const auto samples = toSamples(env, audio, size);
        const auto tokens = reinterpret_cast<onnx_asr::Gigaam *>(handle)
            ->transcribe(samples.data(), samples.size(), toVector(env, languages));
        std::vector<int> ids, frames;
        std::vector<float> logProbabilities;
        for (const auto &token : tokens) {
            ids.push_back(token.id);
            frames.push_back(token.frame);
            logProbabilities.push_back(token.logProbability);
        }
        return toObjects(env, {toArray(env, ids), toArray(env, logProbabilities), toArray(env, frames)});
    });
}

ONNX_ASR_JNI(jlong, loadCohere)(JNIEnv *env, jobject, jbyteArray encoder, jbyteArray decoder, jint threads) {
    return guard<jlong>(env, [&] {
        return reinterpret_cast<jlong>(
            new onnx_asr::Cohere(toString(env, encoder), toString(env, decoder), threads));
    });
}

ONNX_ASR_JNI(void, freeCohere)(JNIEnv *, jobject, jlong handle) {
    delete reinterpret_cast<onnx_asr::Cohere *>(handle);
}

ONNX_ASR_JNI(jobjectArray, runCohere)(
    JNIEnv *env, jobject, jlong handle, jfloatArray audio, jint size, jintArray prompt, jint end
) {
    return guard<jobjectArray>(env, [&] {
        const auto samples = toSamples(env, audio, size);
        const auto result = reinterpret_cast<onnx_asr::Cohere *>(handle)
            ->transcribe(samples.data(), samples.size(), toVector(env, prompt), end);
        return toObjects(env, {
            toArray(env, result.tokens), toArray(env, result.logProbabilities), toArray(env, result.alignment),
            toArray(env, result.boundaries)
        });
    });
}
