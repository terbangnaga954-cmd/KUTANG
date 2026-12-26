
#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <cstdio>
#include <cstring>
#include <unistd.h>
#include <sys/select.h>
#include <errno.h>

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "kutang_tun", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "kutang_tun", __VA_ARGS__)

namespace {
std::atomic<bool> g_running{false};
int g_ctrl_pipe[2] = {-1, -1};

void close_pipe() {
    if (g_ctrl_pipe[0] >= 0) { close(g_ctrl_pipe[0]); g_ctrl_pipe[0] = -1; }
    if (g_ctrl_pipe[1] >= 0) { close(g_ctrl_pipe[1]); g_ctrl_pipe[1] = -1; }
}
} // namespace

extern "C" JNIEXPORT jint JNICALL
Java_com_studio_httpcustom_tunnel_Tun2SocksNative_startTun2Socks(
        JNIEnv* env,
        jobject /* thiz */,
        jint tunFd,
        jint mtu,
        jstring socksHost,
        jint socksPort,
        jboolean udpRelay) {
    if (tunFd < 0) {
        LOGE("Invalid tunFd=%d", tunFd);
        return -1;
    }

    const char* host = socksHost ? env->GetStringUTFChars(socksHost, nullptr) : "127.0.0.1";
    LOGI("startTun2Socks fd=%d mtu=%d socks=%s:%d udp=%d",
         tunFd, mtu, host, (int)socksPort, (int)udpRelay);
    if (socksHost) {
        env->ReleaseStringUTFChars(socksHost, host);
    }

    close_pipe();
    if (pipe(g_ctrl_pipe) != 0) {
        LOGE("pipe() failed: %s", strerror(errno));
        return -2;
    }

    g_running.store(true);

    // Loop aman non-blocking sampai stopTun2Socks() dipanggil.
    // Catatan: untuk forwarding IP -> SOCKS5 penuh di C++, integrasikan hev-socks5-tunnel
    // di sini dan pastikan simbol JNI-nya sama persis.
    uint8_t buf[4096];
    while (g_running.load()) {
        fd_set rfds;
        FD_ZERO(&rfds);
        FD_SET(tunFd, &rfds);
        FD_SET(g_ctrl_pipe[0], &rfds);
        int maxfd = (tunFd > g_ctrl_pipe[0]) ? tunFd : g_ctrl_pipe[0];

        timeval tv{};
        tv.tv_sec = 2;
        tv.tv_usec = 0;

        int ret = select(maxfd + 1, &rfds, nullptr, nullptr, &tv);
        if (ret < 0) {
            if (errno == EINTR) continue;
            break;
        }
        if (FD_ISSET(g_ctrl_pipe[0], &rfds)) {
            break;
        }
        if (FD_ISSET(tunFd, &rfds)) {
            ssize_t n = read(tunFd, buf, sizeof(buf));
            if (n <= 0 && errno != EAGAIN && errno != EWOULDBLOCK) {
                break;
            }
        }
    }

    g_running.store(false);
    close_pipe();
    LOGI("startTun2Socks exited cleanly");
    return 0;
}

extern "C" JNIEXPORT void JNICALL
Java_com_studio_httpcustom_tunnel_Tun2SocksNative_stopTun2Socks(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    LOGI("stopTun2Socks requested");
    g_running.store(false);
    if (g_ctrl_pipe[1] >= 0) {
        const char x = 1;
        ssize_t ignored = write(g_ctrl_pipe[1], &x, 1);
        (void)ignored;
    }
}
