package com.muzrc.netpulseai.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.muzrc.netpulseai.ai.EngineState
import com.muzrc.netpulseai.data.PingLogEntity
import com.muzrc.netpulseai.data.UsagePatternEntity
import com.muzrc.netpulseai.ui.theme.StatusActiveGreen
import com.muzrc.netpulseai.ui.theme.StatusDangerRed
import com.muzrc.netpulseai.ui.theme.StatusPeakCyan
import com.muzrc.netpulseai.ui.theme.StatusSleepIndigo
import com.muzrc.netpulseai.ui.theme.StatusWarningAmber
import java.util.Locale

fun formatBytesReadable(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe >= 1_073_741_824L -> String.format(Locale.US, "%.2f GB", safe / 1_073_741_824.0)
        safe >= 1_048_576L -> String.format(Locale.US, "%.2f MB", safe / 1_048_576.0)
        safe >= 1_024L -> String.format(Locale.US, "%.1f KB", safe / 1_024.0)
        else -> "$safe B"
    }
}

fun engineStateAccentColor(state: EngineState): Color {
    return when (state) {
        EngineState.ACTIVE_PEAK -> StatusPeakCyan
        EngineState.ACTIVE_NORMAL, EngineState.WIFI_RELAXED, EngineState.PRE_WAKE -> StatusActiveGreen
        EngineState.AI_SLEEP, EngineState.DOZE_SLEEP -> StatusSleepIndigo
        EngineState.THERMAL_PAUSE, EngineState.BATTERY_ECO, EngineState.ZOMBIE_RECOVERY -> StatusWarningAmber
        EngineState.NO_NETWORK -> StatusDangerRed
        EngineState.STOPPED -> Color(0xFF78909C)
    }
}

@Composable
fun MetricMiniCard(
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = accentColor,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun LatencySparkBarChart(
    logs: List<PingLogEntity>,
    modifier: Modifier = Modifier
) {
    val chronological = logs.take(28).reversed()
    val maxMs = (chronological.filter { it.success && it.latencyMs > 0 }.maxOfOrNull { it.latencyMs } ?: 100)
        .coerceAtLeast(80)

    val emptyColor = MaterialTheme.colorScheme.surfaceVariant

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(72.dp)
    ) {
        val slots = 28
        val gap = 4.dp.toPx()
        val barWidth = ((size.width - gap * (slots - 1)) / slots).coerceAtLeast(2f)

        for (i in 0 until slots) {
            val left = i * (barWidth + gap)
            val logIdx = i - (slots - chronological.size)
            if (logIdx < 0) {
                drawRoundRect(
                    color = emptyColor,
                    topLeft = Offset(left, size.height - 6.dp.toPx()),
                    size = Size(barWidth, 6.dp.toPx()),
                    cornerRadius = CornerRadius(4f, 4f)
                )
            } else {
                val entry = chronological[logIdx]
                if (!entry.success || entry.latencyMs < 0) {
                    drawRoundRect(
                        color = StatusDangerRed,
                        topLeft = Offset(left, size.height * 0.25f),
                        size = Size(barWidth, size.height * 0.75f),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                } else {
                    val ratio = (entry.latencyMs.toFloat() / maxMs.toFloat()).coerceIn(0.12f, 1f)
                    val h = size.height * ratio
                    val color = when {
                        entry.latencyMs <= 55 -> StatusActiveGreen
                        entry.latencyMs <= 120 -> StatusPeakCyan
                        entry.latencyMs <= 220 -> StatusWarningAmber
                        else -> StatusDangerRed
                    }
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(left, size.height - h),
                        size = Size(barWidth, h),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                }
            }
        }
    }
}

/**
 * Peta Haba 24 Jam (24 lajur jam x 4 selang 15 minit = 96 blok masa)
 */
@Composable
fun PatternHeatmap24h(
    patterns: List<UsagePatternEntity>,
    modifier: Modifier = Modifier
) {
    val mapByBucket = patterns.associateBy { it.bucketIndex }
    val baseEmpty = MaterialTheme.colorScheme.surfaceVariant
    val activeLow = StatusSleepIndigo
    val activeMid = StatusPeakCyan
    val activeHigh = StatusActiveGreen

    Column(modifier = modifier.fillMaxWidth()) {
        // 4 baris mewakili :00, :15, :30, :45 bagi setiap jam 00..23
        for (quarter in 0..3) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                for (hour in 0..23) {
                    val bucketIdx = hour * 4 + quarter
                    val entry = mapByBucket[bucketIdx]
                    val cellColor = when {
                        entry == null || entry.sampleCount == 0 -> baseEmpty
                        entry.activityScore >= 0.65f -> activeHigh
                        entry.activityScore >= 0.35f -> activeMid.copy(alpha = 0.85f)
                        else -> activeLow.copy(alpha = 0.55f)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(cellColor)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf("00:00", "06:00", "12:00", "18:00", "23:45").forEach { lbl ->
                Text(
                    text = lbl,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
