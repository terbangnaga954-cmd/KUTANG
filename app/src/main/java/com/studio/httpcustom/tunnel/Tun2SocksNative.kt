package com.studio.httpcustom.tunnel

import com.studio.httpcustom.core.TunnelState
import java.util.concurrent.atomic.AtomicBoolean

object Tun2SocksNative {
    private val loaded = AtomicBoolean(false)

    @Volatile
    private var nativeAvailable = false

    fun isAvailable(): Boolean = nativeAvailable

    fun ensureLoaded(): Boolean {
        if (loaded.get()) return nativeAvailable
        synchronized(this) {
            if (loaded.get()) return nativeAvailable
            return try {
                System.loadLibrary("tun2socks")
                nativeAvailable = true
                TunnelState.log("Native libtun2socks.so termuat.")
                true
            } catch (t: Throwable) {
                nativeAvailable = false
                TunnelState.log("Gagal memuat libtun2socks.so: ${t.javaClass.simpleName}: ${t.message}")
                false
            } finally {
                loaded.set(true)
            }
        }
    }

    external fun startTun2Socks(
        tunFd: Int,
        mtu: Int,
        socksHost: String,
        socksPort: Int,
        udpRelay: Boolean
    ): Int

    external fun stopTun2Socks()
}
