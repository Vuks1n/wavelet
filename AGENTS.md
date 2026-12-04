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

- All source is written but has **never been compiled**. The author machine had no JDK or
  Android SDK. Expect a handful of compile errors (imports, small API signature mismatches).
  Fix them with the smallest change that keeps the intended behavior.
- No tests yet.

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
  Chrome 140 on Linux (User-Agent in `Spoof.UA`, plus `navigator.platform`,
  `navigator.userAgentData`, `maxTouchPoints` faked in `assets/wavelet.js`). This is the
  SpotiDuck/Spotifuck trick that makes Spotify serve the full web player. There is
  deliberately **no setting** for the engine or user agent.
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
 ├─ HiddenPlayer: PlayerEngine's WebView, alpha 0, 1100x720dp, untouchable, unfocusable
 │    loads https://open.spotify.com/ with Spoof.UA
 │    assets/wavelet.js (document start) ──► JsBridge (@JavascriptInterface)
 │        onToken(accessToken)  onDevice(deviceId)  onState(json)  onAdBlocked()  onLoggedOut()
 ├─ PhoneShell / TvShell: native screens
 │    data  ─► Pathfinder (the web player's own GraphQL API, run inside the hidden page)
 │             fallback only: SpotifyApi (api.spotify.com/v1 with the captured token)
 │    play X ─► SpotifyApi.play(device_id = hidden player)   fallback: PlayerEngine.openAndPlay(uri, trackId)
 │    pause/next/prev/shuffle/repeat/like state ─► the web player's own buttons (__wv.*)
 └─ PlaybackService: foreground service + MediaSession + media notification
```

Key files:

| File | What it does |
|---|---|
| `app/src/main/assets/wavelet.js` | Linux spoof; finds the web player's service registry (player, library, ad managers, GraphQL loader, history) and drives playback through it; hooks `fetch`/XHR to capture the token, the Connect device id and every pathfinder call (operation name, hash, variables, headers; responses are copied to Kotlin); scans the web player's JS bundles for more operation hashes; `__wv.gql` (replay an operation), `__wv.go` (SPA navigation without stopping playback), `__wv.playPage`; polls now-playing state every 500 ms; mutes/skips audio ads; detects logged-out player |
| `web/PlayerEngine.kt` | Owns the single hidden WebView (process-lifetime, `MutableContextWrapper`), WebView settings, Widevine permission grant, request interception (backup token capture + ad blocking), renderer-crash recovery, `NowPlaying` state flow, `JsBridge` |
| `web/AdBlock.kt` | Network half of the ad blocker: ad/tracker hosts and Spotify ad paths (`/ads/`, `/ad-logic/`, `/gabo-receiver-service/`) get an empty 204 |
| `web/Pathfinder.kt` | **Main data source.** Talks to `api-partner.spotify.com/pathfinder` (the web player's private GraphQL API) through the page. `Gql` is a shape-agnostic extractor: it walks any JSON and pulls out songs/albums/artists/playlists by their `spotify:` URIs, so response layout changes don't break it |
| `api/SpotifyApi.kt` | Public Web API. Fallback for screens, and used for single user actions (start playback, seek, like). After a 429 it fails fast until Retry-After passes |
| `Prefs.kt` | `Prefs` (settings, history, sp_dc, StateFlows) and `Session` (read/write the sp_dc cookie via `CookieManager`; it's HttpOnly so page JS can't) |
| `pair/Pairing.kt` | QR login: `PairServer` (TV, tiny HTTP server on port 8787), `PairClient` (phone), `Qr` (ZXing bitmap) |
| `service/PlaybackService.kt` | Foreground service (`mediaPlayback` type), MediaSessionCompat, MediaStyle notification. Started by `WaveletApp` whenever playback starts |
| `ui/MainViewModel.kt` | Navigation state, data loading (`Section<T>`), search with debounce, playback actions, settings actions, QR scan, toasts |
| `ui/Theme.kt` | Colors, phone/TV `Dims`, `Modifier.glass`, `Modifier.focusRing` (TV focus), `AppBackground` blobs, dynamic colors from album art via Palette |
| `ui/Components.kt` | Shared building blocks (Art, cards, rows, pills, chips, grids, toast, loading/error boxes) |
| `ui/Screens.kt` | Home, Discover, Library, Search, Detail (playlist/album/artist), Settings. Shared by phone and TV |
| `ui/PhoneShell.kt` | Phone chrome: floating tab bar, search orb, mini player, now-playing sheet, overlays |
| `ui/TvShell.kt` | TV chrome: glass side rail, bottom player bar. D-pad driven, `focusRing` everywhere |
| `ui/Login.kt` | Phone login card, TV QR login screen, Spotify login WebView |

### The web player's service registry (how playback is driven)

The web player keeps its services (`PlayerAPI`, `LibraryAPI`, `AdManagers`, the GraphQL loader, the
router history) in a registry it passes down through a React context. `wavelet.js` finds it by walking
the React fiber tree from `#main` (`__reactContainer$...` key, first context value with `getRegistry()`),
then resolves services by their Symbol description. With it:

- **Play**: `PlayerAPI.play({uri: context}, {}, {skipTo: {uri: song}})` starts any song inside any
  list. Kotlin: `PlayerEngine.call("play", ...)` → `__wv.call` → `JsBridge.onCall`.
- **Controls**: pause/resume/skip/seek/shuffle/repeat through `PlayerAPI`.
- **Now playing**: `PlayerAPI.getState()` on its `update` events (DOM polling is the fallback).
- **Like**: `LibraryAPI.contains/add/remove`.
- **Ads**: `AdManagers.audio` and its `inStreamApi` are disabled and their `enable` replaced, so the
  page can't arm them again. Ads the server still queues are muted and skipped.
- **Data**: `__wv.gql` uses the page's own GraphQL loader when it has the operation's hash.
- **Navigation**: the page's own router history instead of a `pushState` hack.
- The page is told it is always visible (`document.hidden` = false) so Chromium doesn't throttle it.

Every one of these falls back to the older path (Web API, DOM clicks) if the registry isn't found, so a
Spotify update that breaks it degrades the app instead of breaking it. Service names to check in
`chrome://inspect` if it stops working: `PlayerAPI`, `LibraryAPI`, `AdManagers`.

These techniques were learned by reading Myspoti (github.com/kota-zo/myspoti, GPL-3.0). Wavelet's code
is written from scratch: don't paste code from Myspoti into this repo.

### Where screen data comes from (and why)

The public Web API (`api.spotify.com/v1`) rate-limits the web player's token hard: the first real
build showed "Spotify is rate-limiting requests" on Home. So screens no longer use it. Instead:

1. **Tee.** The hidden page fetches Home (`home`) and Your Library (`libraryV3`) by itself on load.
   The fetch hook copies those responses to Kotlin (`JsBridge.onGql` → `Pathfinder.onPageResponse`).
   Opening the app costs Spotify zero extra requests.
2. **Replay.** `Pathfinder.direct(op, vars)` → `__wv.gql`: re-runs an operation inside the page with
   the page's own headers (authorization, client-token, app-platform, ...), its persisted-query hash,
   and its last variables with ours merged on top.
3. **Navigate.** If the page hasn't used an operation yet (no hash/variables), `Pathfinder.viaPage`
   moves the web player to the matching page with `history.pushState` (playback keeps going) and
   waits for the page to fetch it. That also teaches step 2 the operation for next time.
4. Only if all that fails: `SpotifyApi` (v1).

| Screen | Operation(s) | Page used for step 3 |
|---|---|---|
| Home (greeting, shortcuts grid, first 5 shelves) | `home` | (loaded on start) |
| Discover (remaining home shelves + moods) | `browseAll` | `/search` |
| Library | `libraryV3` | (loaded on start) |
| Search | `searchDesktop` | `/search/<query>` |
| Playlist / album / artist / Liked songs | `fetchPlaylist`, `getAlbum`, `queryArtistOverview`, `fetchLibraryTracks` | `/playlist/<id>` etc. |

Operation names and variables are Spotify internals. If a screen stays empty: connect a debug build
over adb, open `chrome://inspect`, look at the Network tab for `pathfinder` requests and update the
names/variables in `Pathfinder.kt`. `Gql.items` doesn't care about the response layout.

Playback start: `SpotifyApi.play` first (it can start any song in any list). If it fails (429, no device),
`PlayerEngine.openAndPlay(uri, trackId)` navigates the page to the playlist/album and clicks that song's
row, or the big play button; if nothing starts within 12 s it reloads the page there.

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

1. **Compile errors** on first build. Fix minimally.
2. **Spotify DOM selectors** in `wavelet.js` (`data-testid="control-button-playpause"`,
   `control-button-skip-forward`, `control-button-skip-back`, `control-button-shuffle`,
   `control-button-repeat`, `playback-position`, `playback-duration`, `context-item-link`,
   `context-item-info-title`, `context-item-info-subtitles`, `now-playing-widget`, `login-button`,
   `user-widget-link`, `play-button`, `action-bar-row`, and the ad markers). Spotify changes these.
   Debug builds enable WebView remote debugging: on a device connected over adb, open
   `chrome://inspect` on a desktop Chrome to see the hidden page and check selectors.
3. **Pathfinder operation names/variables** (see "Where screen data comes from"). Don't move screens
   back to `api.spotify.com/v1`: it returns 429 for the web player's token. Never add retries on 429.
4. **Playback start**: `SpotifyApi.play` needs the hidden player's device id. If the API call fails,
   `PlayerEngine.openAndPlay` navigates the hidden player to the item page and clicks the row or play
   button (`tracklist-row`, `play-button` selectors).
5. **Old devices**: Android 6 phones and cheap TV boxes often have an old WebView or no Widevine.
   The spoof gets past Spotify's browser check, but if the WebView is too old to run the web
   player's JavaScript, or lacks Widevine, playback can't work. Tell the user to update
   "Android System WebView" (or Chrome on Android 7-9) if possible.

## Manual test checklist

- Phone: log in via web page → Home loads with your name, playlists, recently played.
- Tap a playlist → detail → Play → audio starts, mini player shows, notification appears.
- Lock screen / notification controls work; playback continues with the app in background.
- Search: type → results; press search on keyboard → saved in Recent searches; remove one; Clear.
- Settings: ad blocker toggle (free account: ads are muted/skipped when on, shown when off);
  dynamic color toggle (colors stop following the cover when off); Log out.
- TV (emulator with Android TV image works): QR screen shows a code; phone scan logs the TV in;
  rail navigation with D-pad; Back goes to Home; media keys on the remote control playback.

## Conventions

- Kotlin, Jetpack Compose, no DI framework, no navigation library (state lives in `MainViewModel`).
- Keep `wavelet.js` ES2015: no optional chaining or `??` (old WebViews).
- Don't add a user-agent/engine setting; the spoof stays hidden.
- UI copy: sentence case, short, no exclamation marks.
