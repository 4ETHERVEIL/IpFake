# FakeIP — Ganti IP Publik lewat VPN + Proxy

FakeIP adalah aplikasi Android yang **benar-benar** mengubah IP publik perangkat (Wi-Fi maupun data seluler) dengan cara membuat antarmuka VPN lokal (`tun`) lalu meneruskan seluruh traffic TCP, UDP, dan DNS ke sebuah server proxy pilihanmu (SOCKS5 atau HTTP CONNECT). Tidak butuh root.

> **Konsep penting:** operator seluler tetap memberikan IP-nya ke SIM-mu — aplikasi biasa tidak bisa mengubahnya tanpa perantara. Yang dilakukan FakeIP adalah mengarahkan semua koneksi lewat server proxy, sehingga di mata situs web/aplikasi, IP-mu adalah **IP server proxy tersebut**. Kamu butuh server proxy (milik sendiri paling stabil, atau pakai tombol **Cari** untuk mengambil proxy publik gratis).

## Fitur

- **VPN asli** (`VpnService`): membuat `tun`, mengatur default route IPv4 `0.0.0.0/0`, dan DNS lokal `10.8.0.1`.
- **TCP/IP stack di userspace** (`Tun2Socks`, `TcpSession`): menangani handshake TCP sendiri (SYN-ACK, ACK, flow control) lalu membuka koneksi ke proxy untuk setiap koneksi aplikasi. Tanpa library native/JNI.
- **Dukungan proxy:**
  - SOCKS5 tanpa autentikasi dan dengan username/password (RFC 1928 + 1929), termasuk UDP ASSOCIATE.
  - HTTP CONNECT (dengan Basic auth opsional).
- **DNS anti-bocor:** semua query DNS (port 53) dijawab lewat proxy memakai DNS-over-TCP ke `1.1.1.1` (bisa diganti di Pengaturan), lengkap dengan cache 60 detik.
- **Blokir IPv6 (default aktif):** route IPv6 diarahkan ke `tun` lalu di-drop, jadi aplikasi tidak bisa diam-diam melewati proxy lewat IPv6.
- **Pencari proxy gratis (pool 100+):** mengunduh 17 sumber daftar publik secara paralel, mengambil kuota acak dari tiap sumber, menguji ±1.500 kandidat dengan CONNECT ke `1.1.1.1:443`, lalu menyimpan hingga **160 proxy hidup tercepat** ke pool yang persisten (disimpan di perangkat).
- **Mode IP Acak:** saat aktif, setiap koneksi memilih proxy hidup secara acak dari pool (160 hasil scan + server tersimpan; hingga 4 kandidat dicoba otomatis per koneksi). Saat sudah terhubung, tombol **Acak IP Baru** memutus lalu menyambung ulang lewat proxy lain sehingga IP publik berganti. Jumlah proxy di pool tampil di kartu Mode IP Acak. Memilih server manual otomatis mematikan mode ini.
- **Tambah server manual:** host, port, tipe (SOCKS5/HTTP), nama, username, password.
- **Kartu IP Asli vs IP Sekarang:** IP Sekarang dicek melalui tunnel (request-nya sendiri ikut lewat proxy) sehingga validasi end-to-end.
- **Statistik real-time:** kecepatan/bita turun, bita naik, jumlah koneksi aktif, dan durasi terhubung.
- **Quick Settings Tile** ("FakeIP") untuk connect/disconnect cepat.
- **Auto-connect saat boot** (opsional).
- **Notifikasi foreground** dengan tombol Putuskan.
- UI Compose Material 3 bertema gelap, bahasa Indonesia.

## Cara Pakai

1. Pasang APK debug hasil build (lihat bagian Build).
2. Buka **FakeIP** → ketuk kartu **SERVER**.
3. Pilih server:
   - Ketuk **Cari** untuk memindai proxy publik gratis (butuh internet; bisa 1–3 menit karena ±1.500 kandidat diuji). Hasilnya hingga 160 proxy hidup tersimpan sebagai pool; 25 tercepat ditampilkan untuk dipilih manual, dan semuanya dipakai Mode IP Acak.
   - Atau **Tambah server manual** (misalnya proxy SOCKS5/HTTP milikmu sendiri).
