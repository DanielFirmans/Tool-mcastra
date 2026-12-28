# Tool Map for Minecraft (`Tool-mcastra`)

Aplikasi Android **100% offline** untuk menjelajahi *seed* Minecraft (**Java & Bedrock**) dengan tampilan **Material You (Material Design 3)**, ditenagai langsung oleh library C **`cubiomes`** (MIT) secara *native* via Android NDK/JNI.

- **Application ID:** `app.mctoolha.crp`
- **Min SDK:** Android 8.0 (API 26) · **Target SDK:** Android 15 (API 35)
- **Arsitektur Native:** `arm64-v8a`, `armeabi-v7a`, `x86_64`

## Fitur Utama
- **Material You (M3) & 4 Tema Tersimpan:** *Ikuti sistem*, *Terang*, *Gelap (M3)*, dan **AMOLED (`#000000`)** dengan **Dynamic Color** (Android 12+, tetap aktif di AMOLED) serta warna cadangan untuk Android versi lama.
- **Peta Bioma 2D Interaktif:** Geser (*pan*) 1 jari, *pinch-to-zoom* 2 jari, tap titik/struktur/pin, *biome borders*, *chunk grid*, dan *slime chunk overlay*.
- **Y-Slider Vertikal:** Bingkai kuning dengan garis referensi `Surface`, arsiran kuning rentang ketinggian, serta tombol cepat `Surface` & `Underground`.
- **Mode 3D & Fly Mode:** Visualisasi *voxel terrain* dari data elevasi `cubiomes`, *cutaway* bawah tanah mengikuti level `Y`, kontrol *virtual joystick*, tombol naik/turun, dan pengatur kecepatan (`blok/s`).
- **35+ Struktur & Pencari Terdekat (`Find`):** Filter bioma & struktur (termasuk varian *Village*), navigasi 10 hasil terdekat (`Previous / Next`).
- **Pin & Unpin Offline:** Tersimpan lokal di database **Room (SQLite)** per *seed* & dimensi, lengkap dengan salin koordinat & perintah `/tp X Y Z`.
- **Slime Base Terintegrasi:** Pencari *cluster* `2×2` / `3×3` / `4×4` untuk Java & Bedrock.
- **Tanpa iklan & tanpa akun:** 100% berjalan lokal di perangkat.

## Build Lokal
```bash
gradle test assembleRelease
```

## Lisensi & Atribusi
- Biome & structure generation: **[cubiomes](https://github.com/Cubitect/cubiomes)** oleh Cubitect (**MIT License**).
- Bukan produk resmi Minecraft. Tidak disetujui oleh atau berafiliasi dengan Mojang atau Microsoft.
