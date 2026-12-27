package com.httpcustom.studio.tunnel

import android.net.VpnService
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class SocksServer(
    private val vpnService: VpnService,
    private val engine: SshSocksEngine,
    private val port: Int = 1080,
    private val onLog: (String) -> Unit = {}
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private val workers = Executors.newCachedThreadPool()

    fun start() {
        if (running.getAndSet(true)) return
        workers.execute {
            try {
                val ss = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port))
                }
                serverSocket = ss
                onLog("SOCKS5 listening di 127.0.0.1:$port")

                while (running.get()) {
                    val client = try {
                        ss.accept()
                    } catch (_: Exception) {
                        break
                    }
                    workers.execute { handleClient(client) }
                }
            } catch (e: Exception) {
                if (running.get()) {
                    onLog("SOCKS5 error: ${e.message ?: e::class.java.simpleName}")
                }
            }
        }
    }

    private fun handleClient(client: Socket) {
        client.use { sock ->
            sock.tcpNoDelay = true
            val input = sock.getInputStream()
            val out = sock.getOutputStream()

            val ver = input.read()
            if (ver != 0x05) return
            val nMethods = input.read()
            if (nMethods <= 0) return
            val methods = ByteArray(nMethods)
            if (input.readNBytesOrFail(methods) < nMethods) return
            out.write(byteArrayOf(0x05, 0x00))
            out.flush()

            val req = ByteArray(4)
            if (input.readNBytesOrFail(req) < 4) return
            if (req[0] != 0x05.toByte() || req[1] != 0x01.toByte()) {
                out.write(byteArrayOf(0x05, 0x07, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                out.flush()
                return
            }

            val destHost = when (req[3].toInt() and 0xFF) {
                0x01 -> {
                    val ip = ByteArray(4)
                    if (input.readNBytesOrFail(ip) < 4) return
                    InetAddress.getByAddress(ip).hostAddress ?: return
                }
                0x03 -> {
                    val len = input.read()
                    if (len <= 0) return
                    val hostBytes = ByteArray(len)
                    if (input.readNBytesOrFail(hostBytes) < len) return
                    String(hostBytes, Charsets.UTF_8)
                }
                0x04 -> {
                    val ip = ByteArray(16)
                    if (input.readNBytesOrFail(ip) < 16) return
                    InetAddress.getByAddress(ip).hostAddress ?: return
                }
                else -> return
            }

            val portBytes = ByteArray(2)
            if (input.readNBytesOrFail(portBytes) < 2) return
            val destPort = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)

            val tunnel = engine.openDirectTunnel(destHost, destPort)
            if (tunnel != null) {
                out.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                out.flush()
                try {
                    relayStreams(input, out, tunnel.first, tunnel.second)
                } finally {
                    try { tunnel.third.disconnect() } catch (_: Exception) {}
                }
            } else {
                val direct = Socket()
                try {
                    if (!vpnService.protect(direct)) {
                        out.write(byteArrayOf(0x05, 0x01, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                        out.flush()
                        return
                    }
                    direct.connect(InetSocketAddress(destHost, destPort), 8000)
                    out.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                    out.flush()
                    relayStreams(input, out, direct.getInputStream(), direct.getOutputStream())
                } catch (_: Exception) {
                    out.write(byteArrayOf(0x05, 0x05, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                    out.flush()
                } finally {
                    try { direct.close() } catch (_: Exception) {}
                }
            }
        }
    }

    private fun relayStreams(
        cIn: InputStream,
        cOut: OutputStream,
        rIn: InputStream,
        rOut: OutputStream
    ) {
        val t1 = Thread {
            try {
                val buf = ByteArray(8192)
                while (true) {
                    val n = cIn.read(buf)
                    if (n <= 0) break
                    rOut.write(buf, 0, n)
                    rOut.flush()
                }
            } catch (_: Exception) {
            }
        }
        val t2 = Thread {
            try {
                val buf = ByteArray(8192)
                while (true) {
                    val n = rIn.read(buf)
                    if (n <= 0) break
                    cOut.write(buf, 0, n)
                    cOut.flush()
                }
            } catch (_: Exception) {
            }
        }
        t1.start()
        t2.start()
        t1.join(15_000)
        t2.join(15_000)
    }

    private fun InputStream.readNBytesOrFail(target: ByteArray): Int {
        var total = 0
        while (total < target.size) {
            val n = read(target, total, target.size - total)
            if (n <= 0) return total
            total += n
        }
        return total
    }

    fun stop() {
        running.set(false)
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
        workers.shutdownNow()
    }
}