4. Kembali ke beranda → ketuk **Hubungkan** (atau orb daya).
5. Setujui permintaan izin VPN Android saat pertama kali.
6. Setelah status **Terhubung**, kartu **IP Sekarang** akan menampilkan IP proxy (dan **IP Asli** tetap menyimpan IP operator-mu sebelumnya). Buka `whatismyip.com` atau sejenisnya untuk memastikan.
7. Ingin IP berganti-ganti secara acak? Aktifkan **Mode IP Acak** di beranda. Kartu itu menampilkan jumlah proxy di pool (hasil scan + server tersimpan). Setiap koneksi baru akan memilih proxy hidup acak dari pool, dan saat terhubung muncul tombol **Acak IP Baru** untuk mengganti IP ke proxy lain tanpa memutus manual. Memilih server tertentu di tab Server akan mematikan mode ini agar pilihanmu yang dipakai.
8. Untuk memutus, ketuk **Putuskan** atau aksi Putuskan di notifikasi.

## Pengaturan

- **Blokir IPv6** — default aktif; berlaku saat VPN dihubungkan ulang.
- **Auto-connect saat HP menyala** — menyambung otomatis setelah boot jika izin VPN sudah pernah diberikan dan server sudah dipilih.
- **DNS upstream** — alamat IPv4 server DNS yang dihubungi proxy lewat TCP (default `1.1.1.1`). Query dari perangkat tidak pernah dikirim langsung ke DNS operator.
- **MTU** — 1280–1500 (default 1500), memengaruhi ukuran MSS/segmen. Berlaku saat dihubungkan ulang.

## Batasan & Catatan Jujur

- **Proxy gratis publik tidak stabil**, sering lambat, dan bisa mati kapan saja. Untuk pemakaian serius, pakai proxy/VPS sendiri.
- **Proxy publik bisa melihat traffic-mu** (terutama yang tidak terenkripsi). Jangan login ke akun penting saat memakai proxy publik yang tidak kamu percaya. Untuk privasi, gunakan server sendiri.
- **Proxy HTTP tidak mendukung UDP** — traffic UDP (termasuk QUIC) di-drop dan aplikasi akan kembali ke TCP. Proxy SOCKS5 mendukung UDP via UDP ASSOCIATE.
- **Mode IP Acak tetap butuh proxy hidup:** "acak" berarti memilih acak dari pool (hingga 160 proxy hidup hasil scan + server tersimpan) — bukan mengarang alamat IP. Free proxy bisa mati kapan saja; jika banyak yang mati, scan ulang untuk menyegarkan pool. Proxy acak juga bisa berasal dari negara mana saja dan kecepatannya bervariasi.
- **Pool 100+ tidak dijamin setiap saat:** target scan adalah hingga 160 proxy hidup, tapi jumlah nyata bergantung pada berapa banyak proxy publik yang sedang hidup saat scan (biasanya puluhan hingga 150+). Proxy publik bisa mati kapan saja setelah scan.
- **Hanya IPv4** yang ditangani stack ini; IPv6 sengaja diblokir agar tidak bocor.
- Jika proxy menolak `CONNECT` ke port tertentu (mis. HTTP proxy yang hanya mengizinkan 443), koneksi ke port tersebut akan gagal.
- Aplikasi tidak bisa dan tidak mencoba mengubah IP yang diberikan operator ke SIM; ia mengganti IP yang terlihat oleh tujuan dengan memakai proxy.

## Cara Kerja (Teknis)

