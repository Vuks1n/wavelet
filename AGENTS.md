# Wavelet: guide for AI coding agents

Read this whole file before touching anything. It tells you what the app is, how it works,
how to build it, and what is most likely to need fixing.

## What Wavelet is

A personal Android app (phones on Android 6.0+ and Android TV) that plays Spotify through the
**official Spotify web player running in a hidden WebView**, with its own native "liquid glass"
UI on top. Same idea as Spotifuck / SpotiDuck, but the user never sees the web page: they see
native Compose screens (Home, Discover, Search, Library, Now playing, Settings) and the web
player only produces audio.

It is for personal sideloading only. It is not on the Play Store and is not affiliated with Spotify.

## Status

- Every push is built by GitHub Actions (`.github/workflows/build.yml`). The debug APK of a run is
  under Actions > the run > Artifacts. A red run means the build is broken: fix that first.
- `assets/wavelet.js` was tested against the live Spotify web player in a desktop browser (see
  "Testing wavelet.js"). The Android side (WebView host, login page, audio) has only been tested by
  the owner on their phone. If something doesn't work there, ask for Settings > Player > Copy details.
- No automated tests.

## Build it (GitHub Codespaces or any Linux)

```bash
bash scripts/setup-android.sh      # Android SDK 35, build-tools 35.0.0, local.properties, gradle wrapper
./gradlew assembleDebug            # APK -> app/build/outputs/apk/debug/app-debug.apk
```

The devcontainer (`.devcontainer/devcontainer.json`) installs JDK 17 + Gradle 8.11.1 and runs the
setup script automatically. If the Codespace was opened without it, run the script yourself;
it downloads Gradle if needed. JDK 17 or 21 both work.

After the first successful build, commit the generated `gradlew`, `gradlew.bat` and
`gradle/wrapper/*` so later builds don't need the script.

Toolchain (pinned on purpose, known to work together):

| Thing | Version |
|---|---|
| Android Gradle Plugin | 8.7.3 |
| Gradle | 8.11.1 |
| Kotlin + Compose compiler plugin | 2.1.0 |
| Compose BOM | 2024.12.01 |
| compileSdk / targetSdk | 35 |
| minSdk | 23 (Android 6.0) |

Don't upgrade these unless a build error forces it.

## Product decisions already made (don't undo them)

- **Platform spoof is always on and hidden from the user.** The WebView claims to be desktop
  Chrome on Linux, with the Chrome version of the device's real WebView. Three places tell the same
  story: the User-Agent string and the client hint headers (`Spoof` in `web/PlayerEngine.kt`), and
  `navigator.platform` / `userAgentData` / `maxTouchPoints` (`assets/wavelet.js`). The
  `X-Requested-With` header, which names the app, is switched off. There is deliberately
  **no setting** for the engine or user agent.
- **Ad blocker**: on by default, toggle in Settings.
- **Dynamic color** (theme follows album art): on by default, toggle in Settings.
- **Search history**: last 20 searches, stored locally, shown on the Search screen with per-item
  remove and Clear.
- **Login** is the `sp_dc` cookie. Phone: real Spotify login page in a WebView, or paste sp_dc.
  TV: QR code (see below), or the login page on the TV.
- Look: dark, translucent "liquid glass" surfaces over slowly drifting blurred color blobs
  (`Modifier.glass`: smoky tint, white wash, top-left specular sheen, gradient rim; `floating = true`
  for bars over scrolling content). Dynamic color keeps colors saturated and ignores grey covers,
  floating pill tab bar, separate round search button, mini player. The HTML prototype in
  `design/preview/` (open `index.html` in a browser) is the visual reference. Its "Player engine"
  setting was dropped on purpose.

## How it works

```
MainActivity (Compose)
 ├─ EngineHost (ui/Root.kt): the app's ONE WebView, owned by PlayerEngine
 │    hidden player: alpha 0, 1100x720dp, untouchable, loads https://open.spotify.com/
 │    web login:     same WebView shown under a top bar, loads accounts.spotify.com/login
 │    assets/wavelet.js (document start) ◄──► JsBridge (@JavascriptInterface "WaveletBridge")
 ├─ PhoneShell / TvShell: native screens
 │    everything ─► PlayerEngine.call(name, args) ─► __wv.call ─► api.<name> in wavelet.js
 │                  ─► the web player's own services ─► WaveletBridge.onCall(id, ok, json)
 └─ PlaybackService: foreground service + MediaSession + media notification
```

