/*
 * Wavelet's script inside Spotify's pages.
 *
 * Injected at document start (WebViewCompat.addDocumentStartJavaScript) and again on page finish
 * as a fallback for old WebViews. Both parts are guarded, so running twice is harmless.
 *
 * Part 1 (every *.spotify.com page): pretend to be desktop Chrome on Linux, so Spotify serves the
 *   full web player and not the "get the app" page. The User-Agent and client hints are set in Kotlin.
 * Part 2 (only open.spotify.com, top frame, when the WaveletBridge object exists): find the web
 *   player's own services (player, library, GraphQL client...) and offer them to Kotlin:
 *     Kotlin -> page:  __wv.call(id, name, args)      answered with WaveletBridge.onCall(id, ok, json)
 *     page -> Kotlin:  WaveletBridge.onBoot / onState / onAdBlocked / onLog / saveOps
 *   Nothing here clicks buttons or reads the page's layout: the page can be 1 pixel big.
 *
 * Every data call returns the same simple shapes (see entity()), so Kotlin never has to know
 * Spotify's response layouts. All of this was tested against the live web player in a desktop
 * browser; see AGENTS.md ("Testing wavelet.js").
 *
 * Keep this file ES2015 (no optional chaining, no ??, no async/await) so old WebViews can parse it.
 */
