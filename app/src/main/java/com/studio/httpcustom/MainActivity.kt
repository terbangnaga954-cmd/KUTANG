package com.studio.httpcustom

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studio.httpcustom.core.TunnelState
import com.studio.httpcustom.core.TunnelStatus
import com.studio.httpcustom.tunnel.TunnelVpnService

private val Bg = Color(0xFF06060B)
private val CardBg = Color(0xFF10101A)
private val BorderSubtle = Color(0xFF26263A)
private val Violet = Color(0xFF8B5CF6)
private val VioletDark = Color(0xFF6D28D9)
private val Silver = Color(0xFFE5E7F5)
private val Muted = Color(0xFF8E92A8)
private val Emerald = Color(0xFF10B981)
private val EmeraldGlow = Color(0x3310B981)

data class ServerItem(
    val flag: String,
    val country: String,
    val ip: String,
    val proto: String,
    val speed: String,
    val ping: String
)

private val sampleServers = listOf(
    ServerItem("🇺🇸", "USA", "premiusa2.vpnjantit.com", "UDP", "478.2 Mbit", "42 ms"),
    ServerItem("🇯🇵", "Japan", "219.100.37.223", "TCP", "317.7 Mbit", "51 ms"),
    ServerItem("🇸🇬", "Singapore", "sg1.example.com", "TCP", "219.9 Mbit", "64 ms"),
    ServerItem("🇮🇩", "Indonesia", "id1.example.com", "TCP", "234.1 Mbit", "25 ms")
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { KutangApp() }
    }
}

@Composable
fun KutangApp() {
    val context = LocalContext.current
    val status by TunnelState.status.collectAsState()

    var tab by remember { mutableIntStateOf(0) }
    var config by remember {
        mutableStateOf("premiusa2.vpnjantit.com:1-65535@mykambing5-vpnjantit.com:tolil")
    }
    var selectedServer by remember { mutableStateOf(sampleServers.first()) }
    val toggles = remember {
        mutableStateListOf(false, false, false, false, true, true, false, false)
    }

    val vpnLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            launchKutangTunnel(context, config, toggles[5], toggles[4])
        } else {
            TunnelState.log("ERROR: Izin VPN ditolak")
        }
    }

    fun toggleConnection() {
        val active = status == TunnelStatus.CONNECTED || status == TunnelStatus.CONNECTING
        if (active) {
            context.startService(
                Intent(context, TunnelVpnService::class.java)
                    .setAction(TunnelVpnService.ACTION_STOP)
            )
        } else {
            val prepareIntent = VpnService.prepare(context)
            if (prepareIntent != null) {
                vpnLauncher.launch(prepareIntent)
            } else {
                launchKutangTunnel(context, config, toggles[5], toggles[4])
            }
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Violet,
            secondary = Emerald,
            background = Bg,
            surface = CardBg,
            onBackground = Silver,
            onSurface = Silver
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF170D2B), Bg, Bg)))
        ) {
            Scaffold(
                containerColor = Color.Transparent,
                topBar = { KutangTopBar() }
            ) { pad ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(pad)
                        .padding(horizontal = 14.dp)
                ) {
                    TabSelector(tab = tab, onSelect = { tab = it })
                    Spacer(Modifier.height(12.dp))

                    Box(modifier = Modifier.weight(1f)) {
                        when (tab) {
                            0 -> SshScreen(
                                config = config,
                                onConfigChange = { config = it },
                                toggles = toggles,
                                selectedServer = selectedServer,
                                onSelectServer = {
                                    selectedServer = it
                                    TunnelState.log("Server dipilih: ${it.country} (${it.ip})")
                                }
                            )
                            1 -> ServerScreen(
                                selectedServer = selectedServer,
                                onSelectServer = { selectedServer = it }
                            )
                            else -> ConsoleScreen()
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    ConnectBar(
                        status = status,
                        dnsEnabled = toggles[4],
                        onToggle = ::toggleConnection,
                        onRefresh = {
                            TunnelState.log("Sync daftar server KUTANG selesai")
                        }
                    )
                }
            }
        }
    }
}

private fun launchKutangTunnel(
    context: android.content.Context,
    config: String,
    udpEnabled: Boolean,
    dnsEnabled: Boolean
) {
    val intent = Intent(context, TunnelVpnService::class.java)
        .putExtra(TunnelVpnService.EXTRA_CONFIG, config)
        .putExtra(TunnelVpnService.EXTRA_UDP, udpEnabled)
        .putExtra(TunnelVpnService.EXTRA_DNS, dnsEnabled)
    context.startForegroundService(intent)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KutangTopBar() {
    TopAppBar(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(Emerald)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "KUTANG",
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFFC4B5FD),
                    fontSize = 20.sp,
                    letterSpacing = 1.2.sp
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
    )
}

