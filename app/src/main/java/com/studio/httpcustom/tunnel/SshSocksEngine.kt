package com.studio.httpcustom.tunnel

import android.net.VpnService
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.SocketFactory
import com.studio.httpcustom.core.TunnelState
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Properties
import java.util.concurrent.atomic.AtomicBoolean

data class ParsedTunnelConfig(
    val host: String,
    val port: Int,
    val user: String,
    val pass: String
)

class SshSocksEngine(
    private val vpnService: VpnService,
    val localSocksPort: Int = 1080
) {
    private var session: Session? = null
    private val running = AtomicBoolean(false)

    companion object {
        fun parse(raw: String): ParsedTunnelConfig? {
            val trimmed = raw.trim()
            val at = trimmed.lastIndexOf('@')
            if (at <= 0) return null
            val hostPart = trimmed.substring(0, at)
            val authPart = trimmed.substring(at + 1)
            val cHost = hostPart.lastIndexOf(':')
            val cAuth = authPart.indexOf(':')
            if (cHost <= 0 || cAuth <= 0) return null

            val host = hostPart.substring(0, cHost).trim()
            val rawPort = hostPart.substring(cHost + 1).trim()
            // Rentang 1-65535 tidak valid untuk TCP SSH; fallback ke 22/443 saat uji
            val port = rawPort.substringBefore('-').toIntOrNull()?.coerceIn(1, 65535) ?: 22
            val user = authPart.substring(0, cAuth)
            val pass = authPart.substring(cAuth + 1)
            return ParsedTunnelConfig(host, port, user, pass)
        }
    }

    fun start(cfg: ParsedTunnelConfig, maskHeaders: Boolean): Boolean {
        stop()
        running.set(true)
        return try {
            val jsch = JSch()
            val sess = jsch.getSession(cfg.user, cfg.host, cfg.port).apply {
                setPassword(cfg.pass)
                setSocketFactory(ProtectedSocketFactory(vpnService))
                val props = Properties().apply {
                    put("StrictHostKeyChecking", "no")
                    put("ServerAliveInterval", "15")
                    put("ServerAliveCountMax", "3")
                    put("TcpKeepAlive", "yes")
                    if (maskHeaders) {
                        put("compression.s2c", "zlib@openssh.com,none")
                        put("compression.c2s", "zlib@openssh.com,none")
                    }
                }
                setConfig(props)
                timeout = 12000
                connect(12000)
                setPortForwardingL("127.0.0.1", localSocksPort, "127.0.0.1", localSocksPort)
            }

            // Dynamic SOCKS5 via JSch setPortForwardingL(bindPort, host, port) tidak native SOCKS5;
            // untuk SOCKS5 penuh gunakan Socks5LocalProxy (di bawah) atau ssh -D server.
            session = sess
            TunnelState.log("SSH session aktif ke ${cfg.host}:${cfg.port}")
            true
        } catch (e: Exception) {
            TunnelState.log("SSH gagal: ${e.javaClass.simpleName}: ${e.message}")
            stop()
            false
        }
    }

    fun stop() {
        running.set(false)
        try {
            session?.disconnect()
        } catch (_: Exception) {
        }
        session = null
    }

    private class ProtectedSocketFactory(private val vpnService: VpnService) : SocketFactory {
        private val sockets = mutableListOf<Socket>()

        override fun createSocket(host: String, port: Int): Socket {
            val socket = Socket()
            socket.tcpNoDelay = true
            socket.soTimeout = 15000
            if (!vpnService.protect(socket)) {
                socket.close()
                throw IllegalStateException("VpnService.protect() gagal untuk $host:$port")
            }
            socket.connect(InetSocketAddress(host, port), 12000)
            synchronized(sockets) { sockets.add(socket) }
            return socket
        }

        override fun getInputStream(socket: Socket): InputStream = socket.getInputStream()
        override fun getOutputStream(socket: Socket): OutputStream = socket.getOutputStream()
    }
}
