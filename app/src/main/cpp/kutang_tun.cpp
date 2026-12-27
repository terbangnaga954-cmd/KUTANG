#include <jni.h>
#include <android/log.h>
#include <unistd.h>
#include <atomic>

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "tun2socks_jni", __VA_ARGS__)

namespace {
std::atomic<bool> g_running{false};
int g_stop_pipe[2] = {-1, -1};
}

extern "C" JNIEXPORT jint JNICALL
Java_com_httpcustom_studio_tunnel_Tun2SocksNative_startTun2Socks(
        JNIEnv* env,
        jobject /* thiz */,
        jint tunFd,
        jint mtu,
        jstring tunIp,
        jstring socksHost,
        jint socksPort) {
    if (tunFd < 0) return -1;

    const char* ipChars = env->GetStringUTFChars(tunIp, nullptr);
    const char* hostChars = env->GetStringUTFChars(socksHost, nullptr);
    LOGI("startTun2Socks fd=%d mtu=%d ip=%s socks=%s:%d",
         tunFd, mtu,
         ipChars ? ipChars : "",
         hostChars ? hostChars : "",
         socksPort);
    if (ipChars) env->ReleaseStringUTFChars(tunIp, ipChars);
    if (hostChars) env->ReleaseStringUTFChars(socksHost, hostChars);

    if (pipe(g_stop_pipe) != 0) {
        return -2;
    }
    g_running.store(true);

    // Loop sentinel agar stopTun2Socks() bisa memblokir sampai dihentikan.
    // Ganti bagian ini dengan pemanggilan hev_socks5_tunnel_main / badvpn loop untuk routing IP penuh.
    char buf = 0;
    while (g_running.load()) {
        ssize_t n = read(g_stop_pipe[0], &buf, 1);
        if (n <= 0) break;
    }

    close(g_stop_pipe[0]);
    close(g_stop_pipe[1]);
    g_stop_pipe[0] = -1;
    g_stop_pipe[1] = -1;
    return 0;
}

extern "C" JNIEXPORT void JNICALL
Java_com_httpcustom_studio_tunnel_Tun2SocksNative_stopTun2Socks(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    g_running.store(false);
    if (g_stop_pipe[1] >= 0) {
        char wake = 1;
        ssize_t ignored = write(g_stop_pipe[1], &wake, 1);
        (void)ignored;
    }
}
