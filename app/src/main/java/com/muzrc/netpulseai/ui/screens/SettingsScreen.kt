package com.muzrc.netpulseai.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Palette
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
import com.muzrc.netpulseai.ui.components.CompactStepperRow
import com.muzrc.netpulseai.ui.components.GradientActionButton
import com.muzrc.netpulseai.ui.components.InfoHelpIconButton
import com.muzrc.netpulseai.ui.components.MinimalSwitchRow
import com.muzrc.netpulseai.ui.components.SegmentedPillRow
import com.muzrc.netpulseai.ui.components.StatusPillBadge
import com.muzrc.netpulseai.ui.components.TonalDarkCard
import com.muzrc.netpulseai.ui.components.formatBytesReadable
import com.muzrc.netpulseai.ui.theme.SemanticSuccessGreen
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

    val closeLabel = stringResource(R.string.btn_close)

    var customIpInput by remember(settings.customDnsIp) { mutableStateOf(settings.customDnsIp) }
    var customDotHostInput by remember(settings.customDotHostname) { mutableStateOf(settings.customDotHostname) }

    // Progressive disclosure fold states (uniformly collapsed for configured system/network cards)
    var expandDnsCard by rememberSaveable { mutableStateOf(false) }
    var expandDnsList by rememberSaveable { mutableStateOf(false) }
    var expandPrivateDnsOptions by rememberSaveable { mutableStateOf(false) }
    var expandWssCard by rememberSaveable { mutableStateOf(false) }
    var expandShizukuFeatures by rememberSaveable { mutableStateOf(false) }
    var expandPermissionsCard by rememberSaveable { mutableStateOf(!permissionState.allGranted) }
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

    val shizukuGrantsPending = !permissionState.writeSecureSettingsGranted || !permissionState.batteryUnrestricted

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
        // SECTION 1: ENGINE & NETWORK (Daily Controls First, Calm Flow)
        // ============================================================
        item {
            SettingsSectionHeader(title = stringResource(R.string.settings_sec_engine))
        }

        // 1A. Thermal, Battery & AI Guard (Primary Open Control Card)
        item {
            TonalDarkCard(
                accentColor = MaterialTheme.colorScheme.primary,
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SettingsLeadingIcon(
                        icon = Icons.Rounded.Tune,
                        accentColor = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.settings_guard_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    InfoHelpIconButton(
                        title = stringResource(R.string.help_guard_title),
                        description = stringResource(R.string.help_guard_desc),
                        closeLabel = closeLabel
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                MinimalSwitchRow(
                    title = stringResource(R.string.switch_ai_adaptive_title),
                    checked = settings.aiAdaptiveEnabled,
                    onCheckedChange = { viewModel.setAiAdaptiveEnabled(it) }
                )

                MinimalSwitchRow(
                    title = stringResource(R.string.switch_auto_boot_title),
                    checked = settings.autoStartOnBoot,
                    onCheckedChange = { viewModel.setAutoStartOnBoot(it) }
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 8.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.label_ping_protocol),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    InfoHelpIconButton(
                        title = stringResource(R.string.help_protocol_title),
                        description = stringResource(R.string.help_protocol_desc),
                        closeLabel = closeLabel
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                val protocols = PingProtocol.entries
                val protoLabels = protocols.map { stringResource(it.shortLabelRes) }
                val selectedProtoIdx = protocols.indexOf(settings.pingProtocol).coerceAtLeast(0)
                SegmentedPillRow(
                    options = protoLabels,
                    selectedIndex = selectedProtoIdx,
                    onSelect = { idx -> viewModel.setPingProtocol(protocols[idx]) }
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 8.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                )

                val currentTemp = ((settings.maxTempCelsius * 2f).roundToInt() / 2f).coerceIn(36.0f, 44.0f)
                CompactStepperRow(
                    label = stringResource(R.string.stepper_max_temp),
                    valueText = String.format(Locale.US, "%.1f°C", currentTemp),
                    canDecrement = currentTemp > 36.0f,
                    canIncrement = currentTemp < 44.0f,
                    onDecrement = { viewModel.setMaxTempCelsius((currentTemp - 0.5f).coerceAtLeast(36.0f)) },
                    onIncrement = { viewModel.setMaxTempCelsius((currentTemp + 0.5f).coerceAtMost(44.0f)) }
                )

                val currentMinBatt = settings.minBatteryPercent.coerceIn(10, 40)
                CompactStepperRow(
                    label = stringResource(R.string.stepper_min_battery),
                    valueText = "$currentMinBatt%",
                    canDecrement = currentMinBatt > 10,
                    canIncrement = currentMinBatt < 40,
                    onDecrement = { viewModel.setMinBatteryPercent((currentMinBatt - 5).coerceAtLeast(10)) },
                    onIncrement = { viewModel.setMinBatteryPercent((currentMinBatt + 5).coerceAtMost(40)) }
                )

                val currentPeak = settings.peakIntervalSec.coerceIn(12, 40)
                CompactStepperRow(
                    label = stringResource(R.string.stepper_peak_interval),
                    valueText = stringResource(R.string.unit_seconds_fmt, currentPeak),
                    canDecrement = currentPeak > 12,
                    canIncrement = currentPeak < 40,
                    onDecrement = {
                        viewModel.setIntervals(
                            peakSec = (currentPeak - 2).coerceAtLeast(12),
                            normalSec = settings.normalIntervalSec,
                            wifiSec = settings.wifiRelaxedIntervalSec
                        )
                    },
                    onIncrement = {
                        viewModel.setIntervals(
                            peakSec = (currentPeak + 2).coerceAtMost(40),
                            normalSec = settings.normalIntervalSec,
                            wifiSec = settings.wifiRelaxedIntervalSec
                        )
                    }
                )
            }
        }

        // 1B. Target DNS Server (Compact Collapsible Card)
        item {
            val activeDnsName = DnsPresets.displayNameFor(context, settings.selectedDnsId, settings.customDnsIp)
            TonalDarkCard(
                accentColor = MaterialTheme.colorScheme.primary,
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { expandDnsCard = !expandDnsCard }
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        SettingsLeadingIcon(
                            icon = Icons.Rounded.Dns,
                            accentColor = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = stringResource(R.string.settings_dns_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                InfoHelpIconButton(
                                    title = stringResource(R.string.help_dns_title),
                                    description = stringResource(R.string.help_dns_desc),
                                    closeLabel = closeLabel
                                )
                            }
                            Text(
                                text = stringResource(R.string.settings_dns_active, activeDnsName),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = if (expandDnsCard) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AnimatedVisibility(
                    visible = expandDnsCard,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(modifier = Modifier.padding(top = 12.dp)) {
                        GradientActionButton(
                            text = stringResource(
                                if (isBenchmarking) R.string.btn_testing_dns else R.string.btn_test_dns_short
                            ),
                            icon = Icons.Rounded.Speed,
                            loading = isBenchmarking,
                            enabled = !isBenchmarking,
                            onClick = {
                                expandDnsList = true
                                viewModel.runDnsBenchmark()
                            },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height(10.dp))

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
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { expandDnsList = !expandDnsList }
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(
                                    if (expandDnsList) R.string.dns_hide_list else R.string.dns_show_list
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = if (expandDnsList) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }

                        AnimatedVisibility(
                            visible = expandDnsList,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            Column(modifier = Modifier.padding(top = 4.dp)) {
                                if (benchmarkResults.isNotEmpty()) {
                                    Text(
                                        text = stringResource(R.string.dns_sorted_fastest),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = StatusActiveGreen,
                                        modifier = Modifier.padding(vertical = 4.dp)
                                    )
                                    benchmarkResults.map { it.preset }.forEach { preset ->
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
                        }

                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 10.dp),
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                        )

                        Text(
                            text = stringResource(R.string.dns_custom_label),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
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
        }

        // 1C. System Private DNS (DoT) — Inline Master Toggle + Compact Bar, Tap to Expand Options
        item {
            val pdnsActive = settings.autoPrivateDnsEnabled && effectivePdnsPerm
            val badgeColor = when {
                !effectivePdnsSupported -> MaterialTheme.colorScheme.onSurfaceVariant
                !effectivePdnsPerm -> StatusWarningAmber
                !pdnsActive -> MaterialTheme.colorScheme.onSurfaceVariant
                isPdnsStrict -> StatusActiveGreen
                isPdnsModeOff -> StatusDangerRed
                else -> StatusWarningAmber
            }
            val badgeText = when {
                !effectivePdnsSupported -> stringResource(R.string.pdns_badge_unsupported)
                !effectivePdnsPerm -> stringResource(R.string.pdns_badge_adb_needed)
                !pdnsActive -> stringResource(R.string.pdns_badge_off)
                isPdnsStrict -> stringResource(R.string.pdns_badge_strict)
                isPdnsModeOff -> stringResource(R.string.pdns_badge_fallback_off)
                else -> stringResource(R.string.pdns_badge_fallback_auto)
            }
            val modeReadable = when (effectivePdnsMode) {
                PrivateDnsManager.MODE_HOSTNAME -> stringResource(R.string.pdns_mode_hostname)
                PrivateDnsManager.MODE_OFF -> stringResource(R.string.pdns_mode_off)
                else -> stringResource(R.string.pdns_mode_opportunistic)
            }

            TonalDarkCard(
                accentColor = if (pdnsActive || !effectivePdnsPerm) badgeColor else null,
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = pdnsActive) { expandPrivateDnsOptions = !expandPrivateDnsOptions }
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        SettingsLeadingIcon(
                            icon = Icons.Rounded.Lock,
                            accentColor = badgeColor
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = stringResource(R.string.settings_pdns_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                InfoHelpIconButton(
                                    title = stringResource(R.string.help_pdns_title),
                                    description = stringResource(R.string.help_pdns_desc),
                                    closeLabel = closeLabel
                                )
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                            StatusPillBadge(
                                text = if (isPdnsStrict && pdnsActive) effectivePdnsHost else badgeText,
                                accentColor = badgeColor,
                                pulsing = pdnsActive && isPdnsStrict
                            )
                        }
                    }
                    if (effectivePdnsSupported) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Switch(
                            checked = pdnsActive,
                            onCheckedChange = { enabled ->
                                viewModel.setAutoPrivateDnsEnabled(enabled)
                                if (!enabled) expandPrivateDnsOptions = false
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.Black,
                                checkedTrackColor = SemanticSuccessGreen,
                                checkedBorderColor = SemanticSuccessGreen,
                                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                                uncheckedBorderColor = MaterialTheme.colorScheme.outline
                            )
                        )
                        if (pdnsActive) {
                            Spacer(modifier = Modifier.width(2.dp))
                            Icon(
                                imageVector = if (expandPrivateDnsOptions) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Always show downgrade alert banner immediately if DoT dropped on Wi-Fi
                if (isPdnsDowngraded) {
                    val warnColor = if (isPdnsModeOff) StatusDangerRed else StatusWarningAmber
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(warnColor.copy(alpha = 0.14f))
                            .border(1.dp, warnColor.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = warnColor,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(
                                if (isPdnsModeOff) R.string.pdns_warn_off_title
                                else R.string.pdns_warn_opportunistic_title
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = warnColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Grant Helper when WSS permission is missing
                AnimatedVisibility(
                    visible = effectivePdnsSupported && !effectivePdnsPerm,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(
                        modifier = Modifier
                            .padding(top = 12.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(StatusWarningAmber.copy(alpha = 0.12f))
                            .border(1.dp, StatusWarningAmber.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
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
                            GradientActionButton(
                                text = stringResource(R.string.btn_shizuku_grant_1tap),
                                icon = Icons.Rounded.AdminPanelSettings,
                                loading = isShizukuBusy,
                                enabled = !isShizukuBusy,
                                onClick = { viewModel.autoGrantPermissionsViaShizuku() },
                                modifier = Modifier.fillMaxWidth()
                            )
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
                                Text(
                                    text = stringResource(R.string.btn_copy_adb_short),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = { viewModel.refreshPermissions() },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.btn_check),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                // Detailed DoT Controls (Expanded on tap when ON)
                AnimatedVisibility(
                    visible = pdnsActive && expandPrivateDnsOptions,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(modifier = Modifier.padding(top = 12.dp)) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.pdns_live_compact_fmt,
                                    modeReadable,
                                    effectivePdnsHost.ifBlank { "-" }
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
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
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        MinimalSwitchRow(
                            title = stringResource(R.string.switch_wifi_dot_fallback_short),
                            checked = settings.wifiDotFallbackEnabled,
                            onCheckedChange = { viewModel.setWifiDotFallbackEnabled(it) }
                        )

                        val pdnsCooldown = settings.privateDnsCooldownSec.coerceIn(60, 600)
                        CompactStepperRow(
                            label = stringResource(R.string.stepper_pdns_cooldown),
                            valueText = stringResource(R.string.unit_seconds_fmt, pdnsCooldown),
                            canDecrement = pdnsCooldown > 60,
                            canIncrement = pdnsCooldown < 600,
                            onDecrement = { viewModel.setPrivateDnsCooldownSec((pdnsCooldown - 30).coerceAtLeast(60)) },
                            onIncrement = { viewModel.setPrivateDnsCooldownSec((pdnsCooldown + 30).coerceAtMost(600)) }
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 8.dp),
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                        )

                        Text(
                            text = stringResource(R.string.pdns_custom_host_label),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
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

                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { viewModel.syncPrivateDnsNow() },
                                enabled = !isSyncingPrivateDns,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                if (isSyncingPrivateDns) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.btn_pdns_sync_short),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = { viewModel.restoreOriginalPrivateDns() },
                                enabled = !isSyncingPrivateDns,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.btn_pdns_restore_short),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // ============================================================
        // SECTION 2: SYSTEM & POWER TOOLS (Uniform Compact Folded Cards)
        // ============================================================
        item {
            SettingsSectionHeader(title = stringResource(R.string.settings_sec_system_tools))
        }

        // 2A. System Controls (WSS) — Compact Expandable Card (No Truncation)
        item {
            val wssGranted = systemTweaksState.permissionGranted || permissionState.writeSecureSettingsGranted
            val activeWssCount = if (wssGranted) {
                listOf(
                    settings.wssManageMobileDataAlwaysOn,
                    settings.wssManageWifiScanAlways,
                    settings.wssThermalBatterySaverEnabled
                ).count { it }
            } else 0
            val badgeColor = when {
                !wssGranted -> StatusWarningAmber
                activeWssCount > 0 -> StatusActiveGreen
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            val onTxt = stringResource(R.string.wss_val_on)
            val offTxt = stringResource(R.string.wss_val_off)
            val unkTxt = stringResource(R.string.wss_val_unknown)
            fun intToLabel(v: Int): String = when (v) {
                1 -> onTxt
                0 -> offTxt
                else -> unkTxt
            }

            TonalDarkCard(
                accentColor = if (wssGranted && activeWssCount > 0) StatusActiveGreen else if (!wssGranted) StatusWarningAmber else null,
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { expandWssCard = !expandWssCard }
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        SettingsLeadingIcon(
                            icon = Icons.Rounded.SettingsSuggest,
                            accentColor = badgeColor
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = stringResource(R.string.settings_wss_short_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                InfoHelpIconButton(
                                    title = stringResource(R.string.help_wss_title),
                                    description = stringResource(R.string.help_wss_desc),
                                    closeLabel = closeLabel
                                )
                            }
                            Text(
                                text = stringResource(
                                    R.string.wss_live_compact_fmt,
                                    intToLabel(systemTweaksState.mobileDataAlwaysOn),
                                    intToLabel(systemTweaksState.wifiScanAlwaysEnabled),
                                    intToLabel(systemTweaksState.lowPowerMode)
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    StatusPillBadge(
                        text = if (wssGranted) {
                            stringResource(R.string.wss_active_count_fmt, activeWssCount)
                        } else {
                            stringResource(R.string.wss_badge_locked)
                        },
                        accentColor = badgeColor
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = if (expandWssCard) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AnimatedVisibility(
                    visible = expandWssCard,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(modifier = Modifier.padding(top = 10.dp)) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        Spacer(modifier = Modifier.height(6.dp))

                        MinimalSwitchRow(
                            title = stringResource(R.string.switch_wss_mobile_always_title),
                            checked = settings.wssManageMobileDataAlwaysOn && wssGranted,
                            onCheckedChange = { viewModel.setWssManageMobileDataAlwaysOn(it) }
                        )
                        MinimalSwitchRow(
                            title = stringResource(R.string.switch_wss_wifi_scan_title),
                            checked = settings.wssManageWifiScanAlways && wssGranted,
                            onCheckedChange = { viewModel.setWssManageWifiScanAlways(it) }
                        )
                        MinimalSwitchRow(
                            title = stringResource(R.string.switch_wss_thermal_saver_title),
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
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.btn_restore_short),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2B. Shizuku Shell — Uniform Compact Folded Bar (1-Tap Grant Prominent Only When Needed)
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
            val activeShizukuCount = if (shizukuStatus.isReady) {
                listOf(
                    settings.shizukuZombieRecoveryEnabled,
                    settings.shizukuSilentInstallEnabled,
                    settings.shizukuSignalTelemetryEnabled,
                    settings.shizukuDataSaverOnSleepEnabled
                ).count { it }
            } else 0

            TonalDarkCard(
                accentColor = if (shizukuStatus.isReady || shizukuStatus.binderAlive) shizukuColor else null,
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { expandShizukuFeatures = !expandShizukuFeatures }
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        SettingsLeadingIcon(
                            icon = Icons.Rounded.Terminal,
                            accentColor = shizukuColor
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = stringResource(R.string.settings_shizuku_short_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                InfoHelpIconButton(
                                    title = stringResource(R.string.help_shizuku_title),
                                    description = stringResource(R.string.help_shizuku_desc),
                                    closeLabel = closeLabel
                                )
                            }
                            if (shizukuStatus.isReady) {
                                Text(
                                    text = stringResource(
                                        R.string.shizuku_status_compact_fmt,
                                        shizukuStatus.version,
                                        shizukuStatus.uid,
                                        stringResource(
                                            if (shizukuStatus.serviceBound) R.string.shizuku_svc_bound
                                            else R.string.shizuku_svc_standby
                                        )
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    StatusPillBadge(
                        text = if (shizukuStatus.isReady && !expandShizukuFeatures) {
                            stringResource(R.string.shizuku_active_count_fmt, activeShizukuCount)
                        } else {
                            shizukuBadgeText
                        },
                        accentColor = shizukuColor,
                        pulsing = shizukuStatus.isReady
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = if (expandShizukuFeatures) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Show prominent action bar outside ONLY when Shizuku permission or WSS/Battery grant is still needed
                if ((shizukuStatus.isReady && shizukuGrantsPending) || (!shizukuStatus.isReady && shizukuStatus.binderAlive && !shizukuStatus.preV11)) {
                    Spacer(modifier = Modifier.height(10.dp))
                    if (shizukuStatus.isReady) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GradientActionButton(
                                text = stringResource(R.string.btn_shizuku_grant_1tap),
                                icon = Icons.Rounded.AdminPanelSettings,
                                loading = isShizukuBusy,
                                enabled = !isShizukuBusy,
                                onClick = { viewModel.autoGrantPermissionsViaShizuku() },
                                modifier = Modifier.weight(1f)
                            )
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                                    .clickable(enabled = !isShizukuBusy) { viewModel.refreshPermissions() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = stringResource(R.string.btn_check),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    } else {
                        GradientActionButton(
                            text = stringResource(R.string.btn_shizuku_request_perm),
                            onClick = { viewModel.requestShizukuPermission() },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // Expandable Shell Features
                AnimatedVisibility(
                    visible = expandShizukuFeatures,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(modifier = Modifier.padding(top = 10.dp)) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        Spacer(modifier = Modifier.height(8.dp))

                        if (!shizukuStatus.isReady) {
                            Text(
                                text = stringResource(
                                    if (shizukuStatus.binderAlive && !shizukuStatus.preV11) {
                                        R.string.shizuku_perm_guide
                                    } else {
                                        R.string.shizuku_offline_guide
                                    }
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                            OutlinedButton(
                                onClick = { viewModel.refreshPermissions() },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.btn_check),
                                    maxLines = 1
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                        }

                        MinimalSwitchRow(
                            title = stringResource(R.string.switch_shizuku_radio_title),
                            checked = settings.shizukuZombieRecoveryEnabled && shizukuStatus.isReady,
                            onCheckedChange = { viewModel.setShizukuZombieRecoveryEnabled(it) }
                        )

                        AnimatedVisibility(
                            visible = settings.shizukuZombieRecoveryEnabled && shizukuStatus.isReady,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            val radioCooldown = settings.shizukuRecoveryCooldownSec.coerceIn(120, 600)
                            CompactStepperRow(
                                label = stringResource(R.string.stepper_radio_cooldown),
                                valueText = stringResource(R.string.unit_seconds_fmt, radioCooldown),
                                canDecrement = radioCooldown > 120,
                                canIncrement = radioCooldown < 600,
                                onDecrement = {
                                    viewModel.setShizukuRecoveryCooldownSec((radioCooldown - 60).coerceAtLeast(120))
                                },
                                onIncrement = {
                                    viewModel.setShizukuRecoveryCooldownSec((radioCooldown + 60).coerceAtMost(600))
                                }
                            )
                        }

                        MinimalSwitchRow(
                            title = stringResource(R.string.switch_shizuku_silent_update_title),
                            checked = settings.shizukuSilentInstallEnabled && shizukuStatus.isReady,
                            onCheckedChange = { viewModel.setShizukuSilentInstallEnabled(it) }
                        )

                        MinimalSwitchRow(
                            title = stringResource(R.string.switch_shizuku_telemetry_title),
                            checked = settings.shizukuSignalTelemetryEnabled && shizukuStatus.isReady,
                            onCheckedChange = { viewModel.setShizukuSignalTelemetryEnabled(it) }
                        )

                        MinimalSwitchRow(
                            title = stringResource(R.string.switch_shizuku_datasaver_title),
                            checked = settings.shizukuDataSaverOnSleepEnabled && shizukuStatus.isReady,
                            onCheckedChange = { viewModel.setShizukuDataSaverOnSleepEnabled(it) }
                        )

                        if (shizukuStatus.isReady) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (!shizukuGrantsPending) {
                                    FilledTonalButton(
                                        onClick = { viewModel.autoGrantPermissionsViaShizuku() },
                                        enabled = !isShizukuBusy,
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Icon(Icons.Rounded.AdminPanelSettings, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(R.string.btn_shizuku_grant_short),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                OutlinedButton(
                                    onClick = { viewModel.testRadioRecoveryNow() },
                                    enabled = !isShizukuBusy,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.btn_reset_radio_short),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2C. System Permissions (Auto-Collapsed Into 1 Clean Bar When All Granted)
        item {
            val grantedCount = listOf(
                permissionState.notificationsGranted,
                permissionState.batteryUnrestricted,
                permissionState.installPackagesGranted,
                permissionState.writeSecureSettingsGranted
            ).count { it }
            val permColor = if (permissionState.allGranted) StatusActiveGreen else StatusWarningAmber

            TonalDarkCard(
                accentColor = permColor,
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { expandPermissionsCard = !expandPermissionsCard }
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        SettingsLeadingIcon(
                            icon = Icons.Rounded.Security,
                            accentColor = permColor
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_perm_short_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(
                                    if (permissionState.allGranted) R.string.perm_tap_inspect_short
                                    else R.string.settings_perm_needed
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (permissionState.allGranted) MaterialTheme.colorScheme.onSurfaceVariant else StatusWarningAmber,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    StatusPillBadge(
                        text = stringResource(R.string.perm_summary_badge_fmt, grantedCount, 4),
                        accentColor = permColor
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = if (expandPermissionsCard) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AnimatedVisibility(
                    visible = expandPermissionsCard,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(modifier = Modifier.padding(top = 10.dp)) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        Spacer(modifier = Modifier.height(6.dp))

                        PermissionStatusRow(
                            title = stringResource(R.string.perm_notif_title),
                            subtitle = stringResource(
                                if (permissionState.notificationsGranted) R.string.perm_notif_granted_sub
                                else R.string.perm_notif_denied_sub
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
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                        )

                        PermissionStatusRow(
                            title = stringResource(R.string.perm_battery_title),
                            subtitle = stringResource(
                                if (permissionState.batteryUnrestricted) R.string.perm_battery_granted_sub
                                else R.string.perm_battery_denied_sub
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
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                        )

                        PermissionStatusRow(
                            title = stringResource(R.string.perm_install_title),
                            subtitle = stringResource(
                                if (permissionState.installPackagesGranted) R.string.perm_install_granted_sub
                                else R.string.perm_install_denied_sub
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
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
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
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.btn_app_info_short),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // ============================================================
        // SECTION 3: APPEARANCE & LANGUAGE (SegmentedPillRow)
        // ============================================================
        item {
            SettingsSectionHeader(title = stringResource(R.string.settings_sec_appearance))
        }

        item {
            TonalDarkCard(
                accentColor = null,
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SettingsLeadingIcon(
                        icon = Icons.Rounded.Palette,
                        accentColor = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.settings_theme_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                val themeModes = AppThemeMode.entries
                val themeLabels = themeModes.map { stringResource(it.labelRes) }
                val selectedThemeIdx = themeModes.indexOf(settings.themeMode).coerceAtLeast(0)
                SegmentedPillRow(
                    options = themeLabels,
                    selectedIndex = selectedThemeIdx,
                    onSelect = { idx -> viewModel.setThemeMode(themeModes[idx]) }
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    SettingsLeadingIcon(
                        icon = Icons.Rounded.Language,
                        accentColor = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.settings_language_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                val languages = AppLanguage.entries
                val langLabels = languages.map { stringResource(it.labelRes) }
                val selectedLangIdx = languages.indexOf(settings.appLanguage).coerceAtLeast(0)
                SegmentedPillRow(
                    options = langLabels,
                    selectedIndex = selectedLangIdx,
                    onSelect = { idx -> viewModel.setAppLanguage(languages[idx]) }
                )
            }
        }

        // ============================================================
        // SECTION 4: MAINTENANCE & ABOUT
        // ============================================================
        item {
            SettingsSectionHeader(title = stringResource(R.string.settings_sec_maintenance))
        }

        // 4A. Manual App Updates (GitHub — Background Screen-Off Download + Shizuku Silent / Session Auto-Install)
        item {
            val updateAccent = when (downloadState) {
                is UpdateDownloadState.ReadyToInstall -> StatusActiveGreen
                is UpdateDownloadState.Failed -> StatusDangerRed
                is UpdateDownloadState.Downloading, is UpdateDownloadState.Verifying, is UpdateDownloadState.Installing -> StatusPeakCyan
                UpdateDownloadState.Idle -> when (updateCheckState) {
                    is UpdateCheckUiState.UpdateAvailable -> StatusPeakCyan
                    is UpdateCheckUiState.UpToDate -> StatusActiveGreen
                    is UpdateCheckUiState.Error -> StatusDangerRed
                    else -> null
                }
            }

            TonalDarkCard(
                accentColor = updateAccent,
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        SettingsLeadingIcon(
                            icon = Icons.Rounded.SystemUpdate,
                            accentColor = updateAccent ?: MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_update_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(
                                    R.string.settings_current_version,
                                    BuildConfig.VERSION_NAME,
                                    BuildConfig.VERSION_CODE
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                when (val dl = downloadState) {
                    is UpdateDownloadState.Downloading -> {
                        Text(
                            text = stringResource(R.string.update_downloading_fmt, dl.versionName, dl.percent),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { dl.percent / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(7.dp)
                                .clip(RoundedCornerShape(6.dp)),
                            color = StatusPeakCyan,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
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
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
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
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(
                                    R.string.update_ready_fmt,
                                    dl.versionName,
                                    formatBytesReadable(dl.verifiedSizeBytes)
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = StatusActiveGreen,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        GradientActionButton(
                            text = stringResource(R.string.btn_install_short),
                            icon = Icons.Rounded.Download,
                            onClick = {
                                viewModel.installVerifiedApk(
                                    apkFile = dl.apkFile,
                                    versionName = dl.versionName,
                                    verifiedSizeBytes = dl.verifiedSizeBytes
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    is UpdateDownloadState.Installing -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.update_installing_fmt, dl.versionName),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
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
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.btn_retry_installer),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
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
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.btn_retry_check),
                                maxLines = 1
                            )
                        }
                    }

                    UpdateDownloadState.Idle -> {
                        when (val check = updateCheckState) {
                            UpdateCheckUiState.Idle -> {
                                GradientActionButton(
                                    text = stringResource(R.string.btn_check_update_short),
                                    icon = Icons.Rounded.SystemUpdate,
                                    onClick = { viewModel.checkForAppUpdate() },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            UpdateCheckUiState.Checking -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.update_checking),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }

                            is UpdateCheckUiState.UpToDate -> {
                                Text(
                                    text = stringResource(R.string.update_uptodate_fmt, check.versionName),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StatusActiveGreen
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = { viewModel.checkForAppUpdate() },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.btn_recheck),
                                        maxLines = 1
                                    )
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
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = info.releaseNotes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                GradientActionButton(
                                    text = stringResource(R.string.btn_download_short, info.versionName),
                                    icon = Icons.Rounded.Download,
                                    onClick = { viewModel.startUpdateDownload(info) },
                                    modifier = Modifier.fillMaxWidth()
                                )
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
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.btn_try_again),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4B. Error Log Registry (Compact Tonal Card)
        item {
            val hasCrash = errorLogs.any { it.category == ErrorCategory.CRASH }
            val badgeColor = when {
                errorLogs.isEmpty() -> StatusActiveGreen
                hasCrash -> StatusDangerRed
                else -> StatusWarningAmber
            }
            TonalDarkCard(
                accentColor = if (errorLogs.isNotEmpty()) badgeColor else null,
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        SettingsLeadingIcon(
                            icon = Icons.Rounded.BugReport,
                            accentColor = badgeColor
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.settings_error_log_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    StatusPillBadge(
                        text = stringResource(R.string.badge_errors_count, errorLogs.size),
                        accentColor = badgeColor
                    )
                }

                val latestError = errorLogs.firstOrNull()
                if (latestError != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(
                            R.string.label_latest_error,
                            ErrorLogManager.formatTimestamp(latestError.timestamp),
                            stringResource(latestError.category.labelRes),
                            latestError.message
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = { showErrorLogDialog = true },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.btn_view_logs, errorLogs.size),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = { viewModel.copyErrorLogsToClipboard() },
                        enabled = errorLogs.isNotEmpty(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            Icons.Rounded.ContentCopy,
                            contentDescription = stringResource(R.string.btn_copy),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.btn_copy),
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // 4C. About Card
        item {
            TonalDarkCard(
                accentColor = null,
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SettingsLeadingIcon(
                        icon = Icons.Rounded.Info,
                        accentColor = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "${stringResource(R.string.app_name)} v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.about_tagline),
                            style = MaterialTheme.typography.labelSmall,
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
private fun SettingsLeadingIcon(
    icon: ImageVector,
    accentColor: Color
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(accentColor.copy(alpha = 0.15f))
            .border(1.dp, accentColor.copy(alpha = 0.35f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accentColor,
            modifier = Modifier.size(17.dp)
        )
    }
}

@Composable
private fun ErrorLogViewerDialog(
    logs: List<ErrorLogEntry>,
    onCopyAll: () -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        TonalDarkCard(
            accentColor = MaterialTheme.colorScheme.primary,
            cornerRadius = 18.dp,
            contentPadding = PaddingValues(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.dialog_error_log_title, logs.size),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.btn_close),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (logs.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 18.dp),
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
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(logs, key = { it.id }) { entry ->
                        ErrorLogItemCard(entry = entry)
                    }
                }
            }

            if (logs.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onClearAll,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = StatusDangerRed,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.btn_delete),
                            color = StatusDangerRed,
                            maxLines = 1
                        )
                    }
                    FilledTonalButton(
                        onClick = onCopyAll,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.btn_copy_all),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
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
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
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
        ErrorCategory.SYSTEM -> Color(0xFF8B949E)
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
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
            contentDescription = null,
            tint = if (granted) StatusActiveGreen else StatusWarningAmber,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        TextButton(onClick = onAction) {
            Text(
                text = actionLabel,
                maxLines = 1
            )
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
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(modifier = Modifier.width(4.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (latencyBadge != null) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = latencyBadge,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (isTimeout) StatusDangerRed else StatusPeakCyan
            )
        }
    }
}
