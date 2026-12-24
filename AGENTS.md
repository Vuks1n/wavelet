# Wavelet: guide for AI coding agents

Read this whole file before touching anything. It tells you what the app is, how it works,
how to build it, and what is most likely to need fixing.

## What Wavelet is

A personal Android app (phones on Android 6.0+ and Android TV) that plays Spotify through the
**official Spotify web player running in a hidden WebView**, with its own native UI on top. Same idea as Spotifuck / SpotiDuck, but the user never sees the web page: they see
native Compose screens (Home, Discover, Search, Library, Now playing, Settings) and the web
player only produces audio.

It is for personal sideloading only. It is not on the Play Store and is not affiliated with Spotify.

## Status

- **1.1.0** restores the 0.5.1 mobile account flow with login and registration. The app ID,
  release identity and direct LARP RPC contract are unchanged from 1.0.0. AccountTest covers
  routes and viewport changes, and MotionTest checks animation, freeze and resume on a frame clock.
  Keep the alternative session field masked. Keep account URLs, parameters and console output
  out of logs. Only the player receives the playback script.
- Motion.kt holds drawing clocks and press interactions. Skyline.kt layers the static assets from
  design/skyline and translates the train independently. Honor Reduce motion and Android's system
  animation scale. The dock has a landscape variant. Keep scroll state for tabs.
- **1.0.0** is the first stable release. Keep builds off push. The manual Release workflow takes the
  stable tag, builds assembleRelease, restores the existing signing identity only for signing,
  checks the stable certificate and creates a draft. The stable app ID is dev.wavelet.player, so it can coexist with the differently signed dev.wavelet.app beta. Review the APK and publish as stable.
  Keep .github/release-notes.md in sync. Never expose the signing key.
- The direct Discord switch in Settings starts off. LarpProvider.kt checks Binder UID and the
  signed LARP RPC package, then gives it current metadata only. Never return credentials or audio.
  Both official signers must match the pins. Android playback detection remains available to
  earlier apps independently of this switch.
- Run ./gradlew testReleaseUnitTest assembleRelease. ScreenTest covers phone, compact, landscape
  and TV layouts with synthetic data. LarpLinkTest checks the metadata and privacy rules.
- The data calls of `assets/wavelet.js` (`home`, `search`...) were tested against the live Spotify
  web player in a desktop browser (see "Testing wavelet.js").
- **0.2.0 rewrote login, the relay and the play sequence** (`web/Relay.kt`, `web/PlayerEngine.kt`, most
  of `wavelet.js`). That work was done where Spotify can't be reached and there is no phone, so it was
  checked like this and no further: the sources compile (with kotlinc 2.1.0 and the Compose plugin
  against the pinned library versions, assembled by hand: Google's Maven repository wasn't reachable,
  so **`./gradlew assembleDebug` itself has not been run on 0.2.0**; the two new dependencies,
  OkHttp and `org.brotli:dec`, are on Maven Central); `tests/page-script` passes (the script in
  Chromium against a made-up Spotify page); the relay was run on a desktop JVM against a local HTTPS
  server (headers, bodies, unpacking, refusals). **Nothing in 0.2.0 has run on Android or played a
  real song yet.** The first report from the owner's phone decides what needs adjusting: ask for
  Settings > Player > Copy details.
- **0.2.1**: after the first phone report, Widevine keys that can't be made at a hardware level are made
  at the software level (see "Playback"). **The owner confirmed that 0.2.1 logs in and plays music** on
  that phone (Xiaomi, Android 14, WebView 157).
- **0.3.0**: screens open from a saved copy (`ScreenCache.kt`), an audio quality choice read from
  Spotify's own Settings page, the phone's tab bar tucks away while scrolling, QR login keeps working
  with a VPN on (`Lan` in `pair/Pairing.kt`). Compiled and `tests/page-script` passes; **none of the
  four has run on a device yet**, and the quality menu was only tried against a made-up page.
- **0.4.0**: the look was redone at the owner's request ("rewrite the gui"), after four screenshots
  of app designs they sent as references (dark screens, a lime accent, soft color glows, frosted cards
  with big corners, a floating pill bar with round icons). See "Look" below. The owner has since run it: Home and Now
  playing look as meant on their phone. The other screens (Search, Library, Settings, login, TV) have
  only been compiled.
  Nothing under `web/`, `api/` or `wavelet.js` changed.
- **0.4.1**: the owner ran 0.4.0 (two screenshots: Home and Now playing look as meant) and said dynamic
  color "doesn't work right": the glow followed the cover but the buttons stayed lime. The accent
  follows the cover again. Lists now fade to black behind the phone's dock.
- **0.4.2**: two more screenshots, both of black-and-white covers under a lime glow with lime buttons.
  Covers without color now give white buttons and a grey glow (`greys` in `ui/Theme.kt`) instead of
  falling back to lime.
- **0.4.3**: first report from a TV (Sony BRAVIA 2015, Android 6.0.1, WebView 107, Widevine L3): the
  player page loaded, logged no error, and Spotify's player never appeared. Spotify's help page says
  the web player supports browsers "updated within the last 30 months"; WebView 107 is from 2022 and
  is the last one Android 6 gets. The cause could not be seen from here (Spotify isn't reachable and
  the 0.4.2 report only carried the page's title), so 0.4.3 does what can be done blind, see "Old
  WebViews": fills in the functions such a WebView lacks, claims a newer Chrome, and makes the report
  say what the page was. **The owner ran it: on that TV Spotify's player now starts** (33 s after
  the load began; logged in, 104 operations read).
