<div align="center">
  <img src="assets/termon-logo.png" alt="Logo Termon" width="124" height="124" />
  <h1>Termon</h1>
  <p><strong>Asisten AI lokal ber-sandbox, Game Space, pemantau performa real-time, dan toolkit keamanan dalam satu aplikasi Android.</strong></p>
  <p>
    <img src="https://img.shields.io/badge/Android-8.0%20--%2016-18181b?style=flat-square" alt="Android 8-16" />
    <img src="https://img.shields.io/badge/Mode-Non--Root%20%7C%20Shizuku%20%7C%20Root-18181b?style=flat-square" alt="Mode Akses" />
    <img src="https://img.shields.io/badge/AI-100%25%20BYOK-18181b?style=flat-square" alt="100% BYOK" />
    <img src="https://img.shields.io/badge/License-MIT-0ea5e9?style=flat-square" alt="MIT License" />
    <a href="https://sociabuzz.com/dzul019/tribe"><img src="https://img.shields.io/badge/Dukung%20via-SociaBuzz%20(QRIS%20%26%20Global)-16a34a?style=flat-square" alt="Dukung Termon" /></a>
  </p>
</div>

Termon menyatukan kontrol performa perangkat, ruang bermain game, alat audit keamanan, dan asisten AI modern ke dalam satu aplikasi native yang tetap ringan di perangkat RAM 3 GB. Setiap angka suhu, RAM, dan FPS dibaca langsung dari sistem, sementara seluruh kunci API dan riwayat percakapan disimpan terenkripsi lokal di perangkatmu tanpa server perantara.

## Apa Saja yang Bisa Dilakukan Termon

### Asisten AI, 5-Worker Paralel & Sandbox Kode
- **100% BYOK Multi-Provider:** Sambungkan API key pribadimu dari **Gemini, OpenAI, Claude, Groq, OpenRouter, DeepSeek**, atau endpoint OpenAI-compatible lain. Mendukung **Prompt Caching** dan cache hasil tool agar penggunaan token lebih hemat dan respons lebih cepat.
- **5 Sub-Agent Paralel:** Tugas riset kode, pencarian web, eksplorasi GitHub, analisis URL, atau multi-sudut pandang dieksekusi serentak di 5 worker paralel lalu dirangkum otomatis.
- **Sandbox Kode Terisolasi:** Setiap sesi obrolan punya ruang kerja file sendiri untuk baca, tulis, `patch`, `grep`, `outline`, cek sintaks lokal, backup & `rollback`, inspeksi ZIP, sampai `gh_pull` dan `gh_push` langsung ke repositori GitHub.
- **Sistem Skill `@tag` Terproteksi:** Tambahkan instruksi kustom yang hanya dimuat saat dipanggil dengan `@nama-skill`. Setiap skill dipindai otomatis terhadap 9 kategori ancaman sebelum boleh aktif.
- **Suara & Narasi Natural:** Mendukung pesan suara dan pembacaan jawaban lewat Edge Neural TTS streaming dengan fallback otomatis ke suara perangkat saat offline.

### AI Layar (Vision & Aksesibilitas)
- **Membaca & Mengoperasikan Layar:** Dengan izin Aksesibilitas, AI dapat memahami tampilan layar yang sedang terbuka, memilih elemen UI terindeks, mengetik, menggulir, dan memverifikasi hasil aksinya langkah demi langkah.
- **Model Pendamping Terpisah:** Kamu bisa memasang API/model khusus untuk tugas layar agar kuota model chat utamamu tetap awet.
- **Hemat RAM & Kuota:** Menggunakan deteksi perubahan layar berbasis hash 64-bit, cache frame screenshot 4 detik, dan kompresi JPEG ter-downsample agar tetap mulus di HP RAM kecil.

### Game Space, Sidebar & Kontrol Performa
- **HUD & Sidebar In-Game:** Tampilkan FPS asli, suhu CPU/GPU/baterai, penggunaan RAM, dan latensi ping langsung di atas game.
- **Alat In-Game Non-Root:**
  - **Crosshair Pro** dengan 5 gaya bidikan, 5 warna kontras tinggi, kalibrasi X/Y, dan pengunci koordinat layar fisik.
  - **Audio EQ (Footstep Boost)** berbasis `Equalizer` + `LoudnessEnhancer` untuk memperjelas langkah kaki di game FPS.
  - **Filter Visual** (Terang Malam, Hangat Anti-Lelah, Kontras Tajam, Redup AMOLED), **Kunci Tepi (Anti-Mistouch)**, dan **Mode AFK** hemat daya.
