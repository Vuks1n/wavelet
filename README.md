# Wavelet

A Spotify player for Android phones (Android 6.0+) and Android TV. The official Spotify web
player runs invisibly in the background; you use a native "liquid glass" interface on top.

Personal project. Not affiliated with Spotify. Not for the Play Store.

## Features

- Home, Discover, Search and Library screens with your playlists, recently played, top artists,
  new releases and moods
- Search with your recent searches (remove one or clear all)
- Now playing screen, mini player, lock screen and notification controls, background playback
- Ad blocker, on by default, switch in Settings
- Dynamic color: the theme follows the album art, switch in Settings
- Android TV: remote-friendly layout and **QR code login** (scan the TV's code with the app on
  your phone and it sends your login over your Wi-Fi)
- Login with the Spotify login page or by pasting your `sp_dc` cookie

## Build

In a GitHub Codespace (or any Linux machine):

```bash
bash scripts/setup-android.sh
./gradlew assembleDebug
```

The APK ends up in `app/build/outputs/apk/debug/app-debug.apk`. Install it on your phone or TV.

Every push is also built on GitHub: Actions > latest run > Artifacts > `wavelet-debug-apk`.
(An APK from there is signed with a different debug key than one built in your Codespace, so
uninstall the old app before installing it.)

## If something doesn't play

Settings > Player shows what the hidden Spotify player is doing. Tap the first row to test it, and
"Copy details" to copy a report (no login data in it) that you can paste to whoever is fixing it.

If you're using an AI agent to build it, point it at [AGENTS.md](AGENTS.md).

## Design

`design/preview/index.html` is the interactive HTML mockup the app is based on.