@Composable
private fun TabSelector(tab: Int, onSelect: (Int) -> Unit) {
    val titles = listOf("SSH", "VPN", "LOG")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF0E0D18))
            .border(1.dp, BorderSubtle, RoundedCornerShape(14.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        titles.forEachIndexed { idx, title ->
            val selected = tab == idx
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (selected) Brush.verticalGradient(listOf(Color(0xFF24183E), Color(0xFF130E22)))
                        else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
                    )
                    .clickable { onSelect(idx) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    title,
                    color = if (selected) Color.White else Muted,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
private fun SshScreen(
    config: String,
    onConfigChange: (String) -> Unit,
    toggles: MutableList<Boolean>,
    selectedServer: ServerItem,
    onSelectServer: (ServerItem) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val names = listOf(
        "Use Payload", "SSL", "Enhanced", "SlowDns",
        "Enable DNS", "UDP Custom", "Psiphon", "V2ray"
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 8.dp)
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xCC11101D))
                    .border(1.dp, BorderSubtle, RoundedCornerShape(16.dp))
                    .padding(12.dp)
            ) {
                Text("KUTANG CONFIG", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF191827))
                        .border(1.dp, Violet.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicTextField(
                        value = config,
                        onValueChange = onConfigChange,
                        textStyle = LocalTextStyle.current.copy(color = Silver, fontSize = 13.sp),
                        cursorBrush = Brush.verticalGradient(listOf(Violet, Color(0xFFC4B5FD))),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { clipboard.setText(AnnotatedString(config)) }) {
                        Icon(Icons.Default.ContentCopy, "Copy", tint = Silver)
                    }
                }
            }
        }

        items(names.indices.toList().chunked(2)) { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { idx ->
                    val active = toggles[idx]
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (active) Brush.horizontalGradient(listOf(Color(0xFF0E2922), Color(0xFF12362C)))
                                else Brush.horizontalGradient(listOf(Color(0xFF151422), Color(0xFF1B1A2B)))
                            )
                            .border(1.dp, if (active) Emerald else BorderSubtle, RoundedCornerShape(14.dp))
                            .clickable { toggles[idx] = !active }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            names[idx],
                            color = Silver,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .width(34.dp)
                                .height(18.dp)
                                .clip(CircleShape)
                                .background(if (active) Emerald.copy(alpha = 0.5f) else Color(0xFF2B2A3E))
                                .padding(2.dp),
                            contentAlignment = if (active) Alignment.CenterEnd else Alignment.CenterStart
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(if (active) Color(0xFFA7F3D0) else Color(0xFF9CA3AF))
                            )
                        }
                    }
                }
            }
        }

        item {
            ServerGridBlock(selectedServer = selectedServer, onSelectServer = onSelectServer)
        }
    }
}

@Composable
private fun ServerScreen(selectedServer: ServerItem, onSelectServer: (ServerItem) -> Unit) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item { ServerGridBlock(selectedServer = selectedServer, onSelectServer = onSelectServer) }
    }
}

@Composable
private fun ServerGridBlock(selectedServer: ServerItem, onSelectServer: (ServerItem) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xCC11101D))
            .border(1.dp, BorderSubtle, RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("SERVERS", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        sampleServers.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { s ->
                    val selected = s == selectedServer
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF171625))
                            .border(1.dp, if (selected) Violet else BorderSubtle, RoundedCornerShape(12.dp))
                            .clickable { onSelectServer(s) }
                            .padding(10.dp)
                    ) {
                        Text("${s.flag} ${s.country}", color = Silver, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Text(s.ip, color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(s.proto, color = Muted, fontSize = 10.sp)
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(EmeraldGlow)
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                            ) {
                                Text(s.speed, color = Color(0xFF34D399), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConsoleScreen() {
    val logs by TunnelState.logs.collectAsState()
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("REAL-TIME CONSOLE", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = { TunnelState.clearLogs() }) {
                Text("Clear", color = Violet)
            }
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(12.dp))
                .background(CardBg)
                .border(1.dp, BorderSubtle, RoundedCornerShape(12.dp))
                .padding(10.dp)
        ) {
            items(logs) { line ->
                Text(
                    line,
                    color = Color(0xFF4ADE80),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun ConnectBar(
    status: TunnelStatus,
    dnsEnabled: Boolean,
    onToggle: () -> Unit,
    onRefresh: () -> Unit
) {
    val connected = status == TunnelStatus.CONNECTED
    val connecting = status == TunnelStatus.CONNECTING

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(60.dp)
                .shadow(14.dp, RoundedCornerShape(16.dp), ambientColor = if (connected) Emerald else Violet)
                .clip(RoundedCornerShape(16.dp))
                .background(
                    Brush.horizontalGradient(
                        if (connected) listOf(Color(0xFF047857), Emerald)
                        else listOf(VioletDark, Violet)
                    )
                )
                .clickable(onClick = onToggle),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    when {
                        connected -> "DISCONNECT"
                        connecting -> "CONNECTING..."
                        else -> "CONNECT"
                    },
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp
                )
                Text(
                    if (connected) "KUTANG Active • DNS ${if (dnsEnabled) "On" else "Off"}"
                    else "Ready • DNS ${if (dnsEnabled) "On" else "Off"}",
                    color = Color.White.copy(alpha = 0.88f),
                    fontSize = 11.sp
                )
            }
        }

        Box(
            modifier = Modifier
                .size(60.dp)
                .clip(CircleShape)
                .background(Emerald)
                .clickable(onClick = onRefresh),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Sync, "Sync", tint = Color.White)
        }
    }
}