(function () {
  'use strict';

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
      // Kotlin sets the real client hints when the WebView supports it. Only fake them here when it couldn't.
      var real = null;
      try { real = navigator.userAgentData; } catch (e) {}
      if (!real || real.mobile || real.platform !== 'Linux') {
        var cm = /Chrome\/(\d+)/.exec(navigator.userAgent);
        var CHROME = cm ? cm[1] : '140';
        var BRANDS = [
          { brand: 'Chromium', version: CHROME },
          { brand: 'Google Chrome', version: CHROME },
          { brand: 'Not=A?Brand', version: '24' }
        ];
        var FULL = [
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
              brands: BRANDS, fullVersionList: FULL, mobile: false, model: '',
              platform: 'Linux', platformVersion: '6.8.0', architecture: 'x86', bitness: '64',
              uaFullVersion: CHROME + '.0.0.0', wow64: false
            });
          },
          toJSON: function () { return { brands: BRANDS, mobile: false, platform: 'Linux' }; }
        });
      }
    }
  }

  // ---------- Part 2: bridge to the web player ----------
  var B = window.WaveletBridge;
  if (!B || window.__wvInit || window.top !== window || location.hostname !== 'open.spotify.com') return;
  window.__wvInit = true;

  function safe(fn) { try { return fn(); } catch (e) { return undefined; } }
  function errText(e) { return String((e && (e.message || e.reason)) || e).slice(0, 240); }
  function log(msg) { safe(function () { B.onLog(String(msg).slice(0, 400)); }); }
  function wait(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }
  function list(v) { return Array.isArray(v) ? v : []; }

  // The page is never on screen, and Chromium slows down the timers of pages it thinks are hidden.
  // Tell the page it is always visible and focused.
  safe(function () {
    var D = Document.prototype;
    Object.defineProperty(D, 'hidden', { configurable: true, get: function () { return false; } });
    Object.defineProperty(D, 'visibilityState', { configurable: true, get: function () { return 'visible'; } });
    document.hasFocus = function () { return true; };
    var stop = function (e) { e.stopImmediatePropagation(); };
    document.addEventListener('visibilitychange', stop, true);
    window.addEventListener('visibilitychange', stop, true);
  });

  // Remember the elements Spotify plays audio through (they are not always in the document).
  var mediaEls = [];
  var origPlay = HTMLMediaElement.prototype.play;
  HTMLMediaElement.prototype.play = function () {
    if (mediaEls.indexOf(this) < 0) mediaEls.push(this);
    return origPlay.apply(this, arguments);
  };
  function allMedia() {
    var out = Array.prototype.slice.call(document.querySelectorAll('audio,video'));
    mediaEls.forEach(function (m) { if (out.indexOf(m) < 0) out.push(m); });
    return out;
  }

  // ---------- The web player's services ----------
  // The web player keeps its player, library, ad managers, GraphQL client and so on in a service
  // registry that it hands down through a React context. We find that context value by walking the
  // React tree from #main, then look services up by name.
  var svc = null;
  var anonymous = null;

  function findPlatform() {
    var root = document.getElementById('main') || document.body;
    if (!root) return null;
    var els = [root].concat(Array.prototype.slice.call(root.querySelectorAll('*'), 0, 400));
    for (var i = 0; i < els.length; i++) {
      var keys = Object.keys(els[i]), key = null;
      for (var j = 0; j < keys.length; j++) if (keys[j].indexOf('__reactContainer$') === 0) { key = keys[j]; break; }
      if (!key) continue;
      var stack = [els[i][key]], budget = 50000;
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
      platform: platform,
      player: player,
      library: get('LibraryAPI'),
      token: get('TokenProvider'),
      transfer: get('ConnectTransferAPI'),
      devices: get('ConnectDevicesAPI'),
      sdk: get('PlayerSDK'),
      likedUri: get('LibraryLikedSongsUri'),
      gql: safe(function () { return platform.getGraphQLLoader(); }),
      history: safe(function () { return platform.getHistory(); })
    };
  }

  // ---------- GraphQL operations ----------
  // Spotify's GraphQL API only accepts queries it already knows, named by a hash that changes when
  // Spotify ships a new web player. Hashes come from, best first: the web player's own JS files
  // (read once per Spotify build and cached by Kotlin), then the cache of an older build, then SEED.
  var SEED = {
    home: 'e8cedfc1aa7cc8bad7a83a3f39456164fbca7eb92dd626640a5910991ec898c0',
    libraryV3: '83c39c86ce0bd2f045ba068154ef1bf7a75483951fa1c7f1bf28a77b9540f38c',
    searchDesktop: 'dd4baf2c2759133c5422531bda654eadd8363589991778e0496abb8b9d9a40bc',
    fetchPlaylist: '9d10e82a075b6d371a5a8161fc8b1b802ca55971d52bb79d127a0251a432c57e',
    getAlbum: '0b6ce3511e1b02e4a40fa95440f992acbe85080eb308af9194322d708fc1914f',
    queryArtistOverview: 'eafb1620d783ece118e72fbfede2b0064483e029d3c1aafafa1c2de0e25a89e7',
    fetchLibraryTracks: '087278b20b743578a6262c2b0b4bcd20d879c503cc359a2285baf083ef944240',
    browseAll: 'dbd8b55e09a58afc52eab438bc228ba28fd72ac2f2148c6c26354980e4579001'
  };
  var ops = {};
  var OP_RE = /"([A-Za-z][A-Za-z0-9_]*)","(?:query|mutation)","([0-9a-f]{64})"/g;
  var STALE = /Fallback query|PersistedQuery|unknown operation/i;

  function b64json(id) {
    return safe(function () { return JSON.parse(atob(document.getElementById(id).textContent)); }) || {};
  }
  function buildId() { return b64json('appServerConfig').buildVersion || (svc && svc.platform.version) || ''; }

  function scan(urls) {
    var found = 0;
    return Promise.all(urls.map(function (u) {
      return fetch(u).then(function (r) { return r.text(); }).then(function (t) {
        var m;
        OP_RE.lastIndex = 0;
        while ((m = OP_RE.exec(t))) { ops[m[1]] = m[2]; found++; }
      }).catch(function () {});
    })).then(function () {
      log('operations read from ' + urls.length + ' files: ' + found);
      if (found) safe(function () { B.saveOps(JSON.stringify({ build: buildId(), ops: ops })); });
    });
  }
  // The files that define the operations Wavelet uses today.
  function lightUrls() {
    var cdn = b64json('__CDN_FILE_URLS__'), urls = [];
    ['build/web-player/web-player.js', 'build/web-player/xpui-routes-search.js'].forEach(function (k) {
      if (cdn[k]) urls.push(cdn[k]);
    });
    Array.prototype.forEach.call(document.querySelectorAll('script[src]'), function (s) {
      if (/\/web-player\/[^/]*\.js/.test(s.src) && urls.indexOf(s.src) < 0) urls.push(s.src);
    });
    return urls;
  }
  // Every file of the web player (about 27 MB): only when an operation moved somewhere else.
  function deepUrls() {
    var cdn = b64json('__CDN_FILE_URLS__'), urls = [];
    Object.keys(cdn).forEach(function (k) {
      var u = cdn[k];
      if (typeof u === 'string' && /\/web-player\/[^/]*\.js$/.test(u) && urls.indexOf(u) < 0) urls.push(u);
    });
    return urls;
  }
  var lightDone = null, deepDone = null;
  function light() { return lightDone || (lightDone = scan(lightUrls())); }
  function deep() { return deepDone || (deepDone = scan(deepUrls())); }

  function runOp(name, vars) {
    var hash = ops[name];
    if (!hash) return Promise.reject(new Error('unknown operation ' + name));
    if (!svc || typeof svc.gql !== 'function') return Promise.reject(new Error('no GraphQL client'));
    var def = { name: name, operation: 'query', sha256Hash: hash, value: null };
    return Promise.resolve(svc.gql(def, vars)).then(function (r) {
      if (!r || !r.data) {
        var first = r && r.errors && r.errors[0];
        throw new Error(name + ': ' + ((first && first.message) || 'no data'));
      }
      return r.data;
    });
  }
  /** Runs a query and returns its `data`. A hash Spotify no longer knows is looked up again, once. */
  function gql(name, vars) {
    var used = ops[name];
    return runOp(name, vars).catch(function (e) {
      if (!STALE.test(errText(e))) throw e;
      return light().then(function () {
        if (ops[name] && ops[name] !== used) return runOp(name, vars);
        return deep().then(function () {
          if (ops[name] && ops[name] !== used) return runOp(name, vars);
          throw e;
        });
      });
    });
  }

  // ---------- Turning Spotify's answers into simple items ----------
  // An item is {id, uri, kind: TRACK|ALBUM|ARTIST|PLAYLIST, title, subtitle, image}.
  var URI_RE = /^spotify:(track|album|artist|playlist):([A-Za-z0-9]+)$/;
  var KINDS = { track: 'TRACK', album: 'ALBUM', artist: 'ARTIST', playlist: 'PLAYLIST' };
  var IMAGE_KEYS = ['coverArt', 'albumOfTrack', 'visuals', 'avatarImage', 'avatar', 'images', 'image', 'artwork', 'items', 'data'];

  function label(v) {
    if (typeof v === 'string') return v.trim() ? v : '';
    if (v && typeof v === 'object') {
      var keys = ['transformedLabel', 'text', 'translatedBaseText', 'name'];
      for (var i = 0; i < keys.length; i++) if (typeof v[keys[i]] === 'string' && v[keys[i]].trim()) return v[keys[i]];
    }
    return '';
  }

  function httpImage(url) {
    if (typeof url !== 'string') return '';
    if (url.indexOf('http') === 0) return url;
    if (url.indexOf('spotify:image:') === 0) return 'https://i.scdn.co/image/' + url.substring(14);
    return '';
  }

  /** The cover nearest to this node: about 300 px when there is a choice. */
  function image(node, depth) {
    if (!node || typeof node !== 'object') return '';
    if (Array.isArray(node.sources) && node.sources.length) {
      var best = null, bestW = -1;
      node.sources.forEach(function (s) {
        var url = httpImage(s && s.url), w = (s && s.width) || 0;
        if (url && (best === null || (w > bestW && w <= 640))) { best = url; bestW = w; }
      });
      if (best) return best;
    }
    var own = httpImage(node.url);
    if (own) return own;
    if (!depth) return '';
    for (var i = 0; i < IMAGE_KEYS.length; i++) {
      var v = node[IMAGE_KEYS[i]], found = '';
      if (Array.isArray(v)) found = image(v[0], depth - 1);
      else if (v && typeof v === 'object') found = image(v, depth - 1);
      if (found) return found;
    }
    return '';
  }

  function names(v) {
    var arr = Array.isArray(v) ? v : (v && Array.isArray(v.items) ? v.items : []);
    var out = [];
    arr.forEach(function (o) {
      if (!o) return;
      var n = label(o.profile && o.profile.name) || label(o.name) ||
        (o.data ? (label(o.data.profile && o.data.profile.name) || label(o.data.name)) : '');
      if (n) out.push(n);
    });
    return out;
  }

  /** One JSON node as an item, or null if it isn't a song, album, artist or playlist. */
  function entity(node) {
    var uri = node.uri || node._uri;
    var m = typeof uri === 'string' ? URI_RE.exec(uri) : null;
    if (!m) return null;
    var f = (node.name || node.profile) ? node : (node.data && typeof node.data === 'object' ? node.data : node);
    var title = label(f.name) || label(f.profile && f.profile.name);
    if (!title) return null;
    var kind = KINDS[m[1]], artists = names(f.artists), subtitle;
    if (kind === 'TRACK') subtitle = artists.join(', ');
    else if (kind === 'ALBUM') {
      var t = String(f.type || '').toUpperCase();
      var word = t === 'SINGLE' ? 'Single' : t === 'EP' ? 'EP' : t === 'COMPILATION' ? 'Compilation' : 'Album';
      subtitle = artists.length ? word + ' · ' + artists.join(', ') : word;
    } else if (kind === 'ARTIST') subtitle = 'Artist';
    else {
      var owner = label(f.ownerV2 && f.ownerV2.data && f.ownerV2.data.name) || label(f.owner && f.owner.name);
      subtitle = owner ? 'Playlist · ' + owner : 'Playlist';
    }
    return { id: m[2], uri: uri, kind: kind, title: title, subtitle: subtitle, image: image(f, 4) };
  }

  /** Every item under `root`, in order, without duplicates. Does not look inside an item. */
  function items(root, skipUri) {
    var out = [], seen = {};
    (function walk(node, depth) {
      if (!node || typeof node !== 'object' || depth > 14) return;
      if (Array.isArray(node)) { for (var i = 0; i < node.length; i++) walk(node[i], depth + 1); return; }
      var uri = node.uri || node._uri;
      if (!(skipUri && uri === skipUri)) {
        var e = entity(node);
        if (e) { if (!seen[e.uri]) { seen[e.uri] = true; out.push(e); } return; }
      }
      for (var k in node) if (k !== 'extractedColors') walk(node[k], depth + 1);
    })(root, 0);
    return out;
  }
  function only(arr, kind) { return arr.filter(function (i) { return i.kind === kind; }); }
  function at(o, path) {
    var parts = path.split('.');
    for (var i = 0; i < parts.length && o != null; i++) o = o[parts[i]];
    return o == null ? null : o;
  }

  // ---------- What Kotlin can ask for ----------
  var TRANSIENT = /No such device|not ready|local player is disabled/i;

  function likedSongsUri() {
    return (svc && typeof svc.likedUri === 'string' && svc.likedUri) || 'spotify:collection:tracks';
  }

  /** Can this WebView play Spotify's protected audio (Widevine)? Asks the player itself when it can. */
  function drmProbe() {
    var bad = function (e) { return { ok: false, error: errText(e) }; };
    if (svc && typeof svc.player.canPlayEncryptedContent === 'function') {
      return Promise.resolve().then(function () { return svc.player.canPlayEncryptedContent(); }).then(function (v) {
        return v === false ? { ok: false, error: 'the player cannot play protected audio here' } : { ok: true, error: '' };
      }, bad);
    }
    if (!navigator.requestMediaKeySystemAccess) return Promise.resolve(bad('this WebView has no DRM support (EME)'));
    return navigator.requestMediaKeySystemAccess('com.widevine.alpha', [{
      initDataTypes: ['cenc'],
      audioCapabilities: [{ contentType: 'audio/mp4; codecs="mp4a.40.2"' }]
    }]).then(function () { return { ok: true, error: '' }; }, bad);
  }

  /**
   * Where Spotify thinks this account is playing. A web player is one "device" among the user's
   * phones, computers and speakers, and a play command goes to whichever device is active.
   * Answers {local: is this page a device, disabled: the page may not play (no DRM...),
   * elsewhere: name of another device that is the active one, or ''}.
   */
  function deviceInfo() {
    var none = { local: null, disabled: null, elsewhere: '' };
    if (!svc || !svc.devices || typeof svc.devices.getDevices !== 'function') return Promise.resolve(none);
    return Promise.resolve().then(function () { return svc.devices.getDevices(); }).then(function (all) {
      var out = { local: false, disabled: null, elsewhere: '' };
      list(all).forEach(function (d) {
        if (!d) return;
        if (d.isLocal) { out.local = true; out.disabled = !!d.isDisabled; }
        else if (d.isActive) out.elsewhere = String(d.name || 'another device').slice(0, 40);
      });
      out.enabled = safe(function () { return svc.sdk.harmony._localPlayerEnabled; });
      return out;
    }).catch(function () { return none; });
  }

  function pullHere() {
    if (!svc.transfer || typeof svc.transfer.pullToLocalDevice !== 'function') return Promise.resolve();
    return Promise.resolve().then(function () { return svc.transfer.pullToLocalDevice({}); }).catch(function (e) {
      log('could not move playback to this device: ' + errText(e));
    });
  }

  /** Waits until the player really plays (state says playing and the audio clock moves). */
  function started(ms) {
    var t0 = Date.now(), lastTime = -1, moved = false;
    return new Promise(function (resolve) {
      (function look() {
        var st = safe(function () { return svc.player.getState(); });
        var playing = !!(st && st.item && !st.isPaused);
        var clock = 0;
        allMedia().forEach(function (m) { if (!m.paused) clock = Math.max(clock, m.currentTime || 0); });
        if (lastTime >= 0 && clock > lastTime) moved = true;
        lastTime = clock;
        if (playing && moved) { resolve({ started: true }); return; }
        if (Date.now() - t0 > ms) {
          Promise.all([drmProbe(), deviceInfo()]).then(function (r) {
            resolve({
              started: false, playing: playing, buffering: !!(st && st.isBuffering), ad: isAdItem(st && st.item),
              media: allMedia().length, drm: r[0], device: r[1]
            });
          });
          return;
        }
        setTimeout(look, 300);
      })();
    });
  }

  var api = {
    status: function () {
      var st = safe(function () { return svc.player.getState(); });
      return Promise.all([drmProbe(), deviceInfo()]).then(function (r) {
        return {
          anonymous: anonymous, version: svc.platform.version, build: buildId(), path: location.pathname,
          operations: Object.keys(ops).length, track: (st && st.item && st.item.name) || '',
          paused: st ? !!st.isPaused : null, media: allMedia().length, drm: r[0], device: r[1]
        };
      });
    },

    home: function (a) {
      return gql('home', {
        timeZone: a.timeZone || 'UTC', sp_t: '', facet: '', sectionItemsLimit: 12,
        homeEndUserIntegration: 'INTEGRATION_WEB_PLAYER', includeEpisodeContentRatingsV2: true,
        includeHomeChapterVideoCards: false
      }).then(function (d) {
        // Spotify sends some rows as many one-item sections with the same title: put those back together.
        var shelves = [], byTitle = {};
        list(at(d, 'home.sectionContainer.sections.items')).forEach(function (s) {
          var title = label(s && s.data && s.data.title);
          var found = items(s && s.sectionItems).filter(function (i) { return i.image || i.kind === 'TRACK'; });
          if (!found.length) return;
          var shelf = byTitle[title];
          if (!shelf) { shelf = byTitle[title] = { title: title, items: [] }; shelves.push(shelf); }
          found.forEach(function (i) {
            if (!shelf.items.some(function (x) { return x.uri === i.uri; })) shelf.items.push(i);
          });
        });
        var more = { title: 'More for you', items: [] };
        shelves = shelves.filter(function (sh) {
          if (sh.title === '' || sh.items.length > 1) return true;
          more.items.push(sh.items[0]);
          return false;
        });
        if (more.items.length > 1) shelves.push(more);
        return { greeting: label(at(d, 'home.greeting')), shelves: shelves };
      });
    },

    browse: function () {
      return gql('browseAll', {
        pagePagination: { offset: 0, limit: 10 }, sectionPagination: { offset: 0, limit: 99 },
        browseEndUserIntegration: 'INTEGRATION_WEB_PLAYER'
      }).then(function (d) {
        var out = [], seen = {};
        list(at(d, 'browseStart.sections.items')).forEach(function (s) {
          list(at(s, 'sectionItems.items')).forEach(function (it) {
            var card = at(it, 'content.data.data.cardRepresentation') || at(it, 'content.data.cardRepresentation');
            var name = card && label(card.title);
            if (!name || !it.uri || seen[it.uri]) return;
            seen[it.uri] = true;
            out.push({ id: it.uri, name: name, image: image(card.artwork, 2), color: at(card, 'backgroundColor.hex') || '' });
          });
        });
        return { categories: out };
      });
    },

    library: function () {
      return gql('libraryV3', {
        filters: [], order: null, textFilter: '',
        features: ['LIKED_SONGS', 'YOUR_EPISODES_V2', 'PRERELEASES', 'PRERELEASES_V2', 'CLIPS', 'EVENTS'],
        limit: 300, offset: 0, flatten: true, expandedFolders: [], folderUri: null, includeFoldersWhenFlattening: false
      }).then(function (d) {
        var all = items(at(d, 'me.libraryV3'));
        return { playlists: only(all, 'PLAYLIST'), albums: only(all, 'ALBUM'), artists: only(all, 'ARTIST') };
      });
    },

    search: function (a) {
      return gql('searchDesktop', {
        searchTerm: a.q, offset: 0, limit: 10, numberOfTopResults: 5, includeAudiobooks: false,
        includeAuthors: false, includePreReleases: false, includeAlbumPreReleases: false,
        includeEpisodeContentRatingsV2: true, includeArtistHasConcertsField: false, includeLocalConcertsField: false
      }).then(function (d) {
        var s = d.searchV2 || {};
        return {
          tracks: only(items(s.tracksV2), 'TRACK'), artists: only(items(s.artists), 'ARTIST'),
          albums: only(items(s.albumsV2), 'ALBUM'), playlists: only(items(s.playlists), 'PLAYLIST')
        };
      });
    },

    /** The songs of a playlist, album, artist (top songs) or Liked songs. */
    tracks: function (a) {
      var uri = a.uri, kind = (URI_RE.exec(uri) || [])[1], req, cover = '';
      if (kind === 'playlist') {
        req = gql('fetchPlaylist', {
          uri: uri, offset: 0, limit: 200, enableWatchFeedEntrypoint: false, includeEpisodeContentRatingsV2: true
        }).then(function (d) { return at(d, 'playlistV2.content'); });
      } else if (kind === 'album') {
        req = gql('getAlbum', { uri: uri, locale: '', offset: 0, limit: 100 }).then(function (d) {
          cover = image(at(d, 'albumUnion.coverArt'), 1);
          return at(d, 'albumUnion.tracksV2');
        });
      } else if (kind === 'artist') {
        req = gql('queryArtistOverview', { uri: uri, locale: '', preReleaseV2: false }).then(function (d) {
          return at(d, 'artistUnion.discography.topTracks');
        });
      } else {
        req = gql('fetchLibraryTracks', { offset: 0, limit: 200 }).then(function (d) { return at(d, 'me.library.tracks'); });
      }
      return req.then(function (root) {
        var found = only(items(root), 'TRACK');
        found.forEach(function (t) { if (!t.image && cover) t.image = cover; });
        return { items: found };
      });
    },

    /** {context: uri of a list or of a song, track: uri of the song to start at inside the list} */
    play: function (a) {
      var context = a.context === 'spotify:collection:tracks' ? likedSongsUri() : a.context;
      var extra = a.track && a.track !== context ? { skipTo: { uri: a.track } } : {};
      var once = function () { return Promise.resolve(svc.player.play({ uri: context }, {}, extra)); };
      var attempt = function (n) {
        return once().catch(function (e) {
          // A page that just loaded says "ready" a moment before Spotify knows its device.
          if (n < 3 && TRANSIENT.test(errText(e))) return wait(700 * (n + 1)).then(function () { return attempt(n + 1); });
          throw e;
        });
      };
      // Spotify refuses every play request while an ad is the current item: let tick() rush it out first.
      var adGone = function (left) {
        var st = safe(function () { return svc.player.getState(); });
        if (!isAdItem(st && st.item) || left <= 0) return Promise.resolve();
        return wait(500).then(function () { return adGone(left - 500); });
      };
      // If the account is playing on another device (a phone, a computer), a play command would go
      // there and this phone would stay silent: move playback here first.
      var here = function () {
        return deviceInfo().then(function (d) {
          if (!d.elsewhere) return null;
          log('Spotify is active on "' + d.elsewhere + '": moving playback to this device');
          return pullHere().then(function () { return wait(1000); });
        });
      };
      return adGone(12000).then(here).then(function () { return attempt(0); }).catch(function (e) {
        log('play refused (' + errText(e) + '): taking playback to this device and asking again');
        return pullHere().then(function () { return wait(1200); }).then(once);
      }).then(function () { return started(10000); });
    },

    seek: function (a) { return Promise.resolve(svc.player.seekTo(a.ms)).then(function () { return true; }); },

    like: function (a) {
      var p = a.on ? svc.library.add({ uris: [a.uri] }) : svc.library.remove({ uris: [a.uri] });
      return Promise.resolve(p).then(function () {
        if (a.uri === likedUri) likedVal = a.on ? 1 : 0;
        safe(tick);
        return true;
      });
    }
  };

  var readyResolve, whenReady = new Promise(function (r) { readyResolve = r; });

  var wv = window.__wv = {
    adblock: safe(function () { return B.adblockEnabled(); }) !== false,
    api: api,
    /** Answers with WaveletBridge.onCall(id, ok, json or error text). Waits for the player to be ready. */
    call: function (id, name, a) {
      var done = function (ok, v) {
        safe(function () { B.onCall(id, ok, ok ? JSON.stringify(v === undefined ? null : v) : errText(v)); });
      };
      whenReady.then(function () {
        if (typeof api[name] !== 'function') throw new Error('unknown call ' + name);
        return api[name](a || {});
      }).then(function (v) { done(true, v); }, function (e) { done(false, e); });
    },
    toggle: function () {
      if (!svc) return;
      var st = svc.player.getState();
      if (st && st.isPaused) svc.player.resume(); else svc.player.pause();
    },
    play: function () { if (svc) svc.player.resume(); },
    pause: function () { if (svc) svc.player.pause(); },
    next: function () { if (svc) svc.player.skipToNext(); },
    prev: function () { if (svc) svc.player.skipToPrevious(); },
    shuffle: function () { if (svc) svc.player.setShuffle(!svc.player.getState().shuffle); },
    // 0 off, 1 the whole list, 2 one song
    repeat: function () { if (svc) svc.player.setRepeat(((svc.player.getState().repeat || 0) + 1) % 3); }
  };

  // ---------- Ads ----------
  // A free account gets audio ads from Spotify's server as ordinary items in the queue. Refusing
  // their requests or files does not remove them: the ad then stays the current item for good and
  // Spotify refuses every play and skip. So an ad is allowed to load, and tick() plays it silently
  // at 16 times the speed, which ends it in a second or two and lets the next song start.
  function isAdItem(it) {
    return !!it && (it.type === 'ad' || /^spotify:ad:/.test(it.uri || '') || it.provider === 'ad' || !!it.advertiser ||
      !!(it.metadata && (it.metadata.is_advertisement === true || it.metadata.is_advertisement === 'true' || it.metadata.ad_id)));
  }

  // ---------- Now playing ----------
  var likedUri = '', likedVal = -1;
  function checkLiked(uri) {
    if (uri === likedUri) return;
    likedUri = uri;
    likedVal = -1;
    if (!svc.library || !/^spotify:track:/.test(uri)) return;
    safe(function () {
      Promise.resolve(svc.library.contains(uri)).then(function (r) {
        if (likedUri !== uri) return;
        likedVal = (Array.isArray(r) ? r[0] : r) ? 1 : 0;
        safe(tick);
      }).catch(function () {});
    });
  }

  function cover(it) {
    var imgs = list(it.images).concat(list(it.album && it.album.images)), best = '', bestW = -1;
    imgs.forEach(function (im) {
      var url = httpImage(im && im.url), w = (im && im.width) || 0;
      if (url && (best === '' || w > bestW)) { best = url; bestW = w; }
    });
    return best;
  }

  var adActive = false, rushed = false, lastState = '';
  function tick() {
    if (!svc) return;
    var st = safe(function () { return svc.player.getState(); }) || {};
    var it = st.item || {};
    var ad = isAdItem(it);

    if (ad && wv.adblock) {
      allMedia().forEach(function (m) {
        m.muted = true;
        safe(function () { m.playbackRate = 16; });
      });
      rushed = true;
      if (!adActive) {
        adActive = true;
        log('audio ad: playing it silently at 16x');
        safe(function () { B.onAdBlocked(); });
      }
    } else {
      if (rushed) {
        allMedia().forEach(function (m) {
          m.muted = false;
          safe(function () { m.playbackRate = 1; });
        });
        rushed = false;
      }
      if (!ad) adActive = false;
    }

    var durMs = st.duration || (it.duration && it.duration.milliseconds) || 0;
    var posMs = st.positionAsOfTimestamp || 0;
    if (!st.isPaused && st.timestamp) posMs += (Date.now() - st.timestamp) * (st.speed || 1);
    posMs = Math.max(0, durMs ? Math.min(posMs, durMs) : posMs);
    var id = /^spotify:track:([A-Za-z0-9]+)/.exec(it.uri || '');
    checkLiked(it.uri || '');
    var s = JSON.stringify({
      title: it.name || it.title || '',
      artist: list(it.artists).map(function (x) { return x.name; }).join(', '),
      album: (it.album && it.album.name) || '',
      art: cover(it),
      trackId: id ? id[1] : '',
      playing: !!it.uri && !st.isPaused,
      pos: Math.round(posMs / 1000),
      dur: Math.round(durMs / 1000),
      ad: ad,
      liked: likedVal,
      shuffle: !!st.shuffle,
      repeat: (st.repeat || 0) > 0
    });
    if (s !== lastState) { lastState = s; safe(function () { B.onState(s); }); }
  }

  // ---------- Start ----------
  function pageInfo() {
    return {
      url: location.href.split('?')[0], title: document.title, ready: document.readyState,
      text: ((document.body && document.body.innerText) || '').replace(/\s+/g, ' ').trim().slice(0, 200)
    };
  }

  var bootStart = Date.now();
  function boot() {
    svc = safe(resolveServices) || null;
    if (!svc) {
      if (Date.now() - bootStart > 60000) {
        safe(function () { B.onBoot(false, JSON.stringify(pageInfo())); });
        return;
      }
      setTimeout(boot, 250);
      return;
    }
    safe(function () { svc.player.getEvents().addListener('update', function () { safe(tick); }); });
    setInterval(function () { safe(tick); }, 500);

    // Operation hashes: the cache Kotlin kept for this Spotify build, or read them again.
    var cache = safe(function () { return JSON.parse(B.opsCache() || '{}'); }) || {};
    Object.keys(SEED).forEach(function (k) { ops[k] = SEED[k]; });
    if (cache.ops) Object.keys(cache.ops).forEach(function (k) { ops[k] = cache.ops[k]; });
    var fresh = !!cache.build && cache.build === buildId();

    var token = svc.token && typeof svc.token.getToken === 'function' ? Promise.resolve(svc.token.getToken()) : Promise.resolve(null);
    token.then(function (t) { anonymous = t ? !!t.isAnonymous : null; }, function (e) { log('token: ' + errText(e)); }).then(function () {
      // An idle route: the page stops loading and animating its own home screen behind our UI.
      if (anonymous === false) safe(function () { if (location.pathname !== '/preferences') svc.history.replace('/preferences'); });
      safe(function () {
        B.onBoot(true, JSON.stringify({ anonymous: anonymous, version: svc.platform.version, build: buildId(), cached: fresh }));
      });
      readyResolve();
      safe(tick);
      if (!fresh) light();
    });
  }
  boot();
})();
