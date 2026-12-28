# ObsiPipe

Lightweight, ad-free, 100% local YouTube and YouTube Music client for Android. Built with a hybrid **Kotlin + Rust Core** architecture for personal use (private repository only).

## Features

- **Ad-free playback**: extracts direct media streams through `NewPipeExtractor` (`v0.27.2`) with no Google Play Services or ad SDKs.
- **SponsorBlock integration**: fetches skip segments from `sponsor.ajay.app`, merges overlapping intervals in Rust, displays amber markers on the scrub bar, and skips segments automatically.
- **Background audio and Picture-in-Picture (PiP)**: powered by AndroidX Media3 (`MediaSessionService` + `ExoPlayer` with hardware decoding).
- **Fast startup and caching**:
  - Shared singleton `OkHttpClient` with a warm `ConnectionPool` reused by the extractor, player, and SponsorBlock client.
  - Rust in-memory LRU + TTL cache (`MetadataCache`, 8 MiB default) storing feeds, search results, and extracted stream URLs (20-minute TTL).
  - ExoPlayer `DefaultLoadControl` tuned for fast startup (`bufferForPlaybackMs = 600 ms`, `bufferForPlaybackAfterRebufferMs = 1500 ms`) backed by a 96 MiB LRU `SimpleCache`.
  - Background prefetch for the next video in queue or related list.
- **Adaptive video + audio playback**: merges `videoOnlyStreams` and `audioStreams` via `MergingMediaSource`, with progressive and HLS fallbacks.
- **Player controls**: tap to toggle controls, double-tap left/right to seek 10 seconds, swipe down from the center area to minimize into the floating mini-player (outer 10% edges are ignored to preserve system gesture navigation), landscape immersive fullscreen toggle, playback speed, sleep timer (`15`, `30`, `45`, `60` minutes, or end of video), smart autoplay, and HTML-cleaned descriptions.
- **Local feed ranking (Rust Core)**: scores feed candidates on-device from recent search history (including 2-character terms like `"dj"` or `"ai"`), watch history, subscriptions, and upload freshness. Includes **For You**, **Latest**, and **YouTube Music** tabs plus pull-to-refresh.
- **Multi-threaded offline downloader (Rust Core)**: parallel HTTP Range downloads (1 to 8 connections) with live speed tracking and cancellation.
- **Local library and backup**: Room (SQLite) storage for watch history, subscriptions, downloads, and local playlists (with a dedicated Playlist Detail screen supporting Play All, Shuffle, Repeat, and item removal). Includes one-click JSON export/import and Google Takeout `subscriptions.csv` import.
- **Obsidian Dark + AMOLED UI**: Material 3 interface (`#0F1115`) with an optional pure-black `#000000` AMOLED mode for OLED displays.
- **Focused build**: `arm64-v8a` only, `minSdk 26` (Android 8.0+), `compileSdk 36`, R8 minification and resource shrinking enabled (~6.7 MB release APK).

## Project Structure

```text
obsipipe/
├── .github/workflows/
│   ├── build-android.yml          # Automated Rust NDK + Kotlin release APK build
│   └── check-extractor-update.yml # Weekly NewPipeExtractor release check -> PR
├── rust-core/                     # Rust crate (UniFFI 0.33 + ureq 3 / rustls)
│   └── src/
│       ├── lib.rs                 # UniFFI exports & CoreError
│       ├── downloader.rs          # Multi-threaded HTTP Range downloader
│       ├── cache.rs               # Bounded LRU + TTL in-memory cache
│       ├── recommender.rs         # On-device feed scoring (watch + search signals)
│       └── sponsorblock.rs        # Interval merging & YouTube URL parser
└── app/                           # Android Kotlin + Jetpack Compose app
    └── src/main/java/app/personal/obsipipe/
        ├── data/                  # Room DB, Extractor, SponsorBlock, Backup, Downloads
        ├── player/                # MediaSessionService & ExoPlayer controller
        └── ui/                    # Theme, components, navigation, and Compose screens
```

## Local Build

Prerequisites:
- Android SDK Platform 36, Build Tools 36.0.0, and NDK `27.3.13750724`
- Rust stable with the `aarch64-linux-android` target and `cargo-ndk`
- JDK 17 or 21 (avoid JDK 27 system `jlink` for `androidJdkImage`) and Gradle 9.3.1

1. Run Rust unit tests:
   ```bash
   cd rust-core
   cargo test
   ```
2. Build the ARM64 native library and generate Kotlin UniFFI bindings:
   ```bash
   cargo ndk -t arm64-v8a --platform 26 -o ../app/src/main/jniLibs build --release
   cargo build --lib
   cargo run --features bindgen --bin uniffi-bindgen -- generate \
     --library target/debug/obsipipe_core.dll \
     --language kotlin \
     --out-dir ../app/src/main/java
   ```
   *(On Linux/macOS, replace `.dll` with `.so` or `.dylib` and prefix with `lib`.)*
3. Build the release APK:
   ```bash
   gradle :app:assembleRelease
   ```
   Output APK: `app/build/outputs/apk/release/app-release.apk`.

## GitHub Actions

- **Build Private Android APK** (`.github/workflows/build-android.yml`): runs `cargo test --locked`, compiles `libobsipipe_core.so`, generates UniFFI bindings, builds the R8-minified release APK, and uploads it as a workflow artifact.
- **Check NewPipeExtractor Updates** (`.github/workflows/check-extractor-update.yml`): checks for newer `TeamNewPipe/NewPipeExtractor` tags every Monday and opens a pull request when an update is available.

## License Note

This repository is intended for personal, private use and is not distributed publicly. `NewPipeExtractor` is licensed under GPL-3.0; if you ever distribute binaries built from this project, you must comply with GPL-3.0 obligations.
