package com.studio.httpcustom.tunnel

import com.studio.httpcustom.core.TunnelState
import java.util.concurrent.atomic.AtomicBoolean

object Tun2SocksNative {
    private val loaded = AtomicBoolean(false)
    private var nativeAvailable = false

    fun ensureLoaded(): Boolean {
        if (loaded.get()) return nativeAvailable
        loaded.set(true)
        return try {
            System.loadLibrary("tun2socks")
            nativeAvailable = true
            TunnelState.log("Native libtun2socks.so termuat.")
            true
        } catch (e: UnsatisfiedLinkError) {
            nativeAvailable = false
            TunnelState.log("libtun2socks.so belum ada di jniLibs: ${e.message}")
            false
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
