// Runs app/src/main/assets/wavelet.js in headless Chromium inside a made-up open.spotify.com page
// and plays the part of the Kotlin side (PlayerEngine + Relay). Nothing here talks to Spotify: every
// request is answered by this file. It checks the script's own logic, not what Spotify really does.
//
//   cd tests/page-script && npm install && npx playwright install chromium && node test_page.js
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');

const SRC = process.env.WAVELET_JS || path.join(__dirname, '..', '..', 'app', 'src', 'main', 'assets', 'wavelet.js');
const KEY = 'k'.repeat(32);
const SP = 'https://gue1-spclient.spotify.com';

const PAGE = `<!doctype html><html><head><title>Fake Spotify</title></head><body><div id="main"><div></div></div>
<script>
(function () {
  // A short silent WAV, long enough to "play" for the test.
  function wav(seconds) {
    var rate = 8000, n = rate * seconds, buf = new ArrayBuffer(44 + n), v = new DataView(buf);
    function s(o, t) { for (var i = 0; i < t.length; i++) v.setUint8(o + i, t.charCodeAt(i)); }
    s(0, 'RIFF'); v.setUint32(4, 36 + n, true); s(8, 'WAVEfmt '); v.setUint32(16, 16, true); v.setUint16(20, 1, true);
    v.setUint16(22, 1, true); v.setUint32(24, rate, true); v.setUint32(28, rate, true); v.setUint16(32, 1, true);
    v.setUint16(34, 8, true); s(36, 'data'); v.setUint32(40, n, true);
    for (var i = 0; i < n; i++) v.setUint8(44 + i, 128);
    return URL.createObjectURL(new Blob([buf], { type: 'audio/wav' }));
  }
  var fake = window.__fake = {
    plays: [], state: { item: null, isPaused: true, duration: 0, positionAsOfTimestamp: 0, shuffle: false, repeat: 0 },
    listeners: [], anonymous: false, devices: [{ isLocal: true, isDisabled: false, name: 'Web Player' }],
    playMode: 'ok', audio: null, pulled: 0, likes: [],
    startAudio: function () {
      var a = fake.audio = new Audio(wav(120));
      a.loop = true;
      return a.play();
    },
    emit: function () { fake.listeners.forEach(function (f) { f(); }); }
  };
  var player = {
    getState: function () { return fake.state; },
    getEvents: function () { return { addListener: function (n, f) { fake.listeners.push(f); } }; },
    canPlayEncryptedContent: function () { return Promise.resolve(true); },
    play: function (ctx, x, extra) {
      fake.plays.push({ uri: ctx.uri, skipTo: extra && extra.skipTo ? extra.skipTo.uri : null, at: Date.now() });
      var mode = typeof fake.playMode === 'function' ? fake.playMode(fake.plays.length) : fake.playMode;
      if (mode === 'throw-nodevice') return Promise.reject(new Error('No such device'));
      if (mode === 'throw-other') return Promise.reject(new Error('Something else went wrong'));
      // A real play sends a command to Spotify, and the sound follows.
      return fetch('${SP}/connect-state/v1/player/command/from/aaaa/to/bbbb', {
        method: 'POST', headers: { authorization: 'Bearer tok', 'content-type': 'application/json' },
        body: JSON.stringify({ command: { endpoint: 'play' } })
      }).then(function (r) {
        fake.lastCommandStatus = r.status;
        if (r.status >= 200 && r.status < 300 && mode !== 'silent') {
          fake.state = { item: { uri: (extra && extra.skipTo && extra.skipTo.uri) || 'spotify:track:first', name: 'Song', artists: [{ name: 'Band' }],
            duration: { milliseconds: 200000 }, images: [{ url: 'https://i.scdn.co/image/x', width: 300 }] },
            isPaused: false, duration: 200000, positionAsOfTimestamp: 0, timestamp: Date.now(), speed: 1 };
          return fake.startAudio().then(function () { fake.emit(); });
        }
      });
    },
    pause: function () { fake.state.isPaused = true; if (fake.audio) fake.audio.pause(); },
    resume: function () { fake.state.isPaused = false; if (fake.audio) fake.audio.play(); },
    skipToNext: function () {}, skipToPrevious: function () {},
    setShuffle: function (v) { fake.state.shuffle = v; }, setRepeat: function (v) { fake.state.repeat = v; },
    seekTo: function (ms) { fake.seek = ms; return Promise.resolve(); }
  };
  var services = {
    PlayerAPI: player,
    LibraryAPI: { contains: function () { return Promise.resolve([true]); },
      add: function (a) { fake.likes.push(['add', a.uris[0]]); return Promise.resolve(); },
      remove: function (a) { fake.likes.push(['remove', a.uris[0]]); return Promise.resolve(); } },
    TokenProvider: { getToken: function () { return Promise.resolve({ isAnonymous: fake.anonymous, accessToken: 'secret' }); } },
    ConnectDevicesAPI: { getDevices: function () { return Promise.resolve(fake.devices); } },
    ConnectTransferAPI: { pullToLocalDevice: function () { fake.pulled++; return Promise.resolve(); } }
  };
  var map = new Map();
  Object.keys(services).forEach(function (k) { map.set(Symbol(k), true); });
  var registry = { _map: map, resolve: function (k) { return services[k.description]; } };
  var platform = {
    version: '1.2.99.1', getRegistry: function () { return registry; },
    getGraphQLLoader: function () {
      return function (def, vars) {
        fake.lastQuery = { def: def, vars: vars };
        if (def.name === 'libraryV3') return Promise.resolve({ data: { me: { libraryV3: { items: [
          { item: { data: { uri: 'spotify:playlist:p1', name: 'Mix', ownerV2: { data: { name: 'Me' } }, images: { items: [{ sources: [{ url: 'https://i.scdn.co/image/p1', width: 300 }] }] } } } },
          { item: { data: { uri: 'spotify:album:a1', name: 'Album', type: 'ALBUM', artists: { items: [{ profile: { name: 'Band' } }] }, coverArt: { sources: [{ url: 'https://i.scdn.co/image/a1', width: 300 }] } } } }
        ] } } } });
        return Promise.resolve({ data: null, errors: [{ message: 'Fallback query ' + def.name + ' is not available' }] });
      };
    },
    getHistory: function () { return { replace: function (p) { fake.route = p; }, push: function (p) { fake.route = p; } }; }
  };
  // The React tree: a container whose fiber hands the platform down as a context value.
  setTimeout(function () {
    document.getElementById('main')['__reactContainer$test'] = { memoizedProps: null, child: { memoizedProps: { value: platform }, child: null, sibling: null }, sibling: null };
  }, 600);
})();
</script></body></html>`;

