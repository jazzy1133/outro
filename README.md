# Outro

A modern Android music client for **Subsonic**-compatible servers ([Navidrome](https://www.navidrome.org/), Airsonic, Gonic, …).

Classic black design with a personal accent colour (brass by default), Apple Music-style polish with Plus Jakarta Sans typography, lit hero buttons, glass mini-player, and a shared-element morph between the mini-player and full player. Smooth, finger-following Jetpack Compose UI with adaptive layout at any width or font size. Now with **Android Auto** for the car and **casting to your speakers** — AirPlay 2 (HomePod, Apple TV), Chromecast, and Sonos/DLNA.

> Built and tested on a real device (Android 13), but **it may not be stable on all devices**. Bug reports, fixes, and improvements from the community are very welcome — that's why it's here.

<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22com.opus.music%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fjazzy1133%2Foutro%22%2C%22author%22%3A%22jazzy1133%22%2C%22name%22%3A%22Outro%22%7D"><img src="assets/badge_obtainium.png" width="161" alt="Get it on Obtainium" /></a>

## Screenshots

| Home | Library | Album | Now Playing | Up next |
|---|---|---|---|---|
| <img src="screenshots/home.png" width="180" alt="Outro home screen"> | <img src="screenshots/library.png" width="180" alt="Outro library screen"> | <img src="screenshots/album.png" width="180" alt="Outro album screen"> | <img src="screenshots/player.png" width="180" alt="Outro now playing screen"> | <img src="screenshots/queue.png" width="180" alt="Outro up next queue"> |

## Features

- **Android Auto** — browse and play your server library from the car
- **Speaker casting** — AirPlay 2 to HomePod & Apple TV with seek and volume control, classic AirPlay (RAOP) fallback, Chromecast, and Sonos/DLNA
- **Full library browsing** — artists, albums, songs, genres, search
- **Classic black + accent picker** — true-black theme with brass (default), silver, amber, crimson, rose, emerald, teal or sapphire accents, plus a clean light theme, switchable in Settings
- **Full Songs library** — every song on your server, paged in and sortable (title, artist, album, recently added, most played, duration)
- **Fast artwork** — display-sized covers with a 256 MB disk cache and scroll-ahead prefetch, so grids and playlists stay fluid
- **Now Playing** with queue management, shuffle, repeat, and a shared-element morph from the mini-player
- **Swipe-to-reveal** song rows and a mini-player that sits cleanly above the navigation bar
- **Motion rounds (1.4.8–1.5.1)** — now-playing equalizer in song rows, buffering ring around Play, download progress ring, finger-follow Up next sheet, pull-to-refresh resistance, drag-to-reorder lift, shrinking large titles, stacked toasts
- **Synced lyrics** with tap-to-seek
- **Vertical mixer-style EQ** with preset chips, AutoEQ headphone profiles, compressor, volume boost, and skip silence
- **Audiobook mode** — playback speed, resume points, and bookmarks
- **Internet radio**
- **Home-screen widget**
- **Smart Offline Mix** — auto-downloads your starred and most-played songs over Wi-Fi (25/50/100 songs, Wi-Fi-only option)
- **Party Queue** 🎉 — host a local Wi-Fi session; guests join via QR code, search the library, add songs, and vote. Host keeps playback control.
- **Smart Sleep Fade** — sleep timer with gradual volume fade (1/3/5/10 min), optional stop-at-end-of-track
- **Crossfade** between tracks (2–12 s, off by default)
- **Offline downloads** with cache management
- **Scrobbling**, streaming quality settings, gapless toggle, prevent-screen-lock options
- Amperfy-style grouped settings screen

## Requirements

- A Subsonic-compatible server (tested against Navidrome)
- Android 8.0 (API 26) or newer

## Building

Outro builds with **Gradle** (wrapper checked in):

**Prerequisites**

- JDK 17
- Android SDK with `platforms/android-34` and `build-tools/34.0.0` (point `local.properties` at it with `sdk.dir=...`, or set `ANDROID_HOME`)

**Steps**

```bash
./gradlew :app:assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

Release builds use R8 minification, resource shrinking, and a bundled baseline profile. The APK is signed with a **debug key** by default; release APKs published here are signed with the maintainer's long-lived key so updates install in place — never commit a keystore.

A legacy manual (script-based) build is kept as a fallback:

```bash
python3 scripts/download_deps.py   # download Maven dependencies into libs/
bash scripts/manual_build.sh       # compile, dex, zipalign, sign
python3 scripts/test_151.py        # static check suite
```

## Stability notes

- Tested primarily on one device (Oppo A96, Android 13). Other devices/OEM skins may behave differently — please report what you find.
- Party Queue needs a real Wi-Fi network; guest routers with client isolation will block it.
- Crossfade and sleep-fade timing can vary with buffering and audio focus; real-device feedback wanted.
- Casting is the newest feature area — AirPlay 2 is verified against HomePod mini and Apple TV; Chromecast and Sonos/DLNA reports from other devices are especially welcome.

## Contributing

Contributions are welcome! Please see [CONTRIBUTING.md](CONTRIBUTING.md).

Good first areas: device-compatibility fixes and real-device testing reports (especially Android Auto head units and cast targets).

## License

MIT — see [LICENSE](LICENSE).
