// JNI bridge between ParakeetNative.kt and parakeet.h.
#include <jni.h>

#include <cstdio>

#include "parakeet.h"

#define PARAKEET_JNI(type, name) extern "C" JNIEXPORT type JNICALL \
    Java_io_github_tiaxter_extension_whatsposed_speech_ParakeetNative_##name

namespace {

void throwState(JNIEnv *env, const char *message) {
    if (env->ExceptionCheck()) return;
    if (jclass type = env->FindClass("java/lang/IllegalStateException")) env->ThrowNew(type, message);
}

} // namespace

PARAKEET_JNI(jlong, load)(JNIEnv *env, jobject, jbyteArray directory, jint threads) {
    try {
        std::string path(env->GetArrayLength(directory), '\0');
        env->GetByteArrayRegion(directory, 0, static_cast<jsize>(path.size()), reinterpret_cast<jbyte *>(&path[0]));
        return reinterpret_cast<jlong>(new parakeet::Recognizer(path, threads));
    } catch (const std::exception &e) {
        throwState(env, e.what());
        return 0;
    }
}

PARAKEET_JNI(void, free)(JNIEnv *, jobject, jlong handle) {
    delete reinterpret_cast<parakeet::Recognizer *>(handle);
}

// A line for each word: start, end, probability and text, in UTF-8. Bytes and not a String: NewStringUTF takes modified
// UTF-8.
PARAKEET_JNI(jbyteArray, transcribe)(JNIEnv *env, jobject, jlong handle, jfloatArray audio, jint size) {
    try {
        if (size < 0 || size > env->GetArrayLength(audio)) throw std::runtime_error("Invalid length");
        std::vector<float> samples(size);
        env->GetFloatArrayRegion(audio, 0, size, samples.data());
        std::string lines;
        for (const auto &word : reinterpret_cast<parakeet::Recognizer *>(handle)
                 ->transcribe(samples.data(), samples.size())) {
            char numbers[64];
            snprintf(numbers, sizeof numbers, "%.2f %.2f %.3f ", word.start, word.end, std::exp(word.logProbability));
            lines += numbers + word.text + '\n';
        }
        jbyteArray result = env->NewByteArray(static_cast<jsize>(lines.size()));
        if (result) {
            env->SetByteArrayRegion(
                result, 0, static_cast<jsize>(lines.size()), reinterpret_cast<const jbyte *>(lines.data()));
        }
        return result;
    } catch (const std::exception &e) {
        throwState(env, e.what());
        return nullptr;
    }
}