```
Aplikasi di HP
   │  (semua traffic IPv4 masuk ke tun)
   ▼
VpnService (FakeIpVpnService)  ── 10.8.0.2/32, DNS 10.8.0.1, route 0.0.0.0/0
   ▼
Tun2Socks (membaca paket IP mentah dari tun)
   ├─ TCP  → TcpSession  → Socket ke proxy (protect) → SOCKS5 / HTTP CONNECT → tujuan
   ├─ UDP:53 → DnsProxy  → DNS-over-TCP via proxy ke DNS upstream → balasan UDP
   └─ UDP lain → UdpRelay → SOCKS5 UDP ASSOCIATE (hanya proxy SOCKS5)
```

- Socket milik FakeIP sendiri ke proxy dipanggil `VpnService.protect()` agar tidak kembali masuk ke `tun`.
- Pengecekan IP (`ip-api.com`, cadangan `api.ipify.org`) sengaja **tidak** diproteksi supaya lewat tunnel dan mengembalikan IP proxy.
- IPv6: alamat `fd00:1:fd00:1::2/128` + route `::/0` ditambahkan ke `tun`, lalu paket IPv6 yang masuk langsung dibuang.
- Protokol & checksum IP/TCP/UDP dibangun manual di `Net.kt` (`buildTcp`, `buildUdp`).

## Struktur Project

```
app/src/main/kotlin/com/fakeip/app/
├── MainActivity.kt              # Activity + navigasi 3 layar + izin VPN/notifikasi
├── FakeIpApp.kt
├── core/
│   ├── Net.kt                   # baca/bangun paket IPv4, TCP, UDP + checksum
│   ├── Tun2Socks.kt             # loop pembaca tun, demux TCP/UDP, penerus DNS
│   ├── TcpSession.kt            # satu koneksi TCP proxied (handshake lokal + pump)
│   ├── Socks5.kt                # klien SOCKS5 (no-auth & user/pass, CONNECT, UDP ASSOCIATE)
│   ├── HttpProxy.kt             # klien HTTP CONNECT (Basic auth)
│   ├── DnsProxy.kt              # DNS-over-TCP via proxy + cache
│   ├── UdpRelay.kt              # UDP melalui SOCKS5 UDP ASSOCIATE
│   ├── ProxyConfig.kt           # model server proxy + JSON
│   ├── ProxyPool.kt             # pool acak untuk Mode IP Acak
│   ├── ProxyFetcher.kt          # unduh daftar proxy publik & uji CONNECT paralel
│   ├── IpInfo.kt                # cek IP publik + bendera negara
│   ├── Prefs.kt                 # SharedPreferences
│   └── VpnState.kt              # StateFlow status global
├── service/
│   ├── FakeIpVpnService.kt      # VpnService foreground + notifikasi + statistik
│   ├── FakeIpTileService.kt     # Quick Settings tile
│   └── BootReceiver.kt          # auto-connect saat boot
└── ui/                          # Compose: theme, komponen, Home/Servers/Settings
```

## Build (GitHub Actions)

Workflow sudah tersedia di `.github/workflows/android-build.yml` (JDK 17, Android SDK platform 36 + build-tools 36.0.0, Gradle 8.13, `:app:assembleDebug`, retry otomatis jika Maven membalas HTTP 429).

1. Buat repository GitHub baru, lalu dorong isi folder ini ke branch `main`:
   ```sh
   git init
   git add .
   git commit -m "FakeIP: VPN + proxy userspace TCP/IP stack"
   git branch -M main
   git remote add origin https://github.com/<username>/<repo>.git
   git push -u origin main
   ```
2. Buka tab **Actions** → workflow **Android Build** akan berjalan otomatis (atau klik **Run workflow**).
3. Setelah selesai, unduh artifact **fakeip-debug-apk** berisi `app-debug.apk`, lalu pasang di HP (izinkan "Install unknown apps").

### Build Lokal (opsional)

Dengan JDK 17, Android SDK (platform 36, build-tools 36.0.0), dan Gradle 8.13:

```sh
gradle --no-daemon :app:assembleDebug
```

APK debug ada di `app/build/outputs/apk/debug/app-debug.apk`.
