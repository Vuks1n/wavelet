/*
 * Wavelet's script inside Spotify's pages.
 *
 * Injected at document start (WebViewCompat.addDocumentStartJavaScript) and again on page finish
 * as a fallback for old WebViews. Both parts are guarded, so running twice is harmless.
 *
 * Part 1 (every *.spotify.com page): pretend to be desktop Chrome on Linux, so Spotify serves the
 *   full web player and not the "get the app" page. The User-Agent and client hints are set in Kotlin.
 * Part 2 (only open.spotify.com, top frame, when the WaveletBridge object exists): find the web
 *   player's own services (player, library, GraphQL client...) and offer them to Kotlin.
 *     page -> Kotlin:  WaveletBridge.postMessage(JSON text {t: type, k: key, ...}), see send()
 *     Kotlin -> page:  __wv.call(id, name, args)   answered with a 'call' message
 *                      __wv.cfg(settings)          answer to the 'hello' message
 *                      __wv.net(doc, id, ...)      answer to a 'net' message (see "The relay")
 *   Nothing here clicks buttons or reads the page's layout: the page can be 1 pixel big.
 *
 * Every data call returns the same simple shapes (see entity()), so Kotlin never has to know
 * Spotify's response layouts. The data calls were tested against the live web player in a desktop
 * browser; see AGENTS.md ("Testing wavelet.js").
 *
 * Keep this file ES2015 (no optional chaining, no ??, no async/await) so old WebViews can parse it.
 */
