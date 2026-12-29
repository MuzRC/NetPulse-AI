package com.muzrc.netpulseai.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SettingsSuggest
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muzrc.netpulseai.BuildConfig
import com.muzrc.netpulseai.R
import com.muzrc.netpulseai.data.AppThemeMode
import com.muzrc.netpulseai.data.DnsCategory
import com.muzrc.netpulseai.data.DnsPresets
import com.muzrc.netpulseai.data.ErrorCategory
import com.muzrc.netpulseai.data.ErrorLogEntry
import com.muzrc.netpulseai.data.ErrorLogManager
import com.muzrc.netpulseai.data.PingProtocol
import com.muzrc.netpulseai.network.PrivateDnsManager
import com.muzrc.netpulseai.service.UpdateDownloadState
import com.muzrc.netpulseai.ui.NetPulseViewModel
import com.muzrc.netpulseai.ui.UpdateCheckUiState
import com.muzrc.netpulseai.ui.components.formatBytesReadable
import com.muzrc.netpulseai.ui.theme.StatusActiveGreen
import com.muzrc.netpulseai.ui.theme.StatusDangerRed
import com.muzrc.netpulseai.ui.theme.StatusPeakCyan
import com.muzrc.netpulseai.ui.theme.StatusSleepIndigo
import com.muzrc.netpulseai.ui.theme.StatusWarningAmber
import com.muzrc.netpulseai.util.AppLanguage
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(viewModel: NetPulseViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val liveStatus by viewModel.liveStatus.collectAsStateWithLifecycle()
    val permissionState by viewModel.permissionState.collectAsStateWithLifecycle()
    val privateDnsState by viewModel.privateDnsState.collectAsStateWithLifecycle()
    val shizukuStatus by viewModel.shizukuStatus.collectAsStateWithLifecycle()
    val systemTweaksState by viewModel.systemTweaksState.collectAsStateWithLifecycle()
    val isSyncingPrivateDns by viewModel.isSyncingPrivateDns.collectAsStateWithLifecycle()
    val isShizukuBusy by viewModel.isShizukuBusy.collectAsStateWithLifecycle()
    val errorLogs by viewModel.errorLogs.collectAsStateWithLifecycle()
    val benchmarkResults by viewModel.benchmarkResults.collectAsStateWithLifecycle()
    val isBenchmarking by viewModel.isBenchmarking.collectAsStateWithLifecycle()
    val updateCheckState by viewModel.updateCheckState.collectAsStateWithLifecycle()
    val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()

    var customIpInput by remember(settings.customDnsIp) { mutableStateOf(settings.customDnsIp) }
    var customDotHostInput by remember(settings.customDotHostname) { mutableStateOf(settings.customDotHostname) }
    var expandDnsList by remember { mutableStateOf(false) }
    var showErrorLogDialog by remember { mutableStateOf(false) }

    val benchmarkLatencyById = remember(benchmarkResults) {
        benchmarkResults.associateBy { it.preset.id }
    }

    val useServicePdns = liveStatus.isRunning && liveStatus.lastUpdatedMillis > 0L && liveStatus.privateDnsMode.isNotBlank()
    val effectivePdnsSupported = if (useServicePdns) liveStatus.privateDnsSupported else privateDnsState.isSupported
    val effectivePdnsPerm = if (useServicePdns) liveStatus.privateDnsPermGranted else privateDnsState.permissionGranted
    val effectivePdnsMode = if (useServicePdns) liveStatus.privateDnsMode else privateDnsState.mode
    val effectivePdnsHost = if (useServicePdns) liveStatus.privateDnsHost else privateDnsState.specifier
    val isPdnsModeOff = effectivePdnsMode == PrivateDnsManager.MODE_OFF
    val isPdnsStrict = effectivePdnsMode == PrivateDnsManager.MODE_HOSTNAME && effectivePdnsHost.isNotBlank()
    val isPdnsDowngraded = settings.autoPrivateDnsEnabled &&
        effectivePdnsSupported &&
        effectivePdnsPerm &&
        (isPdnsModeOff || effectivePdnsMode == PrivateDnsManager.MODE_OPPORTUNISTIC || liveStatus.privateDnsWifiFallbackActive)

    // Re-check permissions, Shizuku, System Tweaks & Private DNS state on return from system screens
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

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ============================================================
        // SECTION 1: ENGINE & NETWORK (Most frequently used controls)
        // ============================================================
        item {
            SettingsSectionHeader(title = stringResource(R.string.settings_sec_engine))
        }

        // 1A. Target DNS Server (9 Curated MY/SG & Backup Routes + 5-IP Auto Failover)
        item {
            val activeDnsName = DnsPresets.displayNameFor(context, settings.selectedDnsId, settings.customDnsIp)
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
                            Icon(Icons.Rounded.Dns, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = stringResource(R.string.settings_dns_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = stringResource(R.string.settings_dns_active, activeDnsName),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(
                            if (settings.autoPrivateDnsEnabled && effectivePdnsPerm) {
                                R.string.dns_active_pdns_note
                            } else {
                                R.string.dns_ping_only_note
                            }
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(10.dp))
                    FilledTonalButton(
                        onClick = {
                            expandDnsList = true
                            viewModel.runDnsBenchmark()
                        },
                        enabled = !isBenchmarking,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (isBenchmarking) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.btn_testing_dns))
                        } else {
                            Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.btn_test_all_dns))
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Auto Multi-DNS Failover (5 MY/SG IPs)
                    DnsOptionRow(
                        title = stringResource(R.string.dns_auto_title),
                        subtitle = stringResource(R.string.dns_auto_sub),
                        latencyBadge = null,
                        isTimeout = false,
                        selected = settings.selectedDnsId == DnsPresets.AUTO_FAILOVER_ID,
                        onClick = { viewModel.setSelectedDns(DnsPresets.AUTO_FAILOVER_ID) }
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                    )

                    // Toggle 9 Curated DNS List
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { expandDnsList = !expandDnsList }
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(
                                if (expandDnsList) R.string.dns_hide_list else R.string.dns_show_list
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Icon(
                            imageVector = if (expandDnsList) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    if (expandDnsList) {
                        val orderedPresets = if (benchmarkResults.isNotEmpty()) {
                            benchmarkResults.map { it.preset }
                        } else {
                            DnsPresets.allPresets
                        }

                        if (benchmarkResults.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.dns_sorted_fastest),
                                style = MaterialTheme.typography.labelSmall,
                                color = StatusActiveGreen,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                            orderedPresets.forEach { preset ->
                                val bench = benchmarkLatencyById[preset.id]
                                val isTimeout = bench != null && !bench.reachable
                                val badge = when {
                                    bench == null -> null
                                    bench.reachable -> "${bench.latencyMs} ms"
                                    else -> stringResource(R.string.dns_timeout)
                                }
                                DnsOptionRow(
                                    title = "${preset.name} (${preset.primaryIp})",
                                    subtitle = stringResource(preset.descriptionRes),
                                    latencyBadge = badge,
                                    isTimeout = isTimeout,
                                    selected = settings.selectedDnsId == preset.id,
                                    onClick = { viewModel.setSelectedDns(preset.id) }
                                )
                            }
                        } else {
                            DnsCategory.entries.forEach { category ->
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = stringResource(category.labelRes),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                DnsPresets.allPresets
                                    .filter { it.category == category }
                                    .forEach { preset ->
                                        DnsOptionRow(
                                            title = "${preset.name} (${preset.primaryIp})",
                                            subtitle = stringResource(preset.descriptionRes),
                                            latencyBadge = null,
                                            isTimeout = false,
                                            selected = settings.selectedDnsId == preset.id,
                                            onClick = { viewModel.setSelectedDns(preset.id) }
                                        )
                                    }
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 10.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                    )

                    // Custom IPv4 Field
                    Text(
                        text = stringResource(R.string.dns_custom_label),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = customIpInput,
                            onValueChange = { customIpInput = it },
                            placeholder = { Text(stringResource(R.string.dns_custom_hint)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = { viewModel.saveCustomDnsIp(customIpInput) },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Check, contentDescription = stringResource(R.string.cd_save_ip))
                        }
                    }
                }
            }
        }

        // 1B. System Private DNS Auto-Switch (Optional WRITE_SECURE_SETTINGS)
        item {
            val badgeColor = when {
                !effectivePdnsSupported -> MaterialTheme.colorScheme.onSurfaceVariant
                !effectivePdnsPerm -> StatusWarningAmber
                !settings.autoPrivateDnsEnabled -> MaterialTheme.colorScheme.onSurfaceVariant
                isPdnsStrict -> StatusActiveGreen
                isPdnsModeOff -> StatusDangerRed
                else -> StatusWarningAmber
            }
            val badgeText = when {
                !effectivePdnsSupported -> stringResource(R.string.pdns_badge_unsupported)
                !effectivePdnsPerm -> stringResource(R.string.pdns_badge_adb_needed)
                !settings.autoPrivateDnsEnabled -> stringResource(R.string.pdns_badge_off)
                isPdnsStrict -> stringResource(R.string.pdns_badge_strict)
                isPdnsModeOff -> stringResource(R.string.pdns_badge_fallback_off)
                else -> stringResource(R.string.pdns_badge_fallback_auto)
            }
            val modeReadable = when (effectivePdnsMode) {
                PrivateDnsManager.MODE_HOSTNAME -> stringResource(R.string.pdns_mode_hostname)
                PrivateDnsManager.MODE_OFF -> stringResource(R.string.pdns_mode_off)
                else -> stringResource(R.string.pdns_mode_opportunistic)
            }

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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = badgeColor
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = stringResource(R.string.settings_pdns_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = stringResource(R.string.settings_pdns_sub),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(badgeColor.copy(alpha = 0.16f))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = badgeColor
                            )
                        }
                    }

                    if (effectivePdnsSupported) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.pdns_live_status_fmt,
                                    modeReadable,
                                    effectivePdnsHost.ifBlank { "-" }
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (settings.hasSavedOriginalPrivateDns) {
                                val origDisplay = if (settings.originalPrivateDnsMode == PrivateDnsManager.MODE_HOSTNAME &&
                                    settings.originalPrivateDnsSpecifier.isNotBlank()
                                ) {
                                    settings.originalPrivateDnsSpecifier
                                } else {
                                    settings.originalPrivateDnsMode.ifBlank { PrivateDnsManager.MODE_OPPORTUNISTIC }
                                }
                                Text(
                                    text = stringResource(R.string.pdns_backup_saved_fmt, origDisplay),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (isPdnsDowngraded) {
                        val warnColor = if (isPdnsModeOff) StatusDangerRed else StatusWarningAmber
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(warnColor.copy(alpha = 0.14f))
                                .padding(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = warnColor,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(
                                        if (isPdnsModeOff) R.string.pdns_warn_off_title
                                        else R.string.pdns_warn_opportunistic_title
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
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
                    }

                    // One-time Grant Helper (Shizuku 1-Tap or ADB Copy)
                    if (effectivePdnsSupported && !effectivePdnsPerm) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(StatusWarningAmber.copy(alpha = 0.12f))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.pdns_adb_guide),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = viewModel.getPrivateDnsAdbCommand(),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (shizukuStatus.isReady) {
                                Button(
                                    onClick = { viewModel.autoGrantPermissionsViaShizuku() },
                                    enabled = !isShizukuBusy,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    if (isShizukuBusy) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.btn_shizuku_auto_grant))
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = { viewModel.copyPrivateDnsAdbCommand() },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.btn_copy_adb_cmd))
                                }
                                OutlinedButton(
                                    onClick = { viewModel.refreshPermissions() },
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(stringResource(R.string.btn_check))
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    SettingSwitchRow(
                        title = stringResource(R.string.switch_auto_pdns_title),
                        subtitle = stringResource(R.string.switch_auto_pdns_sub),
                        checked = settings.autoPrivateDnsEnabled && effectivePdnsPerm,
                        onCheckedChange = { viewModel.setAutoPrivateDnsEnabled(it) }
                    )

                    SettingSwitchRow(
                        title = stringResource(R.string.switch_wifi_dot_fallback_title),
                        subtitle = stringResource(R.string.switch_wifi_dot_fallback_sub),
                        checked = settings.wifiDotFallbackEnabled,
                        onCheckedChange = { viewModel.setWifiDotFallbackEnabled(it) }
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.slider_pdns_cooldown),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = stringResource(R.string.unit_seconds_fmt, settings.privateDnsCooldownSec),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = settings.privateDnsCooldownSec.coerceIn(60, 600).toFloat(),
                        onValueChange = {
                            val stepped = ((it / 30f).roundToInt() * 30).coerceIn(60, 600)
                            viewModel.setPrivateDnsCooldownSec(stepped)
                        },
                        valueRange = 60f..600f,
                        steps = 17
                    )

                    Text(
                        text = stringResource(R.string.pdns_custom_host_label),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = customDotHostInput,
                            onValueChange = { customDotHostInput = it },
                            placeholder = { Text(stringResource(R.string.pdns_custom_host_hint)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = { viewModel.saveCustomDotHostname(customDotHostInput) },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Check, contentDescription = stringResource(R.string.cd_save_dot_host))
                        }
                    }

                    if (effectivePdnsSupported && effectivePdnsPerm) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { viewModel.syncPrivateDnsNow() },
                                enabled = !isSyncingPrivateDns,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                if (isSyncingPrivateDns) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.btn_pdns_sync_now))
                            }
                            OutlinedButton(
                                onClick = { viewModel.restoreOriginalPrivateDns() },
                                enabled = !isSyncingPrivateDns,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.btn_pdns_restore))
                            }
                        }
                    }
                }
            }
        }

        // 1C. Extended System Controls via WRITE_SECURE_SETTINGS (Persistent 24/7 after reboot)
        item {
            val wssGranted = systemTweaksState.permissionGranted || permissionState.writeSecureSettingsGranted
            val badgeColor = if (wssGranted) StatusActiveGreen else StatusWarningAmber
            val onTxt = stringResource(R.string.wss_val_on)
            val offTxt = stringResource(R.string.wss_val_off)
            val unkTxt = stringResource(R.string.wss_val_unknown)
            fun intToLabel(v: Int): String = when (v) {
                1 -> onTxt
                0 -> offTxt
                else -> unkTxt
            }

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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SettingsSuggest,
                                contentDescription = null,
                                tint = badgeColor
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = stringResource(R.string.settings_wss_tweaks_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = stringResource(R.string.settings_wss_tweaks_sub),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(badgeColor.copy(alpha = 0.16f))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    if (wssGranted) R.string.wss_badge_active else R.string.wss_badge_locked
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = badgeColor
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            .padding(10.dp)
                    ) {
                        Text(
                            text = stringResource(
                                R.string.wss_live_status_fmt,
                                intToLabel(systemTweaksState.mobileDataAlwaysOn),
                                intToLabel(systemTweaksState.wifiScanAlwaysEnabled),
                                intToLabel(systemTweaksState.lowPowerMode)
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    SettingSwitchRow(
                        title = stringResource(R.string.switch_wss_mobile_always_title),
                        subtitle = stringResource(R.string.switch_wss_mobile_always_sub),
                        checked = settings.wssManageMobileDataAlwaysOn && wssGranted,
                        onCheckedChange = { viewModel.setWssManageMobileDataAlwaysOn(it) }
                    )

                    SettingSwitchRow(
                        title = stringResource(R.string.switch_wss_wifi_scan_title),
                        subtitle = stringResource(R.string.switch_wss_wifi_scan_sub),
                        checked = settings.wssManageWifiScanAlways && wssGranted,
                        onCheckedChange = { viewModel.setWssManageWifiScanAlways(it) }
                    )

                    SettingSwitchRow(
                        title = stringResource(R.string.switch_wss_thermal_saver_title),
                        subtitle = stringResource(R.string.switch_wss_thermal_saver_sub),
                        checked = settings.wssThermalBatterySaverEnabled && wssGranted,
                        onCheckedChange = { viewModel.setWssThermalBatterySaverEnabled(it) }
                    )

                    if (wssGranted && (settings.hasSavedOrigMobileAlwaysOn ||
                            settings.hasSavedOrigWifiScanAlways ||
                            settings.appAppliedLowPower ||
                            settings.wssManageMobileDataAlwaysOn ||
                            settings.wssManageWifiScanAlways ||
                            settings.wssThermalBatterySaverEnabled)
                    ) {
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { viewModel.restoreAllSystemTweaks() },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.btn_wss_restore_all))
                        }
                    }
                }
            }
        }

        // 1D. Thermal, Battery, Protocol & AI Guardrails
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.settings_guard_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    SettingSwitchRow(
                        title = stringResource(R.string.switch_ai_adaptive_title),
                        subtitle = stringResource(R.string.switch_ai_adaptive_sub),
                        checked = settings.aiAdaptiveEnabled,
                        onCheckedChange = { viewModel.setAiAdaptiveEnabled(it) }
                    )

                    SettingSwitchRow(
                        title = stringResource(R.string.switch_auto_boot_title),
                        subtitle = stringResource(R.string.switch_auto_boot_sub),
                        checked = settings.autoStartOnBoot,
                        onCheckedChange = { viewModel.setAutoStartOnBoot(it) }
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 10.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                    )

                    Text(
                        text = stringResource(R.string.label_ping_protocol),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PingProtocol.entries.forEach { proto ->
                            FilterChip(
                                selected = settings.pingProtocol == proto,
                                onClick = { viewModel.setPingProtocol(proto) },
                                label = {
                                    Text(
                                        text = stringResource(proto.shortLabelRes),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(stringResource(R.string.slider_max_temp), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = String.format(Locale.US, "%.1f°C", settings.maxTempCelsius),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = settings.maxTempCelsius,
                        onValueChange = { viewModel.setMaxTempCelsius((it * 2f).roundToInt() / 2f) },
                        valueRange = 36.0f..44.0f,
                        steps = 15
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(stringResource(R.string.slider_min_battery), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "${settings.minBatteryPercent}%",
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = settings.minBatteryPercent.toFloat(),
                        onValueChange = { viewModel.setMinBatteryPercent(it.roundToInt()) },
                        valueRange = 10f..40f,
                        steps = 5
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(stringResource(R.string.slider_peak_interval), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = stringResource(R.string.unit_seconds_fmt, settings.peakIntervalSec),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = settings.peakIntervalSec.toFloat(),
                        onValueChange = {
                            viewModel.setIntervals(
                                peakSec = it.roundToInt(),
                                normalSec = settings.normalIntervalSec,
                                wifiSec = settings.wifiRelaxedIntervalSec
                            )
                        },
                        valueRange = 12f..40f
                    )
                }
            }
        }

        // ============================================================
        // SECTION 2: SYSTEM & PERMISSIONS (Shizuku + Android Permissions)
        // ============================================================
        item {
            SettingsSectionHeader(title = stringResource(R.string.settings_sec_system))
        }

        // 2A. Shizuku Integration Card (UID 2000 Shell Features & 1-Tap Auto-Grant)
        item {
            val shizukuColor = when {
                shizukuStatus.isReady -> StatusActiveGreen
                shizukuStatus.binderAlive -> StatusWarningAmber
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            val shizukuBadgeText = when {
                shizukuStatus.isReady -> stringResource(R.string.shizuku_badge_ready)
                shizukuStatus.binderAlive && shizukuStatus.preV11 -> stringResource(R.string.shizuku_badge_outdated)
                shizukuStatus.binderAlive -> stringResource(R.string.shizuku_badge_perm_needed)
                else -> stringResource(R.string.shizuku_badge_offline)
            }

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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Terminal,
                                contentDescription = null,
                                tint = shizukuColor
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = stringResource(R.string.settings_shizuku_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = stringResource(R.string.settings_shizuku_sub),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(shizukuColor.copy(alpha = 0.16f))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = shizukuBadgeText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = shizukuColor
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    if (shizukuStatus.isReady) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(StatusActiveGreen.copy(alpha = 0.12f))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.shizuku_status_ready_fmt,
                                    shizukuStatus.version,
                                    shizukuStatus.uid,
                                    stringResource(
                                        if (shizukuStatus.serviceBound) R.string.shizuku_svc_bound
                                        else R.string.shizuku_svc_standby
                                    )
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { viewModel.autoGrantPermissionsViaShizuku() },
                                    enabled = !isShizukuBusy,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    if (isShizukuBusy) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Rounded.AdminPanelSettings, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.btn_shizuku_auto_grant),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                OutlinedButton(
                                    onClick = { viewModel.refreshPermissions() },
                                    enabled = !isShizukuBusy,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.btn_check), modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    if (shizukuStatus.binderAlive && !shizukuStatus.preV11) {
                                        R.string.shizuku_perm_guide
                                    } else {
                                        R.string.shizuku_offline_guide
                                    }
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (shizukuStatus.binderAlive && !shizukuStatus.preV11) {
                                    Button(
                                        onClick = { viewModel.requestShizukuPermission() },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text(stringResource(R.string.btn_shizuku_request_perm))
                                    }
                                }
                                OutlinedButton(
                                    onClick = { viewModel.refreshPermissions() },
                                    modifier = if (!shizukuStatus.binderAlive || shizukuStatus.preV11) Modifier.fillMaxWidth() else Modifier,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(stringResource(R.string.btn_check))
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    SettingSwitchRow(
                        title = stringResource(R.string.switch_shizuku_radio_title),
                        subtitle = stringResource(R.string.switch_shizuku_radio_sub),
                        checked = settings.shizukuZombieRecoveryEnabled && shizukuStatus.isReady,
                        onCheckedChange = { viewModel.setShizukuZombieRecoveryEnabled(it) }
                    )

                    if (settings.shizukuZombieRecoveryEnabled && shizukuStatus.isReady) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.slider_shizuku_recovery_cooldown),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = stringResource(R.string.unit_seconds_fmt, settings.shizukuRecoveryCooldownSec),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = settings.shizukuRecoveryCooldownSec.coerceIn(120, 600).toFloat(),
                            onValueChange = {
                                val stepped = ((it / 60f).roundToInt() * 60).coerceIn(120, 600)
                                viewModel.setShizukuRecoveryCooldownSec(stepped)
                            },
                            valueRange = 120f..600f,
                            steps = 7
                        )
                    }

                    SettingSwitchRow(
                        title = stringResource(R.string.switch_shizuku_silent_update_title),
                        subtitle = stringResource(R.string.switch_shizuku_silent_update_sub),
                        checked = settings.shizukuSilentInstallEnabled && shizukuStatus.isReady,
                        onCheckedChange = { viewModel.setShizukuSilentInstallEnabled(it) }
                    )

                    SettingSwitchRow(
                        title = stringResource(R.string.switch_shizuku_telemetry_title),
                        subtitle = stringResource(R.string.switch_shizuku_telemetry_sub),
                        checked = settings.shizukuSignalTelemetryEnabled && shizukuStatus.isReady,
                        onCheckedChange = { viewModel.setShizukuSignalTelemetryEnabled(it) }
                    )

                    SettingSwitchRow(
                        title = stringResource(R.string.switch_shizuku_datasaver_title),
                        subtitle = stringResource(R.string.switch_shizuku_datasaver_sub),
                        checked = settings.shizukuDataSaverOnSleepEnabled && shizukuStatus.isReady,
                        onCheckedChange = { viewModel.setShizukuDataSaverOnSleepEnabled(it) }
                    )

                    if (shizukuStatus.isReady) {
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = { viewModel.testRadioRecoveryNow() },
                            enabled = !isShizukuBusy,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.btn_shizuku_test_radio))
                        }
                    }
                }
            }
        }

        // 2B. Background & System Permissions Card
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = if (permissionState.allGranted) StatusActiveGreen else StatusWarningAmber
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.settings_perm_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = stringResource(
                                    if (permissionState.allGranted) {
                                        R.string.settings_perm_all_ok
                                    } else {
                                        R.string.settings_perm_needed
                                    }
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (permissionState.allGranted) StatusActiveGreen else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    PermissionStatusRow(
                        title = stringResource(R.string.perm_notif_title),
                        subtitle = stringResource(
                            if (permissionState.notificationsGranted) {
                                R.string.perm_notif_granted_sub
                            } else {
                                R.string.perm_notif_denied_sub
                            }
                        ),
                        granted = permissionState.notificationsGranted,
                        actionLabel = stringResource(
                            if (permissionState.notificationsGranted) R.string.btn_settings else R.string.btn_allow
                        ),
                        onAction = {
                            if (!permissionState.notificationsGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                runCatching { context.startActivity(viewModel.createNotificationSettingsIntent()) }
                            }
                        }
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                    )

                    PermissionStatusRow(
                        title = stringResource(R.string.perm_battery_title),
                        subtitle = stringResource(
                            if (permissionState.batteryUnrestricted) {
                                R.string.perm_battery_granted_sub
                            } else {
                                R.string.perm_battery_denied_sub
                            }
                        ),
                        granted = permissionState.batteryUnrestricted,
                        actionLabel = stringResource(
                            if (permissionState.batteryUnrestricted) R.string.btn_check else R.string.btn_allow
                        ),
                        onAction = {
                            runCatching { context.startActivity(viewModel.createBatteryOptimizationIntent()) }
                        }
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                    )

                    PermissionStatusRow(
                        title = stringResource(R.string.perm_install_title),
                        subtitle = stringResource(
                            if (permissionState.installPackagesGranted) {
                                R.string.perm_install_granted_sub
                            } else {
                                R.string.perm_install_denied_sub
                            }
                        ),
                        granted = permissionState.installPackagesGranted,
                        actionLabel = stringResource(
                            if (permissionState.installPackagesGranted) R.string.btn_check else R.string.btn_allow
                        ),
                        onAction = {
                            runCatching { context.startActivity(viewModel.getUnknownSourcesSettingsIntent()) }
                        }
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                    )

                    PermissionStatusRow(
                        title = stringResource(R.string.perm_secure_settings_title),
                        subtitle = stringResource(
                            when {
                                !permissionState.privateDnsSupported -> R.string.perm_secure_settings_unsupported_sub
                                permissionState.writeSecureSettingsGranted -> R.string.perm_secure_settings_granted_sub
                                else -> R.string.perm_secure_settings_denied_sub
                            }
                        ),
                        granted = permissionState.writeSecureSettingsGranted,
                        actionLabel = stringResource(
                            when {
                                permissionState.writeSecureSettingsGranted -> R.string.btn_check
                                shizukuStatus.isReady -> R.string.btn_shizuku_grant_short
                                else -> R.string.btn_copy_adb_short
                            }
                        ),
                        onAction = {
                            when {
                                permissionState.writeSecureSettingsGranted -> viewModel.refreshPermissions()
                                shizukuStatus.isReady -> viewModel.autoGrantPermissionsViaShizuku()
                                else -> viewModel.copyPrivateDnsAdbCommand()
                            }
                        }
                    )

                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            runCatching { context.startActivity(viewModel.createAppInfoSettingsIntent()) }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.btn_open_app_info))
                    }
                }
            }
        }

        // ============================================================
        // SECTION 3: APPEARANCE & LANGUAGE (Compact combined card)
        // ============================================================
        item {
            SettingsSectionHeader(title = stringResource(R.string.settings_sec_appearance))
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.settings_theme_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppThemeMode.entries.forEach { mode ->
                            val icon = when (mode) {
                                AppThemeMode.SYSTEM -> Icons.Rounded.PhoneAndroid
                                AppThemeMode.DARK -> Icons.Rounded.DarkMode
                                AppThemeMode.LIGHT -> Icons.Rounded.LightMode
                            }
                            FilterChip(
                                selected = settings.themeMode == mode,
                                onClick = { viewModel.setThemeMode(mode) },
                                leadingIcon = {
                                    Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = {
                                    Text(
                                        text = stringResource(mode.labelRes),
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Language,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.settings_language_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = stringResource(R.string.settings_language_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = settings.appLanguage == lang,
                                onClick = { viewModel.setAppLanguage(lang) },
                                leadingIcon = if (settings.appLanguage == lang) {
                                    {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                } else null,
                                label = {
                                    Text(
                                        text = stringResource(lang.labelRes),
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // ============================================================
        // SECTION 4: MAINTENANCE & ABOUT
        // ============================================================
        item {
            SettingsSectionHeader(title = stringResource(R.string.settings_sec_maintenance))
        }

        // 4A. Manual App Updates (GitHub + Shizuku Silent / PackageInstaller.Session)
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.settings_update_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = stringResource(
                                    R.string.settings_current_version,
                                    BuildConfig.VERSION_NAME,
                                    BuildConfig.VERSION_CODE
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    when (val dl = downloadState) {
                        is UpdateDownloadState.Downloading -> {
                            Text(
                                text = stringResource(R.string.update_downloading_fmt, dl.versionName, dl.percent),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { dl.percent / 100f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(6.dp))
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "${formatBytesReadable(dl.downloadedBytes)} / ${if (dl.totalBytes > 0) formatBytesReadable(dl.totalBytes) else "..."}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        is UpdateDownloadState.Verifying -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.update_verifying_fmt, dl.versionName),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }

                        is UpdateDownloadState.ReadyToInstall -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = StatusActiveGreen,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(
                                        R.string.update_ready_fmt,
                                        dl.versionName,
                                        formatBytesReadable(dl.verifiedSizeBytes)
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusActiveGreen,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = {
                                    viewModel.installVerifiedApk(
                                        apkFile = dl.apkFile,
                                        versionName = dl.versionName,
                                        verifiedSizeBytes = dl.verifiedSizeBytes
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.btn_install_update_now))
                            }
                        }

                        is UpdateDownloadState.Installing -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.update_installing_fmt, dl.versionName),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.update_installing_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = {
                                    viewModel.reopenInstallerFromStuckState(
                                        apkFile = dl.apkFile,
                                        versionName = dl.versionName,
                                        verifiedSizeBytes = dl.verifiedSizeBytes
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(stringResource(R.string.btn_retry_installer))
                            }
                        }

                        is UpdateDownloadState.Failed -> {
                            Text(
                                text = dl.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusDangerRed
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = {
                                    viewModel.clearDownloadState()
                                    viewModel.checkForAppUpdate()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.btn_retry_check))
                            }
                        }

                        UpdateDownloadState.Idle -> {
                            when (val check = updateCheckState) {
                                UpdateCheckUiState.Idle -> {
                                    Button(
                                        onClick = { viewModel.checkForAppUpdate() },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text(stringResource(R.string.btn_check_update_now))
                                    }
                                }

                                UpdateCheckUiState.Checking -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text(stringResource(R.string.update_checking))
                                    }
                                }

                                is UpdateCheckUiState.UpToDate -> {
                                    Text(
                                        text = stringResource(R.string.update_uptodate_fmt, check.versionName),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StatusActiveGreen
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = { viewModel.checkForAppUpdate() },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text(stringResource(R.string.btn_recheck))
                                    }
                                }

                                is UpdateCheckUiState.UpdateAvailable -> {
                                    val info = check.info
                                    val sizeLabel = if (info.expectedSizeBytes > 0) {
                                        formatBytesReadable(info.expectedSizeBytes)
                                    } else {
                                        stringResource(R.string.update_official_size)
                                    }
                                    Text(
                                        text = stringResource(R.string.update_available_fmt, info.versionName, sizeLabel),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    if (info.updatedAt.isNotBlank()) {
                                        Text(
                                            text = stringResource(R.string.update_release_date, info.updatedAt),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = info.releaseNotes,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Button(
                                        onClick = { viewModel.startUpdateDownload(info) },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.btn_download_install, info.versionName))
                                    }
                                }

                                is UpdateCheckUiState.Error -> {
                                    Text(
                                        text = check.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StatusDangerRed
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = { viewModel.checkForAppUpdate() },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text(stringResource(R.string.btn_try_again))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4B. Error Log Registry (Diagnostics & Crash Catcher)
        item {
            val hasCrash = errorLogs.any { it.category == ErrorCategory.CRASH }
            val badgeColor = when {
                errorLogs.isEmpty() -> StatusActiveGreen
                hasCrash -> StatusDangerRed
                else -> StatusWarningAmber
            }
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BugReport,
                                contentDescription = null,
                                tint = badgeColor
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = stringResource(R.string.settings_error_log_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = stringResource(R.string.settings_error_log_sub),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(badgeColor.copy(alpha = 0.16f))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.badge_errors_count, errorLogs.size),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = badgeColor
                            )
                        }
                    }

                    val latestError = errorLogs.firstOrNull()
                    if (latestError != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = stringResource(
                                R.string.label_latest_error,
                                ErrorLogManager.formatTimestamp(latestError.timestamp),
                                stringResource(latestError.category.labelRes),
                                latestError.message
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { showErrorLogDialog = true },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(stringResource(R.string.btn_view_logs, errorLogs.size))
                        }
                        OutlinedButton(
                            onClick = { viewModel.copyErrorLogsToClipboard() },
                            enabled = errorLogs.isNotEmpty(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                Icons.Rounded.ContentCopy,
                                contentDescription = stringResource(R.string.btn_copy),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.btn_copy))
                        }
                    }
                }
            }
        }

        // 4C. App Info & Developer Credits
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "${stringResource(R.string.app_name)} v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.about_tagline),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = stringResource(R.string.about_developer, BuildConfig.GITHUB_REPO),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showErrorLogDialog) {
        ErrorLogViewerDialog(
            logs = errorLogs,
            onCopyAll = { viewModel.copyErrorLogsToClipboard() },
            onClearAll = { viewModel.clearErrorLogs() },
            onDismiss = { showErrorLogDialog = false }
        )
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
    )
}

@Composable
private fun ErrorLogViewerDialog(
    logs: List<ErrorLogEntry>,
    onCopyAll: () -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.dialog_error_log_title, logs.size))
            }
        },
        text = {
            if (logs.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = StatusActiveGreen,
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.error_log_clean),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(logs, key = { it.id }) { entry ->
                        ErrorLogItemCard(entry = entry)
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (logs.isNotEmpty()) {
                    TextButton(onClick = onClearAll) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = StatusDangerRed,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.btn_delete), color = StatusDangerRed)
                    }
                    FilledTonalButton(onClick = onCopyAll) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.btn_copy_all))
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.btn_close))
                }
            }
        }
    )
}