There is no HTTP client in the app and no request to `api.spotify.com`: the web player's token gets
429 there. Everything goes through the page.

Key files:

| File | What it does |
|---|---|
| `app/src/main/assets/wavelet.js` | Runs inside Spotify's pages. Part 1: Linux spoof. Part 2 (open.spotify.com only): finds the web player's service registry and offers `api.*` to Kotlin: `home`, `browse`, `library`, `search`, `tracks`, `play`, `seek`, `like`, `status`. Reports now-playing state, rushes audio ads, reads GraphQL operation hashes from Spotify's JS files |
| `web/PlayerEngine.kt` | Owns the WebView (process-lifetime, `MutableContextWrapper`), `Spoof`, `EngineWebView` (stays "visible" for Chromium), navigation allow-list, Widevine permission grant, page errors, renderer-crash recovery, `call()`, `status` and `state` flows, the log behind "Copy details", `JsBridge` |
| `web/AdBlock.kt` | Refuses other companies' ad and tracker hosts. Never Spotify's own hosts (see "Ads") |
| `api/Models.kt` | `Item`, `Shelf`, `Category`, `SearchData`. `Item.fromJson` reads exactly what `entity()` in wavelet.js writes |
| `Prefs.kt` | `Prefs` (settings, history, sp_dc, operation-hash cache, StateFlows) and `Session` (read/write the sp_dc cookie via `CookieManager`; it's HttpOnly so page JS can't) |
| `pair/Pairing.kt` | QR login: `PairServer` (TV, tiny HTTP server on port 8787), `PairClient` (phone), `Qr` (ZXing bitmap) |
| `service/PlaybackService.kt` | Foreground service (`mediaPlayback` type), MediaSessionCompat, MediaStyle notification. Started by `WaveletApp` whenever playback starts |
| `ui/MainViewModel.kt` | Navigation state, data loading (`Section<T>`), search with debounce, playback actions and their error messages, settings actions, QR scan, toasts |
| `ui/Root.kt` | `WaveletRoot` and `EngineHost` (where the WebView sits in the layout) |
| `ui/Login.kt` | Phone login card, TV QR login screen, `WebLoginScreen` (bar, loading and error messages around the login page) |
| `ui/Theme.kt` | Colors, phone/TV `Dims`, `Modifier.glass`, `Modifier.focusRing` (TV focus), `AppBackground` blobs, dynamic colors from album art via Palette |
| `ui/Components.kt` | Shared building blocks (Art, cards, rows, pills, chips, grids, toast, loading/error boxes) |
| `ui/Screens.kt` | Home, Discover, Library, Search, Detail (playlist/album/artist), Settings (with the Player section). Shared by phone and TV |
| `ui/PhoneShell.kt` | Phone chrome: floating tab bar, search orb, mini player, now-playing sheet, overlays |
| `ui/TvShell.kt` | TV chrome: glass side rail, bottom player bar. D-pad driven, `focusRing` everywhere |

### The web player's service registry

The web player keeps its services in a registry it passes down through a React context. `wavelet.js`
finds it by walking the React fiber tree from `#main` (`__reactContainer$...` key, first context value
with `getRegistry()`), then resolves services by their Symbol description. Nothing in the app clicks
buttons or reads the page's layout.

| Service | Used for |
|---|---|
| `PlayerAPI` | `play({uri: context}, {}, {skipTo: {uri: song}})`, pause, resume, skip, `seekTo`, shuffle, repeat, `getState()`, `update` events, `canPlayEncryptedContent()` |
| `LibraryAPI` | `contains(uri)`, `add({uris})`, `remove({uris})` for Liked songs |
| `TokenProvider` | `getToken().isAnonymous`: is the page logged in |
| `ConnectDevicesAPI` | `getDevices()`: is this page a playback device, is another device the active one |
| `ConnectTransferAPI` | `pullToLocalDevice()`: move playback to this page |
| `platform.getGraphQLLoader()` | all screen data (below) |
| `platform.getHistory()` | park the page on `/preferences`, an idle route |

