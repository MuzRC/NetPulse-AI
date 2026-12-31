package com.muzrc.netpulseai.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muzrc.netpulseai.R
import com.muzrc.netpulseai.data.DailyTrafficEntity
import com.muzrc.netpulseai.ui.NetPulseViewModel
import com.muzrc.netpulseai.ui.components.InfoHelpIconButton
import com.muzrc.netpulseai.ui.components.MetricMiniCard
import com.muzrc.netpulseai.ui.components.SegmentedPillRow
import com.muzrc.netpulseai.ui.components.StatusPillBadge
import com.muzrc.netpulseai.ui.components.TonalDarkCard
import com.muzrc.netpulseai.ui.components.formatBytesReadable
import com.muzrc.netpulseai.ui.theme.StatusActiveGreen
import com.muzrc.netpulseai.ui.theme.StatusPeakCyan
import java.util.Locale

@Composable
fun DataTrafficScreen(
    viewModel: NetPulseViewModel,
    showArchiveDialog: Boolean = false,
    onOpenArchiveDialog: () -> Unit = {},
    onDismissArchiveDialog: () -> Unit = {}
) {
    val trafficHistory by viewModel.trafficHistory.collectAsStateWithLifecycle()
    val liveStatus by viewModel.liveStatus.collectAsStateWithLifecycle()
    val closeLabel = stringResource(R.string.btn_close)

    // 0 = Today, 1 = 7 Days, 2 = 30 Days
    var selectedRange by remember { mutableIntStateOf(0) }

    val slice = remember(trafficHistory, selectedRange) {
        when (selectedRange) {
            0 -> trafficHistory.take(1)
            1 -> trafficHistory.take(7)
            else -> trafficHistory.take(30)
        }
    }

    val deviceRx = slice.sumOf { it.deviceRxBytes }
    val deviceTx = slice.sumOf { it.deviceTxBytes }
    val deviceTotal = deviceRx + deviceTx

    val appRx = slice.sumOf { it.appPingRxBytes }
    val appTx = slice.sumOf { it.appPingTxBytes }
    val appTotal = appRx + appTx

    // Safe display clamp in case legacy pre-fix rows exist in DB
    val rawWifi = slice.sumOf { it.wifiRxBytes + it.wifiTxBytes }.coerceAtMost(deviceTotal)
    val rawMobile = slice.sumOf { it.mobileRxBytes + it.mobileTxBytes }
    val mobileTotal = if (rawMobile + rawWifi > deviceTotal) {
        (deviceTotal - rawWifi).coerceAtLeast(0L)
    } else {
        rawMobile
    }
    val wifiTotal = rawWifi
    val pingCount = slice.sumOf { it.pingCount }

    val appPctOfDevice = if (deviceTotal > 0L) {
        (appTotal.toDouble() / deviceTotal.toDouble()) * 100.0
    } else 0.0

    val rangeLabels = listOf(
        stringResource(R.string.range_today),
        stringResource(R.string.range_7d),
        stringResource(R.string.range_30d)
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Range Filter Bar (SegmentedPillRow)
        item {
            SegmentedPillRow(
                options = rangeLabels,
                selectedIndex = selectedRange,
                onSelect = { selectedRange = it }
            )
        }

        // Main Comparison: Total Device vs NetPulse AI Own
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricMiniCard(
                    title = stringResource(R.string.card_device_total),
                    value = formatBytesReadable(deviceTotal),
                    subtitle = "↓${formatBytesCompact(deviceRx)} • ↑${formatBytesCompact(deviceTx)}",
                    icon = Icons.Rounded.DataUsage,
                    accentColor = StatusPeakCyan,
                    modifier = Modifier.weight(1f)
                )

                MetricMiniCard(
                    title = stringResource(R.string.card_app_own),
                    value = formatBytesReadable(appTotal),
                    subtitle = stringResource(R.string.sub_pings_sent, pingCount),
                    icon = Icons.Rounded.Bolt,
                    accentColor = StatusActiveGreen,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // 4G/5G Mobile Data vs Wi-Fi Breakdown
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricMiniCard(
                    title = stringResource(R.string.card_mobile_data),
                    value = formatBytesReadable(mobileTotal),
                    subtitle = stringResource(R.string.sub_mobile_pattern),
                    icon = Icons.Rounded.SignalCellularAlt,
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )

                MetricMiniCard(
                    title = stringResource(R.string.card_wifi_data),
                    value = formatBytesReadable(wifiTotal),
                    subtitle = stringResource(R.string.sub_wifi_pattern),
                    icon = Icons.Rounded.Wifi,
                    accentColor = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // NetPulse AI Ping Efficiency Card (Compact + Floating '?' Tooltip)
        item {
            TonalDarkCard(
                accentColor = StatusActiveGreen,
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
                        Text(
                            text = stringResource(R.string.card_quota_ratio),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        InfoHelpIconButton(
                            title = stringResource(R.string.help_quota_title),
                            description = stringResource(R.string.help_quota_desc),
                            closeLabel = closeLabel
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    StatusPillBadge(
                        text = String.format(Locale.US, "%.4f%%", appPctOfDevice),
                        accentColor = StatusActiveGreen
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { (appPctOfDevice / 100.0).toFloat().coerceIn(0.015f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(6.dp)),
                    color = StatusActiveGreen,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(
                        R.string.traffic_session_compact_fmt,
                        formatBytesReadable(liveStatus.sessionAppBytes),
                        liveStatus.sessionPingCount
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Today Snapshot + Archive Trigger Card (Keeps Data tab glanceable without long scroll)
        item {
            if (trafficHistory.isEmpty()) {
                TonalDarkCard(
                    accentColor = null,
                    cornerRadius = 16.dp,
                    contentPadding = PaddingValues(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.traffic_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                val latestDay = trafficHistory.first()
                TonalDarkCard(
                    accentColor = null,
                    cornerRadius = 16.dp,
                    contentPadding = PaddingValues(14.dp),
                    onClick = onOpenArchiveDialog,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CalendarMonth,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.archive_card_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.archive_card_sub_fmt, trafficHistory.size),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
                    Spacer(modifier = Modifier.height(10.dp))

                    DailyTrafficSummaryRow(
                        day = latestDay,
                        isLatest = true
                    )
                }
            }
        }
    }

    if (showArchiveDialog) {
        DailyHistoryArchiveDialog(
            history = trafficHistory,
            onDismiss = onDismissArchiveDialog
        )
    }
}

@Composable
private fun DailyHistoryArchiveDialog(
    history: List<DailyTrafficEntity>,
    onDismiss: () -> Unit
) {
    var filterIdx by remember { mutableIntStateOf(0) }
    val filterOptions = listOf(
        stringResource(R.string.archive_filter_all),
        stringResource(R.string.archive_filter_7d),
        stringResource(R.string.archive_filter_30d)
    )
    val filtered = remember(history, filterIdx) {
        when (filterIdx) {
            1 -> history.take(7)
            2 -> history.take(30)
            else -> history
        }
    }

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
                    text = stringResource(R.string.archive_dialog_title, filtered.size),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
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

            SegmentedPillRow(
                options = filterOptions,
                selectedIndex = filterIdx,
                onSelect = { filterIdx = it }
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (filtered.isEmpty()) {
                Text(
                    text = stringResource(R.string.traffic_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filtered, key = { it.dateKey }) { day ->
                        TonalDarkCard(
                            accentColor = null,
                            cornerRadius = 12.dp,
                            contentPadding = PaddingValues(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            DailyTrafficSummaryRow(
                                day = day,
                                isLatest = (day.dateKey == history.firstOrNull()?.dateKey)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DailyTrafficSummaryRow(
    day: DailyTrafficEntity,
    isLatest: Boolean
) {
    val devTotal = day.deviceTotalBytes
    val safeWifi = (day.wifiRxBytes + day.wifiTxBytes).coerceAtMost(devTotal)
    val rawMob = day.mobileRxBytes + day.mobileTxBytes
    val safeMob = if (rawMob + safeWifi > devTotal) (devTotal - safeWifi).coerceAtLeast(0L) else rawMob

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = day.dateKey,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                if (isLatest) {
                    StatusPillBadge(
                        text = stringResource(R.string.archive_today_tag),
                        accentColor = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Text(
                text = stringResource(R.string.label_ping_count_short, day.pingCount),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = stringResource(R.string.label_device_overall),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = formatBytesReadable(devTotal),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${stringResource(R.string.archive_mobile_short)} ${formatBytesCompact(safeMob)} • ${stringResource(R.string.archive_wifi_short)} ${formatBytesCompact(safeWifi)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = stringResource(R.string.label_netpulse_ping),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = formatBytesReadable(day.appPingTotalBytes),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = StatusActiveGreen
                )
            }
        }
    }
}

private fun formatBytesCompact(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe >= 1_073_741_824L -> String.format(Locale.US, "%.2fG", safe / 1_073_741_824.0)
        safe >= 1_048_576L -> String.format(Locale.US, "%.1fM", safe / 1_048_576.0)
        safe >= 1_024L -> String.format(Locale.US, "%.0fK", safe / 1_024.0)
        else -> "${safe}B"
    }
}
