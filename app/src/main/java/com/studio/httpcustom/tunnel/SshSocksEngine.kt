package com.studio.httpcustom.tunnel

import android.net.VpnService
import com.jcraft.jsch.ChannelDirectTCPIP
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.SocketFactory
import com.studio.httpcustom.core.TunnelState
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Collections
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
    private val socketFactory = ProtectedSocketFactory(vpnService)

    val isConnected: Boolean
        get() = running.get() && (session?.isConnected == true)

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
            val port = hostPart.substring(cHost + 1).trim()
                .substringBefore('-').toIntOrNull()?.coerceIn(1, 65535) ?: 22
            val user = authPart.substring(0, cAuth)
            val pass = authPart.substring(cAuth + 1)
            if (host.isBlank() || user.isBlank()) return null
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
                setSocketFactory(socketFactory)
                setConfig(Properties().apply {
                    put("StrictHostKeyChecking", "no")
                    put("ServerAliveInterval", "15")
                    put("ServerAliveCountMax", "3")
                    put("TcpKeepAlive", "yes")
                    if (maskHeaders) {
                        put("compression.s2c", "zlib@openssh.com,none")
                        put("compression.c2s", "zlib@openssh.com,none")
                    }
                })
                timeout = 12000
                connect(12000)
            }

            session = sess
            TunnelState.log("SSH session aktif ke ${cfg.host}:${cfg.port}")
            true
        } catch (e: Exception) {
            TunnelState.log("SSH gagal: ${e.javaClass.simpleName}: ${e.message}")
            stop()
            false
        }
    }

    fun openDirectTunnel(destHost: String, destPort: Int, timeoutMs: Int = 10_000): Pair<InputStream, OutputStream>? {
        val sess = session ?: return null
        if (!sess.isConnected) return null
        val channel = sess.openChannel("direct-tcpip") as ChannelDirectTCPIP
        channel.setHost(destHost)
        channel.setPort(destPort)
        channel.setOrgIPAddress("127.0.0.1")
        channel.setOrgPort(localSocksPort)
        channel.connect(timeoutMs)
        return channel.inputStream to channel.outputStream
    }

    fun stop() {
        running.set(false)
        try {
            session?.disconnect()
        } catch (_: Exception) {
        }
        session = null
        socketFactory.closeAll()
    }

    private class ProtectedSocketFactory(private val vpnService: VpnService) : SocketFactory {
        private val sockets = Collections.synchronizedList(mutableListOf<Socket>())

        override fun createSocket(host: String, port: Int): Socket {
            val socket = Socket()
            socket.tcpNoDelay = true
            socket.soTimeout = 15000
            if (!vpnService.protect(socket)) {
                socket.close()
                throw IllegalStateException("VpnService.protect() gagal untuk $host:$port")
            }
            socket.connect(InetSocketAddress(host, port), 12000)
            sockets.add(socket)
            return socket
        }

        override fun getInputStream(socket: Socket): InputStream = socket.getInputStream()
        override fun getOutputStream(socket: Socket): OutputStream = socket.getOutputStream()

        fun closeAll() {
            synchronized(sockets) {
                sockets.forEach { s ->
                    try { s.close() } catch (_: Exception) {}
                }
                sockets.clear()
            }
        }
    }
}
