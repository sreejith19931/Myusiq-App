# Myusiq

**A free, offline, ad-free music player for Android, with a Wear OS app.**

<p align="center">
  <img src="docs/images/webp/screenshot_player.webp" alt="Myusiq now playing screen" width="280" />
</p>

<p align="center">
  <a href="https://github.com/sreejith19931/Myusiq/releases/latest"><strong>⬇️ Download the latest APK</strong></a>
</p>

<p align="center">
  ⭐ <a href="https://github.com/sreejith19931/Myusiq"><strong>Star Myusiq on GitHub</strong></a><br>
  If Myusiq is useful to you, a star helps other people find it. It costs nothing and it keeps the project going.
</p>

---

<p align="center">
  <img src="docs/images/social_banner.svg" alt="Myusiq Banner" width="100%" />
</p>

<p align="center">
  <strong>Studio-grade offline audio player for Android with Material You dynamic color extraction, 10-band studio EQ, real-time tap-to-sync lyrics, and zero tracking.</strong>
</p>

<p align="center">
  <a href="https://github.com/sreejith19931/Myusiq/releases/latest"><img src="https://img.shields.io/github/v/release/sreejith19931/Myusiq?color=brightgreen&label=Latest%20Release" alt="Latest Release" /></a>
  <a href="https://myusiq.vercel.app"><img src="https://img.shields.io/badge/Website-myusiq.vercel.app-7C3AED?style=flat&logo=vercel" alt="Website" /></a>
  <a href="https://t.me/+j2pPQYhxkz1mN2Yy"><img src="https://img.shields.io/badge/Telegram-Support%20Chat-26A5E4?style=flat&logo=telegram" alt="Telegram Support" /></a>
  <img src="https://img.shields.io/badge/Platform-Android%208.0%2B%20(API%2026%2B)-blue.svg" alt="Platform" />
  <img src="https://img.shields.io/github/license/sreejith19931/Myusiq" alt="License" />
  <img src="https://img.shields.io/github/stars/sreejith19931/Myusiq?style=social" alt="GitHub Stars" />
</p>

---

<p align="center">
  🌐 <strong>Experience the Interactive Web Showcase:</strong><br>
  <a href="https://myusiq.vercel.app"><strong>myusiq.vercel.app</strong></a> — Features 3D device scroll parallax, live audio wave canvas, and interactive Material You color sandbox.
</p>

---

## 🌟 Visual Showcase

<div align="center">
  <table>
    <tr>
      <td width="33%"><img src="docs/images/screenshot_tracks.png" alt="Tracks List" /></td>
      <td width="33%"><img src="docs/images/screenshot_player.png" alt="Music Player" /></td>
      <td width="33%"><img src="docs/images/screenshot_folders.png" alt="Folders Explorer" /></td>
    </tr>
    <tr align="center">
      <td><b>Library & Tracks</b></td>
      <td><b>Now Playing (Hi-Res Badge)</b></td>
      <td><b>Folders Explorer</b></td>
    </tr>
  </table>
</div>

<div align="center">
  <table>
    <tr>
      <td width="33%"><img src="docs/images/screenshot_equalizer.png" alt="Studio EQ" /></td>
      <td width="33%"><img src="docs/images/screenshot_janitor.png" alt="Library Janitor" /></td>
      <td width="33%"><img src="docs/images/screenshot_trimmer.png" alt="Audio Trimmer" /></td>
    </tr>
    <tr align="center">
      <td><b>10-Band Studio EQ</b></td>
      <td><b>Library Janitor Auto-Fix</b></td>
      <td><b>Audio Trimmer</b></td>
    </tr>
  </table>
</div>

<div align="center">
  <table>
    <tr>
      <td width="33%"><img src="docs/images/screenshot_setup.png" alt="Setup Wizard" /></td>
      <td width="33%"><img src="docs/images/screenshot_setup_folders.png" alt="Folder Discovery" /></td>
      <td width="33%"><img src="docs/images/screenshot_setup_personalize.png" alt="Personalize & Palette" /></td>
    </tr>
    <tr align="center">
      <td><b>Streamlined Setup Wizard</b></td>
      <td><b>Directory Discovery & Folders</b></td>
      <td><b>Theme & Color Palette</b></td>
    </tr>
  </table>
