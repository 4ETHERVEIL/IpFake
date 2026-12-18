package com.fakeip.app.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fakeip.app.core.IpInfo
import com.fakeip.app.core.ProxyConfig
import com.fakeip.app.core.VpnStatus
import com.fakeip.app.ui.theme.Palette
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    status: VpnStatus,
    server: ProxyConfig?,
    publicIp: IpInfo?,
    originalIp: IpInfo?,
    connectedAt: Long,
    rx: Long,
    tx: Long,
    connections: Int,
    error: String?,
    randomIp: Boolean,
    poolCount: Int,
    onRandomIpChange: (Boolean) -> Unit,
    onRotate: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onOpenServers: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismissError: () -> Unit,
) {
    val connected = status == VpnStatus.CONNECTED
    val busy = status == VpnStatus.CONNECTING || status == VpnStatus.DISCONNECTING

    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(connected) {
        while (connected) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    val elapsed = if (connected && connectedAt > 0) (now - connectedAt).coerceAtLeast(0) else 0

    AppBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .systemBarsPadding()
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(12.dp))
            HomeHeader(onOpenSettings)
            Spacer(Modifier.height(2.dp))

            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                PowerOrb(
                    status = status,
                    onClick = {
                        if (connected || status == VpnStatus.CONNECTING) onDisconnect()
                        else if (!busy) onConnect()
                    },
                )
            }

            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = statusTitle(status),
                    color = statusColor(status),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = when (status) {
                        VpnStatus.CONNECTED -> "Terlindungi · ${formatDuration(elapsed)}"
                        VpnStatus.CONNECTING -> "Menyiapkan tunnel ke proxy…"
                        VpnStatus.DISCONNECTING -> "Memutus koneksi…"
                        VpnStatus.ERROR -> "Periksa pesan di bawah lalu coba lagi"
                        else -> "Ketuk tombol untuk mengganti IP"
                    },
                    color = Palette.Muted,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                )
            }

            if (error != null) {
                Spacer(Modifier.height(12.dp))
                ErrorBanner(error, onDismissError)
            }

            Spacer(Modifier.height(18.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IpCard(
                    title = "IP Asli",
                    info = originalIp,
                    accent = Palette.Blue,
                    placeholder = "—",
                    modifier = Modifier.weight(1f),
                )
                IpCard(
                    title = "IP Sekarang",
                    info = publicIp,
                    accent = if (connected) Palette.Green else Palette.Dim,
                    placeholder = when {
                        connected && publicIp == null -> "Mengecek…"
                        connected -> "—"
                        else -> "Nonaktif"
                    },
                    modifier = Modifier.weight(1f),
                    highlight = connected,
                )
            }

            Spacer(Modifier.height(12.dp))
            ServerCard(server, onOpenServers)

            Spacer(Modifier.height(12.dp))
            RandomIpCard(
                active = randomIp,
                poolCount = poolCount,
                canToggle = !busy,
                onChange = onRandomIpChange,
            )

            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile("Unduh", formatBytes(rx), Palette.Green, Modifier.weight(1f))
                StatTile("Unggah", formatBytes(tx), Palette.Blue, Modifier.weight(1f))
                StatTile("Koneksi", connections.toString(), Palette.Violet, Modifier.weight(1f))
            }

            Spacer(Modifier.height(18.dp))
            if (connected && randomIp) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onRotate,
                        modifier = Modifier
                            .weight(1f)
                            .height(58.dp),
                        shape = RoundedCornerShape(18.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Palette.Green,
                            contentColor = Color(0xFF03150D),
                        ),
                    ) {
                        Text("Acak IP Baru", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = onDisconnect,
                        modifier = Modifier
                            .weight(1f)
                            .height(58.dp),
                        shape = RoundedCornerShape(18.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Palette.CardHi,
                            contentColor = Palette.Red,
                        ),
                    ) {
                        Text("Putuskan", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                Button(
                    onClick = {
                        if (connected || status == VpnStatus.CONNECTING) onDisconnect() else onConnect()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp),
                    shape = RoundedCornerShape(18.dp),
                    enabled = status != VpnStatus.DISCONNECTING,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (connected) Palette.CardHi else Palette.Green,
                        contentColor = if (connected) Palette.Red else Color(0xFF03150D),
                        disabledContainerColor = Palette.CardHi,
                        disabledContentColor = Palette.Muted,
                    ),
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = if (status == VpnStatus.CONNECTING) Color(0xFF03150D) else Palette.Amber,
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(
                        text = when (status) {
                            VpnStatus.CONNECTED -> "Putuskan"
                            VpnStatus.CONNECTING -> "Menghubungkan…"
                            VpnStatus.DISCONNECTING -> "Memutuskan…"
                            else -> "Hubungkan"
                        },
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

private fun statusTitle(status: VpnStatus): String = when (status) {
    VpnStatus.CONNECTED -> "Terhubung"
    VpnStatus.CONNECTING -> "Menghubungkan…"
    VpnStatus.DISCONNECTING -> "Memutuskan…"
    VpnStatus.ERROR -> "Gagal"
    else -> "Tidak Terhubung"
}

private fun statusColor(status: VpnStatus): Color = when (status) {
    VpnStatus.CONNECTED -> Palette.Green
    VpnStatus.CONNECTING, VpnStatus.DISCONNECTING -> Palette.Amber
    VpnStatus.ERROR -> Palette.Red
    else -> Palette.Text
}

@Composable
private fun HomeHeader(onOpenSettings: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(Palette.Green, Palette.Blue))),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(26.dp)) {
                val c = center
                val r = size.minDimension * 0.36f
                val stroke = 1.8.dp.toPx()
                drawCircle(
                    color = Color(0xFF04140E),
                    radius = r,
                    center = c,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke),
                )
                drawLine(
                    color = Color(0xFF04140E),
                    start = Offset(c.x - r * 0.78f, c.y + r * 0.78f),
                    end = Offset(c.x + r * 0.78f, c.y - r * 0.78f),
                    strokeWidth = stroke * 1.7f,
                    cap = StrokeCap.Round,
                )
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp)
        ) {
            Text("FakeIP", color = Palette.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Text("Ganti IP · Wi-Fi & Data", color = Palette.Muted, fontSize = 12.sp)
        }
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Palette.Card)
                .border(1.dp, Palette.Line, RoundedCornerShape(14.dp))
                .clickable(onClick = onOpenSettings),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Settings,
                contentDescription = "Pengaturan",
                tint = Palette.Muted,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun ErrorBanner(message: String, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Palette.Red.copy(alpha = 0.12f))
            .border(1.dp, Palette.Red.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = message,
            color = Palette.Red,
            fontSize = 12.sp,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "Tutup",
            color = Palette.Red,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clickable(onClick = onDismiss)
                .padding(start = 10.dp),
        )
    }
}

