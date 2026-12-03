# Jellyfin Projector TV

Native Android TV Jellyfin client built with **Kotlin**, **Jetpack Compose for TV**, and **Media3 ExoPlayer** (+ Jellyfin FFmpeg audio decoder), with first-class **SyncPlay** interoperability with **PC Control** and **Watch Together**.

Designed for the **Lumio Arc 7** projector (`192.168.0.19`).

## Features

- **Full Jellyfin SyncPlay Interoperability**
  - Direct Jellyfin SyncPlay REST + `/socket` WebSocket protocol matching `pc-control` and `watch-together`.
  - Monotonic NTP-style `/GetUtcTime` clock sync with lowest-RTT outlier filtering.
  - Pitch-preserved proportional drift nudging (`0.92x–1.08x`) and large-drift catch-up seek with cooldown.
  - Clean `Ready` / `Buffering` state machine and compliant `KeepAlive` handling (never echoes Jellyfin server `KeepAlive` frames).
  - Create, join, and leave SyncPlay groups from Home, Detail, or Player; automatic player launch on incoming `PlayQueue` updates.
- **Native Android TV UX**
  - D-pad-first remote navigation with crisp focus rings and `CATEGORY_LEANBACK_LAUNCHER` support.
  - Restrained dark UI (`#000000` canvas, `#141414` cards, `#3DDC97` mint accent, zero gradients/glow).
  - Server connect (`http://192.168.0.7:8096` default, editable) with **Jellyfin Quick Connect** and username/password login.
  - Home (Continue Watching, Next Up, Recently Added), Library browse with sorting, Search, Series/Episode detail.
- **Media3 ExoPlayer**
  - Direct Play with `org.jellyfin.media3:media3-ffmpeg-decoder` for native on-device audio decoding (TrueHD, DTS, EAC3, FLAC, Opus, Vorbis) and automatic HLS transcode fallback.
  - D-pad scrub/seek, audio & subtitle track selectors, Next Episode auto-play countdown, and Jellyfin playback session reporting (`PlaybackStart` / `Progress` / `Stopped`).

## Build & Install on Lumio Arc 7

APKs are built automatically via GitHub Actions (`.github/workflows/android-ci.yml`). Download the release APK from the latest CI run or GitHub Release, then sideload over ADB:

```bash
adb connect 192.168.0.19:5555
adb install -r jellyfin-projector-tv-v1.0.0-release.apk
```