</div>

<div align="center">
  <table>
    <tr>
      <td width="33%"><img src="docs/images/screenshot_visualizer.png" alt="Visualizer Studio" /></td>
      <td width="33%"><img src="docs/images/screenshot_driving.png" alt="Driving Mode" /></td>
      <td width="33%"><img src="docs/images/screenshot_changelog.png" alt="What's New Changelog" /></td>
    </tr>
    <tr align="center">
      <td><b>60fps Visualizer Studio</b></td>
      <td><b>Driving Mode</b></td>
      <td><b>What's New / Changelog</b></td>
    </tr>
  </table>
</div>

---

## 🚀 Key Capabilities

* ♻️ **In-place updates for sideloaded builds**: the GitHub APK checks `api.github.com` at most once a day, downloads a newer release in the background and hands it to the Android installer, which verifies the signature. The APK is never written to your storage.
* 🧩 **Two build channels**: the Play build has no GitHub updater and no install-packages permission; the sideload build has both. Package name and signing key are the same, so either installs over the other.

* 🔄 **Updates inside the app**: Play builds offer the standard flexible update flow (download in the background, then restart when ready), and Settings → Backup & Maintenance has a "Check for updates" action. Sideloaded builds say where updates come from instead of failing silently.
* 🌐 **In-app language picker**: choose English, हिन्दी, தமிழ், മലയാളം or the system language in Settings → Backup & Maintenance. Android 13+ also shows the same choice in the system's per-app language settings.
* 💾 **Backup that keeps your work**: one file holds playlists in their manual order, favorites, play history, tag edits, custom lyrics, smart playlists, mood profiles, and the EQ and folder settings. Restore can replace your current data or merge the file into it, and it says so when the password is wrong or the file is not a backup. Files from 1.8.2 and older still restore.
* 📡 **Scrobbling to ListenBrainz & Last.fm**: connect once (ListenBrainz token or your own Last.fm API key) — now-playing fires at track start and listens submit after half the track, so skips never scrobble.
* 🎛️ **Parametric EQ**: up to 16 peaking bands (frequency/gain/Q) with global preamp, AutoEQ CSV import from autoeq.app, one-tap quick-shape presets (Bass Boost, Vocal Clarity, Bright, Warm), and a live frequency-response curve.
* ✂️ **Interactive Touch Waveform Audio Trimmer**: Direct touch waveform dragging for precise start/end trim points, zoom-in/out (`1x` to `16x`) controls, real-time selected clip duration counter, and live playback progress line.
* 🔔 **Audio Trimmer Ringtone & Quick Share**: Immediate 1-tap options after trimming to set audio as default ringtone, notification sound, or share via FileProvider.
* 🧹 **Library Janitor Quick Filters & Search**: Horizontal filter chips (*All, Missing Art, Unknown Artist, Messy Titles*) inside the spacious full-page Library Janitor review bottom sheet.
* 🎚️ **Studio 10-Band Equalizer & Preset Export**: 1-tap export of 10-band frequency gains, bass boost, and virtualizer settings to shareable JSON preset files.
* 📱 **New Widget Sizes & App Shortcuts**: compact 2×2 Material You and 4×2 glass widgets with shuffle on every size; long-press shortcuts for Play/Pause and Shuffle All.
* 🎨 **Material You Expressive Theming**: UI accent colors breathe and extract dynamic swatches live from your active track's album art.
* 🎤 **Tap-to-Sync Lyric Creator**: Interactive timestamp editor to stamp LRC timestamps `[mm:ss.xx]` line-by-line during track playback and embed directly into ID3 tags.
* ⚡ **60fps Visualizer Studio**: Hardware-accelerated visualizer suite featuring 4 audio-reactive modes (*Spectrum Analyzer, Circular Pulse Ring, Liquid Waveform, Particle Field*).
* 🔊 **Audiophile Audio Engine**: Powered by **Jetpack Media3 & ExoPlayer** with EBU R128 ReplayGain volume normalization, dynamic Hi-Res sample rate badges (`96.0 kHz FLAC`), and variable speed/pitch controls.
* 🚗 **Driving Mode & Wear OS**: High-contrast, large-touch driving controls and a companion smartwatch app.
* 🔒 **Zero Tracking Privacy Guarantee**: No accounts, no ads, no analytics or cloud requirement. Playback and library management work fully offline; the network is used only for the features you switch on: optional metadata and artwork lookups, lyrics fetching, update checks, and scrobbling to ListenBrainz or Last.fm when you connect an account.

