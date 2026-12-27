package com.httpcustom.studio.tunnel

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.httpcustom.studio.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

class HttpCustomVpnService : VpnService() {

    enum class VpnState {
        DISCONNECTED,
        CONNECTING,
        CONNECTED,
        ERROR
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var vpnInterface: ParcelFileDescriptor? = null
    private var sshEngine: SshSocksEngine? = null
    private var socksServer: SocksServer? = null
    private val running = AtomicBoolean(false)
    private val nativeStarted = AtomicBoolean(false)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return when (intent?.action) {
            ACTION_STOP, ACTION_DISCONNECT -> {
                stopVpn()
                START_NOT_STICKY
            }
            else -> {
                val config = intent?.getStringExtra(EXTRA_CONFIG).orEmpty()
                val dns = intent?.getStringExtra(EXTRA_DNS)?.trim().orEmpty().ifEmpty { "1.1.1.1" }
                val maskHeaders = intent?.getBooleanExtra(EXTRA_MASK_HEADERS, true) ?: true
                startForegroundNotif("Menyiapkan VPN...")
                startVpn(config, dns, maskHeaders)
                START_STICKY
            }
        }
    }

    private fun startVpn(config: String, dns: String, maskHeaders: Boolean) {
        if (running.getAndSet(true)) return

        _vpnState.value = VpnState.CONNECTING
        appendLog("Memulai tunnel untuk config: ${config.ifBlank { "(kosong)" }}")

        val parsed = SshSocksEngine.parse(config)
        if (parsed == null) {
            appendLog("Config SSH tidak valid. Gunakan format host:port@user:pass (1 port).")
            failStart()
            return
        }

        val pfd = establishTun(dns)
        if (pfd == null) {
            appendLog("TUN interface gagal dibuat.")
            failStart()
            return
        }
        vpnInterface = pfd
        appendLog("TUN fd=${pfd.fd} siap.")

        serviceScope.launch {
            val engine = SshSocksEngine(this@HttpCustomVpnService, ::appendLog)
            sshEngine = engine

            if (!engine.start(parsed, maskHeaders)) {
                stopVpn()
                return@launch
            }

            val server = SocksServer(
                vpnService = this@HttpCustomVpnService,
                engine = engine,
                port = 1080,
                onLog = ::appendLog
            ).also { it.start() }
            socksServer = server

            if (!Tun2SocksNative.ensureLoaded()) {
                appendLog("libtun2socks.so gagal dimuat: ${Tun2SocksNative.lastError()}")
                failStart()
                return@launch
            }

            _vpnState.value = VpnState.CONNECTED
            startForegroundNotif("SSH+SOCKS aktif (${parsed.host}:${parsed.port})")
            appendLog("CONNECTED: SSH & SOCKS5 aktif di 127.0.0.1:1080.")

            nativeStarted.set(true)
            val rc = Tun2SocksNative.startTun2Socks(
                tunFd = pfd.fd,
                mtu = 1400,
                tunIp = "10.66.0.2",
                socksHost = "127.0.0.1",
                socksPort = 1080
            )
            nativeStarted.set(false)
            appendLog("tun2socks selesai (rc=$rc)")
            if (running.get()) {
                stopVpn()
            }
        }
    }

    private fun establishTun(dns: String): ParcelFileDescriptor? {
        return try {
            Builder()
                .setSession("HTTP-CUSTOM-STUDIO")
                .setMtu(1400)
                .addAddress("10.66.0.2", 32)
                .addRoute("0.0.0.0", 0)
                .addDnsServer(dns)
                .addDnsServer("8.8.8.8")
                .apply {
                    try {
                        addDisallowedApplication(packageName)
                    } catch (_: Exception) {
                    }
                }
                .establish()
        } catch (e: Exception) {
            appendLog("Gagal establish(): ${e.message ?: e::class.java.simpleName}")
            null
        }
    }

    private fun failStart() {
        cleanupTunnelResources()
        running.set(false)
        _vpnState.value = VpnState.ERROR
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopVpn() {
        running.set(false)
        cleanupTunnelResources()
        _vpnState.value = VpnState.DISCONNECTED
        appendLog("VPN dihentikan.")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cleanupTunnelResources() {
        if (nativeStarted.getAndSet(false)) {
            try { Tun2SocksNative.stopTun2Socks() } catch (_: Exception) {}
        }
        try { socksServer?.stop() } catch (_: Exception) {}
        socksServer = null

        try { sshEngine?.stop() } catch (_: Exception) {}
        sshEngine = null

        try { vpnInterface?.close() } catch (_: Exception) {}
        vpnInterface = null
    }

    override fun onRevoke() {
        stopVpn()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpn()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startForegroundNotif(text: String) {
        val channelId = "http_custom_studio_vpn"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                channelId,
                "HTTP Custom Studio VPN",
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, HttpCustomVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("HTTP Custom Studio")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopIntent)
            .build()

        startForeground(1001, notification)
    }

    companion object {
        const val ACTION_START = "com.httpcustom.studio.action.START"
        const val ACTION_STOP = "com.httpcustom.studio.action.STOP"
        const val ACTION_CONNECT = ACTION_START
        const val ACTION_DISCONNECT = ACTION_STOP

        const val EXTRA_CONFIG = "extra_config"
        const val EXTRA_DNS = "extra_dns"
        const val EXTRA_MASK_HEADERS = "extra_mask_headers"
        const val EXTRA_UDP = "extra_udp"

        private val _vpnState = MutableStateFlow(VpnState.DISCONNECTED)
        val vpnState: StateFlow<VpnState> = _vpnState.asStateFlow()

        val statusFlow: StateFlow<VpnState>
            get() = vpnState

        private val _logs = MutableStateFlow<List<String>>(emptyList())
        val logs: StateFlow<List<String>> = _logs.asStateFlow()

        private fun appendLog(message: String) {
            val current = _logs.value
            _logs.value = (current + message).takeLast(100)
        }
    }
}