@Composable
private fun IpCard(
    title: String,
    info: IpInfo?,
    accent: Color,
    placeholder: String,
    modifier: Modifier = Modifier,
    highlight: Boolean = false,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (highlight) Palette.CardHi else Palette.Card)
            .border(
                width = 1.dp,
                color = if (highlight) accent.copy(alpha = 0.45f) else Palette.Line,
                shape = RoundedCornerShape(20.dp),
            )
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Text(
                text = title.uppercase(),
                color = Palette.Muted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.1.sp,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (info != null && info.flag.isNotEmpty()) {
                Text(info.flag, fontSize = 18.sp)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = info?.ip ?: placeholder,
                color = if (info != null) Palette.Text else Palette.Dim,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = info?.place?.takeIf { it.isNotBlank() } ?: " ",
            color = Palette.Muted,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = info?.isp?.takeIf { it.isNotBlank() } ?: " ",
            color = Palette.Dim,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RandomIpCard(
    active: Boolean,
    poolCount: Int,
    canToggle: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val accent = if (active) Palette.Green else Palette.Violet
    val subtitle = when {
        active && poolCount == 0 -> "Aktif · belum ada proxy, scan dulu di tab Server"
        active -> "Aktif · pool $poolCount proxy · acak tiap koneksi"
        poolCount > 0 -> "Pool $poolCount proxy · acak tiap kali terhubung"
        else -> "Pilih proxy hidup acak tiap kali terhubung"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(if (active) Palette.CardHi else Palette.Card)
            .border(
                width = 1.dp,
                color = if (active) Palette.Green.copy(alpha = 0.42f) else Palette.Line,
                shape = RoundedCornerShape(20.dp),
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(accent.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(20.dp)) {
                val w = size.width
                val h = size.height
                val stroke = 1.9.dp.toPx()
                drawLine(
                    color = accent,
                    start = Offset(w * 0.10f, h * 0.28f),
                    end = Offset(w * 0.60f, h * 0.72f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = accent,
                    start = Offset(w * 0.10f, h * 0.72f),
                    end = Offset(w * 0.60f, h * 0.28f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = accent,
                    start = Offset(w * 0.62f, h * 0.28f),
                    end = Offset(w * 0.90f, h * 0.28f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = accent,
                    start = Offset(w * 0.62f, h * 0.72f),
                    end = Offset(w * 0.90f, h * 0.72f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            Text(
                text = "Mode IP Acak",
                color = Palette.Text,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = subtitle,
                color = when {
                    active && poolCount == 0 -> Palette.Amber
                    active -> Palette.Green.copy(alpha = 0.85f)
                    else -> Palette.Muted
                },
                fontSize = 11.sp,
            )
        }
        Switch(
            checked = active,
            onCheckedChange = onChange,
            enabled = canToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF03150D),
                checkedTrackColor = Palette.Green,
                checkedBorderColor = Palette.Green,
                uncheckedThumbColor = Palette.Muted,
                uncheckedTrackColor = Palette.CardHi,
                uncheckedBorderColor = Palette.Line,
                disabledCheckedThumbColor = Palette.Dim,
                disabledCheckedTrackColor = Palette.Green.copy(alpha = 0.35f),
                disabledCheckedBorderColor = Color.Transparent,
                disabledUncheckedThumbColor = Palette.Dim,
                disabledUncheckedTrackColor = Palette.CardHi,
                disabledUncheckedBorderColor = Palette.Line,
            ),
        )
    }
}

@Composable
private fun ServerCard(server: ProxyConfig?, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Palette.Card)
            .border(1.dp, Palette.Line, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Palette.Green.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = server?.type?.label ?: "—",
                color = Palette.Green,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.4.sp,
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            Text(
                text = "SERVER",
                color = Palette.Dim,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.3.sp,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = server?.label ?: "Belum ada server",
                color = if (server != null) Palette.Text else Palette.Muted,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = server?.let {
                    "${it.type.label} · ${it.endpoint}" + if (it.latencyMs > 0) " · ${it.latencyMs} ms" else ""
                } ?: "Ketuk untuk memilih atau mencari proxy",
                color = Palette.Dim,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Canvas(modifier = Modifier.size(18.dp)) {
            val w = size.width
            val stroke = 2.dp.toPx()
            drawLine(
                color = Palette.Dim,
                start = Offset(w * 0.30f, w * 0.12f),
                end = Offset(w * 0.68f, w * 0.5f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = Palette.Dim,
                start = Offset(w * 0.68f, w * 0.5f),
                end = Offset(w * 0.30f, w * 0.88f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }
}