---

## 🛠️ Tech Stack & Architecture

| Layer | Technology / Library |
| :--- | :--- |
| **Language & Async** | Kotlin 100%, Coroutines (`Semaphore(4)` parallel speedups), StateFlow |
| **UI & Design System** | Material Design 3, Android Views (ViewBinding) + Jetpack Compose (Wear OS), Dynamic Theme Palette Extraction |
| **Audio Playback Engine** | AndroidX Media3 (ExoPlayer), `PlaybackParameters`, AudioTargetRouting |
| **Audio Processing** | Android Native `AudioEffect` Framework (`BassBoost`, `Virtualizer`, `PresetReverb`, `LoudnessEnhancer`) plus a parametric EQ inside the playback engine |
| **Tagging & Metadata** | JAudioTagger ID3v2, Shared Public Storage Backups (`.myusiq_backup`) |
| **Caching & Network** | LRU In-Memory Cache (100 entries), iTunes, Deezer & MusicBrainz Metadata API Resolvers |

---

## 💬 Community & Support

Need help, have feature requests, or want to discuss Myusiq? Join our official community channels:

* 💬 **Telegram Support Chat**: [t.me/+j2pPQYhxkz1mN2Yy](https://t.me/+j2pPQYhxkz1mN2Yy)
* 📢 **Telegram Updates Channel**: [t.me/MYUSIQUPDATES](https://t.me/MYUSIQUPDATES)
* 🐛 **GitHub Issues**: [Report a Bug](https://github.com/sreejith19931/Myusiq/issues)

---

## 🛠️ Building from Source

The source code is this entire repository. To build Myusiq yourself:

```bash
git clone https://github.com/sreejith19931/Myusiq.git
cd Myusiq
./gradlew :app:assembleDebug   # debug APK, no signing needed
```

…or open the project in Android Studio (JDK 17 required, bundled with recent versions). The resulting APK lands in `app/build/outputs/apk/play/debug/` and `app/build/outputs/apk/sideload/debug/` (one per channel).

For a **release** build you need your own signing key: create a `keystore.properties` file in the project root with `storeFile`, `storePassword`, `keyAlias`, `keyPassword`, then run `./gradlew :app:assembleRelease`. See `keystore.properties.example` and [CONTRIBUTING.md](CONTRIBUTING.md).

The release build stops with a clear error when the key or a password is missing. It never falls back to the debug key.

CI on this repo runs `assembleDebug`, the unit tests and Android Lint on every push, and uploads the debug APKs and the lint report as run artifacts. A `v*` tag builds the signed release APKs, verifies the assets, syncs the website and sends the Telegram announcement.

---

## 📦 Download & Installation

### Option 1: Direct APK Download (Recommended)
Download the latest signed release APK from GitHub Releases:

👉 **[Open the latest release](https://github.com/sreejith19931/Myusiq/releases/latest)** — pick `Myusiq-v<version>.apk` for the phone.

The same release also carries `Myusiq-Wear-v<version>.apk` for Wear OS. Install it through the watch's developer options or `adb install`.

### Option 2: Build from Source
Follow [Building from Source](#️-building-from-source) above. The debug APK needs no signing key; a release build needs your own key.

---

## 📈 Star History

[![Star History Chart](https://api.star-history.com/svg?repos=sreejith19931/Myusiq&type=Date)](https://star-history.com/#sreejith19931/Myusiq&Date)

---

## 📄 License

⭐ <a href="https://github.com/sreejith19931/Myusiq">Star Myusiq on GitHub</a> if it is useful to you — it helps other people find it.

This project is licensed under the **MIT License** — see the [LICENSE](LICENSE) file for details.

```
Copyright (c) 2024 Myusiq Contributors
```