### Where screen data comes from

Spotify's GraphQL API ("pathfinder") only accepts queries it knows, each named by a hash that changes
when Spotify ships a new web player. `wavelet.js` calls the page's own loader with
`{name, operation: 'query', sha256Hash, value: null}` and the variables. Hashes come from, best first:

1. Spotify's own JS files: the script reads the URLs from the page (`__CDN_FILE_URLS__`), fetches the
   two files that define the operations it uses and collects every `"name","query","<hash>"`. Kotlin
   keeps the result per Spotify build (`Prefs.opsCache`), so this happens once per Spotify release.
2. The cache of an older build.
3. `SEED` in `wavelet.js`.

A hash Spotify refuses ("Fallback query ... is not available") triggers a fresh read, then a read of
every web player file.

| Call | Operation | Answer |
|---|---|---|
| `home` | `home` | `{greeting, shelves: [{title, items}]}` (first untitled shelf = shortcuts grid) |
| `browse` | `browseAll` | `{categories: [{id, name, image, color}]}` |
| `library` | `libraryV3` | `{playlists, albums, artists}` |
| `search` | `searchDesktop` | `{tracks, artists, albums, playlists}` |
| `tracks` | `fetchPlaylist`, `getAlbum`, `queryArtistOverview`, `fetchLibraryTracks` | `{items}` |

`items()` in the script walks any JSON and picks out songs, albums, artists and playlists by their
`spotify:` URIs, so layout changes in Spotify's answers rarely break it. Variable names do matter:
if a screen fails after a Spotify update, look at that operation's request in a desktop browser's
Network tab and update the variables in `wavelet.js`.

### Playback

`MainViewModel.startPlayback` → `api.play` in the script:

1. If an ad is the current item, wait for it to be rushed out (Spotify refuses play during ads).
2. If another device of the account is the active one, `pullToLocalDevice()` first. Otherwise the
   play command goes to that device and this phone stays silent.
