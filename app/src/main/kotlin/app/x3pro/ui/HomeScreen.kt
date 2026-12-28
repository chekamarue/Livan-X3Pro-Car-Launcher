package app.x3pro.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.x3pro.R
import app.x3pro.connection.CarLink
import app.x3pro.connection.ConnectionPhase
import app.x3pro.connection.ConnectionSnapshot
import app.x3pro.connection.ConnectionStateHolder
import app.x3pro.connection.WirelessPhase

/** Live [ConnectionSnapshot] bridged from the plain observable holder into Compose state. */
@Composable
fun connectionSnapshot(): State<ConnectionSnapshot> {
    val state = remember { mutableStateOf(ConnectionStateHolder.snapshot) }
    DisposableEffect(Unit) {
        val l: (ConnectionSnapshot) -> Unit = { state.value = it }
        ConnectionStateHolder.addListener(l)
        state.value = ConnectionStateHolder.snapshot
        onDispose { ConnectionStateHolder.removeListener(l) }
    }
    return state
}

data class HomeActions(
    val onConnectWireless: () -> Unit,
    val onSettings: () -> Unit,
    val onDiagnostics: () -> Unit,
    val onSystemInfo: () -> Unit,
    val onDestination: () -> Unit = {},
)

@Composable
fun HomeScreen(actions: HomeActions) {
    val snapshot by connectionSnapshot()
    val context = LocalContext.current
    val battery = remember {
        val manager = context.getSystemService(android.content.Context.BATTERY_SERVICE) as android.os.BatteryManager
        manager.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(22.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) { Icon(IconCar, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(25.dp)) }
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("X3Pro", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text(stringResource(R.string.ui_home_tagline), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surface).padding(horizontal = 11.dp, vertical = 7.dp),
                ) {
                    Text("v${app.x3pro.BuildConfig.VERSION_NAME}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                }
            }
            Spacer(Modifier.height(24.dp))
            SectionLabel(stringResource(R.string.ui_home_section_connect))
            DashboardStatusCard(snapshot, actions.onConnectWireless)
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                MetricCard(
                    modifier = Modifier.weight(1f),
                    icon = IconPowerOff,
                    title = stringResource(R.string.ui_dashboard_battery),
                    value = "$battery%",
                    detail = stringResource(R.string.ui_dashboard_phone),
                )
                MetricCard(
                    modifier = Modifier.weight(1f),
                    icon = IconWifi,
                    title = stringResource(R.string.ui_dashboard_link),
                    value = if (snapshot.phase == ConnectionPhase.STREAMING) stringResource(R.string.ui_dashboard_active) else stringResource(R.string.ui_dashboard_standby),
                    detail = if (snapshot.link == CarLink.WIRELESS) "Wi‑Fi Direct" else "USB / Wi‑Fi",
                )
            }
            Spacer(Modifier.height(26.dp))
            SectionLabel(stringResource(R.string.ui_dashboard_shortcuts))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionCard(
                    icon = IconWifi,
                    title = stringResource(R.string.ui_home_connect_wireless),
                    subtitle = stringResource(R.string.ui_home_connect_wireless_sub),
                    accent = true,
                    onClick = actions.onConnectWireless,
                )
                ActionCard(
                    icon = IconCar,
                    title = stringResource(R.string.ui_system_info_title),
                    subtitle = stringResource(R.string.ui_system_info_subtitle),
                    onClick = actions.onSystemInfo,
                )
                ActionCard(
                    icon = IconDiagnostics,
                    title = stringResource(R.string.ui_home_tool_diagnostics),
                    subtitle = stringResource(R.string.ui_dashboard_diagnostics_sub),
                    onClick = actions.onDiagnostics,
                )
                ActionCard(
                    icon = IconSettings,
                    title = stringResource(R.string.ui_home_tool_settings),
                    subtitle = stringResource(R.string.ui_dashboard_settings_sub),
                    onClick = actions.onSettings,
                )
                // Route preview entry only makes sense while the map prototype is enabled.
                if (app.x3pro.settings.AppSettings.mapPrototypeEnabled(context)) {
                    ActionCard(
                        icon = IconLocation,
                        title = stringResource(R.string.ui_home_destination),
                        subtitle = stringResource(R.string.ui_home_destination_sub),
                        onClick = actions.onDestination,
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
            Text(
                stringResource(R.string.ui_dashboard_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp),
            )
        }
    }
}

@Composable
private fun DashboardStatusCard(snapshot: ConnectionSnapshot, onConnect: () -> Unit) {
    val ui = statusUi(snapshot)
    // Fall back to the saved car so the card names the car on a fresh launch,
    // before any connection attempt has populated the in-memory snapshot.
    val context = LocalContext.current
    val savedCarName = remember(snapshot) { app.x3pro.settings.AppSettings.wirelessCar(context)?.name }
    val displayCar = snapshot.carName ?: savedCarName ?: stringResource(R.string.ui_status_your_car)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(ui.color.copy(alpha = .12f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(ui.icon, null, tint = ui.color, modifier = Modifier.size(25.dp)) }
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(ui.title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleLarge)
                    Text(ui.subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                }
                Box(Modifier.size(9.dp).clip(CircleShape).background(ui.color))
            }
            Spacer(Modifier.height(18.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(IconCar, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(displayCar, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                Text(if (snapshot.phase == ConnectionPhase.STREAMING) stringResource(R.string.ui_dashboard_connected) else stringResource(R.string.ui_dashboard_ready), color = ui.color, style = MaterialTheme.typography.labelMedium)
            }
            if (snapshot.phase != ConnectionPhase.STREAMING) {
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onConnect,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
                ) {
                    Icon(IconWifi, null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.size(9.dp))
                    Text(stringResource(R.string.ui_home_connect_wireless), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun MetricCard(
    modifier: Modifier,
    icon: ImageVector,
    title: String,
    value: String,
    detail: String,
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(Modifier.fillMaxWidth().padding(15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(7.dp))
                Text(title, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.height(10.dp))
            Text(value, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ActionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    androidx.compose.material3.Surface(
        onClick = onClick,
        interactionSource = interaction,
        color = if (accent) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(19.dp),
        border = BorderStroke(1.dp, if (accent) MaterialTheme.colorScheme.primary.copy(alpha = .22f) else MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(if (accent) MaterialTheme.colorScheme.primary.copy(alpha = .12f) else MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(21.dp)) }
            Spacer(Modifier.size(13.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            Icon(IconArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private data class StatusUi(val title: String, val subtitle: String, val color: Color, val icon: ImageVector, val busy: Boolean)

/** Big centred status circle + text, with the Wi-Fi alternative underneath. */
@Composable
private fun StatusHero(s: ConnectionSnapshot, circle: Dp, onConnectWireless: () -> Unit) {
    val ui = statusUi(s)
    val context = LocalContext.current
    // Hidden unlock for Settings > Advanced: 30 quick taps on the status, like
    // Android's developer options. Deliberately no ripple/feedback per tap.
    val taps = remember { intArrayOf(0) }
    val lastTap = remember { longArrayOf(0L) }
    val noRipple = remember { MutableInteractionSource() }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Column(
        Modifier.fillMaxWidth().clickable(interactionSource = noRipple, indication = null) {
            val now = android.os.SystemClock.elapsedRealtime()
            taps[0] = if (now - lastTap[0] > TAP_GAP_MS) 1 else taps[0] + 1
            lastTap[0] = now
            if (taps[0] >= UNLOCK_TAPS) {
                taps[0] = 0
                if (!app.x3pro.settings.SettingsActivity.isAdvancedUnlocked(context)) {
                    app.x3pro.settings.SettingsActivity.setAdvancedUnlocked(context)
                    android.widget.Toast.makeText(context, R.string.set_advanced_unlocked, android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        },
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Box(contentAlignment = Alignment.Center) {
            // soft halo in the status colour
            Box(Modifier.size(circle * 1.18f).clip(CircleShape).background(ui.color.copy(alpha = 0.07f)))
            Box(
                Modifier
                    .size(circle)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(3.dp, ui.color.copy(alpha = if (ui.busy) 0.18f else 0.7f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(ui.icon, null, tint = ui.color, modifier = Modifier.size(circle * 0.42f))
            }
            if (ui.busy) {
                CircularProgressIndicator(color = ui.color, strokeWidth = 3.dp, modifier = Modifier.size(circle))
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            ui.title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Text(
            ui.subtitle,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp, start = 12.dp, end = 12.dp),
        )
      }
        if (s.phase != ConnectionPhase.STREAMING) {
            Spacer(Modifier.height(20.dp))
            OutlinedButton(
                onClick = onConnectWireless,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Icon(IconWifi, null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(10.dp))
                Text(stringResource(R.string.ui_home_or_connect_wifi), fontSize = 15.sp, maxLines = 1, softWrap = false)
            }
        }
    }
}

private const val UNLOCK_TAPS = 30
/** A pause longer than this between taps restarts the count. */
private const val TAP_GAP_MS = 1500L

@Composable
private fun statusUi(s: ConnectionSnapshot): StatusUi {
    val car = s.carName ?: stringResource(R.string.ui_status_your_car)
    if (s.link == CarLink.WIRELESS) {
        return when (s.wireless) {
            WirelessPhase.SEARCHING -> StatusUi(stringResource(R.string.ui_status_searching, car), stringResource(R.string.ui_status_searching_sub), MaterialTheme.colorScheme.onSurface, IconWifi, true)
            WirelessPhase.CONNECTING -> StatusUi(stringResource(R.string.ui_status_connecting, car), stringResource(R.string.ui_status_over_wifi_direct), MaterialTheme.colorScheme.onSurface, IconWifi, true)
            WirelessPhase.RECONNECTING -> StatusUi(stringResource(R.string.ui_status_reconnecting_to, car), stringResource(R.string.ui_status_link_dropped), MaterialTheme.colorScheme.secondary, IconWifi, true)
            WirelessPhase.NOT_FOUND -> StatusUi(stringResource(R.string.ui_status_not_found, car), stringResource(R.string.ui_status_not_found_sub), MaterialTheme.colorScheme.secondary, IconError, false)
            WirelessPhase.FAILED -> StatusUi(stringResource(R.string.ui_status_failed), stringResource(R.string.ui_status_failed_sub), MaterialTheme.colorScheme.error, IconError, false)
            WirelessPhase.WIFI_OFF -> StatusUi(stringResource(R.string.ui_status_wifi_off), stringResource(R.string.ui_status_wifi_off_sub), MaterialTheme.colorScheme.secondary, IconError, false)
            WirelessPhase.IDLE -> if (s.phase == ConnectionPhase.STREAMING)
                StatusUi(stringResource(R.string.ui_status_connected), stringResource(R.string.ui_status_connected_wireless, car), MaterialTheme.colorScheme.primary, IconCheckCircle, false)
            else StatusUi(stringResource(R.string.ui_status_connecting, car), stringResource(R.string.ui_status_over_wifi_direct), MaterialTheme.colorScheme.onSurface, IconWifi, true)
        }
    }
    return when (s.phase) {
        ConnectionPhase.STREAMING -> StatusUi(stringResource(R.string.ui_status_connected), stringResource(R.string.ui_status_connected_usb), MaterialTheme.colorScheme.primary, IconCheckCircle, false)
        ConnectionPhase.ATTACHED -> StatusUi(stringResource(R.string.ui_status_cable_attached), stringResource(R.string.ui_status_starting_session), MaterialTheme.colorScheme.onSurface, IconCar, true)
        ConnectionPhase.SNIFFING -> StatusUi(stringResource(R.string.ui_status_diagnostic), stringResource(R.string.ui_status_bytes, s.bytesRead), MaterialTheme.colorScheme.onSurface, IconDiagnostics, true)
        ConnectionPhase.ERROR -> StatusUi(stringResource(R.string.ui_status_not_connected), s.lastError ?: stringResource(R.string.ui_status_error_generic), MaterialTheme.colorScheme.error, IconError, false)
        ConnectionPhase.DISCONNECTED -> StatusUi(stringResource(R.string.ui_status_not_connected), stringResource(R.string.ui_status_disconnected_sub), MaterialTheme.colorScheme.onSurfaceVariant, IconPowerOff, false)
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        modifier = Modifier.padding(start = 4.dp, bottom = 10.dp),
    )
}

@Composable
private fun ToolRow(icon: ImageVector, title: String, onClick: () -> Unit, subtitle: String? = null) {
    androidx.compose.material3.Surface(onClick = onClick, color = Color.Transparent, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
            Spacer(Modifier.size(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (subtitle != null) {
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
                }
            }
            Icon(IconArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
