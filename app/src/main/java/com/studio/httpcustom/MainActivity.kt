package com.studio.httpcustom

import android.annotation.SuppressLint
import android.app.Activity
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
    private var pendingConfig = "premiusa2.vpnjantit.com:1-65535@mykambing5-vpnjantit.com:tolil"
    private var pendingUdp = true
    private var pendingDns = true

    private val vpnLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            startTunnelService(pendingConfig, pendingUdp, pendingDns)
        } else {
            TunnelState.log("ERROR: Izin VPN ditolak")
            pushStatusToWeb("disconnected", "Izin VPN ditolak")
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    syncStateToWeb()
                }
            }
            webChromeClient = WebChromeClient()
            addJavascriptInterface(KutangBridge(), "KutangBridge")
            loadUrl("file:///android_asset/kutang.html")
        }
        setContentView(webView)

        lifecycleScope.launch {
            TunnelState.status.collect { syncStateToWeb() }
        }
    }

    private fun syncStateToWeb() {
        val mapped = when (TunnelState.status.value) {
            TunnelStatus.CONNECTED -> "connected"
            TunnelStatus.CONNECTING -> "connecting"
            TunnelStatus.DISCONNECTED, TunnelStatus.ERROR -> "disconnected"
        }
        val lastLog = TunnelState.logs.value.lastOrNull() ?: ""
        pushStatusToWeb(mapped, lastLog)
    }

    private fun pushStatusToWeb(state: String, msg: String) {
        val safeMsg = msg.replace("\\", "\\\\").replace("'", "\\'")
        runOnUiThread {
            webView.evaluateJavascript(
                "window.onKutangNativeStatus && window.onKutangNativeStatus('$state', '$safeMsg');",
                null
            )
        }
    }

    private fun requestOrStartTunnel(config: String, udp: Boolean, dns: Boolean) {
        pendingConfig = config
        pendingUdp = udp
        pendingDns = dns

        val prepare = VpnService.prepare(this)
        if (prepare != null) {
            vpnLauncher.launch(prepare)
        } else {
            startTunnelService(config, udp, dns)
        }
    }

    private fun startTunnelService(config: String, udp: Boolean, dns: Boolean) {
        val intent = Intent(this, TunnelVpnService::class.java)
            .putExtra(TunnelVpnService.EXTRA_CONFIG, config)
            .putExtra(TunnelVpnService.EXTRA_UDP, udp)
            .putExtra(TunnelVpnService.EXTRA_DNS, dns)
        startForegroundService(intent)
    }

    private fun stopTunnelService() {
        startService(
            Intent(this, TunnelVpnService::class.java)
                .setAction(TunnelVpnService.ACTION_STOP)
        )
    }

    inner class KutangBridge {
        @JavascriptInterface
        fun connect(config: String, udp: Boolean, dns: Boolean) {
            runOnUiThread { requestOrStartTunnel(config, udp, dns) }
        }

        @JavascriptInterface
        fun disconnect() {
            runOnUiThread { stopTunnelService() }
        }
    }
}
