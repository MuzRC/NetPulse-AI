package com.muzrc.netpulseai.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muzrc.netpulseai.ui.NetPulseViewModel
import com.muzrc.netpulseai.ui.components.MetricMiniCard
import com.muzrc.netpulseai.ui.components.formatBytesReadable
import com.muzrc.netpulseai.ui.theme.StatusActiveGreen
import com.muzrc.netpulseai.ui.theme.StatusPeakCyan
import java.util.Locale

@Composable
fun DataTrafficScreen(viewModel: NetPulseViewModel) {
    val trafficHistory by viewModel.trafficHistory.collectAsStateWithLifecycle()
    val liveStatus by viewModel.liveStatus.collectAsStateWithLifecycle()

    // 0 = Hari Ini, 1 = 7 Hari, 2 = 30 Hari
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

    val mobileTotal = slice.sumOf { it.mobileRxBytes + it.mobileTxBytes }
    val wifiTotal = slice.sumOf { it.wifiRxBytes + it.wifiTxBytes }
    val pingCount = slice.sumOf { it.pingCount }

    val appPctOfDevice = if (deviceTotal > 0L) {
        (appTotal.toDouble() / deviceTotal.toDouble()) * 100.0
    } else 0.0

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text(
                    text = "Penggunaan Data & Sensor Trafik",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Perbandingan telus data keseluruhan peranti yang dibaca AI berbanding data ping NetPulse AI sendiri.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Hari Ini", "7 Hari", "30 Hari").forEachIndexed { idx, label ->
                        FilterChip(
                            selected = selectedRange == idx,
                            onClick = { selectedRange = idx },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }

        // Perbandingan Utama: Keseluruhan Peranti vs NetPulse AI
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricMiniCard(
                    title = "Keseluruhan Peranti",
                    value = formatBytesReadable(deviceTotal),
                    subtitle = "↓ ${formatBytesReadable(deviceRx)} • ↑ ${formatBytesReadable(deviceTx)}",
                    icon = Icons.Rounded.DataUsage,
                    accentColor = StatusPeakCyan,
                    modifier = Modifier.weight(1f)
                )

                MetricMiniCard(
                    title = "NetPulse AI Sendiri",
                    value = formatBytesReadable(appTotal),
                    subtitle = "$pingCount ping dihantar",
                    icon = Icons.Rounded.Bolt,
                    accentColor = StatusActiveGreen,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Pecahan Rangkaian 4G vs Wi-Fi
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricMiniCard(
                    title = "Data Mudah Alih",
                    value = formatBytesReadable(mobileTotal),
                    subtitle = "Digunakan untuk corak 4G",
                    icon = Icons.Rounded.SignalCellularAlt,
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )

                MetricMiniCard(
                    title = "Data Wi-Fi",
                    value = formatBytesReadable(wifiTotal),
                    subtitle = "Digunakan untuk corak Wi-Fi",
                    icon = Icons.Rounded.Wifi,
                    accentColor = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Kad Kecekapan Data NetPulse AI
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
                        Text(
                            text = "Nisbah Kuota Ping NetPulse AI",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = String.format(Locale.US, "%.4f%%", appPctOfDevice),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = StatusActiveGreen
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { (appPctOfDevice / 100.0).toFloat().coerceIn(0.01f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(6.dp)),
                        color = StatusActiveGreen
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Sesi aktif semasa: ${formatBytesReadable(liveStatus.sessionAppBytes)} (${liveStatus.sessionPingCount} ping). Setiap paket UDP hanya ~90 bait untuk memastikan modem sentiasa sedia tanpa membazir kuota.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Senarai Rekod Harian
        item {
            Text(
                text = "Sejarah Harian",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (trafficHistory.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Text(
                        text = "Belum ada rekod trafik harian. Aktifkan enjin NetPulse AI di tab Utama untuk mula merekod penggunaan data secara automatik.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(trafficHistory.take(14), key = { it.dateKey }) { day ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = day.dateKey,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${day.pingCount} ping",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = "Peranti Keseluruhan",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = formatBytesReadable(day.deviceTotalBytes),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "Ping NetPulse AI",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = formatBytesReadable(day.appPingTotalBytes),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = StatusActiveGreen
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
