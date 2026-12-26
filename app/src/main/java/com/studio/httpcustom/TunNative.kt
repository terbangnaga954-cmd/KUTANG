package com.studio.httpcustom

object TunNative {
    init {
        System.loadLibrary("tun2socks")
    }

    external fun startTun(tunFd: Int, socksHost: String, socksPort: Int): Int
    external fun stopTun()
}
