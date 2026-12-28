# SehatiBridge v2.0 (Dual API: Huawei Health Kit + Strava → Health Connect → ASN Sehati)

Aplikasi Android native yang mendukung **dua jalur penarikan data sekaligus** dari perangkat Huawei ke **Android Health Connect** agar langsung terbaca oleh **ASN Sehati**:

1. **Jalur Huawei Health Kit REST API (Lengkap):** Menarik rekap langkah harian, kalori aktif, jarak, rata-rata detak jantung, dan sesi olahraga langsung dari Huawei Cloud.
2. **Jalur Strava API (Siap Pakai Hari Ini):** Menarik aktivitas olahraga yang sudah disinkronkan dari Huawei Health ke Strava, lengkap dengan opsi estimasi langkah otomatis.
3. **Input Cepat (Cadangan):** Penyetoran manual cepat jika sewaktu-waktu diperlukan.

---

## Cara Build Menjadi `.apk` Otomatis di GitHub (Tanpa Android Studio)

1. Ekstrak file ZIP ini dan upload seluruh file/folder ke repository **GitHub** baru (pastikan `.github/workflows/build-apk.yml` ikut ter-upload).
2. Buka tab **Actions** di repository GitHub Anda dan tunggu workflow **Build SehatiBridge APK** selesai (~2 menit sampai centang hijau).
3. Klik hasil build yang hijau, gulir ke bawah ke bagian **Artifacts**, lalu unduh **SehatiBridge-DualAPI-APK** (`app-debug.apk`) dan instal di HP Android Anda.

---

## Setup Kredensial API

### A. Jalur Strava API (Langsung Jalan Hari Ini)
1. Di aplikasi **Huawei Health**, aktifkan sinkronisasi ke Strava: **Saya → Manajemen Privasi → Berbagi data dan otorisasi → Strava**.
2. Buka `https://www.strava.com/settings/api` di browser, buat aplikasi baru:
   - **Authorization Callback Domain:** isi `oauth`
3. Salin **Client ID** dan **Client Secret** ke tab **Strava API** di SehatiBridge.
4. Tekan **Login Strava** → setujui di browser → aplikasi akan otomatis kembali dan mengisi **Refresh Token**.
5. Tekan **Sinkron 7 Hari**.

### B. Jalur Huawei Health Kit REST API (Lengkap + Langkah Harian)
1. Daftar di **HUAWEI Developers** (`developer.huawei.com`) dan buat proyek di **Health Kit Console**.
2. Ajukan izin baca (*read scopes*): `step.read`, `calories.read`, `distance.read`, `heartrate.read`, dan `activity.read`.
3. Pada pengaturan OAuth Redirect URI, daftarkan:
   - `sehatibridge://oauth/huawei`
4. Setelah disetujui Huawei, masukkan **Client ID (App ID)** dan **Client Secret** ke tab **Huawei API** di SehatiBridge, pilih server **Global / Asia (Indonesia)**, lalu tekan **Login Huawei** → **Sinkron 7 Hari**.
