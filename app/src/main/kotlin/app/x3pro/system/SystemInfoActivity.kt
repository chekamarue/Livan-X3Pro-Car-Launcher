package app.x3pro.system

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.x3pro.R
import app.x3pro.connection.CarLink
import app.x3pro.connection.ConnectionPhase
import app.x3pro.connection.ConnectionSnapshot
import app.x3pro.connection.ConnectionStateHolder
import app.x3pro.ui.theme.X3ProTheme

class SystemInfoActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(app.x3pro.i18n.AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            X3ProTheme {
                SystemInfoScreen(onBack = ::finish)
            }
        }
    }
}

@Composable
private fun SystemInfoScreen(onBack: () -> Unit) {
    val snapshotState = remember { mutableStateOf(ConnectionStateHolder.snapshot) }
    DisposableEffect(Unit) {
        val listener: (ConnectionSnapshot) -> Unit = { snapshotState.value = it }
        ConnectionStateHolder.addListener(listener)
        snapshotState.value = ConnectionStateHolder.snapshot
        onDispose { ConnectionStateHolder.removeListener(listener) }
    }
    val s = snapshotState.value
    val unknown = stringResource(R.string.ui_system_info_unknown)
    val unavailable = stringResource(R.string.ui_system_info_unavailable)
    val connected = s.phase == ConnectionPhase.STREAMING || s.phase == ConnectionPhase.ATTACHED || s.phase == ConnectionPhase.SNIFFING
    val resolution = if (s.carScreenWidth > 0 && s.carScreenHeight > 0) "${s.carScreenWidth} × ${s.carScreenHeight}" else unavailable
    val orientation = when {
        s.carScreenWidth <= 0 || s.carScreenHeight <= 0 -> unavailable
        s.carScreenHeight > s.carScreenWidth -> stringResource(R.string.ui_system_info_portrait)
        else -> stringResource(R.string.ui_system_info_landscape)
    }
    val link = when (s.link) {
        CarLink.CABLE -> "USB"
        CarLink.WIRELESS -> "Wi‑Fi Direct"
        CarLink.NONE -> if (s.accessoryManufacturer != null || s.accessoryModel != null) "USB Accessory" else stringResource(R.string.ui_system_info_not_connected)
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.ui_system_info_title), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.ui_system_info_subtitle), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = onBack) { Text(stringResource(R.string.ui_system_info_back)) }
            }
            InfoSection(stringResource(R.string.ui_system_info_section_device)) {
                InfoRow(stringResource(R.string.ui_system_info_manufacturer), s.accessoryManufacturer?.takeIf { it.isNotBlank() } ?: unknown)
                InfoRow(stringResource(R.string.ui_system_info_model), s.accessoryModel?.takeIf { it.isNotBlank() } ?: unknown)
            }
            InfoSection(stringResource(R.string.ui_system_info_section_display)) {
                InfoRow(stringResource(R.string.ui_system_info_resolution), resolution)
                InfoRow(stringResource(R.string.ui_system_info_orientation), orientation)
            }
            InfoSection(stringResource(R.string.ui_system_info_section_link)) {
                InfoRow(stringResource(R.string.ui_system_info_connection), link)
                InfoRow(stringResource(R.string.ui_system_info_status), if (connected) s.phase.name else stringResource(R.string.ui_system_info_not_connected))
                InfoRow(stringResource(R.string.ui_system_info_bytes_in), "${s.bytesRead} B")
                InfoRow(stringResource(R.string.ui_system_info_bytes_out), "${s.bytesWritten} B")
            }
            Text(stringResource(R.string.ui_system_info_source_note), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 20.dp))
        }
    }
}

@Composable
private fun InfoSection(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}
