package com.studio.httpcustom.tunnel

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.studio.httpcustom.MainActivity
import com.studio.httpcustom.core.ConfigParser
import com.studio.httpcustom.core.TunnelState
import com.studio.httpcustom.core.TunnelStatus
import java.util.Properties
import kotlin.concurrent.thread

class TunnelVpnService : VpnService() {

    private var session: Session? = null
    private var tun: ParcelFileDescriptor? = null
    private var socksServer: SocksServer? = null
    @Volatile private var running = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTunnel()
            return START_NOT_STICKY
        }

        val configRaw = intent?.getStringExtra(EXTRA_CONFIG).orEmpty()
        val udpMode = intent?.getBooleanExtra(EXTRA_UDP, false) ?: false
        val dnsEnabled = intent?.getBooleanExtra(EXTRA_DNS, true) ?: true

        startForeground(NOTIF_ID, buildNotification("Menghubungkan KUTANG..."))
        thread(isDaemon = true, name = "KutangTunnelWorker") {
            connect(configRaw, udpMode, dnsEnabled)
        }
        return START_STICKY
    }

    private fun connect(configRaw: String, udpMode: Boolean, dnsEnabled: Boolean) {
        TunnelState.setStatus(TunnelStatus.CONNECTING)

        val cfg = ConfigParser.parse(configRaw).getOrElse {
            TunnelState.log("ERROR: ${it.message}")
            TunnelState.setStatus(TunnelStatus.ERROR)
            stopSelf()
            return
        }

        if (cfg.portRange != null && !udpMode) {
            TunnelState.log("INFO: Config rentang port (${cfg.portRange}) terdeteksi, aktifkan UDP Custom untuk mode UDP.")
        }

        try {
            val socks = SocksServer(host = "127.0.0.1", port = 1080).also { it.start() }
            socksServer = socks

            val sshPort = if (udpMode) 22 else cfg.port
            TunnelState.log("SSH: menghubungkan ke ${cfg.host}:$sshPort (${cfg.user})...")

            val jsch = JSch()
            val s = jsch.getSession(cfg.user, cfg.host, sshPort).apply {
                setPassword(cfg.pass)
                setConfig(Properties().apply {
                    put("StrictHostKeyChecking", "no")
                    put("PreferredAuthentications", "password,keyboard-interactive")
                })
                setServerAliveInterval(10_000)
                setServerAliveCountMax(3)
                connect(15_000)
            }
            session = s
            TunnelState.log("SSH: autentikasi sukses sebagai ${cfg.user}")

            val builder = Builder()
                .setSession("KUTANG")
                .setMtu(1400)
                .addAddress("198.18.0.1", 30)
                .addRoute("0.0.0.0", 0)

            if (dnsEnabled) {
                builder.addDnsServer("8.8.8.8")
                builder.addDnsServer("1.1.1.1")
            }

            tun = builder.establish()
                ?: throw IllegalStateException("Interface TUN gagal dibuat")

            running = true
            TunnelState.setStatus(TunnelStatus.CONNECTED)
            TunnelState.log("CONNECTED • SOCKS 127.0.0.1:1080 • DNS=${if (dnsEnabled) "8.8.8.8" else "Off"}")
            updateNotification("Terhubung • ${cfg.host}")

            var tick = 0
            while (running && s.isConnected) {
                Thread.sleep(1000)
                tick++
                if (tick % 15 == 0) {
                    TunnelState.log("Tunnel aktif ${tick}s")
                }
            }
            if (running) {
                TunnelState.log("WARN: Sesi SSH terputus dari server")
            }
        } catch (_: InterruptedException) {
            // Keluar normal saat dihentikan
        } catch (e: Exception) {
            TunnelState.log("ERROR: ${e.message ?: e.javaClass.simpleName}")
            TunnelState.setStatus(TunnelStatus.ERROR)
        } finally {
            stopTunnel()
        }
    }

    private fun stopTunnel() {
        running = false
        try { socksServer?.stop() } catch (_: Exception) {}
        try { session?.disconnect() } catch (_: Exception) {}
        try { tun?.close() } catch (_: Exception) {}
        socksServer = null
        session = null
        tun = null

        TunnelState.setStatus(TunnelStatus.DISCONNECTED)
        TunnelState.log("DISCONNECTED")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onRevoke() {
        stopTunnel()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopTunnel()
        super.onDestroy()
    }

    private fun buildNotification(text: String): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "KUTANG Tunnel", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, TunnelVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("KUTANG")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Disconnect", stopIntent)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIF_ID, buildNotification(text))
    }

    companion object {
        const val ACTION_STOP = "com.studio.httpcustom.STOP"
        const val EXTRA_CONFIG = "config"
        const val EXTRA_UDP = "udp"
        const val EXTRA_DNS = "dns"
        private const val CHANNEL = "kutang_vpn_channel"
        private const val NOTIF_ID = 1001
    }
}
