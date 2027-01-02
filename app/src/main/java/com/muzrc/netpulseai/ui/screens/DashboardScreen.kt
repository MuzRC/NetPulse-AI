package com.muzrc.netpulseai.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.SignalCellularOff
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.muzrc.netpulseai.ui.components.GradientActionButton
import com.muzrc.netpulseai.ui.components.InfoHelpIconButton
import com.muzrc.netpulseai.ui.components.LatencySparkBarChart
import com.muzrc.netpulseai.ui.components.MetricMiniCard
import com.muzrc.netpulseai.ui.components.StatusPillBadge
import com.muzrc.netpulseai.ui.components.TonalDarkCard
import com.muzrc.netpulseai.ui.components.engineStateAccentColor
import com.muzrc.netpulseai.ui.components.formatBytesReadable
import com.muzrc.netpulseai.ui.theme.AccentElectricCyan
import com.muzrc.netpulseai.ui.theme.SemanticDangerCoral
import com.muzrc.netpulseai.ui.theme.SemanticSuccessGreen
import com.muzrc.netpulseai.ui.theme.StatusActiveGreen
import com.muzrc.netpulseai.ui.theme.StatusDangerRed
import com.muzrc.netpulseai.ui.theme.StatusPeakCyan
import com.muzrc.netpulseai.ui.theme.StatusWarningAmber
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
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
    val closeLabel = stringResource(R.string.btn_close)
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
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Essential Background Permissions Banner
        if (!permissionState.allEssentialGranted) {
            item {
                TonalDarkCard(
                    accentColor = StatusWarningAmber,
                    cornerRadius = 16.dp,
                    contentPadding = PaddingValues(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = StatusWarningAmber,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.perm_banner_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = StatusWarningAmber
                            )
                            Text(
                                text = stringResource(R.string.perm_banner_desc),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (!permissionState.notificationsGranted) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Notifications,
                                contentDescription = null,
                                tint = StatusWarningAmber,
                                modifier = Modifier.size(16.dp)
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
                                modifier = Modifier.size(16.dp)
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

        // Private DNS Downgrade Security Banner
        if (isPdnsDowngraded) {
            item {
                val warnColor = if (isPdnsModeOff) StatusDangerRed else StatusWarningAmber
                TonalDarkCard(
                    accentColor = warnColor,
                    cornerRadius = 16.dp,
                    contentPadding = PaddingValues(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = warnColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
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
                                style = MaterialTheme.typography.labelSmall,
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

        // Hotspot Guard Live Status Banner (Auto-Appears While Wi-Fi Hotspot Is On)
        if (status.isRunning && status.hotspotGuardActive) {
            item {
                TonalDarkCard(
                    accentColor = StatusWarningAmber,
                    cornerRadius = 16.dp,
                    contentPadding = PaddingValues(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WifiTethering,
                            contentDescription = null,
                            tint = StatusWarningAmber,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.hotspot_guard_banner_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = StatusWarningAmber,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.hotspot_guard_banner_desc),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        StatusPillBadge(
                            text = stringResource(R.string.hotspot_guard_badge_active),
                            accentColor = StatusWarningAmber,
                            pulsing = true
                        )
                    }
                }
            }
        }

        // Main Engine Status Card (TonalDarkCard + Pulsing StatusPillBadge + Gradient CTA)
        item {
            TonalDarkCard(
                accentColor = accent,
                cornerRadius = 18.dp,
                contentPadding = PaddingValues(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPillBadge(
                        text = stringResource(status.engineState.shortLabelRes),
                        accentColor = accent,
                        pulsing = status.isRunning
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusPillBadge(
                            text = stringResource(
                                if (settings.aiAdaptiveEnabled) R.string.badge_ai_adaptive else R.string.badge_manual
                            ),
                            accentColor = MaterialTheme.colorScheme.primary,
                            pulsing = false
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        InfoHelpIconButton(
                            title = stringResource(R.string.help_adaptive_ai_title),
                            description = stringResource(R.string.help_adaptive_ai_desc),
                            closeLabel = closeLabel
                        )
                    }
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
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "$dnsLabel • ${status.activeTargetIp}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = if (status.isRunning) "${status.nextIntervalSec}s" else "--",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1
                        )
                        Text(
                            text = stringResource(R.string.label_ping_interval),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }

                // Compact Capability Chips (Private DNS, Shizuku, Power Guard, Hotspot Guard)
                val showPdnsTag = settings.autoPrivateDnsEnabled && effectivePdnsSupported && effectivePdnsPerm
                val showHotspotChip = status.isRunning && status.hotspotGuardActive
                if (showPdnsTag || effectiveShizukuReady || status.systemPowerTweakActive || showHotspotChip) {
                    Spacer(modifier = Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (showHotspotChip) {
                            DashboardMicroChip(
                                icon = Icons.Rounded.WifiTethering,
                                text = stringResource(R.string.dash_hotspot_guard_active),
                                accentColor = StatusWarningAmber
                            )
                        }
                        if (showPdnsTag) {
                            val strictActive = effectivePdnsMode == PrivateDnsManager.MODE_HOSTNAME &&
                                effectivePdnsHost.isNotBlank()
                            val pdnsTint = when {
                                strictActive -> StatusActiveGreen
                                isPdnsModeOff -> StatusDangerRed
                                else -> StatusWarningAmber
                            }
                            DashboardMicroChip(
                                icon = if (strictActive) Icons.Rounded.Lock else Icons.Rounded.Warning,
                                text = when {
                                    strictActive -> effectivePdnsHost
                                    isPdnsModeOff -> stringResource(R.string.pdns_badge_fallback_off)
                                    else -> stringResource(R.string.pdns_badge_fallback_auto)
                                },
                                accentColor = pdnsTint
                            )
                        }
                        if (effectiveShizukuReady) {
                            DashboardMicroChip(
                                icon = Icons.Rounded.Terminal,
                                text = stringResource(R.string.dash_shizuku_ready),
                                accentColor = StatusPeakCyan
                            )
                        }
                        if (status.systemPowerTweakActive) {
                            DashboardMicroChip(
                                icon = Icons.Rounded.Bolt,
                                text = stringResource(R.string.dash_power_tweak_active),
                                accentColor = StatusActiveGreen
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = reasonText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GradientActionButton(
                        text = stringResource(
                            if (status.isRunning) R.string.btn_stop_short else R.string.btn_start_short
                        ),
                        icon = if (status.isRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        onClick = { viewModel.toggleEngine() },
                        startColor = if (status.isRunning) SemanticDangerCoral else AccentElectricCyan,
                        endColor = if (status.isRunning) Color(0xFFFF7043) else SemanticSuccessGreen,
                        contentColor = Color.Black,
                        modifier = Modifier.weight(1f)
                    )

                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.40f),
                                RoundedCornerShape(12.dp)
                            )
                            .clickable { viewModel.pingNow() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.cd_ping_now),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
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
                    title = stringResource(R.string.card_session_ping_short),
                    value = formatBytesReadable(status.sessionAppBytes),
                    subtitle = sessionSub,
                    icon = Icons.Rounded.Bolt,
                    accentColor = StatusActiveGreen,
                    helpTitle = stringResource(R.string.help_session_ping_title),
                    helpText = stringResource(R.string.help_session_ping_desc),
                    helpCloseLabel = closeLabel,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Live Latency Spark Bar Chart Card
        item {
            TonalDarkCard(
                accentColor = null,
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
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
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        InfoHelpIconButton(
                            title = stringResource(R.string.help_latency_title),
                            description = stringResource(R.string.help_latency_desc),
                            closeLabel = closeLabel
                        )
                    }
                    Text(
                        text = stringResource(R.string.label_logs_recorded, recentLogs.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                LatencySparkBarChart(logs = recentLogs)
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LegendDotItem(color = StatusActiveGreen, label = "≤55ms")
                    LegendDotItem(color = StatusPeakCyan, label = "≤120ms")
                    LegendDotItem(color = StatusWarningAmber, label = "≤220ms")
                    LegendDotItem(color = StatusDangerRed, label = "High")
                }
            }
        }
    }
}

@Composable
private fun DashboardMicroChip(
    icon: ImageVector,
    text: String,
    accentColor: Color
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(accentColor.copy(alpha = 0.14f))
            .border(1.dp, accentColor.copy(alpha = 0.32f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accentColor,
            modifier = Modifier.size(12.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = accentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun LegendDotItem(
    color: Color,
    label: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}
