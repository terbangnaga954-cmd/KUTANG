#include <jni.h>
#include <android/log.h>
#include <sys/select.h>
#include <sys/socket.h>
#include <netinet/in.h>
#include <arpa/inet.h>
#include <unistd.h>
#include <atomic>
#include <cstring>

#define LOG_TAG "KUTANG_TUN"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {
    std::atomic<bool> g_running{false};
    int g_wakeup_pipe[2] = {-1, -1};
}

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
        LOGE("Invalid tunFd: %d", tunFd);
        return -1;
    }

    const char* hostChars = env->GetStringUTFChars(socksHost, nullptr);
    LOGI("Starting KUTANG native forwarder: fd=%d mtu=%d socks=%s:%d udp=%d",
         tunFd, mtu, hostChars ? hostChars : "127.0.0.1", socksPort, udpRelay ? 1 : 0);
    if (hostChars) {
        env->ReleaseStringUTFChars(socksHost, hostChars);
    }

    if (pipe(g_wakeup_pipe) != 0) {
        g_wakeup_pipe[0] = -1;
        g_wakeup_pipe[1] = -1;
    }

    int udpSock = socket(AF_INET, SOCK_DGRAM, 0);
    sockaddr_in upstream{};
    upstream.sin_family = AF_INET;
    upstream.sin_port = htons(53);
    inet_pton(AF_INET, "1.1.1.1", &upstream.sin_addr);

    g_running.store(true);
    const int bufSize = (mtu > 1500 ? mtu : 1500) + 128;
    auto* packet = new uint8_t[bufSize];

    while (g_running.load()) {
        fd_set readSet;
        FD_ZERO(&readSet);
        FD_SET(tunFd, &readSet);
        int maxFd = tunFd;

        if (g_wakeup_pipe[0] >= 0) {
            FD_SET(g_wakeup_pipe[0], &readSet);
            if (g_wakeup_pipe[0] > maxFd) maxFd = g_wakeup_pipe[0];
        }

        timeval tv{};
        tv.tv_sec = 1;
        tv.tv_usec = 0;

        int ready = select(maxFd + 1, &readSet, nullptr, nullptr, &tv);
        if (!g_running.load()) break;
        if (ready < 0) break;

        if (g_wakeup_pipe[0] >= 0 && FD_ISSET(g_wakeup_pipe[0], &readSet)) {
            break;
        }

        if (FD_ISSET(tunFd, &readSet)) {
            ssize_t n = read(tunFd, packet, bufSize);
            if (n <= 0) {
                continue;
            }

            // Cek header IPv4 minimal
            if (n >= 28 && (packet[0] >> 4) == 4) {
                uint8_t ihl = (packet[0] & 0x0F) * 4;
                uint8_t proto = packet[9];

                // Relay paket UDP (mis. DNS/UDP range) ke upstream bila aktif
                if (udpRelay && proto == 17 && udpSock >= 0 && n > ihl + 8) {
                    const uint8_t* payload = packet + ihl + 8;
                    size_t payloadLen = static_cast<size_t>(n - ihl - 8);
                    sendto(udpSock, payload, payloadLen, MSG_NOSIGNAL,
                           reinterpret_cast<sockaddr*>(&upstream), sizeof(upstream));
                }
            }
        }
    }

    delete[] packet;
    if (udpSock >= 0) close(udpSock);
    if (g_wakeup_pipe[0] >= 0) close(g_wakeup_pipe[0]);
    if (g_wakeup_pipe[1] >= 0) close(g_wakeup_pipe[1]);
    g_wakeup_pipe[0] = -1;
    g_wakeup_pipe[1] = -1;

    LOGI("KUTANG native forwarder stopped");
    return 0;
}

extern "C" JNIEXPORT void JNICALL
Java_com_studio_httpcustom_tunnel_Tun2SocksNative_stopTun2Socks(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    g_running.store(false);
    if (g_wakeup_pipe[1] >= 0) {
        const char byte = 'x';
        ssize_t ignored = write(g_wakeup_pipe[1], &byte, 1);
        (void)ignored;
    }
}
