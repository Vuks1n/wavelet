<p align="center"><img src="docs/banner.svg" alt="Wavelet (beta)" width="100%"></p>

# <img src="docs/logo.svg" alt="" width="36" align="top"> Wavelet

> **Beta.** Wavelet is unfinished and changes often. Some parts (Play on TV, old TVs) have not
> run on a real device yet. Expect bugs, and send "Copy details" from Settings > Player when
> something doesn't work.

A Spotify player for Android phones (Android 6.0+) and Android TV. The official Spotify web
player runs invisibly in the background; you use a native interface on top.

Old devices (Android 6 and 7) are stuck on a WebView that Spotify's web player no longer supports.
The app fills in what such a WebView lacks, but whether Spotify plays there is not confirmed.

Personal project. Not affiliated with Spotify. Not for the Play Store.

## Features

- **Play on TV**: a phone sends what it plays to a TV with the app open (same Wi-Fi, no login on the TV); the TV plays the sound and shows the song. Needs Android 10+ on the phone. Not yet run on a device.
- Home, Discover, Search and Library screens with your playlists, recently played, top artists,
  new releases and moods
- Search with your recent searches (remove one or clear all)
- Now playing screen, mini player, lock screen and notification controls, background playback
- Ad blocker, on by default, switch in Settings
- Dynamic color: buttons and glow follow the album art, switch in Settings
- Android TV: remote-friendly layout and **QR code login** (scan the TV's code with the app on
  your phone and it sends your login over your Wi-Fi)
- Login with the Spotify login page or by pasting your `sp_dc` cookie

## Download

The APK is on the [Releases](../../releases) page (marked pre-release while the app is in beta).
It installs over earlier builds without losing your login.

## Build

In a GitHub Codespace (or any Linux machine):

```bash
bash scripts/setup-android.sh
./gradlew assembleDebug
```

The APK ends up in `app/build/outputs/apk/debug/app-debug.apk`. Install it on your phone or TV.

## If something doesn't play

Settings > Player shows what the hidden Spotify player is doing. Tap the first row to test it, and
"Copy details" to copy a report (no login data in it) that you can paste to whoever is fixing it.

Version 0.2.0 changed how the app talks to Spotify: the web player's play, pause and device
requests are now sent by the app itself, because Spotify quietly ignores them when a WebView sends
them. Login is confirmed by the web player instead of by a cookie showing up, and the player
restarts itself when it gets stuck. That version was written without a phone or a Spotify account
at hand, so the first run on a real device is the real test.

If you're using an AI agent to build it, point it at [AGENTS.md](AGENTS.md).

## Credits

How to get Spotify's web player to actually play inside an Android WebView was learned from
[Myspoti](https://github.com/kota-zo/myspoti) (GPL-3.0). Wavelet's code is its own.

## Design

`design/look-0.4/index.html` is the sketch of the current look (black, a lime accent, soft glows,
frosted cards, floating pill bars). `design/preview/index.html` is the older interactive mockup: the screens
and flows still match, the look is from before 0.4.0.

## License

[MIT](LICENSE). Spotify is a trademark of Spotify AB; this project is not affiliated with or
endorsed by Spotify, and you need your own Spotify account to use it.
