package com.httpcustom.studio

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.httpcustom.studio.tunnel.HttpCustomVpnService
import com.httpcustom.studio.ui.MainViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    StudioScreen(viewModel = viewModel)
                }
            }
        }
    }
}

@Composable
private fun StudioScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()

    fun startVpnService() {
        val intent = Intent(context, HttpCustomVpnService::class.java).apply {
            action = HttpCustomVpnService.ACTION_CONNECT
            putExtra(HttpCustomVpnService.EXTRA_CONFIG, uiState.config.trim())
            putExtra(HttpCustomVpnService.EXTRA_DNS, uiState.dns.trim().ifEmpty { "1.1.1.1" })
            putExtra(HttpCustomVpnService.EXTRA_UDP, true)
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun stopVpnService() {
        val intent = Intent(context, HttpCustomVpnService::class.java).apply {
            action = HttpCustomVpnService.ACTION_DISCONNECT
        }
        context.startService(intent)
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            startVpnService()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("HTTP Custom Studio", style = MaterialTheme.typography.headlineSmall)
        Text("Status: ${uiState.vpnState.name}")

        OutlinedTextField(
            value = uiState.config,
            onValueChange = viewModel::updateConfig,
            label = { Text("Config (host:port@user:pass)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = uiState.dns,
            onValueChange = viewModel::updateDns,
            label = { Text("DNS") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = {
                    val prepareIntent = VpnService.prepare(context)
                    if (prepareIntent != null) {
                        vpnPermissionLauncher.launch(prepareIntent)
                    } else {
                        startVpnService()
                    }
                },
                enabled = !uiState.isConnected
            ) {
                Text("Connect")
            }

            OutlinedButton(
                onClick = { stopVpnService() },
                enabled = uiState.vpnState != HttpCustomVpnService.VpnState.DISCONNECTED
            ) {
                Text("Disconnect")
            }
        }

        Text("Log", style = MaterialTheme.typography.titleMedium)

        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items(uiState.logs) { line ->
                Text(line, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
