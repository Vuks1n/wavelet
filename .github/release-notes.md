**Beta.** Wavelet is unfinished: expect bugs. Parts of this release have not run on a real device yet
(marked below). When something doesn't work, send Settings > Player > Copy details.

Install the APK on your phone (and TV). It installs over earlier builds and keeps your login.

## New in 0.5.0

- **Play on TV** (not yet run on a device): a phone plays a song and sends its sound to a TV with
  Wavelet open on the same Wi-Fi. The TV shows the cover, title, artist and progress, and plays it.
  The TV needs no login. The remote's play/pause, next and previous control the phone; Back on the
  TV stops it. Works with a VPN on, unless the VPN app blocks local network (LAN) access.
  The phone needs Android 10 or newer. Open it from Now playing > Play on TV, or Settings > Devices.

## Since 0.4

- 0.4.5: when protected audio can't start on a device, the app tells whether Google's certificate
  server refused the device or the network, and reloads the player when the network changes.
- 0.4.4: taps on a TV whose player can't play no longer start the music on another device.
  Slow pages get more time to start.
- 0.4.3: old WebViews (Android 6 and 7) get the functions Spotify's web player needs. Spotify's
  player now starts on a 2015 Android TV.
- 0.4.0 to 0.4.2: new look (black, soft glows, floating pill bars); colors follow the album art,
  white for black-and-white covers.

## Known problems

- Some old TVs (seen on a 2015 Sony BRAVIA, Android 6) can't play Spotify themselves: Google's
  server refuses the certificate the web player needs. Use Play on TV from a phone instead.

Personal project. Not affiliated with Spotify.
