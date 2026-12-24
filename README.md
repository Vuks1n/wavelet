![Wavelet](docs/banner.png)

<p align="center">
  <strong><a href="https://github.com/Vuks1n/wavelet/releases/latest/download/Wavelet.apk">Download Wavelet for Android</a></strong>
  · <a href="https://github.com/Vuks1n/wavelet/releases/latest">Release notes</a>
  · <a href="https://github.com/Vuks1n/Larpc/releases/latest">Get LARP RPC</a>
</p>

# Wavelet

A native Android player for your Spotify library, with album colors, background playback and a TV interface. Wavelet uses the Spotify web player inside a WebView. A Spotify account and an internet connection are required to listen.

**Wavelet 1.2.0 is stable.** Install it over an official 1.0 or 1.1 APK. Keep the existing app installed to preserve your data. The older 0.5.0 beta and 0.5.1 download were signed with different temporary keys. The stable edition uses its own package, `dev.wavelet.player`, and the repository’s persistent signing identity. It installs alongside older versions. Local settings and sign-in stay in the old app. Stop the old app before using TV features, since the local TV ports are shared. Android 6.0 or later is required. Older TVs and phones can have incompatible WebView versions or lack support for protected playback.

<p align="center">
  <img src="docs/login.png" width="23%" alt="Wavelet welcome screen with the night skyline, Log in and Sign up">
  <img src="docs/home.png" width="23%" alt="Wavelet Home with a featured playlist and quick picks">
  <img src="docs/player.png" width="23%" alt="Full player with a seek bar and TV and Discord shortcuts">
  <img src="docs/settings.png" width="23%" alt="Settings with Discord sharing switched off">
  <br><sub>Android screens with sample titles and Wavelet’s cover designs</sub>
</p>

## Log in or sign up

Use **Log in** for an existing Spotify account or **Sign up** to create one. Both options open Spotify’s account pages inside Wavelet. If you see a regional prompt, the app follows Spotify’s suggested sign-up page once. You can also use **Sign up in browser** and come back to **Log in**. An external browser session is separate from the app. Update Android System WebView if a page remains blank. Use **Try again** after a failed attempt to start a fresh sign-in.

## Listen

- Swipe the featured card on **Home** to browse recommendations. Tap it or a quick pick to open your choice. Browse moods in **Discover**, or look up a song, artist or playlist in **Search**. Clear recent searches individually or all at once.
- Switch between list and grid in **Library**. Tap the mini player for full controls. Swipe left or right across the sleeve to skip tracks, or drag it down to close the player.
- Under **Settings → Appearance**, choose dynamic color or **Reduce motion**. The night train, stars and player animations pause when the app leaves the foreground. **Settings → Playback** controls ad blocking and available audio quality. The mini player and notification controls stay available during playback.
- On Android TV, use the remote and sign in from your phone with the TV’s QR code. On Android 10+ phones, **Play on TV** can send the current sound and track details to Wavelet on your local network. Use TV features only on a trusted private network. The local TV connection is unencrypted.

## Share on Discord

For album covers, use the official [LARP RPC 1.6.0 or later](https://github.com/Vuks1n/Larpc/releases/latest) on the same Android 8+ phone. Update both apps before starting.

1. In Wavelet, open **Settings** and enable **Discord via LARP RPC**. Tap **Open LARP RPC**.
2. Finish Discord setup in LARP RPC if needed. Choose **Connect Wavelet**. Play a song in Wavelet, then use **Check playback** in LARP RPC to confirm the title privately.
3. Tap **Start Wavelet sharing**, or use automatic sharing on LARP RPC’s Home tab. Discord must be signed in and able to run in the background. **Keep sharing while locked** is a separate choice in LARP RPC.

With **App artwork** on in LARP RPC, Discord can show the album cover and a small Wavelet badge. In **Settings → Wavelet → Check playback**, look for **Album cover available**. If the track has no supported public artwork, Discord gets the Wavelet icon. LARP RPC 1.5 still supports song details without covers.

While Wavelet plays a song, friends can use **Get Wavelet** to open the latest stable release or **Get LARP RPC** to find the companion. Discord normally hides these buttons from you on your own profile.

The Wavelet switch starts off. It lets the verified companion read the current title, artist, timing and public Spotify track and cover IDs. LARP RPC builds the image URL from the ID. Private image locations and query parameters stay on the phone. The apps check each other’s package and signing certificate. No Notification access, audio, account credentials or listening history are needed for direct sync. LARP RPC decides when to send the activity to Discord.

Pauses, ads, stalled playback, sign-out and turning the switch off clear the song on the next read. **Stop sharing** in LARP RPC to stop the session. If the shortcut says **Get LARP RPC** after installation, make sure both apps are the official releases and are installed on the same Android profile. Older LARP RPC builds do not recognize the stable player. When both players are installed, LARP RPC 1.5 uses only the stable one for song sync.

## Build and test

Use JDK 17 or 21, Android SDK 35 and the included Gradle wrapper.

```bash
bash scripts/setup-android.sh
./gradlew testReleaseUnitTest assembleRelease
```

The build produces `app/build/outputs/apk/release/app-release.apk`. Local builds use the developer’s own Android signing identity. They cannot update official installations or use the official companion’s certificate pairing. For a development pair, both certificate pins must match your own apps. Never commit signing keys.

The tests check the account routes, keyboard insets, moving and still frames, and direct playback sharing. They run offline player fixtures and render phone, compact, landscape and TV screens to `app/build/screens`. Test dependencies download on first run. Screen checks use sample data. They do not authenticate with Spotify or verify live Discord, playback on older devices, or physical TV casting.

To export the silent preview frames locally, run `WAVELET_PREVIEW=1 ./gradlew :app:testReleaseUnitTest --rerun --tests '*MotionTest*'`. The JPEG sequence in `app/build/preview` plays at 30 fps. The skyline artwork is bundled in the APK. Its source is in [design/skyline](design/skyline/render.cjs).

When playback fails, open **Settings → Player** and tap the status row. **Copy details** provides a diagnostic report to review before sharing. The [development guide](AGENTS.md) covers the player and the older design studies.

## Credits and license

[MIT](LICENSE). DM Sans and Space Grotesk are bundled under the [SIL Open Font License](app/src/main/res/raw). [Myspoti](https://github.com/kota-zo/myspoti) informed the WebView integration. Spotify is a trademark of Spotify AB. Wavelet is an independent personal project with no affiliation with Spotify or Discord.
