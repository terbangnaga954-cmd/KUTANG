package com.studio.httpcustom.tunnel

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.studio.httpcustom.MainActivity
import com.studio.httpcustom.core.TunnelState
import com.studio.httpcustom.core.TunnelStatus
import java.util.concurrent.atomic.AtomicBoolean

class TunnelVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    private val running = AtomicBoolean(false)
    private var workerThread: Thread? = null
    private var sshEngine: SshSocksEngine? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopTunnel()
                return START_NOT_STICKY
            }
            else -> {
                val config = intent?.getStringExtra(EXTRA_CONFIG).orEmpty()
                val udp = intent?.getBooleanExtra(EXTRA_UDP, true) ?: true
                val mask = intent?.getBooleanExtra(EXTRA_MASK, true) ?: true
                val dns = intent?.getStringExtra(EXTRA_DNS)?.trim().orEmpty().ifEmpty { "1.1.1.1" }
                startForegroundNotification("Menyiapkan VPN...")
                startTunnel(config, udp, mask, dns)
                return START_STICKY
            }
        }
    }

    private fun startForegroundNotification(text: String) {
        val channelId = "kutang_vpn_heavy"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                channelId,
                "KUTANG Heavy VPN",
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }

        val openPi = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val stopPi = PendingIntent.getService(
            this,
            1,
            Intent(this, TunnelVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("KUTANG VPN Engine")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPi)
            .build()

        startForeground(1001, notification)
    }

    private fun startTunnel(rawConfig: String, udp: Boolean, mask: Boolean, dns: String) {
        if (running.get()) return
        val cfg = SshSocksEngine.parse(rawConfig)
        if (cfg == null) {
            TunnelState.setStatus(TunnelStatus.ERROR)
            TunnelState.log("Config tidak valid. Gunakan host:port@user:pass")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        running.set(true)
        TunnelState.setStatus(TunnelStatus.CONNECTING)
        TunnelState.log("Membangun TUN interface untuk ${cfg.host}:${cfg.port} (DNS=$dns)...")

        val mtu = 1400
        val builder = Builder()
            .setSession("KUTANG-HEAVY")
            .setMtu(mtu)
            .addAddress("10.66.0.2", 32)
            .addRoute("0.0.0.0", 0)
            .addDnsServer(dns)
            .addDnsServer("8.8.8.8")
            .setBlocking(false)

        try {
            builder.addDisallowedApplication(packageName)
        } catch (_: Exception) {
        }

        val pfd = builder.establish()
        if (pfd == null) {
            running.set(false)
            TunnelState.setStatus(TunnelStatus.ERROR)
            TunnelState.log("Builder.establish() gagal (izin VPN belum aktif).")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        vpnInterface = pfd
        startForegroundNotification("TUN aktif -> ${cfg.host}:${cfg.port}")

        workerThread = Thread({
            try {
                val engine = SshSocksEngine(this, localSocksPort = 1080)
                sshEngine = engine

                val hasNative = Tun2SocksNative.ensureLoaded()
                if (!hasNative) {
                    TunnelState.setStatus(TunnelStatus.ERROR)
                    TunnelState.log("STOP: libtun2socks.so gagal dimuat.")
                    return@Thread
                }

                var attempt = 0
                while (running.get() && attempt < 3) {
                    attempt++
                    TunnelState.log("SSH attempt #$attempt -> ${cfg.host}:${cfg.port}")
                    val sshOk = engine.start(cfg, mask)
                    if (!sshOk) {
                        TunnelState.log("SSH gagal terhubung pada percobaan #$attempt.")
                        if (!running.get()) break
                        Thread.sleep(1500)
                        continue
                    }

                    TunnelState.setStatus(TunnelStatus.CONNECTED)
                    startForegroundNotification("Connected SOCKS 127.0.0.1:${engine.localSocksPort}")
                    TunnelState.log("CONNECTED: TUN fd=${pfd.fd} -> SOCKS 127.0.0.1:${engine.localSocksPort}")

                    val rc = Tun2SocksNative.startTun2Socks(
                        tunFd = pfd.fd,
                        mtu = mtu,
                        socksHost = "127.0.0.1",
                        socksPort = engine.localSocksPort,
                        udpRelay = udp
                    )
                    TunnelState.log("tun2socks keluar dengan kode=$rc")
                    engine.stop()
                    if (!running.get()) break
                    Thread.sleep(2000)
                }

                if (running.get()) {
                    TunnelState.setStatus(TunnelStatus.ERROR)
                    TunnelState.log("Gagal mempertahankan koneksi setelah $attempt percobaan.")
                }
            } catch (_: InterruptedException) {
                TunnelState.log("Worker VPN dihentikan.")
            } catch (e: Exception) {
                TunnelState.setStatus(TunnelStatus.ERROR)
                TunnelState.log("Error worker VPN: ${e.message ?: e::class.java.simpleName}")
            } finally {
                cleanupResources()
            }
        }, "KutangHeavyWorker").apply {
            isDaemon = true
            start()
        }
    }

    private fun cleanupResources() {
        try {
            Tun2SocksNative.stopTun2Socks()
        } catch (_: Exception) {
        }
        try {
            sshEngine?.stop()
        } catch (_: Exception) {
        }
        sshEngine = null

        try {
            vpnInterface?.close()
        } catch (_: Exception) {
        }
        vpnInterface = null
    }

    private fun stopTunnel() {
        running.set(false)
        cleanupResources()
        try {
            workerThread?.interrupt()
        } catch (_: Exception) {
        }
        workerThread = null

        TunnelState.setStatus(TunnelStatus.DISCONNECTED)
        TunnelState.log("KUTANG Heavy VPN dihentikan.")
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

    companion object {
        const val ACTION_START = "com.studio.httpcustom.action.START"
        const val ACTION_STOP = "com.studio.httpcustom.action.STOP"
        const val EXTRA_CONFIG = "extra_config"
        const val EXTRA_UDP = "extra_udp"
        const val EXTRA_MASK = "extra_mask"
        const val EXTRA_DNS = "extra_dns"
    }
}