3. `PlayerAPI.play`, retried on the errors a freshly loaded page gives ("No such device", "not ready").
4. `started()` waits up to 10 s for real sound (state says playing and an audio element's clock moves).
   If not, it answers `{started: false, drm, device, ad, playing}` and `whyNotPlaying()` turns that
   into the toast the user sees.

Audio needs Widevine: `Chrome.onPermissionRequest` grants `RESOURCE_PROTECTED_MEDIA_ID`.

### Ads

The account type decides: Premium has none. On a free account Spotify's **server** puts audio ads in
the queue as normal items. Do not block Spotify's own ad requests or the ad audio files, and do not
switch off the page's ad managers: when the page can't load an ad, the ad stays the current item for
good and Spotify refuses every play and skip (this is what made "play does nothing" in an earlier
build). Instead `tick()` in the script mutes an ad and plays it at 16x, which ends it in a second or
two. `AdBlock.kt` only refuses third-party ad servers and trackers.

### The WebView host

- One WebView for everything. Web login shows it; logging in keeps it and the page Spotify sent it to.
- `EngineWebView` always reports its window as visible and holds back `onDetachedFromWindow`, so
  Chromium doesn't throttle or pause the page when the app is in the background or the activity is
  gone. `wavelet.js` also pins `document.hidden` to false.
- Main-frame navigation is limited to Spotify and the login providers Spotify offers (`NAV_HOSTS`).
- Logged in = the sp_dc cookie exists (`Session`). If the page then says the session is anonymous,
  `EngineEvent.LoggedOut` logs the app out with a message.
- `PlayerEngine.status` (`Phase` IDLE / LOADING / READY / FAILED, page URL, error) drives the login
  page's loading and error messages and Settings > Player. `PlayerEngine.report()` is what
  "Copy details" copies: versions, state and the last 150 log lines, no cookie or token.

### Testing wavelet.js

The script can be run against the real web player in any desktop browser where Spotify is logged in.
Spotify's CSP blocks loading it from localhost, so carry it in `window.name`:

1. Serve a page from localhost that does
   `fetch('wavelet.js').then(r => r.text()).then(t => { window.name = t; location.href = 'https://open.spotify.com/'; })`.
2. On open.spotify.com, in the console: define a fake `window.WaveletBridge` whose methods record
   their arguments (`onLog`, `onBoot`, `onState`, `onCall`, `onAdBlocked`, `saveOps`, `opsCache` → `''`,
   `adblockEnabled` → `true`), then run `(0, eval)(window.name)`.
3. Call `__wv.call(1, 'home', {timeZone: 'Europe/Berlin'})` and so on, and read what `onCall` got.

Desktop browsers without Widevine (plain Chromium builds) answer `play` with
`{started: false, drm: {ok: false}}`: that is the expected "no DRM" path, not a bug.
Check syntax with any ES parser before committing; the file must stay ES2015.

These techniques were learned by reading Myspoti (github.com/kota-zo/myspoti, GPL-3.0). Wavelet's code
is written from scratch: don't paste code from Myspoti into this repo.

### QR login flow (TV)

1. TV shows `TvLoginScreen`, which starts `PairServer` and draws a QR for
   `http://<tv-lan-ip>:8787/pair?c=<6-char code>`.
2. Phone (already logged in) → Settings › Log in a TV → Google code scanner
   (`play-services-code-scanner`, no camera permission) → `PairClient` POSTs
   `c=<code>&sp_dc=<cookie>` to the TV.
3. A phone without the app can open the URL in its browser; the TV serves a page with a paste box.
4. TV checks the code, calls `Session.applySpDc`, `Prefs.loggedIn` flips, UI switches to `TvShell`.

Cleartext HTTP is allowed (`res/xml/network_security_config.xml`) only because of this LAN step.

## Things most likely to need work

1. **Playback on a real phone.** If play gives a toast instead of sound, the toast and
   Settings > Player > Copy details say which step failed: `drm.ok false` (no Widevine or an old
   WebView), `device.disabled true` (the page switched its own player off), `device.elsewhere` (another
   device is active), a page error, or a refused command. Debug builds enable WebView remote
   debugging: with the phone on adb, `chrome://inspect` in desktop Chrome shows the hidden page.
2. **Spotify updates.** Service names (`PlayerAPI`, `LibraryAPI`, `TokenProvider`, `ConnectDevicesAPI`,
   `ConnectTransferAPI`), the registry lookup, and GraphQL variables are Spotify internals. Re-test
   with "Testing wavelet.js" and adjust the script. Never move screens to `api.spotify.com/v1` (429).
3. **The login page.** If it stays blank, the screen offers "Copy details"; look for `page error:`
   lines and the WebView version. Pasting an sp_dc cookie is the fallback that always works.
4. **Old devices**: Android 6 phones and cheap TV boxes often have an old WebView or no Widevine.
   The app warns below WebView `MIN_WEBVIEW`. The user has to update "Android System WebView"
   (or Chrome on Android 7-9).

## Manual test checklist

- Phone: log in via web page, or paste sp_dc → Home loads with greeting, shortcuts and shelves.
- Tap a playlist → detail → Play → audio starts, mini player shows, notification appears.
- Lock screen / notification controls work; playback continues with the app in background.
- Search: type → results; press search on keyboard → saved in Recent searches; remove one; Clear.
- Settings: Player section says "Spotify's player is running"; tap it to test protected audio.
- Settings: ad blocker toggle (free account: ads are silent and over in a second or two when on);
  dynamic color toggle (colors stop following the cover when off); Log out.
- TV (emulator with Android TV image works): QR screen shows a code; phone scan logs the TV in;
  rail navigation with D-pad; Back goes to Home; media keys on the remote control playback.

## Conventions

- Kotlin, Jetpack Compose, no DI framework, no navigation library (state lives in `MainViewModel`).
- Keep `wavelet.js` ES2015: no optional chaining or `??` (old WebViews).
- Don't add a user-agent/engine setting; the spoof stays hidden.
- UI copy: sentence case, short, no exclamation marks.
