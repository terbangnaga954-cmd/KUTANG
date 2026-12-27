package com.httpcustom.studio.tunnel

import java.util.concurrent.atomic.AtomicBoolean

object Tun2SocksNative {
    private val loaded = AtomicBoolean(false)
    private var loadError: String? = null

    fun ensureLoaded(): Boolean {
        if (loaded.get()) return true
        if (loadError != null) return false
        return try {
            System.loadLibrary("tun2socks")
            loaded.set(true)
            true
        } catch (e: UnsatisfiedLinkError) {
            loadError = e.message ?: "UnsatisfiedLinkError"
            false
        }
    }

    fun lastError(): String? = loadError

    external fun startTun2Socks(
        tunFd: Int,
        mtu: Int,
        tunIp: String,
        socksHost: String,
        socksPort: Int
    ): Int

    external fun stopTun2Socks()
}
