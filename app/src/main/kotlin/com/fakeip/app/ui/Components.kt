package com.fakeip.app.ui

import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fakeip.app.core.VpnStatus
import com.fakeip.app.ui.theme.Palette
import java.util.Locale

fun formatBytes(v: Long): String {
    if (v < 1024) return "$v B"
    val units = arrayOf("KB", "MB", "GB")
    var value = v.toDouble()
    var i = -1
    while (value >= 1024 && i < units.lastIndex) {
        value /= 1024
        i++
    }
    return String.format(Locale.US, if (value >= 100) "%.0f %s" else "%.1f %s", value, units[i])
}

fun formatDuration(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
    else String.format(Locale.US, "%02d:%02d", m, sec)
}

@Composable
fun AppBackground(content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF0B1526), Palette.Bg)))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val glow = Offset(size.width * 0.5f, size.height * 0.30f)
            val radius = size.width * 0.85f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Palette.Green.copy(alpha = 0.09f), Color.Transparent),
                    center = glow,
                    radius = radius,
                ),
                radius = radius,
                center = glow,
            )
            val glow2 = Offset(size.width * 0.95f, size.height * 0.85f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Palette.Blue.copy(alpha = 0.07f), Color.Transparent),
                    center = glow2,
                    radius = radius,
                ),
                radius = radius,
                center = glow2,
            )
        }
        content()
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    padding: Dp = 16.dp,
    borderColor: Color = Palette.Line,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(Palette.Card)
            .border(1.dp, borderColor, RoundedCornerShape(22.dp))
            .padding(padding),
        content = content,
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        color = Palette.Dim,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.4.sp,
        modifier = modifier,
    )
}

@Composable
fun BackHeader(title: String, subtitle: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Palette.CardHi)
                .border(1.dp, Palette.Line, RoundedCornerShape(14.dp))
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(18.dp)) {
                val w = size.width
                val stroke = 2.2.dp.toPx()
                drawLine(
                    color = Palette.Text,
                    start = Offset(w * 0.68f, w * 0.12f),
                    end = Offset(w * 0.30f, w * 0.5f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Palette.Text,
                    start = Offset(w * 0.30f, w * 0.5f),
                    end = Offset(w * 0.68f, w * 0.88f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
        }
        Column(modifier = Modifier.padding(start = 14.dp)) {
            Text(title, color = Palette.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Palette.Muted, fontSize = 12.sp)
        }
    }
}

@Composable
fun PowerOrb(
    status: VpnStatus,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = status == VpnStatus.CONNECTED || status == VpnStatus.CONNECTING
    val accent = when (status) {
        VpnStatus.CONNECTED -> Palette.Green
        VpnStatus.CONNECTING, VpnStatus.DISCONNECTING -> Palette.Amber
        VpnStatus.ERROR -> Palette.Red
        else -> Palette.Dim
    }
    val transition = rememberInfiniteTransition(label = "orb")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse",
    )
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "spin",
    )

    Box(modifier = modifier.size(232.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = center
            val maxR = size.minDimension / 2f

            // Outer pulse rings
            if (active) {
                val phase = if (status == VpnStatus.CONNECTED) pulse else spin
                val r1 = maxR * (0.64f + 0.36f * phase)
                drawCircle(
                    color = accent.copy(alpha = (1f - phase) * 0.38f),
                    radius = r1,
                    center = c,
                    style = Stroke(width = 2.dp.toPx()),
                )
                val p2 = (phase + 0.5f) % 1f
                val r2 = maxR * (0.64f + 0.36f * p2)
                drawCircle(
                    color = accent.copy(alpha = (1f - p2) * 0.24f),
                    radius = r2,
                    center = c,
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }

            // Static orbit line
            drawCircle(
                color = Palette.Line,
                radius = maxR * 0.66f,
                center = c,
                style = Stroke(width = 1.5.dp.toPx()),
            )

            // Soft glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = if (active) 0.32f else 0.10f), Color.Transparent),
                    center = c,
                    radius = maxR * 0.66f,
                ),
                radius = maxR * 0.66f,
                center = c,
            )

            // Inner disc
            val discR = maxR * 0.50f
            drawCircle(
                brush = Brush.linearGradient(
                    colors = if (active) {
                        listOf(accent.copy(alpha = 0.30f), accent.copy(alpha = 0.05f))
                    } else {
                        listOf(Color(0xFF17243B), Color(0xFF0A1322))
                    },
                    start = Offset(c.x - discR, c.y - discR),
                    end = Offset(c.x + discR, c.y + discR),
                ),
                radius = discR,
                center = c,
            )
            drawCircle(
                color = accent.copy(alpha = if (active) 0.95f else 0.35f),
                radius = discR,
                center = c,
                style = Stroke(width = 2.dp.toPx()),
            )

            // Power glyph
            val glyph = maxR * 0.19f
            val glyphColor = if (active) accent else Palette.Muted
            drawArc(
                color = glyphColor,
                startAngle = -52f,
                sweepAngle = 284f,
                useCenter = false,
                topLeft = Offset(c.x - glyph, c.y - glyph * 0.92f),
                size = Size(glyph * 2f, glyph * 2f),
                style = Stroke(width = maxR * 0.085f, cap = StrokeCap.Round),
            )
            drawLine(
                color = glyphColor,
                start = Offset(c.x, c.y - glyph * 1.18f),
                end = Offset(c.x, c.y - glyph * 0.02f),
                strokeWidth = maxR * 0.085f,
                cap = StrokeCap.Round,
            )
        }
        Box(
            modifier = Modifier
                .size(232.dp)
                .clip(CircleShape)
                .clickable(onClick = onClick)
        )
    }
}

@Composable
fun StatTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Palette.Card)
            .border(1.dp, Palette.Line, RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Text(
                text = label.uppercase(),
                color = Palette.Dim,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.1.sp,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
        Text(
            text = value,
            color = Palette.Text,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun EmptyRow(modifier: Modifier = Modifier, text: String = "—") {
    Box(
        modifier = modifier.height(1.dp)
    ) { Text(text) }
}
