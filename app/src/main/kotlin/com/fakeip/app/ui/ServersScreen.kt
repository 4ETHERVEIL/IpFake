package com.fakeip.app.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fakeip.app.core.ProxyConfig
import com.fakeip.app.core.ProxyType
import com.fakeip.app.ui.theme.Palette

@Composable
fun ServersScreen(
    servers: List<ProxyConfig>,
    selected: ProxyConfig?,
    scanning: Boolean,
    scanStatus: String,
    results: List<ProxyConfig>,
    onBack: () -> Unit,
    onPick: (ProxyConfig) -> Unit,
    onDelete: (ProxyConfig) -> Unit,
    onAdd: (ProxyConfig) -> Unit,
    onScan: () -> Unit,
) {
    var showDialog by remember { mutableStateOf(false) }

    AppBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(12.dp))
            BackHeader("Server Proxy", "Pilih, cari, atau tambah manual", onBack)
            Spacer(Modifier.height(16.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                GlassCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "Proxy Gratis",
                                color = Palette.Text,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "Uji ±1.500 kandidat dari 17 sumber publik, lalu simpan hingga 160 proxy hidup tercepat untuk dipilih atau dipakai Mode IP Acak.",
                                color = Palette.Muted,
                                fontSize = 12.sp,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Button(
                            onClick = onScan,
                            enabled = !scanning,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Palette.Green,
                                contentColor = Color(0xFF03150D),
                                disabledContainerColor = Palette.CardHi,
                                disabledContentColor = Palette.Muted,
                            ),
                        ) {
                            if (scanning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    color = Palette.Muted,
                                    strokeWidth = 2.dp,
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                text = if (scanning) "Mencari…" else "Cari",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                            )
                        }
                    }
                    if (scanning) {
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = Palette.Green,
                            trackColor = Palette.Line,
                        )
                    }
                    if (scanStatus.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(scanStatus, color = Palette.Muted, fontSize = 11.sp)
                    }
                }

                if (results.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    SectionLabel("Hasil scan · ${results.size} hidup")
                    results.take(25).forEach { proxy ->
                        ProxyRow(
                            proxy = proxy,
                            selected = false,
                            badge = "${proxy.latencyMs} ms",
                            onClick = { onPick(proxy) },
                            onDelete = null,
                        )
                    }
                    if (results.size > 25) {
                        Text(
                            text = "+${results.size - 25} proxy hidup lainnya tersimpan di pool Mode IP Acak.",
                            color = Palette.Dim,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))
                SectionLabel("Tersimpan · ${servers.size}")
                if (servers.isEmpty()) {
                    GlassCard {
                        Text(
                            text = "Belum ada server tersimpan. Ketuk \"Cari\" untuk mencari proxy gratis, atau tambah server SOCKS5 / HTTP milikmu sendiri.",
                            color = Palette.Muted,
                            fontSize = 12.sp,
                        )
                    }
                }
                servers.forEach { proxy ->
                    val isSelected = selected != null &&
                        selected.host == proxy.host &&
                        selected.port == proxy.port &&
                        selected.type == proxy.type
                    ProxyRow(
                        proxy = proxy,
                        selected = isSelected,
                        badge = null,
                        onClick = { onPick(proxy) },
                        onDelete = { onDelete(proxy) },
                    )
                }

                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = { showDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Palette.Line),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.Text),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Tambah server manual", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }

                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showDialog) {
        AddServerDialog(
            onDismiss = { showDialog = false },
            onConfirm = { proxy ->
                showDialog = false
                onAdd(proxy)
            },
        )
    }
}

@Composable
private fun ProxyRow(
    proxy: ProxyConfig,
    selected: Boolean,
    badge: String?,
    onClick: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) Palette.CardHi else Palette.Card)
            .border(
                width = 1.dp,
                color = if (selected) Palette.Green.copy(alpha = 0.5f) else Palette.Line,
                shape = RoundedCornerShape(18.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val socks = proxy.type == ProxyType.SOCKS5
        val accent = if (socks) Palette.Green else Palette.Blue
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(accent.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = proxy.type.label,
                color = accent,
                fontSize = 9.sp,
                fontWeight = FontWeight.ExtraBold,
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp)
        ) {
            Text(
                text = proxy.endpoint,
                color = Palette.Text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val sub = listOfNotNull(
                proxy.name.takeIf { it.isNotBlank() },
                proxy.country.takeIf { it.isNotBlank() },
                badge ?: proxy.latencyMs.takeIf { it > 0 }?.let { "$it ms" },
            ).joinToString(" · ").ifBlank { "Proxy ${proxy.type.label}" }
            Text(
                text = sub,
                color = Palette.Dim,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = "Terpilih",
                tint = Palette.Green,
                modifier = Modifier.size(18.dp),
            )
        } else if (onDelete != null) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onDelete),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = "Hapus",
                    tint = Palette.Dim,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}

@Composable
private fun TypeChip(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) Palette.Green.copy(alpha = 0.15f) else Palette.CardHi)
            .border(
                width = 1.dp,
                color = if (active) Palette.Green else Palette.Line,
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (active) Palette.Green else Palette.Muted,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    number: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, fontSize = 12.sp) },
        singleLine = true,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (number) KeyboardType.Number else KeyboardType.Text,
        ),
        textStyle = TextStyle(fontSize = 14.sp, color = Palette.Text),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Palette.Green,
            unfocusedBorderColor = Palette.Line,
            focusedLabelColor = Palette.Green,
            unfocusedLabelColor = Palette.Dim,
            cursorColor = Palette.Green,
            focusedTextColor = Palette.Text,
            unfocusedTextColor = Palette.Text,
        ),
    )
}

@Composable
private fun AddServerDialog(
    onDismiss: () -> Unit,
    onConfirm: (ProxyConfig) -> Unit,
) {
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("1080") }
    var type by remember { mutableStateOf(ProxyType.SOCKS5) }
    var name by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Palette.Card,
        titleContentColor = Palette.Text,
        textContentColor = Palette.Muted,
        title = { Text("Tambah Server Manual", fontWeight = FontWeight.Bold, fontSize = 18.sp) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TypeChip("SOCKS5", type == ProxyType.SOCKS5, Modifier.weight(1f)) {
                        type = ProxyType.SOCKS5
                    }
                    TypeChip("HTTP", type == ProxyType.HTTP, Modifier.weight(1f)) {
                        type = ProxyType.HTTP
                    }
                }
                Field("Host / IP", host, { host = it; error = null }, Modifier.fillMaxWidth())
                Field(
                    "Port",
                    port,
                    { port = it.filter { c -> c.isDigit() }.take(5); error = null },
                    Modifier.fillMaxWidth(),
                    number = true,
                )
                Field("Nama (opsional)", name, { name = it }, Modifier.fillMaxWidth())
                Field("Username (opsional)", user, { user = it }, Modifier.fillMaxWidth())
                Field("Password (opsional)", pass, { pass = it }, Modifier.fillMaxWidth())
                if (error != null) {
                    Text(error ?: "", color = Palette.Red, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val h = host.trim()
                val p = port.toIntOrNull()
                if (h.isBlank()) {
                    error = "Host wajib diisi"
                } else if (p == null || p !in 1..65535) {
                    error = "Port harus 1–65535"
                } else {
                    onConfirm(
                        ProxyConfig(
                            host = h,
                            port = p,
                            type = type,
                            name = name.trim(),
                            user = user.trim(),
                            pass = pass,
                        )
                    )
                }
            }) {
                Text("Simpan", color = Palette.Green, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal", color = Palette.Muted)
            }
        },
    )
}
