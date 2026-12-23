<div align="center">
  <img src="docs/icon.svg" alt="Radiocove" width="100" height="100">
  <h1>Radiocove for Android</h1>
  <p>Native Android radio client with a shared Rust core</p>

  [![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](https://www.gnu.org/licenses/gpl-3.0)
  [![Release](https://img.shields.io/github/v/release/xacnio/radiocove-mobile)](https://github.com/xacnio/radiocove-mobile/releases/latest)
  [![Website](https://img.shields.io/badge/website-radiocove-1db954)](https://xacnio.github.io/radiocove/)
  [![Desktop](https://img.shields.io/badge/desktop-Windows%20%7C%20macOS%20%7C%20Linux-555)](https://github.com/xacnio/radiocove)
  [![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-ffdd00?logo=buymeacoffee&logoColor=black)](https://buymeacoffee.com/xacnio)
</div>

> [!TIP]
> On a computer? Get **[Radiocove Desktop](https://github.com/xacnio/radiocove)** for Windows, macOS and Linux. Backups move between both apps.

---

Radiocove is a radio player. Browse stations, add your own streams, identify songs and customize the look. This is the Android version of the [Radiocove desktop app](https://github.com/xacnio/radiocove), with the same features and a phone-first layout.

> [!IMPORTANT]
> Radiocove doesn't host or broadcast anything. It's just a player. You add the streams, we play them.

## Install

Download the APK for your device from [Releases](https://github.com/xacnio/radiocove-mobile/releases/latest) and open it on your phone. Android may ask you to allow installs from your browser or file manager.

| File | Devices |
| :--- | :--- |
| `Radiocove_<version>_arm64-v8a.apk` | Most phones from the last years |
| `Radiocove_<version>_armeabi-v7a.apk` | Older 32-bit phones |
| `Radiocove_<version>_x86_64.apk` | Emulators and Chromebooks |
| `Radiocove_<version>_universal.apk` | Any device (larger download) |

Requires Android 8.0 or newer.

The app checks GitHub for new versions and installs the right APK for your device from inside the app. You can turn this off in **Settings → About**.

## Features

**📻 Station Management**
- Add custom stations by stream URL
- Favorites, drag & drop manual sorting
- Filter by category, location and language
- Quick Image: fetch station artwork from the web
- Browse and import from 50,000+ stations via [radio-browser.info](https://www.radio-browser.info)

**🎵 Playback & Audio**
- Built-in equalizer with presets
- Live stream metadata (song title, artist, codec, bitrate)
- iTunes metadata enrichment: album art and listen links
- Background playback with notification and lock screen controls

**🎤 Song Recognition**
- Shazam-style song identification powered by [SongRec](https://github.com/marin-m/SongRec)
- Auto-identify mode while a station plays
- Identified songs history with search and filters

**🎨 Customization**
- Dark / Light / System theme with accent colors
- List and grid layouts
- Phone and tablet layouts

**🌍 Languages**
- English, Türkçe, Deutsch

**💾 Data**
- Backup & restore as a single `.zip`, compatible with the desktop app
- In-app updates with release notes

## Build from source

You need [Rust](https://rustup.rs/), JDK 17, the Android SDK with NDK `27.0.12077973`, and [cargo-ndk](https://github.com/bbqsrc/cargo-ndk).

```bash
git clone https://github.com/xacnio/radiocove-mobile
cd radiocove-mobile
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
cargo install cargo-ndk
cd android
./gradlew :app:assembleRelease
```

Gradle builds the Rust core for each ABI, generates the Kotlin bindings and writes one APK per ABI plus a universal APK to `app/build/outputs/apk/github/release/`. Without a signing key the release APK is signed with the debug key.

There are two flavors:

| Flavor | Output | Differences |
| :--- | :--- | :--- |
| `github` | APKs | In-app updates from GitHub releases, automatic web image search |
| `play` | AAB (`:app:bundlePlayRelease`) | No self-updater or install permission; web images are picked by hand in Google Images |

### Releases

The version number comes from `android/version.properties`. Running the **Build & Release** workflow builds the signed APKs and publishes a GitHub release with the changelog, which the app shows as release notes.

The workflow reads these repository secrets:

| Secret | Contents |
| :--- | :--- |
| `ANDROID_KEYSTORE_BASE64` | Release keystore (`.jks`), base64 encoded |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | Key alias |
| `ANDROID_KEY_PASSWORD` | Key password |

### Project layout

| Path | Contents |
| :--- | :--- |
| `crates/radiocove-core/` | Playback engine, stream metadata, song recognition, library, settings, translations |
| `crates/radiocove-mobile/` | UniFFI bindings over the core |
| `android/` | Android app (Kotlin, Jetpack Compose, Media3) |
| `design/icons/` | Source icons |
| `scripts/` | Icon generation |

## Disclaimer

Radiocove is a client application. It does not provide, curate, or host any radio content. Users are responsible for the streams they add. Station discovery is powered by [radio-browser.info](https://www.radio-browser.info), a community-driven database. We're not affiliated with them.

This app uses third-party services for certain features: Shazam (song recognition), Apple Music / iTunes (metadata enrichment), and Google (image search). Radiocove is not affiliated with or endorsed by any of these services. Their use is subject to their respective terms of service.

## Built with

| Project | Description | License |
| :--- | :--- | :--- |
| [SongRec](https://github.com/marin-m/SongRec) | Open-source Shazam client and library | GPL-3.0 |
| [radio-browser.info](https://www.radio-browser.info) | Community-driven radio station database | GPL-3.0 |
| [Symphonia](https://github.com/pdeljanov/Symphonia) | Pure Rust audio decoding library | MPL-2.0 |
| [UniFFI](https://github.com/mozilla/uniffi-rs) | Rust bindings for Kotlin | MPL-2.0 |
| [Lucide](https://lucide.dev) | Icons | ISC |

## Support

If you enjoy Radiocove, you can [buy me a coffee](https://buymeacoffee.com/xacnio). ☕

## AI Disclosure

This project was developed with the assistance of AI-powered coding tools. All generated code was reviewed, validated, and guided by the developer.

## License

[GPL-3.0](LICENSE)

## Privacy Policy

[Privacy Policy](PRIVACY.md)
