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

  // The player page is never on screen, and Chromium slows timers and rendering of hidden pages.
  // Tell the page it is always visible and focused so playback and our 500 ms poll keep their pace.
  safe(function () {
    var D = Document.prototype;
    Object.defineProperty(D, 'hidden', { configurable: true, get: function () { return false; } });
    Object.defineProperty(D, 'visibilityState', { configurable: true, get: function () { return 'visible'; } });
    document.hasFocus = function () { return true; };
    var stop = function (e) { e.stopImmediatePropagation(); };
    document.addEventListener('visibilitychange', stop, true);
    window.addEventListener('visibilitychange', stop, true);
  });

  // ---------- The web player's own services ----------
  // The web player keeps its player, library, ad managers and GraphQL client in a service registry
  // that it passes down through a React context. Finding that registry lets Wavelet drive the real
  // player (start any song of any list, seek, like) without the rate-limited Web API or button clicks.
  // Everything below falls back to clicking the page's buttons when the registry can't be found.
  var svc = null;

  function findPlatform() {
    var root = document.getElementById('main') || document.body;
    if (!root) return null;
    var els = [root].concat(Array.prototype.slice.call(root.querySelectorAll('div'), 0, 300));
    for (var i = 0; i < els.length; i++) {
      var keys = Object.keys(els[i]), key = null;
      for (var j = 0; j < keys.length; j++) if (keys[j].indexOf('__reactContainer$') === 0) { key = keys[j]; break; }
      if (!key) continue;
      var stack = [els[i][key]], budget = 30000;
      while (stack.length && budget-- > 0) {
        var f = stack.pop();
        if (!f) continue;
        var v = f.memoizedProps && f.memoizedProps.value;
        if (v && typeof v === 'object' && typeof v.getRegistry === 'function') return v;
        if (f.sibling) stack.push(f.sibling);
        if (f.child) stack.push(f.child);
      }
    }
    return null;
  }

  function resolveServices() {
    var platform = findPlatform();
    if (!platform) return null;
    var reg = platform.getRegistry();
    var keys = {};
    reg._map.forEach(function (value, k) { if (k && k.description) keys[k.description] = k; });
    var get = function (name) { return keys[name] ? safe(function () { return reg.resolve(keys[name]); }) : null; };
    var player = get('PlayerAPI');
    if (!player || typeof player.getState !== 'function') return null;
    return {
      player: player,
      library: get('LibraryAPI'),
      ads: get('AdManagers'),
      gql: safe(function () { return platform.getGraphQLLoader(); }),
      history: safe(function () { return platform.getHistory(); }),
      adsOff: false
    };
  }

  // Ad blocker, player side: switch off the page's own audio ad managers. Their enable() is replaced on
  // the instance so the page can't switch them back on. Ads Spotify's server still puts in the queue
  // are muted and skipped in tick().
  function adsOff() {
    if (!svc || svc.adsOff || !wv.adblock) return;
    var audio = safe(function () { return svc.ads && svc.ads.audio; });
    if (!audio) return;
    [audio, audio.inStreamApi].forEach(function (mgr) {
      if (!mgr) return;
      safe(function () { if (typeof mgr.disable === 'function') mgr.disable(); });
      safe(function () {
        Object.defineProperty(mgr, 'enable', { value: function () { return false; }, configurable: true, writable: true });
      });
      safe(function () { if ('enabled' in mgr) mgr.enabled = false; });
    });
    svc.adsOff = true;
  }

  function biggest(images) {
    if (!images || !images.length) return '';
    var best = images[0];
    for (var i = 1; i < images.length; i++) if ((images[i].width || 0) > (best.width || 0)) best = images[i];
    return best.url || '';
  }

  function isAdItem(it) {
    return !!it && (it.type === 'ad' || /^spotify:ad:/.test(it.uri || '') || it.provider === 'ad' || !!it.advertiser ||
      !!(it.metadata && (it.metadata.is_advertisement === true || it.metadata.is_advertisement === 'true' || it.metadata.ad_id)));
  }

  // Saved-in-library flag for the current song, asked once per song.
  var likedUri = '', likedVal = -1;
  function checkLiked(uri) {
    if (!svc || !svc.library || uri === likedUri) return;
    likedUri = uri;
    likedVal = -1;
    if (!/^spotify:track:/.test(uri)) return;
    safe(function () {
      Promise.resolve(svc.library.contains(uri)).then(function (r) {
        if (likedUri === uri) likedVal = (Array.isArray(r) ? r[0] : r) ? 1 : 0;
      }).catch(function () {});
    });
  }

  /** Now-playing state from the player service, in the same shape tick() sends. */
  function playerState() {
    var st = safe(function () { return svc.player.getState(); });
    if (!st) return null;
    var it = st.item || {};
    var durMs = st.duration || (it.duration && it.duration.milliseconds) || 0;
    var posMs = st.positionAsOfTimestamp || 0;
    if (!st.isPaused && st.timestamp) posMs += (Date.now() - st.timestamp) * (st.speed || 1);
    posMs = Math.max(0, durMs ? Math.min(posMs, durMs) : posMs);
    var id = /^spotify:track:([A-Za-z0-9]+)/.exec(it.uri || '');
    checkLiked(it.uri || '');
    return {
      title: it.name || it.title || '',
      artist: (it.artists || []).map(function (a) { return a.name; }).join(', '),
      album: (it.album && it.album.name) || '',
      art: biggest(it.images || (it.album && it.album.images)),
      trackId: id ? id[1] : '',
      playing: !st.isPaused && !!it.uri,
      pos: Math.round(posMs / 1000),
      dur: Math.round(durMs / 1000),
      ad: isAdItem(it),
      liked: likedVal,
      shuffle: !!st.shuffle,
      repeat: (st.repeat || 0) > 0
    };
  }

  var bootStart = Date.now();
  function boot() {
    svc = safe(resolveServices) || null;
    if (svc) {
      safe(function () { svc.player.getEvents().addListener('update', function () { safe(tick); }); });
      adsOff();
      return;
    }
    if (Date.now() - bootStart < 90000) setTimeout(boot, 500);
  }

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

  // ---------- Pathfinder: the web player's own GraphQL API ----------
  // Wavelet loads its screens from the same API the web player uses (api-partner.spotify.com/pathfinder),
  // not the public Web API, which rate-limits the web player's token hard. Three ways to get data:
  //  1. tee: copy responses the page fetches by itself (it loads Home and Your Library on start) to Kotlin
  //  2. gql: replay an operation with the page's own headers, hash and variables
  //  3. go: navigate the page (SPA, playback continues) so it fetches the data itself, then tee
  var gqlHash = {};      // operationName -> persisted query sha256
  var gqlVars = {};      // operationName -> variables the page last used (template for replays)
  var gqlHeaders = null; // headers the page sends to pathfinder (authorization, client-token, app-platform...)
  var gqlUrl = 'https://api-partner.spotify.com/pathfinder/v2/query';

  function headerObj(h) {
    var out = {};
    if (!h) return out;
    try {
      if (typeof h.forEach === 'function' && !Array.isArray(h)) h.forEach(function (v, k) { out[String(k).toLowerCase()] = v; });
      else if (Array.isArray(h)) h.forEach(function (p) { out[String(p[0]).toLowerCase()] = p[1]; });
      else for (var k in h) out[k.toLowerCase()] = h[k];
    } catch (e) {}
    return out;
  }

  function parseGql(url, init, input) {
    if (String(url).indexOf('/pathfinder/') < 0) return null;
    var op = null, vars = null, hash = null;
    var body = init && init.body;
    if (typeof body === 'string' && body.charAt(0) === '{') {
      var j = JSON.parse(body);
      op = j.operationName; vars = j.variables;
      hash = j.extensions && j.extensions.persistedQuery && j.extensions.persistedQuery.sha256Hash;
    } else {
      var u = new URL(url, location.href);
      op = u.searchParams.get('operationName');
      var v = u.searchParams.get('variables'), x = u.searchParams.get('extensions');
      vars = v ? JSON.parse(v) : null;
      var ex = x ? JSON.parse(x) : null;
      hash = ex && ex.persistedQuery && ex.persistedQuery.sha256Hash;
    }
    if (!op) return null;
    if (hash) gqlHash[op] = hash;
    if (vars) gqlVars[op] = vars;
    gqlUrl = String(url).split('?')[0];
    var h = headerObj(init && init.headers);
    if (!h.authorization && input && typeof input !== 'string') h = headerObj(input.headers);
    if (h.authorization) gqlHeaders = h;
    return { op: op, vars: vars || {} };
  }

  // Find persisted-query hashes in the web player's JS bundles, so we can run operations the page
  // hasn't run yet. Bundles define them like ("searchDesktop","query","<64 hex>").
  var scanned = {};
  function scanBundles() {
    var urls = [];
    safe(function () {
      performance.getEntriesByType('resource').forEach(function (e) { if (/\.js(\?|$)/.test(e.name)) urls.push(e.name); });
    });
    Array.prototype.forEach.call(document.querySelectorAll('script[src]'), function (s) { urls.push(s.src); });
    urls.forEach(function (u) {
      if (scanned[u] || !/spotifycdn\.com|spotify\.com|scdn\.co/.test(u)) return;
      scanned[u] = true;
      origFetch.call(window, u).then(function (r) { return r.text(); }).then(function (t) {
        var re = /"([A-Za-z][A-Za-z0-9_]*)","(?:query|mutation)","([0-9a-f]{64})"/g, m;
        while ((m = re.exec(t))) if (!gqlHash[m[1]]) gqlHash[m[1]] = m[2];
      }).catch(function () {});
    });
  }

  var origFetch = window.fetch;
  if (origFetch) {
    window.fetch = function (input, init) {
      var g = null;
      try {
        var url = typeof input === 'string' ? input : (input && input.url) || '';
        var auth = header(init && init.headers, 'authorization');
        if (!auth && input && typeof input !== 'string') auth = header(input.headers, 'authorization');
        seeAuth(auth);
        seeDevice(url, init && init.body);
        g = parseGql(url, init, input);
      } catch (e) {}
      var p = origFetch.apply(window, arguments);
      if (g) {
        p.then(function (r) {
          if (!r || r.status !== 200) return;
          r.clone().text().then(function (t) {
            safe(function () { B.onGql(g.op, JSON.stringify(g.vars), t); });
          }).catch(function () {});
        }).catch(function () {});
      }
      return p;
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
      if (svc) {
        var st = svc.player.getState();
        if (st && st.isPaused) svc.player.resume(); else svc.player.pause();
        return;
      }
      if (!click('control-button-playpause') && media) { if (media.paused) media.play(); else media.pause(); }
    },
    play: function () { if (!isPlaying()) wv.toggle(); },
    pause: function () { if (isPlaying()) wv.toggle(); },
    next: function () { if (svc) svc.player.skipToNext(); else click('control-button-skip-forward'); },
    prev: function () { if (svc) svc.player.skipToPrevious(); else click('control-button-skip-back'); },
    shuffle: function () {
      if (svc) svc.player.setShuffle(!svc.player.getState().shuffle); else click('control-button-shuffle');
    },
    repeat: function () {
      // 0 off, 1 the list, 2 the song
      if (svc) svc.player.setRepeat(((svc.player.getState().repeat || 0) + 1) % 3); else click('control-button-repeat');
    },
    // Calls from Kotlin that need an answer. Result goes to B.onCall(id, ok, valueOrError).
    call: function (id, name, a) {
      var done = function (ok, v) { safe(function () { B.onCall(id, ok, ok ? JSON.stringify(v === undefined ? null : v) : String(v)); }); };
      if (!svc) { done(false, 'player services not found'); return; }
      var p;
      try {
        if (name === 'play') {
          // {context: spotify uri of a list or a song, track: song uri inside that list (optional)}
          var extra = {};
          if (a.track) extra.skipTo = { uri: a.track };
          p = svc.player.play({ uri: a.context }, {}, extra);
        } else if (name === 'seek') {
          p = svc.player.seekTo(a.ms);
        } else if (name === 'like') {
          p = a.on ? svc.library.add({ uris: [a.uri] }) : svc.library.remove({ uris: [a.uri] });
          if (a.uri === likedUri) likedVal = a.on ? 1 : 0;
        } else {
          throw new Error('unknown call ' + name);
        }
      } catch (e) { done(false, e && e.message || e); return; }
      Promise.resolve(p).then(function (v) { done(true, v === undefined ? true : (typeof v === 'object' ? true : v)); },
        function (e) { done(false, e && e.message || e); });
    },
    likeButton: function () {
      return q('[data-testid="now-playing-widget"] [data-testid="add-button"]') ||
        q('[data-testid="now-playing-widget"] button[aria-checked]');
    },
    // Run a pathfinder operation with the page's own credentials. Result goes to B.onGqlResult(id, status, body).
    // status 0 means we don't know this operation yet (Kotlin then uses go() instead).
    gql: function (id, op, overrides) {
      var hash = gqlHash[op];
      var vars = Object.assign({}, gqlVars[op] || {}, overrides || {});
      if (hash && svc && typeof svc.gql === 'function') {
        // The page's own GraphQL client: its headers, retries and token refresh.
        var def = { name: op, operation: /^(add|remove|set|update|delete|save)[A-Z]/.test(op) ? 'mutation' : 'query', sha256Hash: hash, value: null };
        Promise.resolve(svc.gql(def, vars)).then(function (r) {
          safe(function () { B.onGqlResult(id, 200, JSON.stringify(r)); });
        }, function (e) { safe(function () { B.onGqlResult(id, -1, String(e && e.message || e)); }); });
        return;
      }
      if (!hash || !gqlHeaders) { safe(function () { B.onGqlResult(id, 0, ''); }); return; }
      var h = Object.assign({}, gqlHeaders);
      if (lastToken) h.authorization = 'Bearer ' + lastToken;
      delete h['content-length'];
      var ext = { persistedQuery: { version: 1, sha256Hash: hash } };
      var req;
      if (/\/v1\/query$/.test(gqlUrl)) {
        req = origFetch.call(window, gqlUrl + '?operationName=' + encodeURIComponent(op) +
          '&variables=' + encodeURIComponent(JSON.stringify(vars)) +
          '&extensions=' + encodeURIComponent(JSON.stringify(ext)), { method: 'GET', headers: h });
      } else {
        h['content-type'] = 'application/json;charset=UTF-8';
        req = origFetch.call(window, gqlUrl, {
          method: 'POST', headers: h,
          body: JSON.stringify({ variables: vars, operationName: op, extensions: ext })
        });
      }
      req.then(function (r) {
        return r.text().then(function (t) { safe(function () { B.onGqlResult(id, r.status, t); }); });
      }).catch(function (e) { safe(function () { B.onGqlResult(id, -1, String(e)); }); });
    },
    // Move the web player to another page without reloading it, so playback keeps going.
    go: function (path) {
      if (location.pathname === path) return;
      if (svc && svc.history && typeof svc.history.push === 'function') {
        safe(function () { svc.history.push(path); });
        setTimeout(scanBundles, 2500);
        return;
      }
      try {
        var idx = (history.state && typeof history.state.idx === 'number') ? history.state.idx + 1 : 1;
        history.pushState({ idx: idx, key: 'wv' + Date.now(), usr: null }, '', path);
        window.dispatchEvent(new PopStateEvent('popstate', { state: history.state }));
      } catch (e) { location.href = path; }
      setTimeout(scanBundles, 2500);
    },
    // Fallback when the Web API can't start playback: open the item's page, then press play there.
    // With a track id, play that row of the list; otherwise the page's big play button.
    playPage: function (path, trackId) {
      var old = q('main [data-testid="play-button"]');
      if (path) wv.go(path);
      var n = 0;
      var t = setInterval(function () {
        n++;
        if (n > 50) { clearInterval(t); return; }
        if (path && location.pathname !== path) return;
        if (trackId) {
          var a = q('main [data-testid="tracklist-row"] a[href*="/track/' + trackId + '"]');
          var row = a && a.closest('[data-testid="tracklist-row"]');
          if (row) {
            clearInterval(t);
            var btn = row.querySelector('button');
            if (btn) btn.click();
            else row.dispatchEvent(new MouseEvent('dblclick', { bubbles: true }));
            return;
          }
          if (n < 25) return; // give the list time to render before falling back to the big button
        }
        var b = q('[data-testid="action-bar-row"] [data-testid="play-button"]') || q('main [data-testid="play-button"]');
        if (b && (b !== old || n > 12)) { clearInterval(t); b.click(); }
      }, 400);
    }
  };
  setTimeout(scanBundles, 6000);
  setTimeout(scanBundles, 20000);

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
    var ps = svc ? playerState() : null;
    var ad = ps ? (ps.ad || isAd()) : isAd();
    if (ad) adsOff();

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

    if (ps && (ps.title || ps.ad)) {
      if (!ps.art) ps.art = artwork();
      if (ps.liked < 0) {
        var heart = wv.likeButton();
        var hv = heart ? heart.getAttribute('aria-checked') : null;
        if (hv === 'true' || hv === 'false') ps.liked = hv === 'true' ? 1 : 0;
      }
      var js = JSON.stringify(ps);
      if (js !== last) { last = js; safe(function () { B.onState(js); }); }
      return;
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
    var lk = wv.likeButton();
    var lkState = lk ? lk.getAttribute('aria-checked') : null;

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
      liked: lkState === 'true' ? 1 : (lkState === 'false' ? 0 : -1),
      shuffle: !!sh && sh.getAttribute('aria-checked') === 'true',
      repeat: !!rp && (rp.getAttribute('aria-checked') === 'true' || rp.getAttribute('aria-checked') === 'mixed')
    };
    var s = JSON.stringify(state);
    if (s !== last) { last = s; safe(function () { B.onState(s); }); }
  }
  setInterval(function () { try { tick(); } catch (e) {} }, 500);
  boot();

  // Logged-out web player shows a login button and no user menu. Tell Kotlin so it can show the login screen.
  function checkLogin() {
    if (q('[data-testid="login-button"]') && !q('[data-testid="user-widget-link"]')) safe(function () { B.onLoggedOut(); });
  }
  setTimeout(checkLogin, 15000);
  setTimeout(checkLogin, 40000);
})();
