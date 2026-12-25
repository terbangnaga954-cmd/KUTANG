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
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class SocksServer(
    private val host: String = "127.0.0.1",
    private val port: Int = 1080
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null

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
                    thread(isDaemon = true, name = "SocksClient") {
                        handleClient(client)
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
    }

    private fun handleClient(client: Socket) {
        client.use { sock ->
            val input = BufferedInputStream(sock.getInputStream())
            val output = BufferedOutputStream(sock.getOutputStream())

            val ver = input.read()
            if (ver != 0x05) return
            val nMethods = input.read()
            if (nMethods <= 0) return
            val methods = ByteArray(nMethods)
            if (input.readNBytesCompat(methods) < nMethods) return

            output.write(byteArrayOf(0x05, 0x00))
            output.flush()

            val header = ByteArray(4)
            if (input.readNBytesCompat(header) < 4) return
            val cmd = header[1].toInt()
            val atyp = header[3].toInt()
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
                else -> return
            } ?: return

            val portBytes = ByteArray(2)
            if (input.readNBytesCompat(portBytes) < 2) return
            val destPort = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)

            try {
                Socket().use { remote ->
                    remote.connect(InetSocketAddress(destHost, destPort), 10_000)
                    output.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                    output.flush()

                    val t1 = thread(isDaemon = true) { pipe(input, remote.getOutputStream()) }
                    val t2 = thread(isDaemon = true) { pipe(remote.getInputStream(), output) }
                    t1.join()
                    t2.join()
                }
            } catch (_: Exception) {
                try {
                    output.write(byteArrayOf(0x05, 0x05, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                    output.flush()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun pipe(input: InputStream, output: OutputStream) {
        val buf = ByteArray(8192)
        try {
            while (true) {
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
