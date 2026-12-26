package com.studio.httpcustom.tunnel

import com.studio.httpcustom.core.TunnelState
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class SocksServer(
    private val host: String = "127.0.0.1",
    private val port: Int = 1080,
    private val protectSocket: ((Socket) -> Boolean)? = null
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private val activeSockets = Collections.synchronizedSet(mutableSetOf<Socket>())

    fun start() {
        if (running.getAndSet(true)) return

        thread(isDaemon = true, name = "LocalSocksServer") {
            try {
                val socket = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(InetAddress.getByName(host), port))
                }
                serverSocket = socket
                TunnelState.log("SOCKS5 aktif di $host:$port")

                while (running.get()) {
                    val client = try {
                        socket.accept()
                    } catch (_: Exception) {
                        break
                    }
                    trackSocket(client)
                    thread(isDaemon = true, name = "SocksClient") {
                        try {
                            handleClient(client)
                        } finally {
                            untrackAndClose(client)
                        }
                    }
                }
            } catch (e: Exception) {
                if (running.get()) {
                    TunnelState.log("SOCKS error: ${e.message ?: e.javaClass.simpleName}")
                }
            } finally {
                stop()
            }
        }
    }

    fun stop() {
        running.set(false)
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null

        synchronized(activeSockets) {
            activeSockets.forEach { s ->
                try {
                    s.close()
                } catch (_: Exception) {
                }
            }
            activeSockets.clear()
        }
    }

    private fun trackSocket(socket: Socket) {
        synchronized(activeSockets) { activeSockets.add(socket) }
    }

    private fun untrackAndClose(socket: Socket) {
        synchronized(activeSockets) { activeSockets.remove(socket) }
        try {
            socket.close()
        } catch (_: Exception) {
        }
    }

    private fun handleClient(client: Socket) {
        val input = BufferedInputStream(client.getInputStream())
        val output = BufferedOutputStream(client.getOutputStream())

        val ver = input.read()
        if (ver != 0x05) return
        val nMethods = input.read()
        if (nMethods <= 0) return
        val methods = ByteArray(nMethods)
        if (input.readNBytesCompat(methods) < nMethods) return

        // No authentication
        output.write(byteArrayOf(0x05, 0x00))
        output.flush()

        val header = ByteArray(4)
        if (input.readNBytesCompat(header) < 4) return
        val cmd = header[1].toInt() and 0xFF
        val atyp = header[3].toInt() and 0xFF

        if (cmd != 0x01) {
            output.write(byteArrayOf(0x05, 0x07, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
            output.flush()
            return
        }

        val destHost = when (atyp) {
            0x01 -> {
                val addr = ByteArray(4)
                if (input.readNBytesCompat(addr) < 4) return
                InetAddress.getByAddress(addr).hostAddress
            }
            0x03 -> {
                val len = input.read()
                if (len <= 0) return
                val domain = ByteArray(len)
                if (input.readNBytesCompat(domain) < len) return
                String(domain, Charsets.UTF_8)
            }
            0x04 -> {
                val addr = ByteArray(16)
                if (input.readNBytesCompat(addr) < 16) return
                InetAddress.getByAddress(addr).hostAddress
            }
            else -> {
                output.write(byteArrayOf(0x05, 0x08, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                output.flush()
                return
            }
        } ?: return

        val portBytes = ByteArray(2)
        if (input.readNBytesCompat(portBytes) < 2) return
        val destPort = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)

        val remote = Socket()
        trackSocket(remote)
        try {
            protectSocket?.invoke(remote)
            remote.tcpNoDelay = true
            remote.connect(InetSocketAddress(destHost, destPort), 10_000)

            output.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
            output.flush()

            val t1 = thread(isDaemon = true, name = "SocksUp") {
                pipe(input, remote.getOutputStream())
                try { remote.shutdownOutput() } catch (_: Exception) {}
            }
            val t2 = thread(isDaemon = true, name = "SocksDown") {
                pipe(remote.getInputStream(), output)
                try { client.shutdownOutput() } catch (_: Exception) {}
            }
            t1.join()
            t2.join()
        } catch (_: Exception) {
            try {
                output.write(byteArrayOf(0x05, 0x05, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                output.flush()
            } catch (_: Exception) {
            }
        } finally {
            untrackAndClose(remote)
        }
    }

    private fun pipe(input: InputStream, output: OutputStream) {
        val buf = ByteArray(8192)
        try {
            while (running.get()) {
                val read = input.read(buf)
                if (read <= 0) break
                output.write(buf, 0, read)
                output.flush()
            }
        } catch (_: Exception) {
        }
    }

    private fun InputStream.readNBytesCompat(target: ByteArray): Int {
        var total = 0
        while (total < target.size) {
            val n = read(target, total, target.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }
}
