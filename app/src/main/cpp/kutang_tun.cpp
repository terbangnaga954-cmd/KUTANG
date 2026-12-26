#include <jni.h>
#include <android/log.h>

#define LOG_TAG "kutang_tun"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

extern "C" JNIEXPORT jint JNICALL
Java_com_studio_httpcustom_TunNative_startTun(
        JNIEnv* env,
        jobject /* thiz */,
        jint tunFd,
        jstring socksHost,
        jint socksPort) {
    const char* host = socksHost ? env->GetStringUTFChars(socksHost, nullptr) : "127.0.0.1";
    LOGI("startTun called: fd=%d host=%s port=%d", tunFd, host, socksPort);
    if (socksHost) {
        env->ReleaseStringUTFChars(socksHost, host);
    }
    return 0;
}

extern "C" JNIEXPORT void JNICALL
Java_com_studio_httpcustom_TunNative_stopTun(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    LOGI("stopTun called");
}
