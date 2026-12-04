/*
 * Wavelet bridge for the hidden Spotify web player.
 *
 * Injected at document start (WebViewCompat.addDocumentStartJavaScript) and again on page
 * finish as a fallback for old WebViews. Both halves are guarded so running twice is harmless.
 *
 * Part 1 (every *.spotify.com page, including the login WebView): pretend to be desktop
 *   Chrome on Linux, the same trick SpotiDuck/Spotifuck use so Spotify serves the full web
 *   player instead of the "open in app" page. The User-Agent string itself is set in Kotlin.
 * Part 2 (only the hidden player on open.spotify.com, top frame, when WaveletBridge exists):
 *   capture the web player's access token and device id, report now-playing state, expose
 *   playback controls, and mute/skip audio ads when the ad blocker is on.
 *
 * Keep this file ES2015 (no optional chaining, no ??) so it parses on old WebViews.
 */
(function () {
  'use strict';

  var CHROME = '140';
  var BRANDS = [
    { brand: 'Chromium', version: CHROME },
    { brand: 'Google Chrome', version: CHROME },
    { brand: 'Not=A?Brand', version: '24' }
  ];

  // ---------- Part 1: platform spoof ----------
  if (!window.__wvSpoofed) {
    window.__wvSpoofed = true;
    var def = function (obj, key, value) {
      try { Object.defineProperty(obj, key, { get: function () { return value; }, configurable: true }); } catch (e) {}
    };
    var N = window.Navigator && window.Navigator.prototype;
    if (N) {
      def(N, 'platform', 'Linux x86_64');
      def(N, 'maxTouchPoints', 0);
      def(N, 'vendor', 'Google Inc.');
      var full = [
        { brand: 'Chromium', version: CHROME + '.0.0.0' },
        { brand: 'Google Chrome', version: CHROME + '.0.0.0' },
        { brand: 'Not=A?Brand', version: '24.0.0.0' }
      ];
      def(N, 'userAgentData', {
        brands: BRANDS,
        mobile: false,
        platform: 'Linux',
        getHighEntropyValues: function () {
          return Promise.resolve({
            brands: BRANDS, fullVersionList: full, mobile: false, model: '',
            platform: 'Linux', platformVersion: '6.8.0', architecture: 'x86', bitness: '64',
            uaFullVersion: CHROME + '.0.0.0', wow64: false
          });
        },
        toJSON: function () { return { brands: BRANDS, mobile: false, platform: 'Linux' }; }
      });
    }
  }

  // ---------- Part 2: player bridge ----------
  var B = window.WaveletBridge;
  if (!B || window.__wvInit || window.top !== window || location.hostname !== 'open.spotify.com') return;
  window.__wvInit = true;

  function q(sel) { return document.querySelector(sel); }
  function safe(fn) { try { return fn(); } catch (e) { return undefined; } }

  // Access token: the web player sends "Authorization: Bearer ..." on its API calls.
  var lastToken = null;
  function seeAuth(v) {
    if (typeof v !== 'string' || v.indexOf('Bearer ') !== 0) return;
    var t = v.substring(7);
    if (t && t !== lastToken) { lastToken = t; safe(function () { B.onToken(t); }); }
  }
  function header(h, name) {
    if (!h) return null;
    try {
      if (typeof h.get === 'function') return h.get(name);
      if (Array.isArray(h)) {
        for (var i = 0; i < h.length; i++) if (String(h[i][0]).toLowerCase() === name) return h[i][1];
        return null;
      }
      for (var k in h) if (k.toLowerCase() === name) return h[k];
    } catch (e) {}
    return null;
  }
  // Device id: the player registers itself with track-playback/v1/devices.
  var lastDevice = null;
  function seeDevice(url, body) {
    if (!url || String(url).indexOf('track-playback/v1/devices') < 0 || typeof body !== 'string') return;
    safe(function () {
      var j = JSON.parse(body);
      var id = j && j.device && j.device.device_id;
      if (id && id !== lastDevice) { lastDevice = id; B.onDevice(id); }
    });
  }

  var origFetch = window.fetch;
  if (origFetch) {
    window.fetch = function (input, init) {
      try {
        var url = typeof input === 'string' ? input : (input && input.url) || '';
        var auth = header(init && init.headers, 'authorization');
        if (!auth && input && typeof input !== 'string') auth = header(input.headers, 'authorization');
        seeAuth(auth);
        seeDevice(url, init && init.body);
      } catch (e) {}
      return origFetch.apply(window, arguments);
    };
  }
  var origSetHeader = XMLHttpRequest.prototype.setRequestHeader;
  XMLHttpRequest.prototype.setRequestHeader = function (k, v) {
    if (String(k).toLowerCase() === 'authorization') seeAuth(v);
    return origSetHeader.apply(this, arguments);
  };

  // Remember the element Spotify plays audio through.
  var media = null;
  var origPlay = HTMLMediaElement.prototype.play;
  HTMLMediaElement.prototype.play = function () {
    media = this;
    return origPlay.apply(this, arguments);
  };
  function allMedia() {
    var list = Array.prototype.slice.call(document.querySelectorAll('audio,video'));
    if (media && list.indexOf(media) < 0) list.push(media);
    return list;
  }

  function secs(text) {
    if (!text) return -1;
    var p = String(text).trim().replace('-', '').split(':');
    var s = 0;
    for (var i = 0; i < p.length; i++) s = s * 60 + (parseInt(p[i], 10) || 0);
    return s;
  }
  function txt(sel) { var e = q(sel); return e ? (e.textContent || '').trim() : ''; }

  function isPlaying() {
    var ms = navigator.mediaSession && navigator.mediaSession.playbackState;
    if (ms === 'playing') return true;
    if (ms === 'paused') return false;
    if (media) return !media.paused;
    var b = q('[data-testid="control-button-playpause"]');
    var label = b ? (b.getAttribute('aria-label') || '') : '';
    return /pause/i.test(label);
  }

  function isAd() {
    return !!q('[data-testid="context-item-info-ad-subtitle"],[data-testid="ad-link"],' +
      '[data-testid="now-playing-widget"] a[href*="/ad/"],[data-testid="track-info-advertiser"]');
  }

  function click(id) {
    var b = q('[data-testid="' + id + '"]');
    if (b && !b.disabled) { b.click(); return true; }
    return false;
  }

  var wv = window.__wv = {
    adblock: safe(function () { return B.adblockEnabled(); }) !== false,
    click: click,
    isPlaying: isPlaying,
    toggle: function () {
      if (!click('control-button-playpause') && media) { if (media.paused) media.play(); else media.pause(); }
    },
    play: function () { if (!isPlaying()) wv.toggle(); },
    pause: function () { if (isPlaying()) wv.toggle(); },
    next: function () { click('control-button-skip-forward'); },
    prev: function () { click('control-button-skip-back'); },
    shuffle: function () { click('control-button-shuffle'); },
    repeat: function () { click('control-button-repeat'); },
    // Fallback when the Web API can't start playback: we navigated to the item's page, press its big play button.
    playPage: function () {
      var n = 0;
      var t = setInterval(function () {
        n++;
        var b = q('[data-testid="action-bar-row"] [data-testid="play-button"]') || q('main [data-testid="play-button"]');
        if (b) { clearInterval(t); b.click(); } else if (n > 40) clearInterval(t);
      }, 400);
    }
  };

  var adActive = false, mutedByUs = false, last = '';

  function artwork() {
    var md = navigator.mediaSession && navigator.mediaSession.metadata;
    if (md && md.artwork && md.artwork.length) {
      var best = md.artwork[0], bestSize = 0;
      for (var i = 0; i < md.artwork.length; i++) {
        var s = parseInt(String(md.artwork[i].sizes || '0').split('x')[0], 10) || 0;
        if (s >= bestSize) { best = md.artwork[i]; bestSize = s; }
      }
      return best.src || '';
    }
    var img = q('[data-testid="now-playing-widget"] img') || q('[data-testid="cover-art-image"]');
    return img ? (img.currentSrc || img.src || '') : '';
  }

  function tick() {
    var ad = isAd();

    // Ad blocker, audio side: mute the ad and jump to its end. Network-side blocking is in Kotlin.
    if (ad && wv.adblock) {
      allMedia().forEach(function (m) {
        m.muted = true;
        mutedByUs = true;
        try { if (isFinite(m.duration) && m.duration > 0) m.currentTime = Math.max(0, m.duration - 0.05); } catch (e) {}
      });
      if (!adActive) { adActive = true; wv.next(); safe(function () { B.onAdBlocked(); }); }
    } else if (!ad) {
      if (mutedByUs) { allMedia().forEach(function (m) { m.muted = false; }); mutedByUs = false; }
      adActive = false;
    }

    var md = navigator.mediaSession && navigator.mediaSession.metadata;
    var link = q('[data-testid="context-item-link"]');
    var href = link ? (link.getAttribute('href') || '') : '';
    var m = href.match(/track\/([A-Za-z0-9]+)/);
    var pos = secs(txt('[data-testid="playback-position"]'));
    var dur = secs(txt('[data-testid="playback-duration"]'));
    if (pos < 0 && media) pos = media.currentTime || 0;
    if (dur < 0 && media && isFinite(media.duration)) dur = media.duration || 0;
    var sh = q('[data-testid="control-button-shuffle"]');
    var rp = q('[data-testid="control-button-repeat"]');

    var state = {
      title: (md && md.title) || txt('[data-testid="context-item-info-title"]'),
      artist: (md && md.artist) || txt('[data-testid="context-item-info-subtitles"]'),
      album: (md && md.album) || '',
      art: artwork(),
      trackId: m ? m[1] : '',
      playing: isPlaying(),
      pos: Math.max(0, Math.round(pos)),
      dur: Math.max(0, Math.round(dur)),
      ad: ad,
      shuffle: !!sh && sh.getAttribute('aria-checked') === 'true',
      repeat: !!rp && (rp.getAttribute('aria-checked') === 'true' || rp.getAttribute('aria-checked') === 'mixed')
    };
    var s = JSON.stringify(state);
    if (s !== last) { last = s; safe(function () { B.onState(s); }); }
  }
  setInterval(function () { try { tick(); } catch (e) {} }, 500);

  // Logged-out web player shows a login button and no user menu. Tell Kotlin so it can show the login screen.
  function checkLogin() {
    if (q('[data-testid="login-button"]') && !q('[data-testid="user-widget-link"]')) safe(function () { B.onLoggedOut(); });
  }
  setTimeout(checkLogin, 15000);
  setTimeout(checkLogin, 40000);
})();