- **0.4.4**: the same TV's second report. The player runs, but the WebView can't make Widevine keys
  there, not even at the software level ("MediaCrypto not available" at `SW_SECURE_CRYPTO`), so the
  page switches its player off and nothing can sound. The WebView gives no reason. Two things were
  wrong on our side and are fixed: taps on the TV started the music on the owner's phone (the play
  command went to the account's active device; `deadHere()` in the script now sends nothing when
  the keys can't be made and the page's player is off), and the script gave up on a slow page too
  early (now 90 s). The cause itself is not known yet: `web/Widevine.kt` now looks at the device's
  Widevine outside of the WebView when this happens and writes what it finds to the report (see
  "Protected audio that doesn't start").
- **0.4.5**: the third report from that TV has the cause. Android's own Widevine works there (session,
  MediaCrypto and a licence request, with the certificate the device has had for years). A WebView
  wants a certificate of its own per site, asks Google's certificate server for it, and **Google
  answers 403** (to the WebView: `Provisioning origin ID` then `MediaCrypto not available` in its log
  lines; and to the app's own check, with Google's general "403" web page). Not known yet: whether
  Google refuses that old device (Widevine system 4445) or the network the TV was on. 0.4.5 asks the
  same server something harmless to tell the two apart, says which in the toast and in Settings,
  and loads the player again when the network changes (a VPN coming up) after the keys failed.
  **If it is the device, Spotify's web player can never play on that TV**, and the only way to sound
  there would be native playback (see below), which is not built.
- **0.5.0**: "Play on TV", at the owner's request ("share the music on the TV… shows what's playing…
  even if not logged in… works even if I have VPNs on"): a phone that plays sends its sound to a TV
  over the home network, and the TV shows the song (`share/`, see "Play on TV"). It also is the way
  around that TV's Widevine problem, since the TV plays plain sound and needs no Spotify player.
  **Compiled only. Nothing of it has run on a device**: not the recording of the app's own sound on
  the phone, not the finding of the TV, not the playing on the TV. Expect the first report to need
  a fix; "Copy details" on either side has `share:` lines.
- `tests/page-script` is run by hand (see "Testing wavelet.js").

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

- **Only the player uses a desktop profile.** Account pages use the standard mobile WebView. The player claims to be desktop
  Chrome on Linux, with the Chrome version of the device's real WebView (a WebView older than
  `MIN_WEBVIEW` claims `CLAIMED_CHROME` instead, see "Old WebViews"). Three places tell the same
  story: the User-Agent string and the client hint headers (`Spoof` in `web/PlayerEngine.kt`), and
  `navigator.platform` / `userAgentData` / `maxTouchPoints` (`assets/wavelet.js`). The made-up third
  "brand" in the client hints follows Chrome's own rule for that version (`Spoof.brands`). The
  `X-Requested-With` header, which names the app, can't be switched off on current WebViews; the
  requests where it does harm are sent by `web/Relay.kt` instead (see "The relay"). There is
  deliberately **no setting** for the engine or user agent.
- **Ad blocker**: on by default, toggle in Settings.
- **Dynamic color** (buttons and glow follow the album art, white and grey for a cover without color;
  lime when off or when nothing plays):
  on by default, toggle in Settings.
- **Search history**: last 20 searches, stored locally, shown on the Search screen with per-item
  remove and Clear.
- **Login**: phone: real Spotify login page in the WebView, or paste the `sp_dc` cookie.
  TV: QR code (see below), or the login page on the TV. A login with the page counts once the web
  player confirms a session or a new session arrives on the HTTPS return to the player. A pasted or QR cookie counts at once and is checked
  when the player loads (see "Login").
- The 1.1 look uses ink surfaces, bright lime and mint, album-based colors, Space Grotesk headings,
  DM Sans and the W mark in docs/logo.svg. Identity.kt contains the marks, static curves, vinyl,
  missing-cover patterns, feature cards and direct companion settings. PhoneShell.kt keeps the
  collapsible bottom dock with labeled tabs, mini player and adaptive full player. Keep floating
  controls opaque. The earlier look-0.4 and preview directories are historical studies.

## How it works

```
MainActivity (Compose)
 ├─ EngineHost (ui/Root.kt): the app's ONE WebView, owned by PlayerEngine
 │    hidden player: alpha 0, 1100x720dp, untouchable, loads https://open.spotify.com/
 │    account page:  same WebView in a native PlayerViewport below the Compose toolbar
 │    assets/wavelet.js (document start) ──► WaveletBridge.postMessage(JSON) ──► PlayerEngine.onPageMessage
 │                                        ◄── evaluateJavascript("__wv.…")  ◄──
 │    the page's Spotify Connect requests ──► 'net' message ──► web/Relay.kt (OkHttp) ──► Spotify
 ├─ PhoneShell / TvShell: native screens
 │    everything ─► PlayerEngine.call(name, args) ─► __wv.call ─► api.<name> in wavelet.js
 │                  ─► the web player's own services ─► 'call' message {id, ok, v}
 └─ PlaybackService: foreground service + MediaSession + media notification
```

