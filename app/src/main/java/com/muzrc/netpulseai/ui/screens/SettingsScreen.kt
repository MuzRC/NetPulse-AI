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
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdate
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muzrc.netpulseai.BuildConfig
import com.muzrc.netpulseai.data.AppThemeMode
import com.muzrc.netpulseai.data.DnsCategory
import com.muzrc.netpulseai.data.DnsPresets
import com.muzrc.netpulseai.data.ErrorCategory
import com.muzrc.netpulseai.data.ErrorLogEntry
import com.muzrc.netpulseai.data.ErrorLogManager
import com.muzrc.netpulseai.data.PingProtocol
import com.muzrc.netpulseai.service.UpdateDownloadState
import com.muzrc.netpulseai.ui.NetPulseViewModel
import com.muzrc.netpulseai.ui.UpdateCheckUiState
import com.muzrc.netpulseai.ui.components.formatBytesReadable
import com.muzrc.netpulseai.ui.theme.StatusActiveGreen
import com.muzrc.netpulseai.ui.theme.StatusDangerRed
import com.muzrc.netpulseai.ui.theme.StatusPeakCyan
import com.muzrc.netpulseai.ui.theme.StatusSleepIndigo
import com.muzrc.netpulseai.ui.theme.StatusWarningAmber
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(viewModel: NetPulseViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val permissionState by viewModel.permissionState.collectAsStateWithLifecycle()
    val errorLogs by viewModel.errorLogs.collectAsStateWithLifecycle()
    val benchmarkResults by viewModel.benchmarkResults.collectAsStateWithLifecycle()
    val isBenchmarking by viewModel.isBenchmarking.collectAsStateWithLifecycle()
    val updateCheckState by viewModel.updateCheckState.collectAsStateWithLifecycle()
    val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()

    var customIpInput by remember(settings.customDnsIp) { mutableStateOf(settings.customDnsIp) }
    var expandDnsList by remember { mutableStateOf(false) }
    var showErrorLogDialog by remember { mutableStateOf(false) }

    val benchmarkLatencyById = remember(benchmarkResults) {
        benchmarkResults.associateBy { it.preset.id }
    }

    // Semak semula status kebenaran setiap kali pengguna pulang dari tetapan sistem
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
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Pilihan Tema 3 Mod (Sistem / Gelap / Cerah)
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Tema Paparan",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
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
                                label = { Text(mode.label, style = MaterialTheme.typography.labelMedium) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // 2. Status Kebenaran Latar Belakang, Notifikasi & App Info (Auto-Launch)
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
                                text = "Kebenaran Latar Belakang & Sistem",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (permissionState.allGranted) {
                                    "Semua kebenaran utama telah lengkap."
                                } else {
                                    "Pastikan semua aktif supaya servis 24/7 tidak dihentikan sistem."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (permissionState.allGranted) StatusActiveGreen else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    PermissionStatusRow(
                        title = "Notifikasi Status & Kemaskini",
                        subtitle = if (permissionState.notificationsGranted) {
                            "Dibenarkan — status enjin & kemajuan muat turun dipaparkan."
                        } else {
                            "Belum dibenarkan — perlu untuk servis latar belakang & notifikasi APK."
                        },
                        granted = permissionState.notificationsGranted,
                        actionLabel = if (permissionState.notificationsGranted) "Tetapan" else "Benar",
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
                        title = "Abaikan Pengoptimuman Bateri",
                        subtitle = if (permissionState.batteryUnrestricted) {
                            "Tanpa sekatan — enjin kekal stabil semasa skrin padam."
                        } else {
                            "Disekat sistem — benarkan supaya Android tidak membunuh servis."
                        },
                        granted = permissionState.batteryUnrestricted,
                        actionLabel = if (permissionState.batteryUnrestricted) "Semak" else "Benar",
                        onAction = {
                            runCatching { context.startActivity(viewModel.createBatteryOptimizationIntent()) }
                        }
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                    )

                    PermissionStatusRow(
                        title = "Pasang Kemaskini APK",
                        subtitle = if (permissionState.installPackagesGranted) {
                            "Dibenarkan — kemaskini GitHub boleh dipasang terus."
                        } else {
                            "Belum dibenarkan — perlu untuk pasang fail APK baharu dari app."
                        },
                        granted = permissionState.installPackagesGranted,
                        actionLabel = if (permissionState.installPackagesGranted) "Semak" else "Benar",
                        onAction = {
                            runCatching { context.startActivity(viewModel.getUnknownSourcesSettingsIntent()) }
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
                        Text("Buka App Info (Auto-Launch & Latar Belakang)")
                    }
                }
            }
        }

        // 3. Kemaskini Aplikasi Manual (Muat Turun Latar Belakang Walau Skrin Padam + Semak Saiz & SHA-256)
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
                                text = "Kemaskini Aplikasi (GitHub)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Versi semasa: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    when (val dl = downloadState) {
                        is UpdateDownloadState.Downloading -> {
                            Text(
                                text = "Memuat turun v${dl.versionName} (${dl.percent}%) — kekal jalan walaupun skrin padam",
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
                                    text = "Mengesahkan saiz sebenar & SHA-256 untuk v${dl.versionName}...",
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
                                    text = "v${dl.versionName} disahkan (${formatBytesReadable(dl.verifiedSizeBytes)} • SHA-256 sah)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusActiveGreen,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = { viewModel.installVerifiedApk(dl.apkFile) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Pasang Kemaskini Sekarang")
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
                                Text("Cuba Semak Semula")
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
                                        Text("Semak Kemaskini Sekarang")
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
                                        Text("Menyemak version.json di GitHub...")
                                    }
                                }

                                is UpdateCheckUiState.UpToDate -> {
                                    Text(
                                        text = "Versi v${check.versionName} adalah versi paling terkini.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StatusActiveGreen
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = { viewModel.checkForAppUpdate() },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text("Semak Semula")
                                    }
                                }

                                is UpdateCheckUiState.UpdateAvailable -> {
                                    val info = check.info
                                    Text(
                                        text = "Versi Baharu Tersedia: v${info.versionName} (${if (info.expectedSizeBytes > 0) formatBytesReadable(info.expectedSizeBytes) else "Saiz rasmi"})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    if (info.updatedAt.isNotBlank()) {
                                        Text(
                                            text = "Tarikh keluaran: ${info.updatedAt}",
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
                                        Text("Muat Turun & Pasang v${info.versionName}")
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
                                        Text("Cuba Lagi")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Pilihan 15+ Pelayan DNS, Auto Failover, Custom IP & Ujian Penanda Aras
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
                            Icon(Icons.Rounded.Dns, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "Pelayan DNS Sasaran",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Aktif: ${DnsPresets.displayNameFor(settings.selectedDnsId, settings.customDnsIp)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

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
                            Text("Menguji semua 15 pelayan DNS...")
                        } else {
                            Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Uji Semua DNS (Cari Paling Laju)")
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Auto Multi-DNS Failover
                    DnsOptionRow(
                        title = "Auto Multi-DNS Failover (Disyorkan)",
                        subtitle = "1.1.1.1 → 8.8.8.8 → 9.9.9.9 (bertukar automatik jika timeout)",
                        latencyBadge = null,
                        selected = settings.selectedDnsId == DnsPresets.AUTO_FAILOVER_ID,
                        onClick = { viewModel.setSelectedDns(DnsPresets.AUTO_FAILOVER_ID) }
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                    )

                    // Butang buka/tutup senarai 15 DNS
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
                            text = if (expandDnsList) "Sembunyikan Senarai 15 Pelayan DNS" else "Lihat Semua 15 Pelayan DNS",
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
                                text = "Disusun mengikut latency terpantas di rangkaian kau sekarang:",
                                style = MaterialTheme.typography.labelSmall,
                                color = StatusActiveGreen,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                            orderedPresets.forEach { preset ->
                                val bench = benchmarkLatencyById[preset.id]
                                val badge = when {
                                    bench == null -> null
                                    bench.reachable -> "${bench.latencyMs} ms"
                                    else -> "Timeout"
                                }
                                DnsOptionRow(
                                    title = "${preset.name} (${preset.primaryIp})",
                                    subtitle = preset.description,
                                    latencyBadge = badge,
                                    selected = settings.selectedDnsId == preset.id,
                                    onClick = { viewModel.setSelectedDns(preset.id) }
                                )
                            }
                        } else {
                            DnsCategory.entries.forEach { category ->
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = category.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                DnsPresets.allPresets
                                    .filter { it.category == category }
                                    .forEach { preset ->
                                        DnsOptionRow(
                                            title = "${preset.name} (${preset.primaryIp})",
                                            subtitle = preset.description,
                                            latencyBadge = null,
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

                    // Ruang Custom IPv4
                    Text(
                        text = "Custom IPv4 / Gateway Router Sendiri",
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
                            placeholder = { Text("Contoh: 192.168.8.1") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = { viewModel.saveCustomDnsIp(customIpInput) },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Check, contentDescription = "Simpan IP")
                        }
                    }
                }
            }
        }

        // 5. Pelindung Haba, Bateri, Protokol & Kawalan AI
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
                            text = "Pelindung Haba, Bateri & AI",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    SettingSwitchRow(
                        title = "Enjin AI Adaptif Pintar",
                        subtitle = "Laraskan sela ping & mod tidur automatik mengikut 6 sensor.",
                        checked = settings.aiAdaptiveEnabled,
                        onCheckedChange = { viewModel.setAiAdaptiveEnabled(it) }
                    )

                    SettingSwitchRow(
                        title = "Mula Automatik Selepas Restart",
                        subtitle = "Sambung semula servis secara senyap apabila telefon dihidupkan.",
                        checked = settings.autoStartOnBoot,
                        onCheckedChange = { viewModel.setAutoStartOnBoot(it) }
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 10.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                    )

                    // Protokol Ping
                    Text(
                        text = "Protokol Paket Ping",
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
                                        text = if (proto == PingProtocol.UDP_LIGHTWEIGHT) "UDP Ringan" else "TCP Port 53",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Had Suhu Maksimum
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Had Suhu Pelindung Haba", style = MaterialTheme.typography.bodyMedium)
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

                    // Had Bateri Minimum
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Had Minimum Mod Eco Bateri", style = MaterialTheme.typography.bodyMedium)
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

                    // Sela Masa Waktu Puncak
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Sela Ping Waktu Puncak (4G)", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "${settings.peakIntervalSec} saat",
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

        // 6. Daftar Error Log (Diagnostik & Penangkap Crash)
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
                                    text = "Daftar Error Log",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Merekod crash, ralat rangkaian, servis & kemaskini (had 100 rekod).",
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
                                text = "${errorLogs.size} ralat",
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
                            text = "Terkini (${ErrorLogManager.formatTimestamp(latestError.timestamp)}): [${latestError.category.label}] ${latestError.message}",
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
                            Text("Lihat Log (${errorLogs.size})")
                        }
                        OutlinedButton(
                            onClick = { viewModel.copyErrorLogsToClipboard() },
                            enabled = errorLogs.isNotEmpty(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Salin", modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Salin")
                        }
                    }
                }
            }
        }

        // 7. Maklumat Aplikasi & Kredit Pembangun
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
                            text = "NetPulse AI v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Smart Adaptive Keep-Alive & Latency Guard",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Dibangunkan oleh Musa Bin Sarudin (${BuildConfig.GITHUB_REPO})",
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
                Text("Daftar Error Log (${logs.size})")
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
                        text = "Bersih! Tiada sebarang ralat direkodkan setakat ini.",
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
                        Text("Padam", color = StatusDangerRed)
                    }
                    FilledTonalButton(onClick = onCopyAll) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Salin Semua")
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Tutup")
                }
            }
        }
    )
}

@Composable
private fun ErrorLogItemCard(entry: ErrorLogEntry) {
    var expanded by remember(entry.id) { mutableStateOf(false) }
    val catColor = errorCategoryColor(entry.category)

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
                    text = if (entry.occurrences > 1) "${entry.category.label} x${entry.occurrences}" else entry.category.label,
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
                text = if (expanded) entry.details else "Ketik untuk lihat butiran teknikal...",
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
                color = if (latencyBadge == "Timeout") StatusDangerRed else StatusPeakCyan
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
