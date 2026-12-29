# Astra Tool (`Tool-mcastra`)

Aplikasi Android **100% offline** untuk menjelajahi *seed* Minecraft (**Java & Bedrock**) dengan tampilan **Material You (Material Design 3)**, ditenagai oleh **`cubiomes`** (MIT) secara *native* via NDK/JNI serta **engine voxel 3D OpenGL ES 3.0**.

- **Nama Aplikasi:** `Astra Tool`
- **Application ID:** `app.mctoolha.crp`
- **Versi:** `3.0.0`
- **Min SDK:** Android 8.0 (API 26) · **Target SDK:** Android 15 (API 35)
- **Arsitektur Native:** `arm64-v8a`, `armeabi-v7a`, `x86_64`

## Pembaruan Utama v2.0.0
- **Rename → `Astra Tool`**.
- **Fix Top Bar Terpotong:** Viewport peta kini memakai `.clipToBounds()` + `zIndex` sehingga tab `Overworld / Nether / The End` selalu utuh di atas peta.
- **Tiled Map Engine (`128×128` + LRU RAM Cache) & Native Generator Cache:** Tidak ada lagi layar hitam saat *pan/zoom* cepat, geser peta jauh lebih responsif dan paralel.
- **Palet Warna Lembut + Label Nama Bioma:** Laut biru slate, sungai biru cerah, pantai krem pasir, border tipis `1px`, dan nama bioma putih ber-outline hitam (`Forest`, `Taiga`, `River`, dll.).
- **Indikator `3D in … blocks` + Auto-Transisi Zoom 2D ↔ 3D** serta **Bar Koordinat & Skala Jarak** di kiri bawah.
- **Engine Voxel 3D `OpenGL ES 3.0`:** *Face-culled* chunk mesh, tekstur *pixel-art* `GL_NEAREST`, tebing batu/tanah, air, pohon bioma prosedural (*Oak, Spruce, Birch*), pencahayaan per-sisi, kabut jarak, *cutaway* level `Y`, dan *raycast* tap blok dengan outline biru muda.
- **Fly Mode Responsif:** Virtual joystick kontinu (`withFrameNanos`), tombol naik/turun, zoom `+`/`−` aktif di 3D, dan **Selection Action Bar** tetap tampil di mode 3D & Fly.
- **Impor Resource Pack Lokal (`.zip`):** Di menu **Display**, dukung impor file `.zip` format standar `assets/minecraft/textures/block/` secara 100% offline.
- **Random Seed Button** & **Zoom Culling Ikon Struktur** (berbingkai putih/gelap kontras).

## Build Lokal
```bash
gradle test assembleRelease
```

## Lisensi & Atribusi
- Biome & structure generation: **[cubiomes](https://github.com/Cubitect/cubiomes)** oleh Cubitect (**MIT License**).
- Bukan produk resmi Minecraft. Tidak disetujui oleh atau berafiliasi dengan Mojang atau Microsoft.
