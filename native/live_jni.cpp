// The live sessions of tinyasr, which the JNI bridge of the fork (tinyasr/tinyasr_jni.cpp) does not expose.
// Built into the same library, so the models it loads can be used here.
#include <jni.h>

#include <cstring>
#include <string>
#include <vector>

#include "tinyasr.h"

#define LIVE_JNI(ret, name) \
    extern "C" JNIEXPORT ret JNICALL Java_io_github_tiaxter_extension_whatsposed_live_TinyAsrLiveNative_##name

namespace {

void throwState(JNIEnv *env, const char *message) {
    jclass type = env->FindClass("java/lang/IllegalStateException");
    if (type != nullptr) env->ThrowNew(type, message);
}

// Bytes and not a String: NewStringUTF takes modified UTF-8
jbyteArray toBytes(JNIEnv *env, const char *json) {
    if (json == nullptr) return nullptr;
    const jsize length = static_cast<jsize>(strlen(json));
    jbyteArray bytes = env->NewByteArray(length);
    if (bytes != nullptr) {
        env->SetByteArrayRegion(bytes, 0, length, reinterpret_cast<const jbyte *>(json));
    }
    return bytes;
}

}  // namespace

LIVE_JNI(jlong, open)(JNIEnv *env, jobject, jlong model, jstring language) {
    const char *chars = env->GetStringUTFChars(language, nullptr);
    if (chars == nullptr) return 0;
    char error[512] = "";
    tinyasr_session *session = tinyasr_session_new(reinterpret_cast<const tinyasr_models *>(model),
                                                   chars, nullptr, 0, 0, error, sizeof error);
    env->ReleaseStringUTFChars(language, chars);
    if (session == nullptr) throwState(env, error);
    return reinterpret_cast<jlong>(session);
}

// In UTF-8, and before the audio
LIVE_JNI(void, setContext)(JNIEnv *env, jobject, jlong session, jbyteArray title) {
    std::string text(env->GetArrayLength(title), '\0');
    env->GetByteArrayRegion(title, 0, static_cast<jsize>(text.size()), reinterpret_cast<jbyte *>(&text[0]));
    tinyasr_session_set_context(reinterpret_cast<tinyasr_session *>(session), text.c_str(), nullptr, nullptr, 0);
}

// Both return a JSON array of events, described in tinyasr.h
LIVE_JNI(jbyteArray, push)(JNIEnv *env, jobject, jlong session, jfloatArray pcm, jint length) {
    if (length < 0 || length > env->GetArrayLength(pcm)) {
        throwState(env, "invalid audio length");
        return nullptr;
    }
    std::vector<float> audio(length);
    env->GetFloatArrayRegion(pcm, 0, length, audio.data());
    return toBytes(env, tinyasr_session_push(reinterpret_cast<tinyasr_session *>(session),
                                             audio.data(), audio.size()));
}

LIVE_JNI(jbyteArray, finish)(JNIEnv *env, jobject, jlong session) {
    return toBytes(env, tinyasr_session_finish(reinterpret_cast<tinyasr_session *>(session)));
}

LIVE_JNI(void, close)(JNIEnv *, jobject, jlong session) {
    tinyasr_session_free(reinterpret_cast<tinyasr_session *>(session));
}