No request goes to `api.spotify.com`: the web player's token gets 429 there. Screens are filled
through the page. The one HTTP client in the app is the relay, and it only sends what the page
itself was about to send (see "The relay").

Key files:

| File | What it does |
|---|---|
| `app/src/main/assets/wavelet.js` | Runs inside Spotify's pages. Part 0: functions an old WebView lacks. Part 1: Linux spoof. Part 2 (open.spotify.com only): wraps the page's `fetch()` for the relay and watches what those requests say about the page's device; finds the web player's service registry and offers `api.*` to Kotlin: `home`, `browse`, `library`, `search`, `tracks`, `play`, `seek`, `like`, `status`, `quality`, `setQuality`. Reports now-playing state, rushes audio ads, reads GraphQL operation hashes from Spotify's JS files |
| `web/PlayerEngine.kt` | Owns the WebView (process-lifetime, `MutableContextWrapper`), `Spoof`, `EngineWebView` (stays "visible" for Chromium), the message channel with the page, navigation allow-list, Widevine permission grant, the login flow (`LoginStage`), page errors and every kind of recovery (retry, network back, stale token, new WebView), `call()`, `status` and `state` flows, the log behind "Copy details" |
| `web/Relay.kt` | Sends the web player's Spotify Connect requests with OkHttp in place of the WebView (see "The relay") |
| `web/Widevine.kt` | Looks at the device's Widevine outside of the WebView when the page can't make keys, and reads the WebView's own lines from the system log. Only writes to the report |
| `web/AdBlock.kt` | Refuses other companies' ad and tracker hosts. Never Spotify's own hosts (see "Ads") |
| `api/Models.kt` | `Item`, `Shelf`, `Category`, `SearchData`. `Item.fromJson` reads exactly what `entity()` in wavelet.js writes |
| `Prefs.kt` | `Prefs` (settings, history, `loggedIn` with `signIn`/`signOut`, the app's copy of sp_dc, the last registered device, operation-hash cache, StateFlows) and `Session` (read/write the sp_dc cookie via `CookieManager`; it's HttpOnly so page JS can't) |
| `ScreenCache.kt` | The last answer for Home, Browse, Library and each opened list, as JSON files in `filesDir/screens`. `MainViewModel.load` shows the saved copy at once and replaces it when the fresh answer arrives. Cleared at log-out |
| `pair/Pairing.kt` | QR login: `PairServer` (TV, tiny HTTP server on port 8787), `PairClient` (phone), `Qr` (ZXing bitmap), `Lan` (the home network and its address, as opposed to a VPN's) |
| `share/Share.kt` | "Play on TV": the wire format (`ShareProto`), the TV's side (`ShareReceiver`: listens on port 8790, plays what it is sent, says what is playing), and how a phone finds TVs (`ShareFinder`) |
| `share/ShareService.kt` | The phone's side: a foreground service that records the app's own sound (Android 10+ playback capture) and sends it with the song's details |
| `ui/Share.kt` | The TV's full-screen "a phone is playing here" (`TvShareScreen`) and the phone's "Play on TV" card (`ShareSheet`) |
| `service/PlaybackService.kt` | Foreground service (`mediaPlayback` type), MediaSessionCompat, MediaStyle notification, a partial wake lock and a Wi-Fi lock while music (or an ad) plays and for a minute after. Started by `WaveletApp` whenever playback starts |
| `ui/MainViewModel.kt` | Navigation state, data loading (`Section<T>`), search with debounce, playback actions and their error messages, settings actions, QR scan, toasts |
| `ui/Root.kt` | `WaveletRoot` and `EngineHost` (where the WebView sits in the layout) |
| `ui/Login.kt` | Phone login card, TV QR login screen, `WebLoginScreen` (bar, and the loading, "Signing you in…" and error messages around the login page) |
| `ui/Theme.kt` | Colors (`Lime`, `Bg`, `Surface`, `SurfaceHigh`, `Hairline`), phone/TV `Dims`, `Modifier.panel`, `tintedSurface()` (player bars), `Modifier.focusRing` (TV focus), `AppBackground`, colors from album art via Palette |
| `ui/Components.kt` | Shared building blocks (Art, `RoundButton`, `Pill`, `Chip`, cards, rows, grids, toast, loading/error boxes) |
| `ui/Screens.kt` | Home, Discover, Library, Search, Detail (playlist/album/artist), Settings (with the Player section). Shared by phone and TV |
| `ui/PhoneShell.kt` | Phone chrome: labeled navigation (`BottomNav`, four tabs), mini player above it, now-playing sheet, overlays. Scrolling a list down slides the bar away and the mini player settles in its place; scrolling up brings it back (`scrollWatch`, `tuck`) |
| `ui/TvShell.kt` | TV chrome: side rail, bottom player bar. D-pad driven, `focusRing` everywhere |

### The web player's service registry

The web player keeps its services in a registry it passes down through a React context. `wavelet.js`
finds it by walking the React fiber tree from `#main` (`__reactContainer$...` key, first context value
with `getRegistry()`), then resolves services by their Symbol description. Nothing in the app clicks
buttons or reads the page's layout, with one exception: audio quality (below).

**Audio quality** (`api.quality`, `api.setQuality`): no service is known to set it, so the script reads
the "Streaming quality" `<select>` of the web player's own Settings page (`/preferences`, where the
page is parked anyway) and picks in it with a `change` event. `qualityMenu()` finds the menu by its
id, name or label containing "quality", or by options that read like quality levels; a page without
it (free accounts) gives an empty list and Settings says so. This was written without access to
Spotify: if Settings shows no choice on a Premium account, look at that page's selects in
`chrome://inspect` and adjust `qualityMenu()`. At boot the script logs
`player: quality and load-ahead hooks: …` (method and service names that sound like quality or
preloading), so a report shows whether Spotify offers a proper call to use instead.

**Loading songs ahead**: the web player buffers the next song in the queue by itself before the
current one ends. Nothing is known that loads other songs ahead of a tap; the app doesn't try.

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

### The relay

A WebView adds `X-Requested-With: dev.wavelet.app` to every request. `setRequestedWithHeaderOriginAllowList(emptySet())`
is still called, but current WebViews accept it and keep sending the header. Spotify answers the web
player's **Connect** requests that carry it with "ok" and then never acts on them: the page registers
its player, sends play, is told all is well, and stays silent. That was the "play does nothing" of 0.1.

So those requests don't leave through the WebView:

1. `wavelet.js` wraps `window.fetch` at document start. Requests to `…spotify.com/connect-state/v1/…`
   and `…/track-playback/v1/…` (register this page as a device, join Connect, play/pause/skip/transfer
   commands, playback state), and `…/melody/v1/msg/…` play reports once the device was registered
   through the relay, are posted to Kotlin as a `net` message `{id, doc, method, url, headers, body}`.
   Everything else (pages, images, audio, licences, GraphQL) stays in the WebView. So do bodies that
   aren't text.
2. `Relay.send` checks the address against its own allow-list (https, a spotify.com host, one of
   those three folders, no `..`), and sends it with OkHttp: the page's headers (its token, client
   token...) plus the ones a desktop Chrome adds itself (`sec-ch-ua*`, `User-Agent`, `Origin`,
   `Referer`, `Sec-Fetch-*`, `Accept-Language`...), **no cookies**. The registration body's
   `"name":"Web Player…"` becomes `Wavelet (<phone model>)`, which is the name in Spotify's device list.
