package com.httpcustom.studio.tunnel

import android.net.VpnService
import com.jcraft.jsch.ChannelDirectTCPIP
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.SocketFactory
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Properties

data class SshConfig(
    val host: String,
    val port: Int,
    val username: String,
    val password: String
)

class SshSocksEngine(
    private val vpnService: VpnService,
    private val onLog: (String) -> Unit = {}
) {
    @Volatile
    private var session: Session? = null

    fun start(config: SshConfig, maskHeaders: Boolean = true): Boolean {
        stop()
        return try {
            val jsch = JSch()
            val newSession = jsch.getSession(config.username, config.host, config.port).apply {
                setPassword(config.password)
                setSocketFactory(ProtectedSocketFactory(vpnService))
                setConfig(Properties().apply {
                    put("StrictHostKeyChecking", "no")
                    put("PreferredAuthentications", "password,keyboard-interactive")
                    put("compression.s2c", "zlib@openssh.com,none")
                    put("compression.c2s", "zlib@openssh.com,none")
                })
                timeout = 15_000
                connect(15_000)
            }
            session = newSession
            onLog("SSH terhubung ke ${config.host}:${config.port} (maskHeaders=$maskHeaders)")
            true
        } catch (e: Exception) {
            onLog("SSH gagal: ${e.message ?: e::class.java.simpleName}")
            stop()
            false
        }
    }

    fun openDirectTunnel(host: String, port: Int): Triple<InputStream, OutputStream, ChannelDirectTCPIP>? {
        val activeSession = session ?: return null
        if (!activeSession.isConnected) return null
        return try {
            val channel = (activeSession.openChannel("direct-tcpip") as ChannelDirectTCPIP).apply {
                setHost(host)
                setPort(port)
                connect(10_000)
            }
            Triple(channel.inputStream, channel.outputStream, channel)
        } catch (e: Exception) {
            onLog("direct-tcpip gagal ke $host:$port (${e.message})")
            null
        }
    }

    fun stop() {
        try {
            session?.disconnect()
        } catch (_: Exception) {
        }
        session = null
    }

    private class ProtectedSocketFactory(
        private val vpnService: VpnService
    ) : SocketFactory {
        override fun createSocket(host: String, port: Int): Socket {
            val socket = Socket()
            if (!vpnService.protect(socket)) {
                socket.close()
                throw IllegalStateException("VpnService.protect() gagal untuk SSH socket")
            }
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(host, port), 15_000)
            return socket
        }

        override fun getInputStream(socket: Socket): InputStream = socket.getInputStream()
        override fun getOutputStream(socket: Socket): OutputStream = socket.getOutputStream()
    }

    companion object {
        fun parse(raw: String): SshConfig? {
            val cleaned = raw.trim()
            if (cleaned.isEmpty()) return null
            // Format: host:port@user:pass (tolak range port seperti 1-65535)
            val atIndex = cleaned.lastIndexOf('@')
            if (atIndex <= 0 || atIndex >= cleaned.length - 1) return null

            val endpoint = cleaned.substring(0, atIndex)
            val creds = cleaned.substring(atIndex + 1)

            val colonEndpoint = endpoint.lastIndexOf(':')
            if (colonEndpoint <= 0) return null
            val host = endpoint.substring(0, colonEndpoint).trim()
            val port = endpoint.substring(colonEndpoint + 1).trim().toIntOrNull() ?: return null
            if (port !in 1..65535) return null

            val colonCreds = creds.indexOf(':')
            if (colonCreds <= 0) return null
            val user = creds.substring(0, colonCreds)
            val pass = creds.substring(colonCreds + 1)
            if (host.isEmpty() || user.isEmpty() || pass.isEmpty()) return null

            return SshConfig(host, port, user, pass)
        }
    }
}
