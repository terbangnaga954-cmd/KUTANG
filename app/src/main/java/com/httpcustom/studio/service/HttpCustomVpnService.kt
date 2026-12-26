package com.httpcustom.studio.service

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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

class HttpCustomVpnService : VpnService() {

    enum class VpnState {
        DISCONNECTED,
        CONNECTING,
        CONNECTED,
        ERROR
    }

    private var vpnInterface: ParcelFileDescriptor? = null
    private val running = AtomicBoolean(false)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopVpn()
                return START_NOT_STICKY
            }
            else -> {
                val config = intent?.getStringExtra(EXTRA_CONFIG).orEmpty()
                val dns = intent?.getStringExtra(EXTRA_DNS)?.trim().orEmpty().ifEmpty { "1.1.1.1" }
                startForegroundNotif("Menyiapkan VPN...")
                startVpn(config, dns)
                return START_STICKY
            }
        }
    }

    private fun startVpn(config: String, dns: String) {
        if (running.getAndSet(true)) return

        _vpnState.value = VpnState.CONNECTING
        appendLog("Memulai tunnel untuk config: ${config.ifBlank { "(default)" }}")

        val pfd = try {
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

        if (pfd == null) {
            running.set(false)
            _vpnState.value = VpnState.ERROR
            appendLog("TUN interface gagal dibuat.")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        vpnInterface = pfd
        _vpnState.value = VpnState.CONNECTED
        startForegroundNotif("VPN aktif (fd=${pfd.fd}, DNS=$dns)")
        appendLog("CONNECTED: TUN fd=${pfd.fd} aktif.")
    }

    private fun stopVpn() {
        running.set(false)
        try {
            vpnInterface?.close()
        } catch (_: Exception) {
        }
        vpnInterface = null

        _vpnState.value = VpnState.DISCONNECTED
        appendLog("VPN dihentikan.")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onRevoke() {
        stopVpn()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpn()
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
        const val EXTRA_CONFIG = "extra_config"
        const val EXTRA_DNS = "extra_dns"

        private val _vpnState = MutableStateFlow(VpnState.DISCONNECTED)
        val vpnState: StateFlow<VpnState> = _vpnState.asStateFlow()

        private val _logs = MutableStateFlow<List<String>>(emptyList())
        val logs: StateFlow<List<String>> = _logs.asStateFlow()

        private fun appendLog(message: String) {
            val current = _logs.value
            _logs.value = (current + message).takeLast(100)
        }
    }
}
