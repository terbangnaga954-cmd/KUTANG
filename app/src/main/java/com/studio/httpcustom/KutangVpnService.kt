package com.studio.httpcustom

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class KutangVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    companion object {
        const val ACTION_START = "com.studio.httpcustom.ACTION_START"
        const val ACTION_STOP = "com.studio.httpcustom.ACTION_STOP"
        const val EXTRA_SOCKS_HOST = "extra_socks_host"
        const val EXTRA_SOCKS_PORT = "extra_socks_port"

        private const val CHANNEL_ID = "kutang_vpn_channel"
        private const val NOTIFICATION_ID = 1001
        private const val TAG = "KutangVpnService"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopVpn()
            ACTION_START -> {
                val host = intent.getStringExtra(EXTRA_SOCKS_HOST) ?: "127.0.0.1"
                val port = intent.getIntExtra(EXTRA_SOCKS_PORT, 1080)
                startVpn(host, port)
            }
        }
        return START_STICKY
    }

    private fun startVpn(socksHost: String, socksPort: Int) {
        if (_isRunning.value) return

        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("Menghubungkan ke $socksHost:$socksPort..."))

        try {
            val builder = Builder()
                .setSession("KUTANG VPN")
                .setMtu(1500)
                .addAddress("10.0.0.2", 32)
                .addDnsServer("1.1.1.1")
                .addDnsServer("8.8.8.8")
                .addRoute("0.0.0.0", 0)
                .addDisallowedApplication(packageName) // mencegah loop trafik milik aplikasi sendiri

            vpnInterface = builder.establish()
            val fd = vpnInterface?.fd ?: -1

            if (fd < 0) {
                Log.e(TAG, "Gagal membuat TUN interface")
                stopVpn()
                return
            }

            _isRunning.value = true
            updateNotification("Terhubung (SOCKS $socksHost:$socksPort)")

            serviceScope.launch {
                val result = TunNative.startTun(fd, socksHost, socksPort)
                Log.i(TAG, "TunNative.startTun selesai dengan kode: $result")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error saat memulai VPN", e)
            stopVpn()
        }
    }

    private fun stopVpn() {
        try {
            TunNative.stopTun()
        } catch (e: Exception) {
            Log.w(TAG, "Error stopTun", e)
        }

        try {
            vpnInterface?.close()
            vpnInterface = null
        } catch (e: Exception) {
            Log.w(TAG, "Error menutup TUN interface", e)
        }

        _isRunning.value = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopVpn()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onRevoke() {
        stopVpn()
        super.onRevoke()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "KUTANG VPN Service",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, KutangVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("KUTANG VPN")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Putuskan", stopIntent)
            .build()
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(text))
    }
}
