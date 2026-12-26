package com.studio.httpcustom

import android.annotation.SuppressLint
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.studio.httpcustom.core.TunnelState
import com.studio.httpcustom.core.TunnelStatus
import com.studio.httpcustom.tunnel.TunnelVpnService
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var webView: WebView
    private var pendingConfig: String = ""
    private var pendingUdp: Boolean = true
    private var pendingMask: Boolean = true
    private var pendingDns: String = "1.1.1.1"
    private var lastLoggedCount: Int = 0

    private val vpnPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                launchTunnelService(pendingConfig, pendingUdp, pendingMask, pendingDns)
            } else {
                TunnelState.setStatus(TunnelStatus.ERROR)
                TunnelState.log("Izin VPN ditolak oleh pengguna.")
                pushStateToWeb("disconnected", "Izin VPN ditolak oleh pengguna.")
            }
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.webView)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        }
        webView.webChromeClient = WebChromeClient()
        webView.addJavascriptInterface(KutangBridge(), "KutangBridge")

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                syncCurrentState()
            }
        }

        webView.loadUrl("file:///android_asset/kutang.html")

        lifecycleScope.launch {
            TunnelState.status.collect { status ->
                val stateStr = when (status) {
                    TunnelStatus.CONNECTED -> "connected"
                    TunnelStatus.CONNECTING -> "connecting"
                    TunnelStatus.DISCONNECTED -> "disconnected"
                    TunnelStatus.ERROR -> "disconnected"
                }
                val latestMsg = TunnelState.logs.value.lastOrNull().orEmpty()
                pushStateToWeb(stateStr, latestMsg)
            }
        }

        lifecycleScope.launch {
            TunnelState.logs.collect { logs ->
                if (logs.size > lastLoggedCount) {
                    val newItems = logs.subList(lastLoggedCount, logs.size)
                    lastLoggedCount = logs.size
                    newItems.forEach { entry ->
                        pushStateToWeb(currentStatusString(), entry)
                    }
                }
            }
        }
    }

    private fun currentStatusString(): String = when (TunnelState.status.value) {
        TunnelStatus.CONNECTED -> "connected"
        TunnelStatus.CONNECTING -> "connecting"
        TunnelStatus.DISCONNECTED -> "disconnected"
        TunnelStatus.ERROR -> "disconnected"
    }

    private fun syncCurrentState() {
        val statusStr = currentStatusString()
        val latestMsg = TunnelState.logs.value.lastOrNull() ?: "Siap."
        pushStateToWeb(statusStr, latestMsg)
    }

    private fun pushStateToWeb(state: String, message: String) {
        val safeState = state.replace("'", "\\'")
        val safeMsg = message.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ")
        runOnUiThread {
            if (::webView.isInitialized) {
                webView.evaluateJavascript(
                    "window.onKutangNativeStatus && window.onKutangNativeStatus('$safeState', '$safeMsg');",
                    null
                )
            }
        }
    }

    private fun requestOrStartVpn(
        config: String,
        udp: Boolean,
        mask: Boolean,
        dns: String = "1.1.1.1"
    ) {
        pendingConfig = config
        pendingUdp = udp
        pendingMask = mask
        pendingDns = dns

        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent != null) {
            TunnelState.setStatus(TunnelStatus.CONNECTING)
            TunnelState.log("Menunggu dialog izin VPN Android...")
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            launchTunnelService(config, udp, mask, dns)
        }
    }

    private fun launchTunnelService(config: String, udp: Boolean, mask: Boolean, dns: String) {
        val intent = Intent(this, TunnelVpnService::class.java).apply {
            action = TunnelVpnService.ACTION_START
            putExtra(TunnelVpnService.EXTRA_CONFIG, config)
            putExtra(TunnelVpnService.EXTRA_UDP, udp)
            putExtra(TunnelVpnService.EXTRA_MASK, mask)
            putExtra(TunnelVpnService.EXTRA_DNS, dns)
        }
        startForegroundService(intent)
    }

    private fun stopTunnelService() {
        val intent = Intent(this, TunnelVpnService::class.java).apply {
            action = TunnelVpnService.ACTION_STOP
        }
        startForegroundService(intent)
    }

    inner class KutangBridge {
        @JavascriptInterface
        fun connect(config: String, udp: Boolean, mask: Boolean) {
            runOnUiThread {
                requestOrStartVpn(config, udp, mask, "1.1.1.1")
            }
        }

        @JavascriptInterface
        fun connectWithDns(config: String, udp: Boolean, mask: Boolean, dns: String) {
            runOnUiThread {
                val safeDns = dns.trim().ifEmpty { "1.1.1.1" }
                requestOrStartVpn(config, udp, mask, safeDns)
            }
        }

        @JavascriptInterface
        fun disconnect() {
            runOnUiThread {
                stopTunnelService()
            }
        }

        @JavascriptInterface
        fun requestStatus() {
            runOnUiThread {
                syncCurrentState()
            }
        }
    }
}