@Composable
private fun ErrorLogItemCard(entry: ErrorLogEntry) {
    var expanded by remember(entry.id) { mutableStateOf(false) }
    val catColor = errorCategoryColor(entry.category)
    val catLabel = stringResource(entry.category.labelRes)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .clickable(enabled = entry.details.isNotBlank()) { expanded = !expanded }
            .padding(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(catColor.copy(alpha = 0.18f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = if (entry.occurrences > 1) "$catLabel x${entry.occurrences}" else catLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = catColor
                )
            }
            Text(
                text = ErrorLogManager.formatTimestamp(entry.timestamp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = entry.source,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = entry.message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )

        if (entry.details.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (expanded) entry.details else stringResource(R.string.error_log_tap_details),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = if (expanded) FontFamily.Monospace else FontFamily.Default
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun errorCategoryColor(category: ErrorCategory): Color {
    return when (category) {
        ErrorCategory.CRASH -> StatusDangerRed
        ErrorCategory.NETWORK -> StatusWarningAmber
        ErrorCategory.UPDATE -> StatusPeakCyan
        ErrorCategory.SERVICE -> StatusSleepIndigo
        ErrorCategory.JSON -> StatusWarningAmber
        ErrorCategory.SYSTEM -> Color(0xFF90A4AE)
    }
}

@Composable
private fun PermissionStatusRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
            contentDescription = null,
            tint = if (granted) StatusActiveGreen else StatusWarningAmber,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        TextButton(onClick = onAction) {
            Text(actionLabel)
        }
    }
}

@Composable
private fun DnsOptionRow(
    title: String,
    subtitle: String,
    latencyBadge: String?,
    isTimeout: Boolean,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(modifier = Modifier.width(4.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (latencyBadge != null) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = latencyBadge,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (isTimeout) StatusDangerRed else StatusPeakCyan
            )
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
