package com.taw.rootadblocker

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import java.net.URI
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {

    private lateinit var adBlockerViewModel: AdBlockerViewModel

    private val vpnPrepareLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            startVpn()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val networkManager = NetworkManager(applicationContext)
        setContent {
            adBlockerViewModel = viewModel(
                factory = object : ViewModelProvider.Factory {
                    override fun <T : ViewModel> create(modelClass: Class<T>): T {
                        return AdBlockerViewModel(networkManager) as T
                    }
                }
            )
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AdBlockerScreen(adBlockerViewModel, ::onToggleVpn)
                }
            }
        }
    }

    private fun onToggleVpn(active: Boolean) {
        if (active) {
            val intent = VpnService.prepare(this)
            if (intent != null) vpnPrepareLauncher.launch(intent) else startVpn()
        } else {
            stopVpn()
        }
    }

    private fun startVpn() {
        adBlockerViewModel.fetchBlocklist { success ->
            if (success) {
                startService(Intent(this, AdBlockerVpnService::class.java))
                adBlockerViewModel.setVpnState(true)
            }
        }
    }

    private fun stopVpn() {
        val intent = Intent(this, AdBlockerVpnService::class.java).apply {
            action = AdBlockerVpnService.ACTION_STOP
        }
        startService(intent)
        adBlockerViewModel.setVpnState(false)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdBlockerScreen(viewModel: AdBlockerViewModel, onToggle: (Boolean) -> Unit) {
    var selectedLog by remember { mutableStateOf<TrafficLog?>(null) }
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("VibeShield", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Spacer(modifier = Modifier.height(16.dp))
        
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Status", fontWeight = FontWeight.Bold)
                Text(viewModel.status)
            }
        }
        
        Spacer(modifier = Modifier.height(16.dp))
        
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("Enable Traffic Logging", modifier = Modifier.weight(1f))
            Switch(checked = viewModel.isLoggingEnabled, onCheckedChange = { viewModel.toggleLogging(it) })
        }

        Spacer(modifier = Modifier.height(16.dp))
        
        if (viewModel.isLoading) {
            CircularProgressIndicator()
        } else {
            Button(
                onClick = { onToggle(!viewModel.isVpnActive) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = if (viewModel.isVpnActive) Color.Red else MaterialTheme.colorScheme.primary)
            ) {
                Text(if (viewModel.isVpnActive) "Stop Ad-Blocker" else "Start Ad-Blocker")
            }
        }
        
        Spacer(modifier = Modifier.height(24.dp))
        
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("Traffic Log", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(onClick = { viewModel.clearLogs() }) {
                Icon(Icons.Default.Delete, contentDescription = "Clear Logs")
            }
        }
        
        HorizontalDivider()
        
        LazyColumn(modifier = Modifier.fillMaxSize().padding(top = 8.dp)) {
            items(BlocklistRepository.logs.reversed()) { log ->
                LogItem(log, onClick = { selectedLog = log })
            }
        }
    }

    // Modal Bottom Sheet for copying options
    if (selectedLog != null) {
        ModalBottomSheet(
            onDismissRequest = { selectedLog = null }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 32.dp, start = 16.dp, end = 16.dp)
            ) {
                Text(
                    text = "Copy URL Options",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
                
                ListItem(
                    headlineContent = { Text("Copy Full URL") },
                    supportingContent = { Text(selectedLog?.url ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingContent = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                    modifier = Modifier.clickable {
                        copyToClipboard(context, selectedLog?.url ?: "")
                        selectedLog = null
                    }
                )
                
                val domain = extractDomain(selectedLog?.url ?: "")
                ListItem(
                    headlineContent = { Text("Copy Domain Only") },
                    supportingContent = { Text(domain) },
                    leadingContent = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                    modifier = Modifier.clickable {
                        copyToClipboard(context, domain)
                        selectedLog = null
                    }
                )
            }
        }
    }
}

@Composable
fun LogItem(log: TrafficLog, onClick: () -> Unit) {
    val sdf = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    val time = sdf.format(Date(log.timestamp))
    
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clickable { onClick() },
        colors = CardDefaults.cardColors(containerColor = if (log.isBlocked) Color(0xFFFFEBEE) else Color(0xFFF1F8E9))
    ) {
        Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = log.url, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(text = "$time • ${log.protocol}", fontSize = 12.sp, color = Color.Gray)
            }
            if (log.isBlocked) {
                Text("BLOCKED", color = Color.Red, fontWeight = FontWeight.Bold, fontSize = 10.sp)
            } else {
                Text("ALLOWED", color = Color(0xFF388E3C), fontWeight = FontWeight.Bold, fontSize = 10.sp)
            }
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText("URL", text)
    clipboard.setPrimaryClip(clip)
    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
}

private fun extractDomain(url: String): String {
    return try {
        val uri = URI(if (!url.startsWith("http")) "https://$url" else url)
        uri.host ?: url
    } catch (e: Exception) {
        url
    }
}