3. The answer (gzip, deflate and brotli unpacked; text, or base64 for bytes) goes back with
   `__wv.net(doc, id, status, headers, body, base64)` and the page's `fetch()` resolves with an
   ordinary `Response`. Status 0 means it could not be sent: the page sees `TypeError: Failed to fetch`
   like in a browser without network, and retries by itself. The client waits at most 10 s to
   connect and 15 s for an answer, pings idle connections, and drops its connections when the
   phone's default network changes (`Relay.networkChanged`), so play and pause don't hang on a
   dead connection after a switch between Wi-Fi and mobile data.

Fallbacks, all in `wavelet.js`: a send that fails is a network error for the page, never a reason to
send Connect requests through the WebView again (that brings back the silent "ok"). Only a bridge
that's gone switches the relay off for that page (`relay: off` in the report). A `402`
to a command is asked once through the page's own fetch; that is kept (`relay: page`) only if sound
follows within 10 seconds.

The relayed requests also tell where the page's player is at, which nothing else does reliably
(`observe()` in the script, `dev` messages to Kotlin):

| Seen | Meaning |
|---|---|
| `POST …/track-playback/v1/devices` 2xx | the page is registered as a Spotify device |
| `PUT …/connect-state/v1/devices/hobs_…` 2xx | the device joined Connect: commands work from here |
| a command answered `404 DEVICE_NOT_FOUND` | the command was sent before Spotify knew the device |
| a command answered `402`/`403` | Spotify refused it (account restriction) |
| three `401` within 30 s | the page's token went stale: `PlayerEngine` reloads the page |

A web player takes a new device id on every load and only signs it off when the page closes
normally. `Prefs.lastDevice` remembers the last one, and the next start sends its sign-off
(`goodbye()`), so killed runs don't pile up as ghost devices in the account's device list.

"Copy details" has a `Relay:` line and `relay: METHOD host/path -> status` log lines for
registration, join, commands and every error (ids cut out, never a token or a body).

### Playback

`MainViewModel.startPlayback` → `api.play` in the script:

1. If an ad is the current item, wait for it to be rushed out (Spotify refuses play during ads).
2. On a page that loaded less than 20 s ago: wait (up to 6 s) until the relay saw the device join
   Connect. A page says "ready" a moment before that, and a play sent in the gap is lost.
3. If another device of the account is the active one, `pullToLocalDevice()` first. Otherwise the
   play command goes to that device and this phone stays silent.
4. `PlayerAPI.play`, retried on the errors a freshly loaded page gives ("No such device", "not ready").
   Still refused: pull playback here and ask again; still refused with a picked song: play the list
   without picking the song.
5. `started()` waits up to 10 s for real sound (state says playing and an audio element's clock
   moves, and the item is not the song that was already playing before the command). It stops waiting 2 s after the relay saw the command turned down. A command that was lost
   (`DEVICE_NOT_FOUND`, or the device joined only afterwards) is sent once more; a refused picked
   song falls back to the list.
