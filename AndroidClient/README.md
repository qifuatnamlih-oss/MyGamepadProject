# My Gamepad Client

Aplikasi klien Android untuk MyGamepadServer. Aplikasi ini menyediakan antarmuka gamepad virtual yang mirip dengan kontrol di PUBG Mobile dan Mobile Legends, dengan fitur kustomisasi posisi tombol.

## Fitur

- Tombol-tombol gamepad standar (A, B, X, Y, LB, RB, D-pad, Start, Back)
- Desain UI mirip game mobile populer
- Kustomisasi posisi tombol dengan drag and drop
- Posisi tombol disimpan secara persistent
- Komunikasi HTTP dengan server

## Build APK

1. Buka Android Studio.
2. Pilih "Open" dan pilih folder `AndroidClient`.
3. Tunggu Gradle sync selesai.
4. Pilih Build > Build Bundle(s)/APK(s) > Build APK(s).
5. APK akan tersedia di `app/build/outputs/apk/debug/`.

## Setup

1. Pastikan server MyGamepadServer berjalan di PC Anda.
2. Ganti `serverUrl` di `MainActivity.java` dengan IP address PC Anda (misal: "http://192.168.1.100:5000").
3. Install APK ke perangkat Android Anda.

## Penggunaan

- Jalankan aplikasi di Android.
- Pastikan Android dan PC dalam jaringan yang sama.
- Klik tombol untuk mengirim input ke server.
- Tahan dan drag tombol untuk memindahkan posisinya.
- Posisi akan disimpan otomatis.