package com.fakeip.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fakeip.app.ui.theme.Palette

@Composable
fun SettingsScreen(
    blockIpv6: Boolean,
    autoConnect: Boolean,
    dnsUpstream: String,
    mtu: Int,
    onBack: () -> Unit,
    onBlockIpv6: (Boolean) -> Unit,
    onAutoConnect: (Boolean) -> Unit,
    onSaveNetwork: (dns: String, mtu: Int) -> Unit,
) {
    var dns by remember(dnsUpstream) { mutableStateOf(dnsUpstream) }
    var mtuText by remember(mtu) { mutableStateOf(mtu.toString()) }
    var message by remember { mutableStateOf<String?>(null) }
    var ipv6 by remember(blockIpv6) { mutableStateOf(blockIpv6) }
    var auto by remember(autoConnect) { mutableStateOf(autoConnect) }

    AppBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(12.dp))
            BackHeader("Pengaturan", "Perilaku tunnel & jaringan", onBack)
            Spacer(Modifier.height(16.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassCard {
                    SectionLabel("Koneksi")
                    Spacer(Modifier.height(6.dp))
                    ToggleRow(
                        title = "Blokir IPv6",
                        subtitle = "Cegah aplikasi bocor lewat IPv6 saat VPN aktif",
                        checked = ipv6,
                        onChange = {
                            ipv6 = it
                            onBlockIpv6(it)
                        },
                    )
                    Spacer(Modifier.height(4.dp))
                    ToggleRow(
                        title = "Auto-connect saat HP menyala",
                        subtitle = "Sambungkan otomatis setelah boot jika server sudah dipilih",
                        checked = auto,
                        onChange = {
                            auto = it
                            onAutoConnect(it)
                        },
                    )
                }

                GlassCard {
                    SectionLabel("DNS & MTU")
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Semua query DNS diteruskan lewat proxy (DNS-over-TCP), jadi tidak ada kebocoran ke operator.",
                        color = Palette.Muted,
                        fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = dns,
                            onValueChange = { dns = it.trim(); message = null },
                            label = { Text("DNS upstream", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1.4f),
                            shape = RoundedCornerShape(12.dp),
                            textStyle = TextStyle(fontSize = 14.sp, color = Palette.Text),
                            colors = fieldColors(),
                        )
                        OutlinedTextField(
                            value = mtuText,
                            onValueChange = { mtuText = it.filter { c -> c.isDigit() }.take(4); message = null },
                            label = { Text("MTU", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            textStyle = TextStyle(fontSize = 14.sp, color = Palette.Text),
                            colors = fieldColors(),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = {
                                val m = mtuText.toIntOrNull()
                                val host = dns.trim()
                                when {
                                    host.isBlank() -> message = "DNS tidak boleh kosong"
                                    m == null || m !in 1280..1500 -> message = "MTU harus 1280–1500"
                                    host.split('.').size != 4 -> message = "Isi DNS dengan alamat IPv4, mis. 1.1.1.1"
                                    else -> {
                                        onSaveNetwork(host, m)
                                        message = "Tersimpan · berlaku saat VPN dihubungkan ulang"
                                    }
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Palette.Green,
                                contentColor = Color(0xFF03150D),
                            ),
                        ) {
                            Text("Simpan", color = Color(0xFF03150D), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        if (message != null) {
                            Text(
                                text = message ?: "",
                                color = if (message!!.startsWith("Tersimpan")) Palette.Green else Palette.Red,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }

                GlassCard {
                    SectionLabel("Cara Kerja")
                    Spacer(Modifier.height(8.dp))
                    ExplainItem(
                        "1",
                        "FakeIP membuat antarmuka VPN lokal di HP-mu lalu mengarahkan semua traffic aplikasi ke sana — bekerja sama di Wi-Fi maupun data seluler.",
                    )
                    ExplainItem(
                        "2",
                        "Setiap koneksi TCP, UDP, dan DNS diteruskan ke server proxy (SOCKS5 / HTTP CONNECT) yang kamu pilih. Di mata situs web, IP-mu adalah IP server proxy itu.",
                    )
                    ExplainItem(
                        "3",
                        "Karena itu kamu butuh server proxy: aplikasi tidak bisa mengganti IP operator sendirian tanpa perantara. Pilih server sendiri (paling stabil) atau pakai tombol Cari untuk proxy publik gratis.",
                    )
                    ExplainItem(
                        "4",
                        "DNS juga lewat proxy, dan IPv6 diblokir secara default agar tidak ada traffic yang lolos diam-diam.",
                    )
                }

                GlassCard {
                    SectionLabel("Tentang")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "FakeIP 1.0.0",
                        color = Palette.Text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "VPN tun + userspace TCP/IP stack yang ditulis native di aplikasi ini. Tanpa root.",
                        color = Palette.Muted,
                        fontSize = 12.sp,
                    )
                }

                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Palette.Green,
    unfocusedBorderColor = Palette.Line,
    focusedLabelColor = Palette.Green,
    unfocusedLabelColor = Palette.Dim,
    cursorColor = Palette.Green,
    focusedTextColor = Palette.Text,
    unfocusedTextColor = Palette.Text,
)

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(title, color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Palette.Muted, fontSize = 12.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ExplainItem(number: String, text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        Text(
            text = number,
            color = Palette.Green,
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Palette.Green.copy(alpha = 0.12f))
                .border(0.5.dp, Palette.Green.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                .padding(horizontal = 7.dp, vertical = 2.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = text,
            color = Palette.Muted,
            fontSize = 12.sp,
        )
    }
}
