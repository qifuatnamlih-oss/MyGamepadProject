# MyGamepadServer

Server gamepad virtual untuk Windows menggunakan ViGEm.

## Struktur Proyek

- **MyGamepadServer.csproj**: Core server aplikasi.
- **MyGamepadLauncher/**: Aplikasi GUI untuk manajemen server dan driver.
- **AndroidClient/**: Source code aplikasi Android (Android Studio).
- **wwwroot/**: File static untuk web interface.
- **dist/**: (Generated) Folder hasil build installer.

## Fitur

- Virtual Xbox 360 controller
- Web interface untuk konfigurasi
- API untuk input dari aplikasi klien
- Support multi-button binding

## Instalasi

1. Jalankan installer **MyGamepadServerInstaller.exe**.
2. Buka **MyGamepad Launcher** (shortcut ada di Desktop atau Start Menu).
3. Launcher akan secara otomatis mendeteksi status **ViGEmBus driver**:
   - Jika **"Driver: Installed"**: Anda siap melanjutkan.
   - Jika **"Driver: NOT FOUND"**: Klik link "Download ViGEmBus Driver" yang muncul untuk mengunduh dan menginstal driver yang diperlukan.
4. (Opsional) Jika ingin menggunakan koneksi USB (ADB), klik tombol **"Setup ADB"** di dalam Launcher.

## Penggunaan

1. Pastikan ViGEmBus driver sudah terinstal (cek status di Launcher).
2. Klik **"Start Server"** pada MyGamepad Launcher di PC.
3. Pilih metode koneksi:
   - **Koneksi USB (Direkomendasikan):** 
     - Klik **"Setup ADB"** di Launcher PC.
     - Buka browser HP di alamat `http://localhost:5000`.
   - **Koneksi Wi-Fi:**
     - Pastikan HP dan PC di Wi-Fi yang sama.
     - Buka browser HP di alamat `http://[ALAMAT-IP-PC]:5000` (Ganti dengan IP PC Anda).
4. Gunakan interface di browser HP untuk mengontrol game di PC.

## API

- GET /api/health - Health check
- GET /api/config - Get config
- POST /api/config - Update config
- POST /api/input - Send input

## Build

- Server: `dotnet publish -c Release -r win-x64 --self-contained`
- Launcher: `dotnet publish -c Release -r win-x64 --self-contained` di folder MyGamepadLauncher
- Installer: Compile MyGamepadServerInstaller.iss dengan Inno Setup

## Lisensi

Proyek ini dilisensikan di bawah MIT License.