0. Before anything is sent: if the last try to make Widevine keys failed and the page says its own
   player is disabled, nothing is sent and the answer is `{started: false, off: true, …}`
   (`deadHere()`). A command sent anyway goes to the account's active device and plays there.
6. The answer is `{started: true, picked}` or `{started: false, playing, ad, drm, device, relay,
   refused, lost}`. `whyNotPlaying()` turns the second into the toast the user sees; `picked: false`
   gives a short note that the list plays in its own order.

Audio needs Widevine: `Chrome.onPermissionRequest` grants `RESOURCE_PROTECTED_MEDIA_ID`.
On phones with hardware Widevine (L1) the page may ask for a hardware level the hidden WebView can't
open. First report from a phone (Xiaomi, Android 14, WebView 157, L1): "EMEError: MediaCrypto not
available", the page switched its player off, never registered, every command got
`404 DEVICE_NOT_FOUND`. `wavelet.js` now logs what the page asks for (`drm: the page asks for …`)
and, when the keys can't be made at a hardware level (`HW_*`, `SW_SECURE_DECODE`), makes them at
`SW_SECURE_CRYPTO` instead (`drm: the software level works` / `…failed too`). With this, 0.2.1
plays on that phone. Never ask for
DRM yourself while the page starts (the old boot-time probe got in the page's way): `drmProbe()` only
runs after a play failed or from Settings.

### Old WebViews

Android 6 can't get a WebView newer than 106/107, Android 7 none newer than 119, Android 8 and 9 none
newer than 138. Spotify builds the web player for browsers of the last 30 months, so on the first two
its code calls functions that aren't there. Three things are done about it, none of them verified on
such a device yet:

- **Part 0 of `wavelet.js`** adds the missing functions before any of Spotify's code runs (it is
  injected at document start into every `*.spotify.com` frame): `Array.toSorted` and friends,
  `Array.fromAsync`, `Object.groupBy`, `Promise.withResolvers`, the `Set` operations, `URL.canParse`,
  `AbortSignal.any`, `document.requestStorageAccess` (Spotify's pages call it), popover calls that do
  nothing, and more. Each is only added when missing, so a current WebView is untouched. The list is
  everything that became "widely available" after Chrome 107 and can be written in script. New
  **syntax** can't be added this way (a regular expression with the `v` flag, Chrome 112, is the one
  that Spotify could ship): a file with it won't parse, and the report then shows a
  `page error: Uncaught SyntaxError … (file:line)`. Nothing fixes that short of another browser engine.
- **The claimed Chrome version** is `CLAIMED_CHROME` (150) when the WebView is older than
  `MIN_WEBVIEW` (125), in the User-Agent, the script's `userAgentData` and the relay's headers alike,
  in case Spotify's server or page decides by version number. Raise both about once a year.
- **The report** says what happened on a page whose player doesn't appear: `this WebView lacks N
  functions… filled in`, `page error: … (file:line)` from the console, `page: a script didn't load`,
  `didn't load: host/file: ERR_…`, `page: failed quietly: …` (a promise nobody caught, with its
  stack), after 45 s `player: not there after 45 s (reason): html class…, #main with N children,
  React attached or not…; the page says: …`, and at the end the page's own text. Read it like this:
  a `TypeError: x.y is not a function` names a function to add to Part 0 (and to
  `tests/page-script/test_fill.js`); "React not attached" with text like "not supported" is a refusal
  by Spotify's page (look for what it tests); "React attached" but "services were not found" means the
  page runs and the lookup in `findPlatform()` needs a look.

The app says so on the login page and in Settings > Player (`PlayerEngine.oldWebViewNote`): "update
it in the Play Store" only where an update exists (Android 8+).

### Protected audio that doesn't start