(function () {
  'use strict';

  // ---------- Part 0: what an old WebView lacks ----------
  // Spotify builds its web player for browsers of the last 30 months. A device on Android 6 or 7
  // can't get a WebView newer than 106 to 119, and there the player calls functions that don't
  // exist and stops without a word. Every function below is only added when it is missing, so a
  // current WebView is left exactly as it is. `window.__wvFill` lists what was added (for the report).
  // In a function of its own: its helpers' names must not get in the way of the ones further down.
  if (!window.__wvFill) (function () {
    var filled = [];
    try { Object.defineProperty(window, '__wvFill', { value: filled, configurable: true }); } catch (e) { window.__wvFill = filled; }
    var put = function (obj, name, fn, label) {
      try {
        if (!obj || typeof obj[name] === 'function') return;
        Object.defineProperty(obj, name, { value: fn, writable: true, configurable: true, enumerable: false });
        filled.push(label);
      } catch (e) {}
    };
    var copyOf = function (a) { return Array.prototype.slice.call(Object(a)); };
    var place = function (index, len) {
      var rel = Math.trunc(Number(index)) || 0, at = rel < 0 ? len + rel : rel;
      if (at < 0 || at >= len) throw new RangeError('Invalid index : ' + index);
      return at;
    };
    var sorter = function (cmp) {
      if (cmp !== undefined && typeof cmp !== 'function') throw new TypeError('The comparison function must be either a function or undefined');
    };

    // Chrome 97, 110: arrays
    var AP = Array.prototype;
    put(AP, 'findLast', function (fn, self) {
      for (var i = (this.length >>> 0) - 1; i >= 0; i--) if (fn.call(self, this[i], i, this)) return this[i];
      return undefined;
    }, 'Array.findLast');
    put(AP, 'findLastIndex', function (fn, self) {
      for (var i = (this.length >>> 0) - 1; i >= 0; i--) if (fn.call(self, this[i], i, this)) return i;
      return -1;
    }, 'Array.findLastIndex');
    put(AP, 'toReversed', function () { return copyOf(this).reverse(); }, 'Array.toReversed');
    put(AP, 'toSorted', function (cmp) { sorter(cmp); return copyOf(this).sort(cmp); }, 'Array.toSorted');
    put(AP, 'toSpliced', function () { var a = copyOf(this); AP.splice.apply(a, arguments); return a; }, 'Array.toSpliced');
    put(AP, 'with', function (index, value) { var a = copyOf(this); a[place(index, a.length)] = value; return a; }, 'Array.with');
    var TA = null;
    try { TA = Object.getPrototypeOf(Int8Array.prototype); } catch (e) {}
    put(TA, 'toReversed', function () { return this.slice().reverse(); }, 'TypedArray.toReversed');
    put(TA, 'toSorted', function (cmp) { sorter(cmp); return this.slice().sort(cmp); }, 'TypedArray.toSorted');
    put(TA, 'with', function (index, value) { var a = this.slice(); a[place(index, a.length)] = value; return a; }, 'TypedArray.with');

    // Chrome 121: Array.fromAsync
    put(Array, 'fromAsync', function (items, mapFn, self) {
      return new Promise(function (resolve, reject) {
        try {
          var out = [], i = 0, it;
          var am = typeof Symbol.asyncIterator === 'symbol' && items[Symbol.asyncIterator], sm = items[Symbol.iterator];
          if (am) it = am.call(items);
          else if (sm) it = sm.call(items);
          else {
            var k = 0, len = items.length >>> 0;
            it = { next: function () { return k < len ? { value: items[k++], done: false } : { value: undefined, done: true }; } };
          }
          var step = function () {
            Promise.resolve(it.next()).then(function (r) {
              if (r.done) { resolve(out); return undefined; }
              return Promise.resolve(r.value)
                .then(function (v) { return mapFn ? mapFn.call(self, v, i) : v; })
                .then(function (v) { out[i++] = v; step(); });
            }).then(null, reject);
          };
          step();
        } catch (e) { reject(e); }
      });
    }, 'Array.fromAsync');

    // Chrome 111: strings with broken surrogate pairs
    var wellFormed = function (text, fix) {
      var s = String(text), out = '';
      for (var i = 0; i < s.length; i++) {
        var c = s.charCodeAt(i);
        if (c >= 0xD800 && c <= 0xDBFF) {
          var n = s.charCodeAt(i + 1);
          if (n >= 0xDC00 && n <= 0xDFFF) { if (fix) out += s[i] + s[i + 1]; i++; continue; }
          if (!fix) return false;
          out += '�';
        } else if (c >= 0xDC00 && c <= 0xDFFF) {
          if (!fix) return false;
          out += '�';
        } else if (fix) out += s[i];
      }
      return fix ? out : true;
    };
    put(String.prototype, 'isWellFormed', function () { return wellFormed(this, false); }, 'String.isWellFormed');
    put(String.prototype, 'toWellFormed', function () { return wellFormed(this, true); }, 'String.toWellFormed');

    // Chrome 117: grouping
    put(Object, 'groupBy', function (items, fn) {
      var out = Object.create(null), i = 0;
      for (var x of items) { var k = fn(x, i++); k = typeof k === 'symbol' ? k : String(k); (out[k] || (out[k] = [])).push(x); }
      return out;
    }, 'Object.groupBy');
    put(Map, 'groupBy', function (items, fn) {
      var out = new Map(), i = 0;
      for (var x of items) { var k = fn(x, i++), g = out.get(k); if (g) g.push(x); else out.set(k, [x]); }
      return out;
    }, 'Map.groupBy');

    // Chrome 119, 128: promises
    put(Promise, 'withResolvers', function () {
      var C = typeof this === 'function' ? this : Promise, res, rej;
      var p = new C(function (a, b) { res = a; rej = b; });
      return { promise: p, resolve: res, reject: rej };
    }, 'Promise.withResolvers');
    put(Promise, 'try', function (fn) {
      var C = typeof this === 'function' ? this : Promise, args = AP.slice.call(arguments, 1);
      return new C(function (resolve) { resolve(fn.apply(undefined, args)); });
    }, 'Promise.try');

    // Chrome 122: set arithmetic. The other side only needs has() and keys(), like in the standard.
    var keysOf = function (o, fn) {
      var it = o.keys(), r;
      while (!(r = it.next()).done) if (fn(r.value) === false) return false;
      return true;
    };
    var SP = window.Set && Set.prototype;
    put(SP, 'union', function (o) { var s = new Set(this); keysOf(o, function (v) { s.add(v); }); return s; }, 'Set.union');
    put(SP, 'intersection', function (o) { var s = new Set(); this.forEach(function (v) { if (o.has(v)) s.add(v); }); return s; }, 'Set.intersection');
    put(SP, 'difference', function (o) { var s = new Set(); this.forEach(function (v) { if (!o.has(v)) s.add(v); }); return s; }, 'Set.difference');
    put(SP, 'symmetricDifference', function (o) {
      var self = this, s = new Set(this);
      keysOf(o, function (v) { if (self.has(v)) s.delete(v); else s.add(v); });
      return s;
    }, 'Set.symmetricDifference');
    put(SP, 'isSubsetOf', function (o) { var ok = true; this.forEach(function (v) { if (!o.has(v)) ok = false; }); return ok; }, 'Set.isSubsetOf');
    put(SP, 'isSupersetOf', function (o) { var self = this; return keysOf(o, function (v) { return self.has(v); }); }, 'Set.isSupersetOf');
    put(SP, 'isDisjointFrom', function (o) { var ok = true; this.forEach(function (v) { if (o.has(v)) ok = false; }); return ok; }, 'Set.isDisjointFrom');

    // Chrome 120, 126: addresses
    put(window.URL, 'canParse', function (url, base) { try { return !!new URL(url, base); } catch (e) { return false; } }, 'URL.canParse');
    put(window.URL, 'parse', function (url, base) { try { return new URL(url, base); } catch (e) { return null; } }, 'URL.parse');

    // Chrome 100, 103, 116: stop signals
    var AS = window.AbortSignal;
    put(AS && AS.prototype, 'throwIfAborted', function () {
      if (this.aborted) throw (this.reason !== undefined ? this.reason : new DOMException('signal is aborted without reason', 'AbortError'));
    }, 'AbortSignal.throwIfAborted');
    put(AS, 'timeout', function (ms) {
      var c = new AbortController();
      setTimeout(function () { c.abort(new DOMException('signal timed out', 'TimeoutError')); }, ms);
      return c.signal;
    }, 'AbortSignal.timeout');
    put(AS, 'any', function (signals) {
      var c = new AbortController(), all = copyOf(signals);
      for (var i = 0; i < all.length; i++) if (all[i].aborted) { c.abort(all[i].reason); return c.signal; }
      all.forEach(function (s) { s.addEventListener('abort', function () { if (!c.signal.aborted) c.abort(s.reason); }, { once: true }); });
      return c.signal;
    }, 'AbortSignal.any');

    // Chrome 119, 125: asking for cookies. Seen called by Spotify's pages. An old WebView keeps no
    // cookies apart, so the honest answer is "you have them".
    var DP = window.Document && Document.prototype;
    put(DP, 'hasStorageAccess', function () { return Promise.resolve(true); }, 'document.hasStorageAccess');
    put(DP, 'requestStorageAccess', function () { return Promise.resolve(); }, 'document.requestStorageAccess');

    // Chrome 129: scheduler.yield
    put(window.scheduler && Object.getPrototypeOf(window.scheduler), 'yield', function () {
      return new Promise(function (r) { setTimeout(r, 0); });
    }, 'scheduler.yield');

    // Chrome 114: popovers. Nobody sees this page, so opening one only has to not throw. The
    // `popover` property stays absent, so a page that checks for support still takes its own way.
    var HP = window.HTMLElement && HTMLElement.prototype;
    put(HP, 'showPopover', function () {}, 'popover');
    put(HP, 'hidePopover', function () {}, 'popover.hide');
    put(HP, 'togglePopover', function () { return false; }, 'popover.toggle');

    // Chrome 124: HTML from text
    put(window.Element && Element.prototype, 'setHTMLUnsafe', function (html) { this.innerHTML = html; }, 'Element.setHTMLUnsafe');
    put(window.Document, 'parseHTMLUnsafe', function (html) { return new DOMParser().parseFromString(html, 'text/html'); }, 'Document.parseHTMLUnsafe');

    // Chrome 114: ArrayBuffer.transfer (a copy: the old buffer stays usable, which nothing relies on)
    var moved = function (len) {
      var n = len === undefined ? this.byteLength : Number(len), out = new ArrayBuffer(n);
      new Uint8Array(out).set(new Uint8Array(this, 0, Math.min(n, this.byteLength)));
      return out;
    };
    put(ArrayBuffer.prototype, 'transfer', moved, 'ArrayBuffer.transfer');
    put(ArrayBuffer.prototype, 'transferToFixedLength', moved, 'ArrayBuffer.transferToFixedLength');

    // Chrome 124: for await (chunk of stream)
    var RS = window.ReadableStream && ReadableStream.prototype;
    var chunks = function (options) {
      var reader = this.getReader(), keep = !!(options && options.preventCancel);
      var it = {
        next: function () { return reader.read().then(function (r) { if (r.done) reader.releaseLock(); return r; }); },
        'return': function (v) {
          var p = keep ? Promise.resolve() : reader.cancel(v);
          reader.releaseLock();
          return p.then(function () { return { done: true, value: v }; });
        }
      };
      if (typeof Symbol.asyncIterator === 'symbol') it[Symbol.asyncIterator] = function () { return it; };
      return it;
    };
    put(RS, 'values', chunks, 'ReadableStream.values');
    if (typeof Symbol.asyncIterator === 'symbol') put(RS, Symbol.asyncIterator, chunks, 'ReadableStream async iteration');

    // Chrome 105, 132: bodies
    put(window.Response, 'json', function (data, init) {
      var o = {}, h = new Headers(init && init.headers);
      Object.keys(init || {}).forEach(function (k) { o[k] = init[k]; });
      if (!h.has('content-type')) h.set('content-type', 'application/json');
      o.headers = h;
      return new Response(JSON.stringify(data), o);
    }, 'Response.json');
    var bytes = function () { return this.arrayBuffer().then(function (b) { return new Uint8Array(b); }); };
    put(window.Blob && Blob.prototype, 'bytes', bytes, 'Blob.bytes');
    put(window.Response && Response.prototype, 'bytes', bytes, 'Response.bytes');
    put(window.Request && Request.prototype, 'bytes', bytes, 'Request.bytes');

    // Chrome 130: Intl.Locale's lists as functions (the properties are there since 99)
    var LP = window.Intl && Intl.Locale && Intl.Locale.prototype;
    ['Calendars', 'Collations', 'HourCycles', 'NumberingSystems', 'TextInfo', 'TimeZones', 'WeekInfo'].forEach(function (n) {
      var prop = n.charAt(0).toLowerCase() + n.slice(1);
      if (LP && prop in LP) put(LP, 'get' + n, function () { return this[prop]; }, 'Intl.Locale.get' + n);
    });

    // Chrome 125, 134: the symbols behind `using`
    ['dispose', 'asyncDispose'].forEach(function (n) {
      try {
        if (typeof Symbol[n] === 'symbol') return;
        Object.defineProperty(Symbol, n, { value: Symbol('Symbol.' + n) });
      } catch (e) {}
    });
  })();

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
        // Chrome's third, made-up brand changes with the version (same rule as Spoof.brands in Kotlin).
        var seed = parseInt(CHROME, 10) || 140;
        var MARKS = [' ', '(', ':', '-', '.', '/', ')', ';', '=', '?', '_'];
        var odd = { brand: 'Not' + MARKS[seed % 11] + 'A' + MARKS[(seed + 1) % 11] + 'Brand', version: ['8', '99', '24'][seed % 3] };
        var ORDER = [[0, 1, 2], [0, 2, 1], [1, 0, 2], [1, 2, 0], [2, 0, 1], [2, 1, 0]][seed % 6];
        var BRANDS = [], FULL = [];
        [odd, { brand: 'Chromium', version: CHROME }, { brand: 'Google Chrome', version: CHROME }].forEach(function (b, i) {
          BRANDS[ORDER[i]] = b;
          FULL[ORDER[i]] = { brand: b.brand, version: b.version + '.0.0.0' };
        });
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
  if (!B || typeof B.postMessage !== 'function' || window.__wvInit || window.top !== window ||
    location.hostname !== 'open.spotify.com') return;
  window.__wvInit = true;

  // Kotlin puts a random key here when it loads this file, and ignores messages without it.
  var KEY = '__WAVELET_KEY__';
  // Names this document. Kotlin sends it back with relay answers, so an answer meant for the page
  // that was here before a reload is not taken for one of ours.
  var DOC = Math.random().toString(36).slice(2) + Date.now().toString(36);

  function safe(fn) { try { return fn(); } catch (e) { return undefined; } }
  function errText(e) { return String((e && (e.message || e.reason)) || e).slice(0, 240); }
  function wait(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }
  function list(v) { return Array.isArray(v) ? v : []; }

  /** Sends one message to Kotlin. False when the bridge is gone. */
  function send(type, data) {
    try {
      var m = data || {};
      m.t = type;
      m.k = KEY;
      B.postMessage(JSON.stringify(m));
      return true;
    } catch (e) {
      return false;
    }
  }
  function log(msg) { send('log', { m: String(msg).slice(0, 400) }); }

  // ---------- What goes wrong while the page starts ----------
  // A player that never appears leaves no other trace. Until it runs, say which of Spotify's files
  // didn't arrive and which promises failed with nobody listening (script errors with their place
  // come from Kotlin's console listener). At most a dozen lines per page.
  var troubles = 0;
  function trouble(text) { if (!bootDone && troubles++ < 12) log(text); }
  function shortUrl(u) {
    var m = /^https?:\/\/([^\/?#]+)([^?#]*)/.exec(String(u));
    if (!m) return String(u).slice(0, 60);
    var parts = m[2].split('/');
    return m[1] + '/' + parts[parts.length - 1].slice(0, 60);
  }
  window.addEventListener('error', function (e) {
    var el = e && e.target;
    if (!el || el === window || !el.tagName || !/^(SCRIPT|LINK)$/.test(el.tagName)) return;
    var src = el.src || el.href || '';
    if (src) trouble('page: a ' + (el.tagName === 'SCRIPT' ? 'script' : 'style sheet') + " didn't load: " + shortUrl(src));
  }, true);
  window.addEventListener('unhandledrejection', function (e) {
    var r = e && e.reason;
    trouble('page: failed quietly: ' + String((r && (r.stack || r.message)) || r).replace(/\s+/g, ' ').slice(0, 240));
  });

  // ---------- Protected audio (Widevine) ----------
  // Every song is encrypted with Widevine. The page picks the strongest level the phone says it
  // supports, and on phones with hardware Widevine (L1) that can be the hardware-secure level, which
  // a hidden WebView can't always open: the page then fails with "MediaCrypto not available",
  // switches its player off and never registers as a device. So: say in the log what the page asks
  // for, and when the keys can't be made at that level, make them at the software level instead
  // (what every desktop Chrome uses for Spotify's audio).
  // `ok`: how the last try to make keys ended (null: none yet).
  var drmLog = { asked: '', fellBack: false, error: '', ok: null }, drmProbing = false;
  safe(function () {
    var NP = window.Navigator && Navigator.prototype;
    var KA = window.MediaKeySystemAccess && MediaKeySystemAccess.prototype;
    var origAccess = NP && NP.requestMediaKeySystemAccess;
    var origKeys = KA && KA.createMediaKeys;
    if (typeof origAccess !== 'function' || typeof origKeys !== 'function') return;
    var asked = [];
    var levels = function (configs) {
      var out = [];
      list(configs).forEach(function (c) {
        list(c && c.audioCapabilities).concat(list(c && c.videoCapabilities)).forEach(function (cap) {
          var r = (cap && cap.robustness) || '(none)';
          if (out.indexOf(r) < 0) out.push(r);
        });
      });
      return out.join(' ') || '(none)';
    };
    // The same request with every hardware level replaced by the software one.
    var softer = function (configs) {
      return list(configs).map(function (c) {
        var copy = {};
        Object.keys(c || {}).forEach(function (k) { copy[k] = c[k]; });
        ['audioCapabilities', 'videoCapabilities'].forEach(function (k) {
          if (!Array.isArray(c[k])) return;
          copy[k] = c[k].map(function (cap) {
            var x = {};
            Object.keys(cap || {}).forEach(function (j) { x[j] = cap[j]; });
            if (/^HW_/.test(x.robustness || '') || x.robustness === 'SW_SECURE_DECODE') x.robustness = 'SW_SECURE_CRYPTO';
            return x;
          });
        });
        return copy;
      });
    };
    NP.requestMediaKeySystemAccess = function (keySystem, configs) {
      var self = this;
      var said = keySystem + ': ' + levels(configs);
      if (!drmProbing && asked.indexOf(said) < 0 && asked.length < 6) {
        asked.push(said);
        drmLog.asked = asked.join('; ');
        log('drm: the page asks for ' + said);
      }
      return origAccess.call(self, keySystem, configs).then(function (access) {
        safe(function () { access.__wvAsk = { self: self, keySystem: keySystem, configs: configs }; });
        return access;
      });
    };
    KA.createMediaKeys = function () {
      var access = this, ask = access.__wvAsk;
      return origKeys.call(access).then(function (keys) {
        if (!drmProbing) drmLog.ok = true;
        return keys;
      }, function (e) {
        drmLog.error = errText(e);
        var now = safe(function () { return levels([access.getConfiguration()]); }) || '?';
        if (!ask || !/widevine/i.test(ask.keySystem) || !/HW_|SW_SECURE_DECODE/.test(now)) {
          drmLog.ok = false;
          log('drm: the keys could not be made (' + errText(e) + ') at ' + now);
          throw e;
        }
        log('drm: the keys could not be made at ' + now + ' (' + errText(e) + '): trying the software level');
        return origAccess.call(ask.self, ask.keySystem, softer(ask.configs)).then(function (a2) {
          return origKeys.call(a2);
        }).then(function (keys) {
          drmLog.fellBack = true;
          drmLog.ok = true;
          log('drm: the software level works');
          return keys;
        }, function (e2) {
          drmLog.ok = false;
          log('drm: the software level failed too (' + errText(e2) + ')');
          throw e;
        });
      });
    };
  });

  // The page is never on screen, and Chromium slows down the timers of pages it thinks are hidden.
  // Tell the page it is always visible and focused.
  safe(function () {
    var D = Document.prototype;
    ['hidden', 'webkitHidden'].forEach(function (k) {
      Object.defineProperty(D, k, { configurable: true, get: function () { return false; } });
    });
    ['visibilityState', 'webkitVisibilityState'].forEach(function (k) {
      Object.defineProperty(D, k, { configurable: true, get: function () { return 'visible'; } });
    });
    document.hasFocus = function () { return true; };
    var stop = function (e) { e.stopImmediatePropagation(); };
    document.addEventListener('visibilitychange', stop, true);
    window.addEventListener('visibilitychange', stop, true);
    document.addEventListener('webkitvisibilitychange', stop, true);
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
  /** Sound is really coming out: an element is running and has data to play. */
  function reallyPlaying() {
    return allMedia().some(function (m) { return !m.paused && !m.ended && m.readyState > 2; });
  }

  // ---------- The relay ----------
  // A WebView adds "X-Requested-With: <app package>" to every request, and on current WebViews it
  // can't be switched off. Spotify answers the web player's Connect requests that carry it (register
  // this page as a device, join Connect, play, pause, skip) with "ok", and then never acts on them:
  // the page looks fine and nothing ever plays. So those requests don't leave through the WebView.
  // The page's fetch() hands them to Kotlin (web/Relay.kt), which sends them with the same token
  // and headers a desktop Chrome would send, and hands the answer back as an ordinary Response.
  // Everything else (pages, images, audio, licences, GraphQL) still goes through the WebView.
  //
  // The same requests tell us where the page's player is at: registered as a device, joined
  // Connect, a command refused or sent before the device was known. play() below uses that.
  var CONNECT_RE = /^https:\/\/(?:[a-z0-9-]+\.)*spotify\.com\/(?:connect-state|track-playback)\/v1\//;
  var REPORT_RE = /^https:\/\/(?:[a-z0-9-]+\.)*spotify\.com\/melody\/v1\/msg\//;
  var COMMAND_RE = /\/connect-state\/v1\/(?:player\/command|connect\/transfer)\//;
  var REGISTER_RE = /\/track-playback\/v1\/devices$/;
  var JOIN_RE = /\/connect-state\/v1\/devices\/hobs_[^/]+$/;

  var nativeFetch = window.fetch;
  var relay = { on: typeof nativeFetch === 'function', direct: false, directAsked: 0, fails: 0, sent: 0 };
  var dev = {
    id: '', url: '', auth: null, registered: false, joined: false, joinedAt: 0, seq: 0, told: 0,
    lost: 0, refused: 0, refusedStatus: 0, said: false
  };
  var cfg = null, cfgWaiters = [];
  var pending = {}, netSeq = 0, unauth = [];

  function pathOf(url) { return url.split('?')[0].split('#')[0]; }
  function abortError() {
    return safe(function () { return new DOMException('The user aborted a request.', 'AbortError'); }) || new Error('AbortError');
  }

  /** Asks Kotlin to send one request. Resolves with {status, headers, body, b64}, or null to use the page's own fetch. */
  function ask(method, url, headers, body, signal) {
    return new Promise(function (resolve, reject) {
      if (signal && signal.aborted) { reject(abortError()); return; }
      var id = ++netSeq, done = false, timer = 0, onAbort = null;
      var close = function () {
        done = true;
        clearTimeout(timer);
        delete pending[id];
        if (onAbort) safe(function () { signal.removeEventListener('abort', onAbort); });
      };
      var finish = function (r) {
        if (done) return;
        close();
        if (r && r.status) {
          relay.fails = 0;
          relay.sent++;
          resolve(r);
          return;
        }
        // The request didn't get through (no network, or the app's sender has a problem). The page
        // sees what a browser would show it, and retries on its own. The relay stays on: sending
        // through the WebView instead would bring back the "ok, and then silence" it exists to avoid.
        if (++relay.fails === 3) log('relay: 3 requests in a row could not be sent (no network?)');
        reject(new TypeError('Failed to fetch'));
      };
      if (signal) {
        onAbort = function () { if (!done) { close(); reject(abortError()); } };
        safe(function () { signal.addEventListener('abort', onAbort); });
      }
      pending[id] = finish;
      timer = setTimeout(function () { finish(null); }, 60000);
      if (!send('net', { id: id, doc: DOC, method: method, url: url, headers: headers, body: body })) {
        close();
        relay.on = false;
        resolve(null);
      }
    });
  }

  function bytes(b64) {
    var bin = atob(b64), a = new Uint8Array(bin.length);
    for (var i = 0; i < bin.length; i++) a[i] = bin.charCodeAt(i);
    return a.buffer;
  }

  function makeResponse(r, url) {
    var empty = r.status === 204 || r.status === 205 || r.status === 304;
    var body = empty ? null : (r.b64 ? bytes(r.body || '') : (r.body || ''));
    var status = r.status >= 200 && r.status <= 599 ? r.status : 502;
    var out;
    try {
      out = new Response(body, { status: status, headers: r.headers || {} });
    } catch (e) {
      out = new Response(body, { status: status });
    }
    // A Response made by hand has no address; the page's own code may look at it.
    safe(function () { Object.defineProperty(out, 'url', { value: url, configurable: true }); });
    return out;
  }

  function tellDevice() {
    dev.told = Date.now();
    send('dev', { id: dev.id, url: dev.url, seq: dev.seq, registered: dev.registered, joined: dev.joined });
  }

  /**
   * A web player takes a new device id on every page load and only signs the old one off when the
   * page closes normally. An app that was killed leaves its old device behind as a ghost in the
   * account's device list. Sign off the device of the last run, once this page has its own.
   */
  function goodbye() {
    if (dev.said || !dev.registered || !cfg) return;
    dev.said = true;
    var old = cfg.ghost;
    if (!old || !old.id || old.id === dev.id || !/^[0-9a-zA-Z_-]{16,64}$/.test(old.id)) return;
    var body = JSON.stringify({
      seq_num: old.seq || 0, state_ref: null,
      sub_state: { playback_speed: 0, position: 0, duration: 0 },
      previous_position: 0, debug_source: 'deregister'
    });
    ask('DELETE', pathOf(dev.url) + '/' + old.id, dev.auth || {}, body, null).then(function (r) {
      if (r) log('relay: signed off the device of the last run (' + r.status + ')');
    }, function () {});
  }

  /** Reads what one relayed request and its answer say about this page's player. */
  function observe(method, url, headers, reqBody, r) {
    var path = pathOf(url), ok = r.status >= 200 && r.status < 300;
    var counted = typeof reqBody === 'string' && reqBody.length < 200000 ? /"seq_num"\s*:\s*(\d+)/.exec(reqBody) : null;
    if (counted) dev.seq = Math.max(dev.seq, parseInt(counted[1], 10) || 0);
    if (method === 'POST' && REGISTER_RE.test(path)) {
      if (ok) {
        var sent = safe(function () { return JSON.parse(reqBody); }) || {};
        dev.id = String((sent.device && sent.device.device_id) || '');
        dev.url = url;
        dev.auth = headers;
        dev.registered = true;
        dev.joined = false;
        var got = safe(function () { return JSON.parse(r.body); }) || {};
        if (typeof got.initial_seq_num === 'number') dev.seq = got.initial_seq_num;
        log('relay: this page is registered as a device');
        tellDevice();
        goodbye();
      } else {
        log('relay: registering this page as a device was refused (' + r.status + ')');
      }
    } else if (method === 'PUT' && JOIN_RE.test(path)) {
      if (ok) {
        if (!dev.joined) log('relay: the device joined Spotify Connect');
        dev.joined = true;
        dev.joinedAt = Date.now();
        tellDevice();
      } else {
        log('relay: joining Spotify Connect was refused (' + r.status + ')');
      }
    } else if (COMMAND_RE.test(path)) {
      if (r.status === 404 && /DEVICE_NOT_FOUND|device not found/i.test(String(r.body || ''))) {
        dev.lost = Date.now();
        log('relay: Spotify does not know this device yet (command sent too early)');
      } else if (r.status === 402 || r.status === 403) {
        dev.refused = Date.now();
        dev.refusedStatus = r.status;
        log('relay: Spotify refused a command (' + r.status + ')');
      } else if (!ok) {
        log('relay: a command came back with ' + r.status);
      }
    }
    // Kotlin keeps the last number for the sign-off of the next start; no need to tell it every time.
    if (counted && dev.registered && Date.now() - dev.told > 20000) tellDevice();
    if (r.status === 401) {
      var now = Date.now();
      unauth = unauth.filter(function (t) { return now - t < 30000; });
      unauth.push(now);
      if (unauth.length >= 3) {
        unauth = [];
        send('stale');
      }
    }
  }

  if (relay.on) {
    window.fetch = function (input, init) {
      var args = arguments;
      var direct = function () { return nativeFetch.apply(window, args); };
      if (!relay.on) return direct();
      var isReq = typeof Request === 'function' && input instanceof Request;
      var url = isReq ? input.url : String(input);
      var connect = CONNECT_RE.test(url);
      // Play reports go the same way, once the device they talk about was registered through here.
      if (!connect && !(dev.registered && REPORT_RE.test(url))) return direct();
      var command = COMMAND_RE.test(pathOf(url));
      if (command && relay.direct) return direct();

      var method = String((init && init.method) || (isReq && input.method) || 'GET').toUpperCase();
      var headers = {};
      var collect = function (h) {
        if (!h) return;
        if (typeof h.forEach === 'function' && !Array.isArray(h)) h.forEach(function (v, k) { headers[String(k).toLowerCase()] = String(v); });
        else if (Array.isArray(h)) h.forEach(function (p) { if (p && p.length > 1) headers[String(p[0]).toLowerCase()] = String(p[1]); });
        else Object.keys(h).forEach(function (k) { headers[k.toLowerCase()] = String(h[k]); });
      };
      safe(function () { collect(isReq ? input.headers : null); });
      safe(function () { collect(init && init.headers); });
      var signal = (init && init.signal) || (isReq && input.signal) || null;

      var body = init && init.body != null ? init.body : null;
      if (body !== null && typeof body !== 'string') {
        if (typeof URLSearchParams === 'function' && body instanceof URLSearchParams) {
          body = body.toString();
          if (!headers['content-type']) headers['content-type'] = 'application/x-www-form-urlencoded;charset=UTF-8';
        } else {
          return direct(); // bytes, a form, a stream: nothing Connect uses
        }
      }

      var go = function (text) {
        return ask(method, url, headers, text, signal).then(function (r) {
          if (!r) return direct();
          safe(function () { observe(method, url, headers, text, r); });
          // Some accounts get "payment required" for a command that didn't come from the browser
          // itself. Ask once through the page; keep doing that only if sound really follows.
          if (r.status === 402 && command && Date.now() - relay.directAsked > 60000) {
            relay.directAsked = Date.now();
            log('relay: asking once through the page itself');
            return direct().then(function (own) {
              if (own && own.ok) {
                relay.direct = true;
                setTimeout(function () {
                  if (relay.direct && !reallyPlaying()) {
                    relay.direct = false;
                    log('relay: the page was told "ok" but nothing played: back to the relay');
                  }
                }, 10000);
              }
              return own;
            }, function () { return makeResponse(r, url); });
          }
          return makeResponse(r, url);
        });
      };

      if (isReq && body === null && method !== 'GET' && method !== 'HEAD') {
        // The body is inside the Request object.
        return input.clone().text().then(go, direct);
      }
      return go(body);
    };
  }

  // ---------- The web player's services ----------
  // The web player keeps its player, library, ad managers, GraphQL client and so on in a service
  // registry that it hands down through a React context. We find that context value by walking the
  // React tree from #main, then look services up by name.
  var svc = null;
  var anonymous = null;
  var bootDone = 0;
  /** Why resolveServices() came back empty the last time. */
  var bootWhy = '';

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
    if (!platform) { bootWhy = "Spotify's services were not found in the page"; return null; }
    var reg = platform.getRegistry();
    var keys = {};
    reg._map.forEach(function (value, k) { if (k && k.description) keys[k.description] = k; });
    var get = function (name) { return keys[name] ? safe(function () { return reg.resolve(keys[name]); }) : null; };
    var player = get('PlayerAPI');
    if (!player || typeof player.getState !== 'function') {
      bootWhy = 'the services are there (' + Object.keys(keys).length + '), but no usable PlayerAPI' +
        (keys.PlayerAPI ? '' : '; names with "player": ' + (Object.keys(keys).filter(function (k) { return /player/i.test(k); }).slice(0, 8).join(', ') || 'none'));
      return null;
    }
    bootWhy = '';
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

  /** Asks the page's token provider who is logged in. Sets `anonymous` (null when it can't tell). */
  function readSession() {
    if (!svc || !svc.token || typeof svc.token.getToken !== 'function') return Promise.resolve(anonymous);
    return Promise.resolve().then(function () { return svc.token.getToken(); }).then(function (t) {
      anonymous = t ? !!t.isAnonymous : null;
      return anonymous;
    }, function (e) {
      log('token: ' + errText(e));
      return anonymous;
    });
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
      if (found) send('ops', { v: { build: buildId(), ops: ops } });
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
  var TRANSIENT = /No such device|not ready|local player is disabled|device.?not.?found/i;

  function likedSongsUri() {
    return (svc && typeof svc.likedUri === 'string' && svc.likedUri) || 'spotify:collection:tracks';
  }

  /**
   * Can this WebView play Spotify's protected audio (Widevine)? Asks the player itself when it can.
   * Only run after a play failed or when the user asks in Settings, never while the page starts:
   * the page sets up its own protected audio then, and a second request can get in its way.
   */
  function drmProbe() {
    var bad = function (e) { return { ok: false, error: errText(e) }; };
    if (svc && typeof svc.player.canPlayEncryptedContent === 'function') {
      return Promise.resolve().then(function () { return svc.player.canPlayEncryptedContent(); }).then(function (v) {
        return v === false ? { ok: false, error: 'the player cannot play protected audio here' } : { ok: true, error: '' };
      }, bad);
    }
    if (!navigator.requestMediaKeySystemAccess) return Promise.resolve(bad('this WebView has no DRM support (EME)'));
    drmProbing = true;
    var asking = navigator.requestMediaKeySystemAccess('com.widevine.alpha', [{
      initDataTypes: ['cenc'],
      audioCapabilities: [{ contentType: 'audio/mp4; codecs="mp4a.40.2"' }]
    }]);
    drmProbing = false;
    return asking.then(function () { return { ok: true, error: '' }; }, bad);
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

  /** What the relay knows about this page's player, for messages and "Copy details". */
  function relayInfo() {
    return {
      mode: !relay.on ? 'off' : (relay.direct ? 'page' : 'on'), sent: relay.sent,
      registered: dev.registered, joined: dev.joined
    };
  }

  /**
   * The page switched its own player off because the protected audio keys can't be made here.
   * Nothing can sound on this device then, and a play command would start the music on whichever
   * other device of the account is active (seen: a TV's taps played on the owner's phone).
   * Answers what started() answers for "didn't start", with `off: true`, or null when all is well.
   */
  function deadHere() {
    if (drmLog.ok !== false) return Promise.resolve(null);
    return deviceInfo().then(function (d) {
      if (d.disabled !== true && d.enabled !== false) return null;
      log('play: not sent. This page has no protected audio (' + drmLog.error + '), so its player is off');
      return {
        started: false, off: true, playing: false, buffering: false, ad: false, media: allMedia().length,
        drm: { ok: false, error: drmLog.error }, device: d, relay: relayInfo(), refused: 0, lost: false, picked: true
      };
    });
  }

  function pullHere() {
    if (!svc.transfer || typeof svc.transfer.pullToLocalDevice !== 'function') return Promise.resolve();
    return Promise.resolve().then(function () { return svc.transfer.pullToLocalDevice({}); }).catch(function (e) {
      log('could not move playback to this device: ' + errText(e));
    });
  }

  /**
   * A page that just loaded says "ready" a moment before Spotify lets its device into Connect, and
   * a play command sent in that gap is lost. Waits for the join, but only on a fresh page whose
   * requests the relay sees.
   */
  function joined(ms) {
    var t0 = Date.now();
    var fresh = function () { return relay.on && !dev.joined && Date.now() - bootDone < 20000; };
    if (!fresh()) return Promise.resolve();
    return new Promise(function (resolve) {
      (function look() {
        if (!fresh() || Date.now() - t0 > ms) { resolve(); return; }
        setTimeout(look, 150);
      })();
    });
  }

  /**
   * Waits until the player really plays (state says playing and the audio clock moves).
   * Gives up early when the relay saw Spotify turn the command down: waiting longer changes nothing.
   */
  function started(ms, since, before, pick) {
    var t0 = Date.now(), lastTime = -1, moved = false;
    return new Promise(function (resolve) {
      (function look() {
        var st = safe(function () { return svc.player.getState(); });
        var playing = !!(st && st.item && !st.isPaused);
        var clock = 0;
        allMedia().forEach(function (m) { if (!m.paused) clock = Math.max(clock, m.currentTime || 0); });
        if (lastTime >= 0 && clock > lastTime) moved = true;
        lastTime = clock;
        // The song that played before the command may still be going: that isn't the new one starting.
        var uri = (st && st.item && st.item.uri) || '';
        var changed = !before || uri !== before || (pick && uri === pick);
        var trouble = Math.max(dev.lost >= since ? dev.lost : 0, dev.refused >= since ? dev.refused : 0);
        if (playing && moved && (changed || (!trouble && Date.now() - t0 > ms))) { resolve({ started: true }); return; }
        if (Date.now() - t0 > ms || (trouble && Date.now() - trouble > 2000)) {
          Promise.all([drmProbe(), deviceInfo()]).then(function (r) {
            resolve({
              started: false, playing: playing, buffering: !!(st && st.isBuffering), ad: isAdItem(st && st.item),
              media: allMedia().length, drm: r[0], device: r[1], relay: relayInfo(),
              refused: dev.refused >= since ? dev.refusedStatus : 0, lost: dev.lost >= since
            });
          });
          return;
        }
        setTimeout(look, 300);
      })();
    });
  }

  // ---------- Audio quality ----------
  // No service of the web player is known to set this. Its own Settings page, where the hidden page
  // is parked, has the "Streaming quality" menu on accounts that may choose (Premium); this reads
  // that menu and picks in it, the way the user would. An account whose page has no such menu
  // (free accounts play at one fixed quality) gets an empty list.
  var QUALITY_NAME = /quality|bitrate/i;
  var QUALITY_OPTION = /^(auto(matic)?|low|normal|high|very[ _-]?high|lossless|hi-?fi|\d{2,4}( ?kbps| ?kbit\/s)?)$/i;

  function qualityMenu() {
    var best = null, bestScore = 0;
    Array.prototype.forEach.call(document.querySelectorAll('select'), function (el) {
      var opts = Array.prototype.slice.call(el.options || []);
      if (opts.length < 2 || opts.length > 8) return;
      var label = el.id ? safe(function () { return document.querySelector('label[for="' + el.id.replace(/"/g, '') + '"]'); }) : null;
      var names = [el.id, el.name, el.getAttribute('data-testid'), el.getAttribute('aria-label'), label && label.textContent].join(' ');
      var score = 0;
      if (QUALITY_NAME.test(names)) score += 4;
      if (/stream/i.test(names)) score += 2;
      if (/download|video/i.test(names)) score -= 3;
      var hits = opts.filter(function (o) {
        return QUALITY_OPTION.test(String(o.value).trim()) || QUALITY_OPTION.test(String(o.textContent).trim());
      }).length;
      if (hits >= 2) score += 3;
      if (score > bestScore) { best = el; bestScore = score; }
    });
    return bestScore >= 3 ? best : null;
  }

  /** The Settings page with its menus drawn, or as close as it gets within a few seconds. */
  function settingsPage() {
    safe(function () { if (location.pathname !== '/preferences' && svc.history) svc.history.push('/preferences'); });
    var t0 = Date.now();
    return new Promise(function (resolve) {
      (function look() {
        var menu = qualityMenu();
        // Selects on the page but none for quality: the page is drawn, the account has no choice.
        var drawn = document.querySelectorAll('select').length > 0 && Date.now() - t0 > 1500;
        if (menu || drawn || Date.now() - t0 > 5000) { resolve(menu); return; }
        setTimeout(look, 200);
      })();
    });
  }

  function qualityAnswer(menu) {
    if (!menu) return { available: [], current: '', label: '' };
    var opts = Array.prototype.slice.call(menu.options).filter(function (o) { return !o.disabled; });
    var picked = menu.options[menu.selectedIndex];
    return {
      available: opts.map(function (o) { return { value: String(o.value), label: String(o.textContent || o.value).trim() }; }),
      current: String(menu.value), label: picked ? String(picked.textContent || '').trim() : ''
    };
  }

  var api = {
    status: function () {
      var st = safe(function () { return svc.player.getState(); });
      return Promise.all([drmProbe(), deviceInfo(), readSession()]).then(function (r) {
        return {
          anonymous: anonymous, version: svc.platform.version, build: buildId(), path: location.pathname,
          operations: Object.keys(ops).length, track: (st && st.item && st.item.name) || '',
          paused: st ? !!st.isPaused : null, media: allMedia().length, drm: r[0], device: r[1], relay: relayInfo(),
          eme: drmLog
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

    /**
     * {context: uri of a list or of a song, track: uri of the song to start at inside the list}
     * Answers {started: true, picked: did it start at the song that was asked for}, or
     * {started: false, ...why} (see started()).
     */
    play: function (a) {
      var context = a.context === 'spotify:collection:tracks' ? likedSongsUri() : a.context;
      var pick = a.track && a.track !== context ? a.track : '';
      var picked = true, since = Date.now();
      var now = safe(function () { return svc.player.getState(); });
      var before = now && now.item && !now.isPaused ? (now.item.uri || '') : '';
      var once = function () {
        var extra = picked && pick ? { skipTo: { uri: pick } } : {};
        return Promise.resolve().then(function () { return svc.player.play({ uri: context }, {}, extra); });
      };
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
      // The song inside the list can't be picked (some lists on a free account): play the list.
      var unpicked = function (why) {
        log('play: ' + why + ': playing the list without picking the song');
        picked = false;
        since = Date.now();
        return attempt(3);
      };

      return deadHere().then(function (dead) {
        if (dead) return dead;
        return sendPlay();
      });

      function sendPlay() {
      return adGone(12000).then(function () { return joined(6000); }).then(here).then(function () {
        since = Date.now();
        return attempt(0);
      }).catch(function (e) {
        log('play refused (' + errText(e) + '): taking playback to this device and asking again');
        return pullHere().then(function () { return wait(1200); }).then(function () {
          since = Date.now();
          return attempt(3);
        });
      }).catch(function (e) {
        if (!pick) throw e;
        return unpicked('still refused (' + errText(e) + ')');
      }).then(function () {
        return started(10000, since, before, pick);
      }).then(function (r) {
        if (r.started) return r;
        // The command went out before Spotify knew this device, or the device joined just after: once more.
        if (r.lost || dev.joinedAt >= since) {
          return deadHere().then(function (dead) {
            if (dead) return dead;
            log('play: the first command was lost, sending it again');
            since = Date.now();
            return joined(4000).then(function () { return attempt(3); }).then(function () { return started(8000, since, before, pick); });
          });
        }
        if (r.refused && pick && picked) {
          return unpicked('Spotify refused the song (' + r.refused + ')').then(function () { return started(8000, since, before, pick); });
        }
        return r;
      }).then(function (r) {
        r.picked = picked;
        return r;
      });
      }
    },

    /** {available: [{value, label}], current, label}: what Spotify's own quality menu offers this account. */
    quality: function () { return settingsPage().then(qualityAnswer); },

    /** {value}: picks in Spotify's quality menu. Answers like quality(), with ok: did the page take it. */
    setQuality: function (a) {
      return settingsPage().then(function (menu) {
        if (!menu) return { ok: false, available: [], current: '', label: '' };
        var want = String(a.value);
        if (!Array.prototype.some.call(menu.options, function (o) { return String(o.value) === want; })) {
          var none = qualityAnswer(menu);
          none.ok = false;
          return none;
        }
        // The page is a React app: set the value the way a pick by hand does, then tell it.
        var setter = Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype, 'value');
        if (setter && setter.set) setter.set.call(menu, want); else menu.value = want;
        menu.dispatchEvent(new Event('input', { bubbles: true }));
        menu.dispatchEvent(new Event('change', { bubbles: true }));
        return wait(600).then(function () {
          var now = qualityAnswer(qualityMenu() || menu);
          now.ok = now.current === want;
          log('quality: asked for ' + want + ', the page says ' + now.current);
          return now;
        });
      });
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
    adblock: true,
    api: api,
    /** Answered with a 'call' message: {id, ok, v: JSON text or error text}. Waits for the player to be ready. */
    call: function (id, name, a) {
      var done = function (ok, v) {
        send('call', { id: id, ok: ok, v: ok ? JSON.stringify(v === undefined ? null : v) : errText(v) });
      };
      whenReady.then(function () {
        if (typeof api[name] !== 'function') throw new Error('unknown call ' + name);
        return api[name](a || {});
      }).then(function (v) { done(true, v); }, function (e) { done(false, e); });
    },
    /** Kotlin's answer to 'hello': {adblock, ops: cached operation hashes, ghost: device of the last run, relay}. */
    cfg: function (c) {
      cfg = c || {};
      wv.adblock = cfg.adblock !== false;
      if (cfg.relay === false) relay.on = false;
      cfgWaiters.splice(0).forEach(function (f) { f(); });
      safe(goodbye);
    },
    /** Kotlin's answer to a 'net' message. status 0: the request could not be sent. */
    net: function (doc, id, status, headers, body, b64) {
      if (doc !== DOC) return;
      var finish = pending[id];
      if (!finish) return;
      finish({ status: status, headers: safe(function () { return JSON.parse(headers); }) || {}, body: body, b64: !!b64 });
    },
    /** Answered with a 'session' message: who the page's token says is logged in, asked again now. */
    session: function (n) {
      var answer = function () { send('session', { n: n, anonymous: anonymous }); };
      readSession().then(answer, answer);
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
  // Spotify refuses every play and skip. So an ad is allowed to load, and tick() plays it at 16
  // times the speed with the sound turned all the way down, which ends it in a second or two and
  // lets the next song start.
  //
  // The sound is turned down, never muted and never set to zero: Chromium pauses media that plays
  // muted or at volume 0 in a page it doesn't show, and the song after the ad would stay paused.
  var QUIET = 0.001;

  function isAdItem(it) {
    return !!it && (it.type === 'ad' || /^spotify:ad:/.test(it.uri || '') || it.provider === 'ad' || !!it.advertiser ||
      !!(it.metadata && (it.metadata.is_advertisement === true || it.metadata.is_advertisement === 'true' || it.metadata.ad_id)));
  }

  var adActive = false, rushed = false;

  function hush(m) {
    if (typeof m.__wvVolume !== 'number') m.__wvVolume = m.volume;
    if (m.volume > QUIET) safe(function () { m.volume = QUIET; });
    if (m.playbackRate !== 16) safe(function () { m.playbackRate = 16; });
    if (!m.__wvGuard) {
      // The page sets its own volume again when the next item loads: turn it back down at once.
      m.__wvGuard = function () {
        if (adActive && wv.adblock && m.volume > QUIET) safe(function () { m.volume = QUIET; });
      };
      m.addEventListener('volumechange', m.__wvGuard);
    }
  }

  function unhush(m) {
    if (m.__wvGuard) {
      m.removeEventListener('volumechange', m.__wvGuard);
      m.__wvGuard = null;
    }
    if (typeof m.__wvVolume === 'number') {
      var v = m.__wvVolume;
      m.__wvVolume = null;
      safe(function () { m.volume = v; });
    }
    safe(function () { if (m.playbackRate !== 1) m.playbackRate = 1; });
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

  var lastState = '';
  function tick() {
    if (!svc) return;
    var st = safe(function () { return svc.player.getState(); }) || {};
    var it = st.item || {};
    var ad = isAdItem(it);

    if (ad && wv.adblock) {
      if (!adActive) {
        adActive = true;
        log('audio ad: playing it silently at 16x');
        send('ad');
      }
      allMedia().forEach(hush);
      rushed = true;
    } else {
      adActive = false;
      if (rushed) {
        allMedia().forEach(unhush);
        rushed = false;
      }
    }

    var durMs = st.duration || (it.duration && it.duration.milliseconds) || 0;
    var posMs = st.positionAsOfTimestamp || 0;
    if (!st.isPaused && st.timestamp) posMs += (Date.now() - st.timestamp) * (st.speed || 1);
    posMs = Math.max(0, durMs ? Math.min(posMs, durMs) : posMs);
    var id = /^spotify:track:([A-Za-z0-9]+)/.exec(it.uri || '');
    checkLiked(it.uri || '');
    var now = {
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
    };
    var s = JSON.stringify(now);
    if (s !== lastState) { lastState = s; send('state', { s: now }); }
  }

  // ---------- Start ----------
  function pageInfo() {
    var main = document.getElementById('main');
    var react = !!main && Object.keys(main).some(function (k) { return k.indexOf('__react') === 0; });
    return {
      url: location.href.split('?')[0], title: document.title, ready: document.readyState,
      text: ((document.body && document.body.innerText) || '').replace(/\s+/g, ' ').trim().slice(0, 200),
      why: bootWhy,
      // What kind of page this is, for a report: Spotify's player, a page saying "not supported", or an empty shell.
      dom: 'html class "' + String(document.documentElement.className || '').slice(0, 60) + '", #main ' +
        (main ? 'with ' + main.childElementCount + ' children, React ' + (react ? 'attached' : 'not attached') : 'missing') +
        ', ' + document.querySelectorAll('script[src]').length + ' script files, ' + document.querySelectorAll('*').length + ' elements'
    };
  }

  /** Kotlin's settings (see __wv.cfg). They arrive right after 'hello'; don't wait for them forever. */
  function whenConfigured(ms) {
    if (cfg) return Promise.resolve();
    return new Promise(function (resolve) {
      cfgWaiters.push(resolve);
      setTimeout(resolve, ms);
    });
  }

  send('hello', { doc: DOC });
  safe(function () {
    var names = list(window.__wvFill);
    if (!names.length) return;
    log('this WebView lacks ' + names.length + ' functions newer browsers have; filled in:');
    for (var i = 0, line = ''; i <= names.length; i++) {
      if (i === names.length || (line + names[i]).length > 280) { log('  ' + line); line = ''; }
      if (i < names.length) line += (line ? ', ' : '') + names[i];
    }
  });

  var bootStart = Date.now(), bootNoted = false;
  function boot() {
    svc = safe(resolveServices) || null;
    if (!svc) {
      // An old TV needed 33 s for this (Sony, 2015). A minute and a half before giving up.
      if (Date.now() - bootStart > 90000) {
        send('boot', { ok: false, info: pageInfo() });
        return;
      }
      if (!bootNoted && Date.now() - bootStart > 45000) {
        // Half way to giving up: what the page looks like, in case nothing else gets said.
        bootNoted = true;
        var info = pageInfo();
        log('player: not there after 45 s (' + info.why + '): ' + info.dom + (info.text ? '; the page says: ' + info.text.slice(0, 120) : '; the page shows no text'));
      }
      setTimeout(boot, 250);
      return;
    }
    safe(function () { svc.player.getEvents().addListener('update', function () { safe(tick); }); });
    setInterval(function () { safe(tick); }, 500);

    // For the next look at this: what the player itself offers for quality and loading ahead.
    safe(function () {
      var found = [], WANTED = /preload|prefetch|quality|bitrate/i;
      [['PlayerAPI', svc.player], ['PlayerSDK', svc.sdk]].forEach(function (p) {
        var seen = {};
        for (var o = p[1], d = 0; o && o !== Object.prototype && d < 5; o = Object.getPrototypeOf(o), d++) {
          Object.getOwnPropertyNames(o).forEach(function (k) {
            if (!seen[k] && WANTED.test(k)) { seen[k] = true; found.push(p[0] + '.' + k); }
          });
        }
      });
      svc.platform.getRegistry()._map.forEach(function (v, k) {
        if (k && k.description && /quality|setting|preference|preload|prefetch/i.test(k.description)) found.push('service ' + k.description);
      });
      log('player: quality and load-ahead hooks: ' + (found.slice(0, 30).join(', ') || 'none'));
    });

    Object.keys(SEED).forEach(function (k) { ops[k] = SEED[k]; });
    var fresh = false;

    whenConfigured(2000).then(function () {
      // Operation hashes: the cache Kotlin kept for this Spotify build, or read them again.
      var cache = (cfg && cfg.ops) || {};
      if (cache.ops) Object.keys(cache.ops).forEach(function (k) { ops[k] = cache.ops[k]; });
      fresh = !!cache.build && cache.build === buildId();
      return readSession();
    }).then(function () {
      // An idle route: the page stops loading and animating its own home screen behind our UI.
      if (anonymous === false) safe(function () { if (location.pathname !== '/preferences') svc.history.replace('/preferences'); });
      bootDone = Date.now();
      send('boot', {
        ok: true,
        info: { anonymous: anonymous, version: svc.platform.version, build: buildId(), cached: fresh, relay: relayInfo() }
      });
      readyResolve();
      safe(tick);
      if (!fresh) light();
    });
  }
  boot();
})();
