#include <jni.h>
#include <android/log.h>
#include <pthread.h>
#include <unistd.h>
#include <atomic>
#include <cstdlib>
#include <cstdio>
#include <cstring>

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "tun2socks_jni", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "tun2socks_jni", __VA_ARGS__)

extern "C" int hev_socks5_tunnel_main(int argc, char* argv[]);
extern "C" void hev_socks5_tunnel_quit(void);

namespace {
std::atomic<bool> g_running{false};
std::atomic<int> g_last_rc{0};
pthread_t g_worker{};

struct TunnelArgs {
    int tun_fd;
    int mtu;
    char tun_ip[64];
    char socks_host[128];
    int socks_port;
    char config_path[256];
};

void write_config_file(const TunnelArgs* a) {
    // Format YAML ringkas untuk hev-socks5-tunnel (sesuaikan dengan versi rilisnya)
    FILE* fp = std::fopen(a->config_path, "w");
    if (!fp) return;
    std::fprintf(fp,
        "tunnel:\n"
        "  name: tun0\n"
        "  mtu: %d\n"
        "  ipv4: %s\n"
        "socks5:\n"
        "  port: %d\n"
        "  address: %s\n"
        "  udp: udp\n",
        a->mtu, a->tun_ip, a->socks_port, a->socks_host);
    std::fclose(fp);
}

void* tunnel_thread(void* arg) {
    auto* a = static_cast<TunnelArgs*>(arg);
    write_config_file(a);

    char* argv[3];
    char prog[] = "hev-socks5-tunnel";
    char fd_arg[32];
    std::snprintf(fd_arg, sizeof(fd_arg), "%d", a->tun_fd);

    argv[0] = prog;
    argv[1] = a->config_path;
    argv[2] = fd_arg;

    LOGI("Menjalankan hev_socks5_tunnel_main fd=%d config=%s", a->tun_fd, a->config_path);
    int rc = hev_socks5_tunnel_main(3, argv);
    LOGI("hev_socks5_tunnel_main keluar dengan rc=%d", rc);

    g_last_rc.store(rc);
    g_running.store(false);
    std::unlink(a->config_path);
    delete a;
    return nullptr;
}
} // namespace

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
    if (g_running.exchange(true)) return -2;

    auto* args = new TunnelArgs{};
    args->tun_fd = tunFd;
    args->mtu = mtu > 0 ? mtu : 1400;
    args->socks_port = socksPort > 0 ? socksPort : 1080;

    const char* ipChars = env->GetStringUTFChars(tunIp, nullptr);
    const char* hostChars = env->GetStringUTFChars(socksHost, nullptr);
    std::snprintf(args->tun_ip, sizeof(args->tun_ip), "%s", ipChars ? ipChars : "10.66.0.2");
    std::snprintf(args->socks_host, sizeof(args->socks_host), "%s", hostChars ? hostChars : "127.0.0.1");
    if (ipChars) env->ReleaseStringUTFChars(tunIp, ipChars);
    if (hostChars) env->ReleaseStringUTFChars(socksHost, hostChars);

    std::snprintf(args->config_path, sizeof(args->config_path),
                  "/data/local/tmp/hev_%d.yml", getpid());
    // Lebih aman pakai cacheDir dari Kotlin; kalau /data/local/tmp ditolak SELinux, kirim path cacheDir via JNI.

    if (pthread_create(&g_worker, nullptr, tunnel_thread, args) != 0) {
        g_running.store(false);
        delete args;
        return -3;
    }

    pthread_join(g_worker, nullptr);
    return g_last_rc.load();
}

extern "C" JNIEXPORT void JNICALL
Java_com_httpcustom_studio_tunnel_Tun2SocksNative_stopTun2Socks(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    if (g_running.load()) {
        hev_socks5_tunnel_quit();
    }
}