"MediaCrypto not available" from `createMediaKeys` is all a page learns when the WebView can't set
up Widevine. Inside, the WebView (its `MediaDrmBridge`, which runs in the app's own process) opens a
MediaDrm session for the site; on Android 6+ it keeps one certificate per site, so a new site means
asking Google's certificate server first; then it makes a MediaCrypto. Any of the three failing gives
that one message. Known cases:

- A phone with hardware Widevine (L1) asked at a hardware level: the script asks again at the software
  level and that works (Xiaomi, Android 14).
- The owner's 2015 Sony TV (Android 6.0.1, WebView 107, Widevine "1.0", L3): fails at the software
  level too. Open.

When the page logs `drm: the keys could not be made`, `PlayerEngine` starts `Widevine.diagnose()`
once per app start (also from Settings > Player > tap to test). It logs, all under `widevine check`:

1. The lines the WebView and Android's media code wrote to the system log (an app can read its own;
   `cr_media` is the WebView's key handling). This is where the WebView's own reason is, if it gave one:
   `Not provisioned during openSession()`, `Provision failed`, `Cannot create MediaCrypto`,
   `failed to provide provision response`…
2. The Widevine properties (vendor, version, level, system id, sessions).
3. "as an app": open a session, fetch the certificate from Google if the device has none, make a
   MediaCrypto and a licence request. This is what a native player would need.
4. "the way the WebView asks": the same with `privacyMode`, `sessionSharing`, level L3 and an
   `origin` (a fixed made-up one, so at most one certificate is ever asked for).

How to read it: step 4 fails where the WebView fails, with the reason (Google's server answered
4xx/"refused this device" = the device is too old or revoked for new certificates, nothing to do in
the app; "could not be reached" = network, VPN or region; `origin` can't be set = this Widevine has no
per-site certificates). A 403 can be either the device or the network, so the check then asks the
same address without a request in it and another public Google service, logs both answers, and
concludes "it is the network" when Google refuses those too. `Widevine.verdict` keeps the conclusion
in words for the user (`PlayerEngine.protectedAudioNote`, shown by the play toast and Settings >
Player). The certificate is kept by the device once it has been fetched, so a network Google accepts
is only needed once; `onNetworkChanged` reloads the player when the network changes after the keys
failed (Android 6 has no default-network callback: there every network that comes up counts). If step 4 fails and step 3 works, the device's Widevine is usable by an app
but not by a WebView: the only way to sound on that device would be playing the audio natively
(fetching and decrypting Spotify's files with MediaDrm in Kotlin), which the app does not do and
which would be a large piece of work against the "everything through the page" design. If both work,
the fault is inside the WebView: read step 1. The check changes nothing for the WebView.

### Ads

The account type decides: Premium has none. On a free account Spotify's **server** puts audio ads in
the queue as normal items. Do not block Spotify's own ad requests or the ad audio files, and do not
switch off the page's ad managers: when the page can't load an ad, the ad stays the current item for
good and Spotify refuses every play and skip (one of the things behind "play does nothing" in an
earlier build). Instead `tick()` in the script plays an ad at 16x with the volume at 0.001, which ends
it in a second or two. **Never `muted` and never volume 0**: Chromium pauses media that plays muted in
a page it doesn't show, and the song after the ad would stay paused. The page sets its volume again
when the next item loads, so a `volumechange` listener turns it back down while the ad lasts, and
the old volume is restored after. `AdBlock.kt` only refuses third-party ad servers and trackers.

### The WebView host

- One WebView for everything. Web login shows it; logging in keeps it and the page Spotify sent it to.
- `EngineWebView` always reports its window as visible and holds back `onDetachedFromWindow`, so
  Chromium doesn't throttle or pause the page when the app is in the background or the activity is
  gone. `wavelet.js` also pins `document.hidden` to false.
- Main-frame navigation is limited to Spotify and the login providers Spotify offers (`NAV_HOSTS`).
- **Page → Kotlin** is one channel: `WaveletBridge.postMessage(JSON text)`, each message
  `{t: type, k: key, …}`. On current WebViews the object comes from `WebViewCompat.addWebMessageListener`,
  exists only in pages of `https://open.spotify.com`, and only the top frame is listened to. Old
  WebViews get a classic `@JavascriptInterface` (`LegacyBridge`), which every page and frame can see;
  there the random per-start key that Kotlin writes into the script (`__WAVELET_KEY__`) is what keeps
  other pages out. Types: `hello`, `boot`, `state`, `call`, `log`, `ad`, `ops`, `net`, `dev`, `stale`,
  `session`. **Kotlin → page** is `evaluateJavascript("__wv.…")`: `call`, `cfg` (answer to `hello`:
  ad blocker, cached operation hashes, last device), `net`, `session`, and the transport controls.
- `PlayerEngine.status` (`Phase` IDLE / LOADING / READY / FAILED, `LoginStage`, page URL, error)
  drives the login page's messages and Settings > Player. `PlayerEngine.report()` is what
  "Copy details" copies: versions, state, relay and device, and the last 200 log lines, no cookie or token.
- Recovery, all in `PlayerEngine`: a player page that didn't load is tried again by itself after
  2, 5, 15, 30 and 60 s (`pageFailed`) and when the network comes back (`watchNetwork`); a load that
  never starts fails after 30 s, a page whose player never appears after 90 s (an old TV needs 33 s); three 401s reload the
  page for a fresh token; `call()` asks again when the page was reloaded under it.
- A page that neither asks for DRM nor registers its device within 20 s of a logged-in start never
  will (seen right after logins): `watchProtectedAudio` throws the WebView away and makes a new one
  (`replaceWebView`, at most twice in ten minutes, never while something plays, and only when the
  relay is on, because the relay is what sees the registration). A crashed renderer goes the same way.
  `PlayerEngine.generation` tells `EngineHost` to attach the new view.

### Login

`Prefs.loggedIn` (stored as `signed_in`) is what the UI follows.

- **With Spotify’s page** (`AccountPage.LOGIN` or `AccountPage.SIGN_UP`): the native
  `PlayerViewport` is resized for the keyboard and only placed on top of the UI at
  `LoginStage.SHOWN`. The app checks that the account page has rendered content. A regional
  suggestion is followed once, only to a sign-up path on the HTTPS www.spotify.com site.
  On return to open.spotify.com, the player confirms the session or a newly issued Spotify
  session is accepted. An existing unchanged session by itself is insufficient. A blank page
  or a timeout offers a retry. Registration can also open in the browser, followed by a
  separate login inside Wavelet.
- **Pasted or QR cookie** (`Session.applySpDc`): logged in at once. If the player then says nobody
  is logged in, the page is loaded once more (and the cookie put back if the WebView lost it)
  before `EngineEvent.LoggedOut` logs the app out with a message. One anonymous reading is never
  enough: a page that loaded badly says the same.
- Cookies are flushed to disk after a login and in `MainActivity.onStop`; an app swiped away right
  after logging in used to lose the session.

### Testing wavelet.js

The script can be run against the real web player in any desktop browser where Spotify is logged in.
Spotify's CSP blocks loading it from localhost, so carry it in `window.name`:

1. Serve a page from localhost that does
   `fetch('wavelet.js').then(r => r.text()).then(t => { window.name = t; location.href = 'https://open.spotify.com/'; })`.
2. On open.spotify.com, in the console: `window.msgs = []; window.WaveletBridge = { postMessage: function (t) { var m = JSON.parse(t); msgs.push(m); if (m.t === 'hello') setTimeout(function () { __wv.cfg({ adblock: true, ops: null, ghost: null, relay: false }); }); } };`
   then run `(0, eval)(window.name)`. `relay: false` leaves the page's requests alone, which is right
   in a desktop browser (no X-Requested-With there, and nobody to answer `net` messages).
3. Call `__wv.call(1, 'home', {timeZone: 'Europe/Berlin'})` and so on, and read the `call` message in `msgs`.

Desktop browsers without Widevine (plain Chromium builds) answer `play` with
`{started: false, drm: {ok: false}}`: that is the expected "no DRM" path, not a bug.
Check syntax with any ES parser before committing; the file must stay ES2015.

Without Spotify: `tests/page-script/test_page.js` runs the script in headless Chromium inside a
made-up open.spotify.com page (a fake service registry, a fake player that sends a Connect command and
plays a silent sound) and plays Kotlin's part. It covers the message channel, the relay wrapper
(what is relayed, odd answers, aborts, failures, the 402 path), device tracking, the ghost sign-off,
the play sequence with its retries, ads, and that login pages get the spoof and nothing else.
Run it after every change to the script: `cd tests/page-script && npm install && node test_page.js`.
It says nothing about what the real Spotify does.

`tests/page-script/test_fill.js` checks Part 0: it takes each function away from Chromium, runs the
script, and compares the stand-in's answers with the real function's. Add a case with every function
you add.

These techniques, and in 0.2.0 the relay, the device signals, the token-based login check, the ghost
sign-off and the "never mute" rule for ads, were learned by reading Myspoti (github.com/kota-zo/myspoti,
GPL-3.0), which found them on real phones. Wavelet's code is written from scratch: don't paste code
from Myspoti into this repo.

### QR login flow (TV)

1. TV shows `TvLoginScreen`, which starts `PairServer` and draws a QR for
   `http://<tv-lan-ip>:8787/pair?c=<6-char code>`.
2. Phone (already logged in) → Settings › Log in a TV → Google code scanner
   (`play-services-code-scanner`, no camera permission) → `PairClient` POSTs
   `c=<code>&sp_dc=<cookie>` to the TV.
3. A phone without the app can open the URL in its browser; the TV serves a page with a paste box.
4. TV checks the code, calls `Session.applySpDc`, `Prefs.loggedIn` flips, UI switches to `TvShell`.

Cleartext HTTP is allowed (`res/xml/network_security_config.xml`) only because of this LAN step.

With a VPN on, a device has the VPN's address and its own on the home network. `Lan.address` gives
the home one (the Wi-Fi or Ethernet network without the VPN transport), the server listens on it and
the QR code carries it; the phone's `PairClient` sends over its Wi-Fi network first
(`Network.openConnection`) and the normal way after. Everything else keeps using the VPN. What an
app can't change: a VPN app that forbids apps to step around it, or that blocks the local network.
The messages then say to allow local network (LAN) access in the VPN app.

### Play on TV

The phone plays as always (hidden web player); `ShareService` records what the app itself plays and
sends it to the TV, which plays it and shows cover, title, artist and progress. The TV needs the app
open and nothing else: no login, no working web player, no Widevine.

- **TV** (`ShareReceiver`, started in `WaveletApp` when `isTv`): a TCP and a UDP socket on port 8790 for
  as long as the process lives. `ShareReceiver.session` is non-null while a phone sends;
  `WaveletRoot` then shows `TvShareScreen` in place of everything else (login screen or shell), in
  the song's colors. Sound goes to an `AudioTrack`; a quarter of a second is kept waiting before
  playing and after every gap, and more than 1.5 s waiting is skipped (the phone's clock and the TV's
  differ a little). The remote's media keys and the three buttons on screen go back to the phone as
  commands; Back ends the session (`B` frame, so the phone says "Stopped on the TV").
- **Phone**: Now playing › "Play on TV" (also Settings › Devices) opens `ShareSheet`. `ShareFinder`
  sends a UDP broadcast and, if nobody answers, tries the 254 addresses next to the phone's own.
  A tap on a TV asks for the microphone permission (Android demands it for any recording; no
  microphone is used) and then Android's own "start recording or casting" question; with both,
  `ShareService` starts as a foreground service of type `mediaProjection`, makes an `AudioRecord`
  with `AudioPlaybackCaptureConfiguration.addMatchingUid(own uid)`, and writes frames. It mutes the
  phone's media stream while it runs (the recording is taken before the stream volume) and unmutes
  when it ends. If a phone records only silence while a song plays, the mute is taken back after 4 s.
  Silence isn't sent, so a paused phone costs no traffic.
- **VPN**: the phone's sockets are made by the home network itself (`Lan.home(ctx).socketFactory`,
  `bindSocket`), so they don't go into a VPN; the TV listens on all its addresses. What the app can't
  change is a VPN app that forbids local network access: the card says so.
- Format (`ShareProto`): one line of text each way, then frames of kind (1 byte), length (4), bytes.
  Sound is 16-bit stereo PCM at 44.1 kHz, as recorded: 176 kB/s, nothing for a home network, and
  no encoder or decoder to go wrong on a 2015 TV.
- No encryption and no question on the TV: anything in the home network can play sound on the TV
  while the app is open there. Addresses outside of private ranges are turned away. The owner
  asked for it to work without a login; a pairing step can be added if it ever matters.
- Phones below Android 10 can't record their own sound: the card says so.

Unknowns to check with the first report: whether the WebView's sound is recorded at all (it should
be: it plays as ordinary media under the app's uid, and a WebView can't opt out), and whether muting
the stream leaves the recording alone on that phone (the fallback above covers it if not).

