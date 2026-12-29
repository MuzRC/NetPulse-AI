package com.muzrc.netpulseai.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.SignalCellularOff
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muzrc.netpulseai.R
import com.muzrc.netpulseai.ai.NetworkKind
import com.muzrc.netpulseai.data.DnsPresets
import com.muzrc.netpulseai.network.PrivateDnsManager
import com.muzrc.netpulseai.ui.NetPulseViewModel
import com.muzrc.netpulseai.ui.components.LatencySparkBarChart
import com.muzrc.netpulseai.ui.components.MetricMiniCard
import com.muzrc.netpulseai.ui.components.engineStateAccentColor
import com.muzrc.netpulseai.ui.components.formatBytesReadable
import com.muzrc.netpulseai.ui.theme.StatusActiveGreen
import com.muzrc.netpulseai.ui.theme.StatusDangerRed
import com.muzrc.netpulseai.ui.theme.StatusPeakCyan
import com.muzrc.netpulseai.ui.theme.StatusWarningAmber
import java.util.Locale

@Composable
fun DashboardScreen(
    viewModel: NetPulseViewModel,
    onRequestBatteryOptimization: (Intent) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val status by viewModel.liveStatus.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val recentLogs by viewModel.recentLogs.collectAsStateWithLifecycle()
    val permissionState by viewModel.permissionState.collectAsStateWithLifecycle()
    val privateDnsState by viewModel.privateDnsState.collectAsStateWithLifecycle()
    val shizukuStatus by viewModel.shizukuStatus.collectAsStateWithLifecycle()
    val isSyncingPrivateDns by viewModel.isSyncingPrivateDns.collectAsStateWithLifecycle()

    var showImportDialog by remember { mutableStateOf(false) }
    var importJsonText by remember { mutableStateOf("") }

    // Refresh permissions, Shizuku & Private DNS snapshot whenever user returns to the app screen
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshPermissions()
        if (!granted) {
            runCatching { context.startActivity(viewModel.createNotificationSettingsIntent()) }
        }
    }

    val accent = engineStateAccentColor(status.engineState)
    val dnsLabel = if (status.isRunning) {
        status.dnsDisplayName
    } else {
        DnsPresets.displayNameFor(context, settings.selectedDnsId, settings.customDnsIp)
    }
    val reasonText = if (!status.isRunning && status.lastUpdatedMillis == 0L) {
        stringResource(R.string.status_press_start)
    } else {
        status.decisionReason
    }

    // Resolve live system Private DNS state
    val useServicePdns = status.isRunning && status.lastUpdatedMillis > 0L && status.privateDnsMode.isNotBlank()
    val effectivePdnsSupported = if (useServicePdns) status.privateDnsSupported else privateDnsState.isSupported
    val effectivePdnsPerm = if (useServicePdns) status.privateDnsPermGranted else privateDnsState.permissionGranted
    val effectivePdnsMode = if (useServicePdns) status.privateDnsMode else privateDnsState.mode
    val effectivePdnsHost = if (useServicePdns) status.privateDnsHost else privateDnsState.specifier
    val isPdnsModeOff = effectivePdnsMode == PrivateDnsManager.MODE_OFF
    val isPdnsDowngraded = settings.autoPrivateDnsEnabled &&
        effectivePdnsSupported &&
        effectivePdnsPerm &&
        (isPdnsModeOff || effectivePdnsMode == PrivateDnsManager.MODE_OPPORTUNISTIC || status.privateDnsWifiFallbackActive)

    val effectiveShizukuReady = shizukuStatus.isReady || (status.shizukuAvailable && status.shizukuPermGranted)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Essential Background Permissions Banner
        if (!permissionState.allEssentialGranted) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = StatusWarningAmber.copy(alpha = 0.14f)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = StatusWarningAmber,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.perm_banner_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = stringResource(R.string.perm_banner_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (!permissionState.notificationsGranted) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Notifications,
                                    contentDescription = null,
                                    tint = StatusWarningAmber,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.perm_notif_missing),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            runCatching {
                                                context.startActivity(viewModel.createNotificationSettingsIntent())
                                            }
                                        }
                                    }
                                ) {
                                    Text(stringResource(R.string.btn_allow))
                                }
                            }
                        }

                        if (!permissionState.batteryUnrestricted) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.BatteryStd,
                                    contentDescription = null,
                                    tint = StatusWarningAmber,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.perm_battery_restricted),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = {
                                        onRequestBatteryOptimization(viewModel.createBatteryOptimizationIntent())
                                    }
                                ) {
                                    Text(stringResource(R.string.btn_allow))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Private DNS Downgrade / Unencrypted Fallback Security Warning Banner
        if (isPdnsDowngraded) {
            item {
                val warnColor = if (isPdnsModeOff) StatusDangerRed else StatusWarningAmber
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = warnColor.copy(alpha = 0.14f)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = warnColor,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(
                                        if (isPdnsModeOff) R.string.pdns_warn_off_title
                                        else R.string.pdns_warn_opportunistic_title
                                    ),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = warnColor
                                )
                                Text(
                                    text = stringResource(
                                        if (isPdnsModeOff) R.string.pdns_warn_off_desc
                                        else R.string.pdns_warn_opportunistic_desc
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = { viewModel.syncPrivateDnsNow() },
                                enabled = !isSyncingPrivateDns
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Sync,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.btn_pdns_retry_dot))
                            }
                        }
                    }
                }
            }
        }

        // Main Engine Status Card & Start/Stop Button
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(accent)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(status.engineState.labelRes),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = accent
                            )
                        }
                        Text(
                            text = stringResource(
                                if (settings.aiAdaptiveEnabled) R.string.badge_ai_adaptive else R.string.badge_manual
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (status.lastLatencyMs >= 0 && status.lastPingSuccess) {
                                    "${status.lastLatencyMs} ms"
                                } else {
                                    "-- ms"
                                },
                                style = MaterialTheme.typography.displaySmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "$dnsLabel • ${status.activeTargetIp}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (settings.autoPrivateDnsEnabled && effectivePdnsSupported && effectivePdnsPerm) {
                                Spacer(modifier = Modifier.height(4.dp))
                                val strictActive = effectivePdnsMode == PrivateDnsManager.MODE_HOSTNAME &&
                                    effectivePdnsHost.isNotBlank()
                                val pdnsTint = when {
                                    strictActive -> StatusActiveGreen
                                    isPdnsModeOff -> StatusDangerRed
                                    else -> StatusWarningAmber
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (strictActive) Icons.Rounded.Lock else Icons.Rounded.Warning,
                                        contentDescription = null,
                                        tint = pdnsTint,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = when {
                                            strictActive -> stringResource(R.string.pdns_dash_strict_fmt, effectivePdnsHost)
                                            isPdnsModeOff -> stringResource(R.string.pdns_dash_off)
                                            else -> stringResource(R.string.pdns_dash_opportunistic)
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = pdnsTint
                                    )
                                }
                            }
                            if (effectiveShizukuReady || status.systemPowerTweakActive) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (effectiveShizukuReady) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Rounded.Terminal,
                                                contentDescription = null,
                                                tint = StatusPeakCyan,
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text(
                                                text = stringResource(R.string.dash_shizuku_ready),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = StatusPeakCyan
                                            )
                                        }
                                    }
                                    if (status.systemPowerTweakActive) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Rounded.Bolt,
                                                contentDescription = null,
                                                tint = StatusActiveGreen,
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Spacer(modifier = Modifier.width(2.dp))
                                            Text(
                                                text = stringResource(R.string.dash_power_tweak_active),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = StatusActiveGreen
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = if (status.isRunning) "${status.nextIntervalSec}s" else "--",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = stringResource(R.string.label_ping_interval),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = reasonText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { viewModel.toggleEngine() },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (status.isRunning) StatusDangerRed else MaterialTheme.colorScheme.primary
                            )
                        ) {
                            Icon(
                                imageVector = if (status.isRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(
                                    if (status.isRunning) R.string.btn_stop_engine else R.string.btn_start_engine
                                ),
                                fontWeight = FontWeight.Bold
                            )
                        }

                        FilledTonalButton(
                            onClick = { viewModel.pingNow() },
                            modifier = Modifier.height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.cd_ping_now)
                            )
                        }
                    }
                }
            }
        }

        // 4 Real-Time Hardware Sensor Cards
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val tempColor = when {
                    status.batteryTempC >= settings.maxTempCelsius -> StatusDangerRed
                    status.batteryTempC >= settings.maxTempCelsius - 2.0f -> StatusWarningAmber
                    else -> StatusActiveGreen
                }
                MetricMiniCard(
                    title = stringResource(R.string.card_battery_temp),
                    value = if (status.batteryTempC > 0f) {
                        String.format(Locale.US, "%.1f°C", status.batteryTempC)
                    } else "--°C",
                    subtitle = stringResource(R.string.sub_temp_limit, settings.maxTempCelsius),
                    icon = Icons.Rounded.Thermostat,
                    accentColor = tempColor,
                    modifier = Modifier.weight(1f)
                )

                val battIcon = if (status.isCharging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd
                val battColor = if (status.batteryPercent <= settings.minBatteryPercent && !status.isCharging) {
                    StatusWarningAmber
                } else StatusPeakCyan
                MetricMiniCard(
                    title = stringResource(R.string.card_battery),
                    value = "${status.batteryPercent}%",
                    subtitle = if (status.isCharging) {
                        stringResource(R.string.sub_charging)
                    } else {
                        stringResource(R.string.sub_eco_limit, settings.minBatteryPercent)
                    },
                    icon = battIcon,
                    accentColor = battColor,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val netIcon = when (status.networkKind) {
                    NetworkKind.WIFI -> Icons.Rounded.Wifi
                    NetworkKind.MOBILE -> Icons.Rounded.SignalCellularAlt
                    else -> Icons.Rounded.SignalCellularOff
                }
                val netValue = status.networkTechLabel.ifBlank {
                    stringResource(status.networkKind.labelRes)
                }
                val signalSub = when {
                    status.networkKind == NetworkKind.WIFI &&
                        status.signalDbm != Int.MIN_VALUE &&
                        status.wifiLinkSpeedMbps > 0 -> {
                        stringResource(R.string.sub_wifi_dbm_speed, status.signalDbm, status.wifiLinkSpeedMbps)
                    }
                    status.signalDbm != Int.MIN_VALUE && status.signalLevel >= 0 -> {
                        stringResource(R.string.sub_signal_dbm_bars, status.signalDbm, status.signalLevel)
                    }
                    status.signalDbm != Int.MIN_VALUE -> {
                        stringResource(R.string.sub_signal_dbm_only, status.signalDbm)
                    }
                    status.signalLevel >= 0 -> {
                        stringResource(R.string.sub_signal_bars, status.signalLevel)
                    }
                    else -> {
                        stringResource(R.string.sub_active_pings, status.sessionPingCount)
                    }
                }
                MetricMiniCard(
                    title = stringResource(R.string.card_network),
                    value = netValue,
                    subtitle = signalSub,
                    icon = netIcon,
                    accentColor = StatusPeakCyan,
                    modifier = Modifier.weight(1f)
                )

                val sessionSub = if (status.sessionRadioRecoveries > 0) {
                    stringResource(
                        R.string.sub_zombie_and_radio,
                        status.sessionZombieRecoveries,
                        status.sessionRadioRecoveries
                    )
                } else {
                    stringResource(R.string.sub_zombie_recoveries, status.sessionZombieRecoveries)
                }
                MetricMiniCard(
                    title = stringResource(R.string.card_session_ping_data),
                    value = formatBytesReadable(status.sessionAppBytes),
                    subtitle = sessionSub,
                    icon = Icons.Rounded.Bolt,
                    accentColor = StatusActiveGreen,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Live Latency Spark Bar Chart (Last 28 pings)
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.card_recent_latency),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = stringResource(R.string.label_logs_recorded, recentLogs.size),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    LatencySparkBarChart(logs = recentLogs)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.latency_legend),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Two-Way Gemini AI Tuning Card (Export JSON & Import Profile)
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.card_ai_tuning_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = stringResource(R.string.label_active_profile, settings.activeProfileName),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.card_ai_tuning_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { viewModel.copyDiagnosticReportToClipboard() },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.btn_copy_log))
                        }
                        FilledTonalButton(
                            onClick = {
                                viewModel.shareDiagnosticReportFile { chooser ->
                                    context.startActivity(chooser)
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.btn_share_json))
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            importJsonText = ""
                            showImportDialog = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.btn_import_profile))
                    }
                }
            }
        }
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text(stringResource(R.string.dialog_import_title)) },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.dialog_import_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = importJsonText,
                        onValueChange = { importJsonText = it },
                        label = { Text(stringResource(R.string.dialog_import_label)) },
                        minLines = 5,
                        maxLines = 9,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.importTunedProfileJson(importJsonText) {
                            showImportDialog = false
                        }
                    },
                    enabled = importJsonText.isNotBlank()
                ) {
                    Text(stringResource(R.string.btn_apply))
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }
}
