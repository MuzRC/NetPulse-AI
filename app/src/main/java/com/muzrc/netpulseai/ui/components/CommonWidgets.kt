package com.muzrc.netpulseai.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.muzrc.netpulseai.ai.EngineState
import com.muzrc.netpulseai.data.PingLogEntity
import com.muzrc.netpulseai.ui.theme.AccentElectricCyan
import com.muzrc.netpulseai.ui.theme.LocalIsDarkTheme
import com.muzrc.netpulseai.ui.theme.SemanticSuccessGreen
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
        EngineState.ACTIVE_NORMAL, EngineState.WIFI_RELAXED -> StatusActiveGreen
        EngineState.AI_SLEEP, EngineState.DOZE_SLEEP -> StatusSleepIndigo
        EngineState.THERMAL_PAUSE, EngineState.BATTERY_ECO, EngineState.ZOMBIE_RECOVERY -> StatusWarningAmber
        EngineState.NO_NETWORK -> StatusDangerRed
        EngineState.STOPPED -> Color(0xFF8B949E)
    }
}

// =========================================================================
// 1. TonalDarkCard — Kad Gelap Bertona dengan Sempadan Bergradasi Halus
// =========================================================================
@Composable
fun TonalDarkCard(
    modifier: Modifier = Modifier,
    accentColor: Color? = null,
    cornerRadius: Dp = 16.dp,
    contentPadding: PaddingValues = PaddingValues(14.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val isDark = LocalIsDarkTheme.current
    val surface = MaterialTheme.colorScheme.surface
    val surfaceVariant = MaterialTheme.colorScheme.surfaceVariant
    val outline = MaterialTheme.colorScheme.outline
    val shape = RoundedCornerShape(cornerRadius)

    val targetTopBg = when {
        accentColor != null -> accentColor.copy(alpha = if (isDark) 0.12f else 0.08f)
        isDark -> surfaceVariant.copy(alpha = 0.52f)
        else -> surface
    }
    val targetBorderStart = when {
        accentColor != null -> accentColor.copy(alpha = if (isDark) 0.48f else 0.36f)
        else -> outline
    }

    val animatedTopBg by animateColorAsState(
        targetValue = targetTopBg,
        animationSpec = tween(260),
        label = "tonalCardBg"
    )
    val animatedBorderStart by animateColorAsState(
        targetValue = targetBorderStart,
        animationSpec = tween(260),
        label = "tonalCardBorder"
    )

    val bgBrush = Brush.linearGradient(
        colors = listOf(animatedTopBg, surface)
    )
    val borderBrush = Brush.linearGradient(
        colors = listOf(animatedBorderStart, outline)
    )

    val baseModifier = modifier
        .clip(shape)
        .background(brush = bgBrush, shape = shape)
        .border(width = 1.dp, brush = borderBrush, shape = shape)
        .let { m -> if (onClick != null) m.clickable(onClick = onClick) else m }

    Column(
        modifier = baseModifier.padding(contentPadding),
        content = content
    )
}

// =========================================================================
// 2. StatusPillBadge — Kapsul Status Ringkas + Titik Berdenyut (Live)
// =========================================================================
@Composable
fun StatusPillBadge(
    text: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    pulsing: Boolean = false
) {
    val bgColor by animateColorAsState(
        targetValue = accentColor.copy(alpha = 0.16f),
        animationSpec = tween(220),
        label = "pillBg"
    )
    val borderColor by animateColorAsState(
        targetValue = accentColor.copy(alpha = 0.38f),
        animationSpec = tween(220),
        label = "pillBorder"
    )

    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(bgColor)
            .border(width = 1.dp, color = borderColor, shape = CircleShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (pulsing) {
            val infiniteTransition = rememberInfiniteTransition(label = "statusPulse")
            val pulseAlpha by infiniteTransition.animateFloat(
                initialValue = 0.30f,
                targetValue = 1.0f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "pulseAlpha"
            )
            Box(
                modifier = Modifier.size(10.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .alpha(pulseAlpha * 0.40f)
                        .clip(CircleShape)
                        .background(accentColor)
                )
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .alpha(pulseAlpha)
                        .clip(CircleShape)
                        .background(accentColor)
                )
            }
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = accentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// =========================================================================
// 3. SegmentedPillRow — Penapis Pantas / Mod / Bahasa
// =========================================================================
@Composable
fun SegmentedPillRow(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = MaterialTheme.colorScheme.primary
) {
    val isDark = LocalIsDarkTheme.current
    val containerShape = RoundedCornerShape(12.dp)
    val pillShape = RoundedCornerShape(9.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(containerShape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isDark) 0.85f else 0.7f))
            .border(1.dp, MaterialTheme.colorScheme.outline, containerShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val pillBg by animateColorAsState(
                targetValue = if (selected) accentColor.copy(alpha = if (isDark) 0.20f else 0.16f) else Color.Transparent,
                animationSpec = tween(180),
                label = "segBg$index"
            )
            val pillBorder by animateColorAsState(
                targetValue = if (selected) accentColor.copy(alpha = 0.55f) else Color.Transparent,
                animationSpec = tween(180),
                label = "segBorder$index"
            )
            val textColor by animateColorAsState(
                targetValue = if (selected) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = tween(180),
                label = "segText$index"
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(pillShape)
                    .background(pillBg, pillShape)
                    .border(1.dp, pillBorder, pillShape)
                    .clickable { onSelect(index) }
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

// =========================================================================
// 4. GradientActionButton — Butang Utama Bergradasi (1 Baris Kemas)
// =========================================================================
@Composable
fun GradientActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
    startColor: Color = AccentElectricCyan,
    endColor: Color = SemanticSuccessGreen,
    contentColor: Color = Color.Black
) {
    val shape = RoundedCornerShape(12.dp)
    val effectiveEnabled = enabled && !loading
    val brush = if (effectiveEnabled) {
        Brush.horizontalGradient(listOf(startColor, endColor))
    } else {
        Brush.horizontalGradient(
            listOf(
                MaterialTheme.colorScheme.surfaceVariant,
                MaterialTheme.colorScheme.surfaceVariant
            )
        )
    }
    val effectiveContentColor = if (effectiveEnabled) {
        contentColor
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(
        modifier = modifier
            .height(46.dp)
            .clip(shape)
            .background(brush = brush, shape = shape)
            .clickable(enabled = effectiveEnabled, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = effectiveContentColor
                )
                Spacer(modifier = Modifier.width(8.dp))
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = effectiveContentColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = effectiveContentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// =========================================================================
// 5. MinimalSwitchRow — Baris Tetapan Ringkas + Suis Neon Green
// =========================================================================
@Composable
fun MinimalSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    helpTitle: String? = null,
    helpText: String? = null,
    helpCloseLabel: String = ""
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (!helpText.isNullOrBlank()) {
                    Spacer(modifier = Modifier.width(4.dp))
                    InfoHelpIconButton(
                        title = helpTitle ?: title,
                        description = helpText,
                        closeLabel = helpCloseLabel
                    )
                }
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = SemanticSuccessGreen,
                checkedBorderColor = SemanticSuccessGreen,
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                uncheckedBorderColor = MaterialTheme.colorScheme.outline
            )
        )
    }
}

// =========================================================================
// 6. CompactStepperRow — Pelaras Angka Padat (- nilai +) Tanpa Slider Besar
// =========================================================================
@Composable
fun CompactStepperRow(
    label: String,
    valueText: String,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    modifier: Modifier = Modifier,
    canDecrement: Boolean = true,
    canIncrement: Boolean = true,
    helpTitle: String? = null,
    helpText: String? = null,
    helpCloseLabel: String = ""
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (!helpText.isNullOrBlank()) {
                Spacer(modifier = Modifier.width(4.dp))
                InfoHelpIconButton(
                    title = helpTitle ?: label,
                    description = helpText,
                    closeLabel = helpCloseLabel
                )
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StepperCircleButton(
                icon = Icons.Rounded.Remove,
                enabled = canDecrement,
                onClick = onDecrement
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1
            )
            StepperCircleButton(
                icon = Icons.Rounded.Add,
                enabled = canIncrement,
                onClick = onIncrement
            )
        }
    }
}

@Composable
private fun StepperCircleButton(
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val bg = if (enabled) {
        MaterialTheme.colorScheme.surfaceVariant
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    }
    val tint = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    }
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(16.dp)
        )
    }
}