let failures = 0;
function check(name, ok, extra) {
  if (!ok) failures++;
  console.log((ok ? '  ok   ' : '  FAIL ') + name + (ok || extra === undefined ? '' : '  -> ' + JSON.stringify(extra)));
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

(async () => {
  const browser = await chromium.launch({ args: ['--autoplay-policy=no-user-gesture-required'] });
  const ctx = await browser.newContext();
  const direct = [];
  await ctx.route('**/*', (route) => {
    const req = route.request();
    const url = req.url();
    if (url === 'https://open.spotify.com/' || url.startsWith('https://open.spotify.com/?')) {
      return route.fulfill({ status: 200, contentType: 'text/html', body: PAGE });
    }
    if (/spotify\.com\//.test(url)) {
      direct.push({ url, method: req.method(), body: req.postData() });
      return route.fulfill({ status: 200, contentType: 'application/json', headers: { 'access-control-allow-origin': '*' }, body: '{"via":"webview"}' });
    }
    return route.abort();
  });
  const page = await ctx.newPage();
  const msgs = [];
  let responder = null; // (net message) -> {status, headers, body, b64} | null (no answer) | undefined (default 200)
  const waiters = [];
  const answer = (m, r) => page.evaluate(([doc, id, a]) => window.__wv && window.__wv.net(doc, id, a.status, JSON.stringify(a.headers || {}), a.body || '', !!a.b64), [m.doc, m.id, r]).catch(() => {});
  await page.exposeFunction('__nodePost', (text) => {
    const m = JSON.parse(text);
    msgs.push(m);
    if (m.t === 'hello') {
      page.evaluate(() => window.__wv.cfg({ adblock: true, ops: null, relay: true,
        ghost: { id: 'ghostghostghostghost1234', url: 'https://gue1-spclient.spotify.com/track-playback/v1/devices', seq: 5 } })).catch(() => {});
    }
    if (m.t === 'net') {
      let r = responder ? responder(m) : undefined;
      if (r === undefined) r = { status: 200, headers: { 'content-type': 'application/json' }, body: '{}' };
      if (r) setTimeout(() => answer(m, r), 20);
    }
    for (let i = waiters.length - 1; i >= 0; i--) if (waiters[i].test(m)) { waiters[i].done(m); waiters.splice(i, 1); }
  });
  const next = (test, ms = 15000) => new Promise((resolve, reject) => {
    const found = msgs.find(test);
    if (found && !found.__used) { found.__used = true; return resolve(found); }
    const t = setTimeout(() => reject(new Error('timeout waiting for message')), ms);
    waiters.push({ test: (m) => !m.__used && test(m), done: (m) => { m.__used = true; clearTimeout(t); resolve(m); } });
  });
  page.on('pageerror', (e) => { failures++; console.log('  PAGE ERROR', e.message); });

  const source = fs.readFileSync(SRC, 'utf8');
  console.log('syntax');
  try {
    require('acorn').parse(source, { ecmaVersion: 2015, sourceType: 'script' });
    check('the script is ES2015', true);
  } catch (e) {
    check('the script is ES2015', false, e.message);
  }
  check('the key placeholder is there once', source.split('__WAVELET_KEY__').length === 2);
  const script = source.replace('__WAVELET_KEY__', KEY);
  await page.addInitScript(() => { window.WaveletBridge = { postMessage: (t) => window.__nodePost(t) }; });
  await page.addInitScript(script);
  await page.goto('https://open.spotify.com/');

  console.log('boot');
  const hello = await next((m) => m.t === 'hello');
  check('hello carries the key and a document name', hello.k === KEY && typeof hello.doc === 'string' && hello.doc.length > 6, hello);
  const boot = await next((m) => m.t === 'boot');
  check('boot ok, logged in, relay on', boot.ok === true && boot.info.anonymous === false && boot.info.relay.mode === 'on' && boot.info.version === '1.2.99.1', boot);
  check('page parked on an idle route', await page.evaluate(() => window.__fake.route) === '/preferences');
  check('spoof: platform, touch, hidden', await page.evaluate(() => navigator.platform === 'Linux x86_64' && navigator.maxTouchPoints === 0 && document.hidden === false && document.visibilityState === 'visible'));
  check('every message carries the key', msgs.every((m) => m.k === KEY));

  console.log('relay: registration, join, ghost sign-off');
  let seen = [];
  responder = (m) => {
    seen.push(m);
    if (/track-playback\/v1\/devices$/.test(m.url) && m.method === 'POST') return { status: 200, headers: { 'content-type': 'application/json', 'x-test': 'yes' }, body: '{"initial_seq_num":7}' };
    if (m.method === 'DELETE') return { status: 204, headers: {}, body: '' };
    return undefined;
  };
  const reg = await page.evaluate(async (SP) => {
    const r = await fetch(SP + '/track-playback/v1/devices', { method: 'POST',
      headers: { Authorization: 'Bearer tok', 'Content-Type': 'application/json', 'client-token': 'ct' },
      body: JSON.stringify({ device: { device_id: 'abcdefabcdefabcdefabcdefabcdefabcdefabcd', name: 'Web Player (Chrome)' } }) });
    const copy = r.clone();
    return { status: r.status, ok: r.ok, json: await r.json(), header: r.headers.get('x-test'), type: r.headers.get('content-type'), isResponse: r instanceof Response,
      url: r.url, copyText: await copy.text() };
  }, SP);
  check('page got the relayed answer as a Response', reg.status === 200 && reg.ok && reg.json.initial_seq_num === 7 && reg.header === 'yes' && reg.isResponse, reg);
  check('the Response has its address and can be cloned', reg.url === SP + '/track-playback/v1/devices' && /initial_seq_num/.test(reg.copyText), reg);
  const regNet = seen.find((m) => m.method === 'POST');
  check('net message has method, url, lower-case headers, body', regNet && regNet.url === SP + '/track-playback/v1/devices' && regNet.headers.authorization === 'Bearer tok' &&
    regNet.headers['client-token'] === 'ct' && regNet.headers['content-type'] === 'application/json' && /Web Player/.test(regNet.body) && regNet.doc === hello.doc, regNet);
  const devMsg = await next((m) => m.t === 'dev' && m.registered);
  check('dev message: registered with id, url and seq', devMsg.id === 'abcdefabcdefabcdefabcdefabcdefabcdefabcd' && devMsg.url === SP + '/track-playback/v1/devices' && devMsg.seq === 7 && devMsg.joined === false, devMsg);
  await sleep(300);
  const bye = seen.find((m) => m.method === 'DELETE');
  check('ghost device of the last run is signed off', bye && bye.url === SP + '/track-playback/v1/devices/ghostghostghostghost1234' && bye.headers.authorization === 'Bearer tok' &&
    JSON.parse(bye.body).debug_source === 'deregister' && JSON.parse(bye.body).seq_num === 5, bye);
  check('direct requests so far: none', direct.length === 0, direct);

  const join = await page.evaluate(async (SP) => {
    const r = await fetch(new Request(SP + '/connect-state/v1/devices/hobs_abcdef', { method: 'PUT', headers: { authorization: 'Bearer tok' }, body: '{"seq_num":9,"member_type":"CONNECT_STATE"}' }));
    return { status: r.status, text: await r.text() };
  }, SP);
  const joinNet = seen.find((m) => m.method === 'PUT');
  check('Request object: body and headers are read', join.status === 200 && joinNet && /member_type/.test(joinNet.body) && joinNet.headers.authorization === 'Bearer tok', joinNet);
  const joined = await next((m) => m.t === 'dev' && m.joined);
  check('dev message: joined, seq follows the requests', joined.joined === true && joined.seq === 9, joined);

  console.log('relay: what is and is not relayed');
  seen = [];
  const others = await page.evaluate(async (SP) => {
    const out = {};
    out.gql = await (await fetch('https://api-partner.spotify.com/pathfinder/v1/query?x=1')).json();
    out.bytes = await (await fetch(SP + '/connect-state/v1/devices/hobs_x', { method: 'PUT', body: new Uint8Array([1, 2, 3]) })).json();
    out.melodyAfter = await (await fetch(SP + '/melody/v1/msg/batch', { method: 'POST', body: '{"messages":[]}' })).json();
    out.get = await (await fetch(SP + '/connect-state/v1/devices/hobs_abcdef')).text();
    return out;
  }, SP);
  check('GraphQL goes through the WebView', others.gql.via === 'webview', others);
  check('a bytes body goes through the WebView', others.bytes.via === 'webview', others);
  check('play reports are relayed once the device is registered', others.melodyAfter.via === undefined && seen.some((m) => /melody\/v1\/msg/.test(m.url)), others);
  check('GET is relayed with no body', seen.some((m) => m.method === 'GET' && m.body === null), seen.map((m) => [m.method, m.body]));

  console.log('relay: odd answers');
  responder = (m) => {
    if (/empty$/.test(m.url)) return { status: 204, headers: {}, body: '' };
    if (/binary$/.test(m.url)) return { status: 200, headers: { 'content-type': 'application/octet-stream' }, body: Buffer.from([0, 255, 16, 32]).toString('base64'), b64: true };
    if (/unauth$/.test(m.url)) return { status: 401, headers: {}, body: '' };
    if (/odd$/.test(m.url)) return { status: 999, headers: { 'bad header name': 'x' }, body: 'x' };
    if (/slow$/.test(m.url)) return null;
    return undefined;
  };
  const odd = await page.evaluate(async (SP) => {
    const out = {};
    const e = await fetch(SP + '/connect-state/v1/empty', { method: 'POST', body: '{}' });
    out.empty = [e.status, await e.text()];
    const b = await fetch(SP + '/connect-state/v1/binary');
    out.binary = Array.from(new Uint8Array(await b.arrayBuffer()));
    const o = await fetch(SP + '/connect-state/v1/odd');
    out.odd = o.status;
    const c = new AbortController();
    const p = fetch(SP + '/connect-state/v1/slow', { signal: c.signal }).then(() => 'resolved', (err) => err.name);
    setTimeout(() => c.abort(), 50);
    out.abort = await p;
    const c2 = new AbortController();
    c2.abort();
    out.aborted = await fetch(SP + '/connect-state/v1/slow', { signal: c2.signal }).then(() => 'resolved', (err) => err.name);
    return out;
  }, SP);
  check('204 becomes an empty Response', odd.empty[0] === 204 && odd.empty[1] === '', odd.empty);
  check('base64 answers become bytes', JSON.stringify(odd.binary) === '[0,255,16,32]', odd.binary);
  check('an impossible status or header does not throw', odd.odd === 502, odd.odd);
  check('abort while waiting rejects with AbortError', odd.abort === 'AbortError' && odd.aborted === 'AbortError', odd);

  for (let i = 0; i < 3; i++) await page.evaluate((SP) => fetch(SP + '/connect-state/v1/unauth').then((r) => r.status), SP);
  const stale = await next((m) => m.t === 'stale', 3000).catch(() => null);
  check('three 401s in a row ask for a reload', !!stale);

  console.log('calls');
  responder = null;
  const call = async (name, args, ms) => {
    const id = 1000 + Math.floor(Math.random() * 1e6);
    await page.evaluate(([id, name, args]) => window.__wv.call(id, name, args), [id, name, args || {}]);
    const m = await next((x) => x.t === 'call' && x.id === id, ms || 40000);
    return m.ok ? JSON.parse(m.v) : { __error: m.v };
  };
  const st = await call('status');
  check('status: logged in, device, relay info', st.anonymous === false && st.device.local === true && st.relay.registered === true && st.relay.joined === true && st.drm.ok === true, st);
  const lib = await call('library');
  check('library: items in the simple shape', lib.playlists.length === 1 && lib.playlists[0].title === 'Mix' && lib.playlists[0].subtitle === 'Playlist · Me' &&
    lib.albums[0].subtitle === 'Album · Band' && lib.albums[0].image === 'https://i.scdn.co/image/a1', lib);
  const bad = await call('nothing');
  check('an unknown call is answered with an error', /unknown call/.test(bad.__error || ''), bad);
  await page.evaluate(() => window.__wv.session(42));
  const ses = await next((m) => m.t === 'session' && m.n === 42);
  check('session answer', ses.anonymous === false, ses);

  console.log('play: the normal way');
  seen = [];
  responder = (m) => { seen.push(m); return undefined; };
  let t0 = Date.now();
  let r = await call('play', { context: 'spotify:playlist:p1', track: 'spotify:track:t9' });
  check('play starts and reports the picked song', r.started === true && r.picked === true, r);
  check('one command, relayed, with skipTo', seen.filter((m) => /player\/command/.test(m.url)).length === 1 &&
    (await page.evaluate(() => window.__fake.plays.slice(-1)[0].skipTo)) === 'spotify:track:t9');
  console.log('     took ' + (Date.now() - t0) + ' ms');
  const state = await next((m) => m.t === 'state' && m.s.playing);
  check('state message while playing', state.s.title === 'Song' && state.s.artist === 'Band' && state.s.trackId === 't9' && state.s.dur === 200 && state.s.art === 'https://i.scdn.co/image/x' && state.s.ad === false, state.s);

  console.log('ads');
  const before = await page.evaluate(() => { window.__fake.audio.volume = 0.8; return window.__fake.audio.volume; });
  await page.evaluate(() => { window.__fake.state.item = { uri: 'spotify:ad:xyz', type: 'ad', name: 'Ad' }; window.__fake.emit(); });
  await next((m) => m.t === 'ad');
  await sleep(700);
  const during = await page.evaluate(() => { const a = window.__fake.audio; return { volume: a.volume, rate: a.playbackRate, muted: a.muted, paused: a.paused }; });
  check('an ad is turned down (not muted) and rushed', during.volume <= 0.001 && during.volume > 0 && during.rate === 16 && during.muted === false && during.paused === false, during);
  const guard = await page.evaluate(async () => { const a = window.__fake.audio; a.volume = 1; await new Promise((r) => setTimeout(r, 100)); return a.volume; });
  check('the page turning the volume back up during an ad is undone', guard <= 0.001, guard);
  await page.evaluate(() => { window.__fake.state.item = { uri: 'spotify:track:t10', name: 'Next', artists: [] }; window.__fake.emit(); });
  await sleep(700);
  const after = await page.evaluate(() => { const a = window.__fake.audio; return { volume: a.volume, rate: a.playbackRate }; });
  check('after the ad the volume and speed are back', Math.abs(after.volume - before) < 0.01 && after.rate === 1, after);
  const off = await page.evaluate(async () => {
    window.__wv.adblock = false;
    window.__fake.state.item = { uri: 'spotify:ad:two', type: 'ad', name: 'Ad' }; window.__fake.emit();
    await new Promise((r) => setTimeout(r, 700));
    const a = window.__fake.audio; const out = { volume: a.volume, rate: a.playbackRate };
    window.__wv.adblock = true;
    window.__fake.state.item = { uri: 'spotify:track:t10', name: 'Next', artists: [] }; window.__fake.emit();
    await new Promise((r) => setTimeout(r, 700));
    return out;
  });
  check('with the ad blocker off, ads play normally', off.volume > 0.5 && off.rate === 1, off);

  console.log('play: a command sent before Spotify knows the device');
  await page.evaluate(() => { window.__fake.audio.pause(); window.__fake.audio = null; window.__fake.state = { item: null, isPaused: true }; });
  let n = 0;
  seen = [];
  responder = (m) => {
    if (!/player\/command/.test(m.url)) return undefined;
    seen.push(m);
    return ++n === 1 ? { status: 404, headers: { 'content-type': 'application/json' }, body: '{"error_type":"DEVICE_NOT_FOUND","message":"device not found"}' } : undefined;
  };
  t0 = Date.now();
  r = await call('play', { context: 'spotify:album:a1' }, 60000);
  check('the lost command is sent again and it plays', r.started === true && seen.length === 2, { r, commands: seen.length });
  console.log('     took ' + (Date.now() - t0) + ' ms');

  console.log('play: Spotify refuses the picked song (403)');
  await page.evaluate(() => { window.__fake.audio.pause(); window.__fake.audio = null; window.__fake.state = { item: null, isPaused: true }; window.__fake.plays = []; });
  seen = [];
  responder = (m) => {
    if (!/player\/command/.test(m.url)) return undefined;
    seen.push(m);
    return seen.length === 1 ? { status: 403, headers: {}, body: '{"error":"restricted"}' } : undefined;
  };
  t0 = Date.now();
  r = await call('play', { context: 'spotify:playlist:p1', track: 'spotify:track:t3' }, 60000);
  const plays = await page.evaluate(() => window.__fake.plays);
  check('falls back to the list without the song, and says so', r.started === true && r.picked === false && plays.length === 2 && plays[0].skipTo === 'spotify:track:t3' && plays[1].skipTo === null, { r, plays });
  console.log('     took ' + (Date.now() - t0) + ' ms');

  console.log('play: another song keeps playing while the new one is refused');
  await page.evaluate(() => { window.__fake.plays = []; });
  seen = [];
  responder = (m) => {
    if (!/player\/command/.test(m.url)) return undefined;
    seen.push(m);
    return { status: 403, headers: {}, body: '{"error":"restricted"}' };
  };
  r = await call('play', { context: 'spotify:album:a9' }, 60000);
  check('the old song is not taken for the new one', r.started === false && r.refused === 403, { r, commands: seen.length });
  responder = null;

  console.log('play: the page says "No such device" at first');
  await page.evaluate(() => { window.__fake.audio.pause(); window.__fake.audio = null; window.__fake.state = { item: null, isPaused: true }; window.__fake.plays = [];
    window.__fake.playMode = function (k) { return k <= 2 ? 'throw-nodevice' : 'ok'; }; });
  responder = null;
  r = await call('play', { context: 'spotify:playlist:p1' }, 60000);
  check('retried until the device is there', r.started === true && (await page.evaluate(() => window.__fake.plays.length)) === 3, r);

  console.log('play: accepted but silent');
  await page.evaluate(() => { window.__fake.audio.pause(); window.__fake.audio = null; window.__fake.state = { item: null, isPaused: true }; window.__fake.plays = []; window.__fake.playMode = 'silent'; });
  r = await call('play', { context: 'spotify:playlist:p1' }, 60000);
  check('says it did not start, with the reasons', r.started === false && r.picked === true && r.relay.mode === 'on' && r.refused === 0 && r.lost === false && r.device.local === true && r.drm.ok === true, r);

  console.log('play: active on another device');
  await page.evaluate(() => { window.__fake.playMode = 'ok'; window.__fake.plays = []; window.__fake.pulled = 0;
    window.__fake.devices = [{ isLocal: true, isDisabled: false }, { isLocal: false, isActive: true, name: 'Living room' }]; });
  r = await call('play', { context: 'spotify:playlist:p1' }, 60000);
  check('playback is pulled here first', r.started === true && (await page.evaluate(() => window.__fake.pulled)) === 1, r);
  await page.evaluate(() => { window.__fake.devices = [{ isLocal: true, isDisabled: false }]; });

  console.log('relay: payment required (402) is asked once through the page');
  await page.evaluate(() => { window.__fake.audio.pause(); window.__fake.audio = null; window.__fake.state = { item: null, isPaused: true }; window.__fake.plays = []; });
  direct.length = 0;
  responder = (m) => (/player\/command/.test(m.url) ? { status: 402, headers: {}, body: '{}' } : undefined);
  r = await call('play', { context: 'spotify:playlist:p1' }, 60000);
  const st2 = await call('status');
  check('the page\'s own request is used and kept because sound followed', r.started === true && direct.some((d) => /player\/command/.test(d.url) && d.method === 'POST' && /endpoint/.test(d.body || '')) && st2.relay.mode === 'page', { r, relay: st2.relay, direct });

  console.log('controls');
  const ctl = await page.evaluate(async () => {
    const f = window.__fake, out = {};
    window.__wv.pause(); out.paused = f.state.isPaused;
    window.__wv.toggle(); out.resumed = !f.state.isPaused;
    window.__wv.shuffle(); out.shuffle = f.state.shuffle;
    window.__wv.repeat(); out.repeat = f.state.repeat;
    return out;
  });
  check('pause, toggle, shuffle, repeat reach the player', ctl.paused && ctl.resumed && ctl.shuffle === true && ctl.repeat === 1, ctl);
  await call('seek', { ms: 4200 });
  await call('like', { uri: 'spotify:track:t10', on: true });
  check('seek and like reach the player', (await page.evaluate(() => window.__fake.seek)) === 4200 && JSON.stringify(await page.evaluate(() => window.__fake.likes)) === '[["add","spotify:track:t10"]]');

  console.log('audio quality');
  let q = await call('quality', {}, 20000);
  check('a page without a quality menu offers nothing', Array.isArray(q.available) && q.available.length === 0, q);
  await page.evaluate(() => {
    const add = (id, options, value) => {
      const el = document.createElement('select');
      el.id = id;
      options.forEach(([v, t]) => { const o = document.createElement('option'); o.value = v; o.textContent = t; el.appendChild(o); });
      el.value = value;
      document.body.appendChild(el);
      return el;
    };
    add('desktop.settings.selectLanguage', [['en', 'English'], ['de', 'Deutsch'], ['fa', 'Persian']], 'en');
    const menu = add('desktop.settings.streamingQuality', [['AUTO', 'Automatic'], ['LOW', 'Low'], ['NORMAL', 'Normal'], ['HIGH', 'High'], ['VERY_HIGH', 'Very high']], 'AUTO');
    window.__picked = [];
    menu.addEventListener('change', (e) => window.__picked.push(e.target.value));
  });
  q = await call('quality', {}, 20000);
  check('reads Spotify\'s quality menu, not the language menu', q.available.length === 5 && q.current === 'AUTO' && q.label === 'Automatic' && q.available[4].label === 'Very high', q);
  q = await call('setQuality', { value: 'VERY_HIGH' }, 20000);
  check('picks in the menu and tells the page', q.ok === true && q.current === 'VERY_HIGH' && JSON.stringify(await page.evaluate(() => window.__picked)) === '["VERY_HIGH"]', q);
  q = await call('setQuality', { value: 'ULTRA' }, 20000);
  check('a choice the menu doesn\'t have is not made', q.ok === false && q.current === 'VERY_HIGH', q);

  console.log('relay: when the app\'s sender is down');
  await page.evaluate(() => { window.__fake.audio.pause(); });
  responder = () => ({ status: 0, headers: {}, body: '' });
  direct.length = 0;
  const down = await page.evaluate(async (SP) => {
    const out = [];
    for (let i = 0; i < 4; i++) {
      out.push(await fetch(SP + '/connect-state/v1/devices/hobs_abcdef', { method: 'PUT', body: '{}' }).then((r) => r.json().then((j) => j.via || 'relayed'), (e) => e.name + ': ' + e.message));
    }
    return out;
  }, SP);
  // The relay never hands Connect requests back to the WebView: that would bring back the silent "ok".
  check('failures look like network errors, and the relay stays on', down.every((d) => d === 'TypeError: Failed to fetch') && !direct.some((d) => /hobs_abcdef/.test(d.url)), { down, direct });

  console.log('a second page: anonymous, no relay configured in time');
  const page2 = await ctx.newPage();
  const msgs2 = [];
  await page2.exposeFunction('__nodePost', (text) => { msgs2.push(JSON.parse(text)); });
  await page2.addInitScript(() => { window.WaveletBridge = { postMessage: (t) => window.__nodePost(t) }; });
  // A phone with hardware Widevine whose hardware level can't be opened in the WebView (seen on a
  // Xiaomi with Android 14): access is granted, then making the keys fails.
  await page2.addInitScript(() => {
    if (!window.MediaKeySystemAccess) return;
    window.__drmAsks = [];
    Navigator.prototype.requestMediaKeySystemAccess = function (ks, cfgs) {
      const r = (cfgs[0].audioCapabilities[0] || {}).robustness || '';
      window.__drmAsks.push(r);
      const a = Object.create(MediaKeySystemAccess.prototype);
      Object.defineProperty(a, 'getConfiguration', { value: () => cfgs[0] });
      Object.defineProperty(a, '__fakeHw', { value: /^HW_/.test(r) });
      return Promise.resolve(a);
    };
    MediaKeySystemAccess.prototype.createMediaKeys = function () {
      return this.__fakeHw || window.__noKeys ? Promise.reject(new DOMException('MediaCrypto not available.', 'NotSupportedError')) : Promise.resolve({ fake: 'keys' });
    };
  });
  await page2.addInitScript(script);
  await page2.goto('https://open.spotify.com/');
  await page2.evaluate(() => { window.__fake.anonymous = true; });
  for (let i = 0; i < 60 && !msgs2.some((m) => m.t === 'boot'); i++) await sleep(100);
  const boot2 = msgs2.find((m) => m.t === 'boot');
  check('boots without an answer to hello, and reports anonymous', boot2 && boot2.ok === true && boot2.info.anonymous === true, boot2);
  const eme = await page2.evaluate(() => {
    if (!window.MediaKeySystemAccess) return { skipped: true };
    return navigator.requestMediaKeySystemAccess('com.widevine.alpha', [{ initDataTypes: ['cenc'],
      audioCapabilities: [{ contentType: 'audio/mp4; codecs="mp4a.40.2"', robustness: 'HW_SECURE_ALL' }] }])
      .then((a) => a.createMediaKeys()).then((k) => ({ keys: k, asks: window.__drmAsks }), (e) => ({ error: String(e), asks: window.__drmAsks }));
  });
  const emeLogs = msgs2.filter((m) => m.t === 'log' && /^drm:/.test(m.m)).map((m) => m.m);
  check('Widevine: keys that fail at the hardware level are made at the software level', eme.keys && eme.keys.fake === 'keys' &&
    JSON.stringify(eme.asks) === '["HW_SECURE_ALL","SW_SECURE_CRYPTO"]' && emeLogs.some((l) => /asks for com\.widevine\.alpha: HW_SECURE_ALL/.test(l)) &&
    emeLogs.some((l) => /software level works/.test(l)), { eme, emeLogs });
  // An old TV (Sony, Android 6): not even the software level works, the page switches its player off,
  // and another device of the account is the active one. A play must not start the music over there.
  const dead = await page2.evaluate(async () => {
    if (!window.MediaKeySystemAccess) return { skipped: true };
    const ask = () => navigator.requestMediaKeySystemAccess('com.widevine.alpha', [{ initDataTypes: ['cenc'],
      audioCapabilities: [{ contentType: 'audio/mp4; codecs="mp4a.40.2"', robustness: 'SW_SECURE_CRYPTO' }] }]).then((a) => a.createMediaKeys());
    window.__noKeys = true;
    await ask().catch(() => {});
    window.__fake.devices = [{ isLocal: true, isDisabled: true }, { isLocal: false, isActive: true, name: 'Phone' }];
    window.__fake.plays = [];
    window.__wv.call(77, 'play', { context: 'spotify:playlist:p1' });
    await new Promise((r) => setTimeout(r, 1500));
    const first = { plays: window.__fake.plays.length, pulled: window.__fake.pulled || 0 };
    // The keys work again (the page made them on a later try): play goes out as usual.
    window.__noKeys = false;
    await ask();
    window.__fake.devices = [{ isLocal: true, isDisabled: false }];
    window.__wv.call(78, 'play', { context: 'spotify:playlist:p1' });
    // A fresh page first waits up to 6 s for its device to join Connect.
    for (let i = 0; i < 90 && !window.__fake.plays.length; i++) await new Promise((r) => setTimeout(r, 100));
    return { first, later: window.__fake.plays.length };
  });
  const offMsg = msgs2.find((m) => m.t === 'call' && m.id === 77);
  const offAnswer = offMsg && offMsg.ok ? JSON.parse(offMsg.v) : offMsg;
  check('no protected audio and the player off: play is not sent anywhere', dead.skipped || (offAnswer && offAnswer.started === false && offAnswer.off === true &&
    offAnswer.drm.ok === false && /MediaCrypto/.test(offAnswer.drm.error) && offAnswer.device.elsewhere === 'Phone' && dead.first.plays === 0 && dead.first.pulled === 0), { dead, offAnswer });
  check('once the keys can be made again, play is sent', dead.skipped || dead.later >= 1, dead);
  check('an anonymous page is not parked', (await page2.evaluate(() => window.__fake.route)) === undefined);
  const twice = await page2.evaluate((s) => { try { (0, eval)(s); return window.__wvInit === true; } catch (e) { return String(e); } }, script);
  check('running the script a second time is harmless', twice === true && msgs2.filter((m) => m.t === 'hello').length === 1, twice);

  console.log('a page that is not the web player');
  await ctx.route('https://accounts.spotify.com/**', (route) => route.fulfill({ status: 200, contentType: 'text/html', body: '<html><body><input name="username"><button>Log in</button></body></html>' }));
  const page3 = await ctx.newPage();
  const msgs3 = [];
  await page3.exposeFunction('__nodePost', (text) => { msgs3.push(JSON.parse(text)); });
  await page3.addInitScript(() => { window.WaveletBridge = { postMessage: (t) => window.__nodePost(t) }; });
  await page3.addInitScript(script);
  await page3.goto('https://accounts.spotify.com/login');
  await sleep(300);
  const login = await page3.evaluate(() => ({ platform: navigator.platform, wv: typeof window.__wv, fetchNative: /native code/.test(String(window.fetch)) }));
  check('login page: spoofed, but no bridge, no fetch wrapper, no messages', login.platform === 'Linux x86_64' && login.wv === 'undefined' && login.fetchNative && msgs3.length === 0, login);

  console.log("a player page whose player never starts");
  // What an old WebView gets: Spotify's page without a working player. The report has to say what was there.
  const page4 = await ctx.newPage();
  const msgs4 = [];
  await page4.exposeFunction('__nodePost', (text) => { msgs4.push(JSON.parse(text)); });
  await page4.addInitScript(() => { window.WaveletBridge = { postMessage: (t) => window.__nodePost(t) }; });
  await page4.addInitScript(script);
  await page4.clock.install();
  await page4.route('https://open.spotify.com/dead', (route) => route.fulfill({
    status: 200, contentType: 'text/html',
    body: '<!doctype html><html class="desktop"><head><title>Spotify</title></head><body><div id="main"></div><p>This browser is not supported</p>' +
      '<script src="https://open.spotifycdn.com/cdn/build/web-player/gone.abc.js?x=1"></script>' +
      '<script>Promise.reject(new TypeError("a.toSorted is not a function"));</script></body></html>',
  }));
  await page4.route('https://open.spotifycdn.com/**', (route) => route.abort());
  await page4.goto('https://open.spotify.com/dead');
  await sleep(300);
  const logs4 = () => msgs4.filter((m) => m.t === 'log').map((m) => m.m);
  check('a file that did not arrive is named', logs4().some((l) => l === "page: a script didn't load: open.spotifycdn.com/gone.abc.js"), logs4());
  check('a promise nobody caught is logged', logs4().some((l) => /^page: failed quietly: TypeError: a\.toSorted is not a function/.test(l)), logs4());
  await page4.clock.fastForward(46000);
  await sleep(200);
  check('after 45 s the page is described', logs4().some((l) => /^player: not there after 45 s \(Spotify's services were not found in the page\): html class "desktop", #main with 0 children, React not attached, 1 script files, \d+ elements; the page says: This browser is not supported/.test(l)), logs4());
  check('no verdict before a minute and a half', !msgs4.some((m) => m.t === 'boot'));
  await page4.clock.fastForward(45000);
  await sleep(200);
  const boot4 = msgs4.find((m) => m.t === 'boot');
  check('after that: no player, with the page\'s text, state and reason', !!boot4 && boot4.ok === false && boot4.info.text === 'This browser is not supported' &&
    /React not attached/.test(boot4.info.dom) && /not found/.test(boot4.info.why), boot4);

  await browser.close();
  console.log(failures ? '\n' + failures + ' FAILED' : '\nall passed');
  process.exit(failures ? 1 : 0);
})().catch((e) => { console.log('TEST CRASHED', e); process.exit(2); });
