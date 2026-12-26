package com.httpcustom.studio.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class HttpCustomVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopVpn()
                return START_NOT_STICKY
            }
            else -> {
                startForegroundNotif()
                startVpn()
                return START_STICKY
            }
        }
    }

    private fun startVpn() {
        if (vpnInterface != null) return
        _vpnState.value = VpnState.CONNECTING

        val pfd = Builder()
            .setSession("HTTP-CUSTOM-STUDIO")
            .setMtu(1400)
            .addAddress("10.66.0.2", 32)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("1.1.1.1")
            .apply {
                try { addDisallowedApplication(packageName) } catch (_: Exception) {}
            }
            .establish()

        if (pfd == null) {
            _vpnState.value = VpnState.ERROR
            stopSelf()
            return
        }

        vpnInterface = pfd
        _vpnState.value = VpnState.CONNECTED
    }

    private fun stopVpn() {
        try { vpnInterface?.close() } catch (_: Exception) {}
        vpnInterface = null
        _vpnState.value = VpnState.DISCONNECTED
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

    private fun startForegroundNotif() {
        val channelId = "http_custom_vpn"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(channelId, "HTTP Custom VPN", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
        val notif: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("HTTP Custom Studio")
            .setContentText("VPN service aktif")
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setOngoing(true)
            .build()
        startForeground(1001, notif)
    }

    enum class VpnState { DISCONNECTED, CONNECTING, CONNECTED, ERROR }

    companion object {
        const val ACTION_START = "com.httpcustom.studio.action.START"
        const val ACTION_STOP = "com.httpcustom.studio.action.STOP"

        private val _vpnState = MutableStateFlow(VpnState.DISCONNECTED)
        val vpnState: StateFlow<VpnState> = _vpnState
    }
}