- **Jendela Melayang (VirtualDisplay Popup):** Buka aplikasi chat atau browser dalam jendela kecil melayang saat bermain lewat Shizuku atau Root.
- **Per-Game Resolution Downscale & Refresh Rate:** Turunkan skala render GPU khusus per game di Android 12+ dan atur Hz layar secara otomatis saat masuk dan keluar game.
- **Penjaga Baterai, Suhu & Boot Animation:** Alarm Cas otomatis berhenti saat kabel dicabut, Thermal Guard untuk pendinginan cepat, **Bypass Charging** (Root) lengkap dengan watchdog pemulihan otomatis, serta kustomisasi `bootanimation.zip` (Root).

### Keamanan & Jaringan
- **Mode Non-Root:** Uji Ping & DNS, inspeksi Port Lokal Aktif, pintasan Private DNS pemblokir iklan, audit izin sensitif aplikasi, deteksi aplikasi sideload, dan penghapus metadata lokasi (EXIF) foto sebelum dibagikan.
- **Mode Root:** Pemblokir iklan berbasis Hosts sistem, whitelist domain, firewall per-aplikasi, dan pemantau koneksi aktif.

## Kemampuan Berdasarkan Mode Akses

| Mode Akses | Fitur yang Langsung Jalan |
| :--- | :--- |
| **Non-Root (Standar)** | Pemantau suhu/RAM/CPU, Crosshair Pro, Audio EQ, Filter Visual, Live Ping, Kunci Tepi, Mode AFK, Alarm Cas, Audit Keamanan & EXIF Cleaner, AI Agent 5-Worker, AI Sandbox, dan AI Layar. |
| **Shizuku** | Semua fitur Standar ditambah pembaca FPS layar asli, Per-Game Resolution Downscale, kontrol Refresh Rate, Jendela Melayang VirtualDisplay, trim memori, dan pembekuan aplikasi latar. |
| **Root** | Semua fitur di atas ditambah kontrol Governor CPU/GPU, I/O scheduler, TCP/BBR, Bypass Charging ber-watchdog, Custom Boot Animation, Hosts AdBlock, dan Firewall Per-Aplikasi. |

## Cara Instalasi

1. Buka halaman **Releases** di sisi kanan repositori ini dan unduh file `Termon-v1.0.2-release.apk` terbaru.
2. Instal APK di perangkat Android 8.0+ (`arm64-v8a` / `armeabi-v7a`).
3. Jalankan Termon langsung di mode **Non-Root**, atau hubungkan **Shizuku** / berikan akses **Root** untuk membuka fitur tingkat lanjut.
4. Untuk memakai Asisten AI, buka **Pengaturan AI** dan masukkan API key dari provider pilihanmu.

## Dukung Pengembangan Termon

Termon tersedia gratis dan terbuka di bawah lisensi MIT. Jika kamu ingin membantu keberlanjutan pengembangan, perbaikan bug, dan penambahan fitur baru, dukungan dapat dikirim lewat **QRIS, GoPay, DANA, OVO, transfer bank lokal, maupun PayPal & kartu internasional**:

- **[Dukung lewat SociaBuzz Tribe](https://sociabuzz.com/dzul019/tribe)**

## Kode Sumber & Lisensi

- Kode sumber lengkap tersedia di **[dzul019/termon-android](https://github.com/dzul019/termon-android)**.
- Dirilis di bawah **[MIT License](LICENSE)** oleh Muhammad Dzul Ilmi (`dzul019`).

### Catatan Instalasi & Google Play Protect

Karena Termon menyediakan fitur **AI Kontrol Layar** (Accessibility Service) dan **Baca/Balas Notifikasi** (Notification Listener) untuk pengguna non-root, Google Play Protect di Indonesia dapat memblokir instalasi APK langsung dari browser/file manager (Enhanced Fraud Protection). Termon 100% open-source dan dapat diaudit langsung di [termon-android](https://github.com/dzul019/termon-android).

Untuk memasang APK:
1. Matikan sementara **Play Protect** di Google Play Store (*Profil > Play Protect > Setelan > Pindai aplikasi dengan Play Protect*), install `Termon-v1.0.2-release.apk`, lalu aktifkan kembali Play Protect setelah selesai; **atau**
2. Install langsung lewat **ADB** (`adb install Termon-v1.0.2-release.apk`) / **Shizuku** (misalnya via Install with Options).