## Things most likely to need work

1. **Playback on a real phone.** 0.2.0 has not played a real song yet (see "Status"). If play gives a
   toast instead of sound, the toast and Settings > Player > Copy details say which step failed. Read
   the report in this order: `Relay:` line (`on`, device registered, joined Connect) and the
   `relay: … -> status` lines (was the device registered and joined, what did the command get);
   `drm.ok false` (no Widevine or an old WebView); `device.disabled true` (the page switched its own
   player off); `device.elsewhere` (another device is active); `refused` 402/403; a page error.
   If there are no `relay:` lines at all, the page isn't using `fetch()` for those requests any more
   (or sends them from somewhere the wrapper doesn't reach): look at the Network tab. Debug builds
   enable WebView remote debugging: with the phone on adb, `chrome://inspect` in desktop Chrome shows
   the hidden page.
2. **Spotify updates.** Service names (`PlayerAPI`, `LibraryAPI`, `TokenProvider`, `ConnectDevicesAPI`,
   `ConnectTransferAPI`), the registry lookup, and GraphQL variables are Spotify internals. Re-test
   with "Testing wavelet.js" and adjust the script. Never move screens to `api.spotify.com/v1` (429).
3. **The login page.** If it stays blank or keeps coming back, the screen offers "Copy details"; look
   for `login:` and `page error:` lines and the WebView version. Pasting an sp_dc cookie is the
   fallback that always works.
4. **Gaps known in 0.2.0** (seen by comparing with Myspoti, not on a phone): a reload (stale token,
   new WebView, crashed renderer) does not resume the song that was playing; nothing repairs a song
   or ad that is stuck; a page whose device never joins Connect is not reloaded by itself; a licence
   answered `401` (the WebView's own request) is not counted as a stale token. If silence after a
   while in the background is reported, these are the places to look.
5. **Old devices** (Android 6 and 7, the owner's 2015 Sony TV): see "Old WebViews" (solved on that
   TV) and "Protected audio that doesn't start" (open: wait for a report from 0.4.4 with its
   `widevine check` lines before changing anything).

## Manual test checklist

- Phone: log in via web page ("Signing you in…" shows briefly, never Spotify's own player), or paste
  sp_dc → Home loads with greeting, shortcuts and shelves. Swipe the app away and open it: still logged in.
- Tap a playlist → detail → Play → audio starts, mini player shows, notification appears. Copy details
  shows `relay: POST …/track-playback/v1/devices -> 200` and a `PUT …/devices/… -> 200`.
- Tap play right after the app starts (the first seconds): it still starts.
- Spotify's device list (another device's Spotify app) shows one "Wavelet (model)", also after
  killing and reopening the app a few times.
- Airplane mode on and off: the screens fill again by themselves.
- Lock screen / notification controls work; playback continues with the app in background.
- Search: type → results; press search on keyboard → saved in Recent searches; remove one; Clear.
- Settings: Player section says "Spotify's player is running"; tap it to test protected audio.
- Settings: ad blocker toggle (free account: ads are silent and over in a second or two when on);
  dynamic color toggle (colors stop following the cover when off); Log out.
- Play on TV: open the app on the TV (logged in or not). Phone: play a song, Now playing › Play on TV,
  pick the TV, allow the microphone permission and the recording. The TV shows the song and plays it,
  the phone is silent. Pause on the phone: the TV goes quiet and says Paused. Play/pause and next on
  the TV's remote act on the phone. Back on the TV ends it and the phone's sound returns. Same with
  a VPN on, on either device.
- TV (emulator with Android TV image works): QR screen shows a code; phone scan logs the TV in;
  rail navigation with D-pad; Back goes to Home; media keys on the remote control playback.

## Conventions

- Kotlin, Jetpack Compose, no DI framework, no navigation library (state lives in `MainViewModel`).
- Keep `wavelet.js` ES2015: no optional chaining or `??` (old WebViews). Part 0 lives in a function
  of its own; helpers added there must stay inside it (a `var bytes` once shadowed Part 2's `bytes()`).
- The relay only ever sends what the page was about to send, to the three folders it knows, without
  cookies. Don't turn it into a general HTTP client, and don't read or store the page's token in Kotlin.
- Don't add a user-agent/engine setting; the spoof stays hidden.
- UI copy: sentence case, short, no exclamation marks.
