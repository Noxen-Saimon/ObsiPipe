# ObsiPipe (Private Personal Build)

Klien YouTube dan YouTube Music Android ringan, bebas iklan, dan 100% lokal. Dibangun dengan arsitektur **Hybrid Kotlin + Rust Core** untuk pemakaian pribadi (repo **GitHub Private only**).

## Fitur Utama

- **Bebas iklan total**: mengambil stream langsung melalui `NewPipeExtractor` tanpa Google Play Services maupun SDK iklan.
- **SponsorBlock otomatis**: mengambil segmen dari `sponsor.ajay.app` lalu menggabungkan interval dan melewati segmen secara presisi lewat helper Rust.
- **Background Audio & Popup PiP**: berbasis AndroidX Media3 (`MediaSessionService` + `ExoPlayer` hardware decoding).
- **Downloader multi-thread (Rust Core)**: HTTP Range downloader paralel (hingga 8 thread) dengan tracking kecepatan, batal, dan penyimpanan offline di folder `ObsiPipe`.
- **Rekomendasi Feed Lokal (Rust scoring)**: mengurutkan feed secara lokal dari riwayat tontonan, rasio selesai, dan langganan tanpa login maupun pelacakan server.
- **Modern Obsidian Dark + Material 3**: tema `#0F1115` dengan opsi **AMOLED `#000000`** untuk hemat daya layar OLED.
- **Data 100% lokal**: Room (SQLite) + ekspor/impor **JSON** satu klik dan impor **`subscriptions.csv` Google Takeout**.
- **Ringan & terfokus**: hanya target **`arm64-v8a`**, `minSdk 26` (Android 8.0+), R8 minify & resource shrinking aktif.

## Struktur Proyek

```text
obsipipe/
├── .github/workflows/
│   ├── build-android.yml          # Build Rust NDK + Kotlin Release APK otomatis
│   └── check-extractor-update.yml # Cek update NewPipeExtractor mingguan -> PR
├── rust-core/                     # Crate Rust (UniFFI 0.33 + ureq/rustls)
│   └── src/
│       ├── lib.rs                 # Export UniFFI & CoreError
│       ├── downloader.rs          # Multi-thread HTTP Range downloader
│       ├── cache.rs               # Bounded LRU/TTL in-memory cache
│       ├── recommender.rs         # Algoritma ranking feed lokal
│       └── sponsorblock.rs        # Penggabungan segmen & parser URL YouTube
└── app/                           # Aplikasi Android Kotlin + Jetpack Compose
    └── src/main/java/app/personal/obsipipe/
        ├── data/                  # Room DB, Extractor, SponsorBlock, Backup, Download
        ├── player/                # MediaSessionService & ExoPlayer controller
        └── ui/                    # Tema Obsidian/AMOLED, komponen, & layar Compose
```

## Build Lokal

Prasyarat:
- Android SDK Platform 36, Build Tools 36.0.0, dan NDK `27.3.13750724`
- Rust stable + target `aarch64-linux-android` + `cargo-ndk`
- JDK 17/21 dan Gradle 9.3.1

1. Jalankan unit test Rust:
   ```bash
   cd rust-core
   cargo test
   ```
2. Build library ARM64 & generate binding Kotlin UniFFI:
   ```bash
   cargo ndk -t arm64-v8a --platform 26 -o ../app/src/main/jniLibs build --release
   cargo build --lib
   cargo run --features bindgen --bin uniffi-bindgen -- generate \
     --library target/debug/obsipipe_core.dll \
     --language kotlin \
     --out-dir ../app/src/main/java
   ```
   *(Di Linux/macOS ganti ekstensi `.dll` menjadi `.so` atau `.dylib`.)*
3. Build APK release:
   ```bash
   gradle :app:assembleRelease
   ```
   APK tersedia di `app/build/outputs/apk/release/`.

## Push ke GitHub Private

1. Buat repo baru dengan visibilitas **Private** di GitHub.
2. Push folder ini:
   ```bash
   git init
   git add .
   git commit -m "feat: initial ObsiPipe hybrid Kotlin + Rust core project"
   git branch -M main
   git remote add origin https://github.com/<USERNAME>/<REPO_PRIVATE>.git
   git push -u origin main
   ```
3. Workflow **Build Private Android APK** akan otomatis berjalan dan menyediakan file APK di tab **Actions -> Artifacts**.
4. Setiap Senin workflow **Check NewPipeExtractor Updates** mengecek rilis baru `TeamNewPipe/NewPipeExtractor` dan membuka PR otomatis jika ada pembaruan.