// =========================================================================
// 7. InfoHelpIconButton — Ikon '?' Terapung untuk Penjelasan Teknikal
// =========================================================================
@Composable
fun InfoHelpIconButton(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    closeLabel: String = "",
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    var showTooltip by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .size(26.dp)
            .clip(CircleShape)
            .clickable { showTooltip = true },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.HelpOutline,
            contentDescription = title,
            tint = tint,
            modifier = Modifier.size(16.dp)
        )
    }

    if (showTooltip) {
        Dialog(
            onDismissRequest = { showTooltip = false },
            properties = DialogProperties(
                dismissOnBackPress = true,
                dismissOnClickOutside = true
            )
        ) {
            TonalDarkCard(
                accentColor = MaterialTheme.colorScheme.primary,
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { showTooltip = false },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = closeLabel.ifBlank { null },
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

// =========================================================================
// MetricMiniCard — Kad Metrik Bertona AMOLED (Backward-Compatible)
// =========================================================================
@Composable
fun MetricMiniCard(
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    modifier: Modifier = Modifier,
    helpTitle: String? = null,
    helpText: String? = null,
    helpCloseLabel: String = ""
) {
    TonalDarkCard(
        modifier = modifier,
        accentColor = accentColor,
        cornerRadius = 16.dp,
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.16f))
                    .border(1.dp, accentColor.copy(alpha = 0.35f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accentColor,
                    modifier = Modifier.size(15.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (!helpText.isNullOrBlank()) {
                InfoHelpIconButton(
                    title = helpTitle ?: title,
                    description = helpText,
                    closeLabel = helpCloseLabel
                )
            }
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
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// =========================================================================
// LatencySparkBarChart — Graf Bar Latency Langsung (28 Slot)
// =========================================================================
@Composable
fun LatencySparkBarChart(
    logs: List<PingLogEntity>,
    modifier: Modifier = Modifier
) {
    val chronological = logs.take(28).reversed()
    val maxMs = (chronological.filter { it.success && it.latencyMs > 0 }.maxOfOrNull { it.latencyMs } ?: 100)
        .coerceAtLeast(80)

    val emptyColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(74.dp)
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
                    topLeft = Offset(left, size.height - 5.dp.toPx()),
                    size = Size(barWidth, 5.dp.toPx()),
                    cornerRadius = CornerRadius(4f, 4f)
                )
            } else {
                val entry = chronological[logIdx]
                val isLatest = (logIdx == chronological.lastIndex)
                if (!entry.success || entry.latencyMs < 0) {
                    drawRoundRect(
                        color = StatusDangerRed,
                        topLeft = Offset(left, size.height * 0.22f),
                        size = Size(barWidth, size.height * 0.78f),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                } else {
                    val ratio = (entry.latencyMs.toFloat() / maxMs.toFloat()).coerceIn(0.14f, 1f)
                    val h = size.height * ratio
                    val baseColor = when {
                        entry.latencyMs <= 55 -> StatusActiveGreen
                        entry.latencyMs <= 120 -> StatusPeakCyan
                        entry.latencyMs <= 220 -> StatusWarningAmber
                        else -> StatusDangerRed
                    }
                    val color = if (isLatest) baseColor else baseColor.copy(alpha = 0.85f)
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
