// Phone UI, playback, shared actions
const phone = $('#phone');

function greet() { const h = new Date().getHours(); return h < 5 ? 'Good night' : h < 12 ? 'Good morning' : h < 18 ? 'Good afternoon' : 'Good evening'; }
const card = (t, s, bg, attrs) => `<button class="card press" ${attrs}><div class="art" style="background:${bg}"></div><b>${esc(t)}</b><span>${esc(s)}</span></button>`;
const trackLi = i => `<button class="li" data-act="play" data-i="${i}" data-tr="${i}"><div class="art" style="background:${art(TR[i].h, i)}"></div><div class="tx"><b>${esc(TR[i].t)}</b><span>${esc(TR[i].a)}</span></div></button>`;

function homeV() {
  return `<div class="hrow"><h1 class="big">${greet()}</h1><button class="ibtn glass press" data-act="sheet" data-v="settings" aria-label="Settings">${ic('settings')}</button></div>
  <div class="chips">${['All', 'Music', 'Podcasts', 'Downloaded'].map(c => `<button class="chip glass press${S.homeChip === c ? ' on' : ''}" data-act="chip" data-v="${c}">${c}</button>`).join('')}</div>
  <div class="quick">${PL.map((p, i) => `<button class="qt glass press" data-act="pl" data-i="${i}"><div class="art" style="background:${art(p.h, i + 20)}"></div>${esc(p.t)}</button>`).join('')}</div>
  <div class="sec">Made for you</div>
  <div class="hs">${DISC.map((d, i) => card(d.t, d.s, art(d.h, i + 30), `data-act="pl" data-d="${i}"`)).join('')}</div>
  <div class="sec">Jump back in</div>
  <div class="hs">${[3, 5, 7, 1, 9].map(i => card(TR[i].t, TR[i].a, art(TR[i].h, i), `data-act="play" data-i="${i}"`)).join('')}</div>
  <div class="sec">Recently played</div>
  <div class="list">${[0, 2, 6, 8].map(trackLi).join('')}</div>`;
}
function discoverV() {
  const d = DISC[0], cur = TR[S.cur];
  const because = TR.map((_, i) => i).filter(i => i !== S.cur).slice(0, 6);
  return `<h1 class="big">Discover</h1>
  <button class="hero" data-act="pl" data-d="0"><div class="art" style="background:${art(d.h, 30)}"></div>
    <span class="tag glass">Updated Monday</span><h2>${d.t}</h2><p>30 songs picked for you. Tap to start.</p>
    <span class="playbtn glass lens">${ic('play')}</span></button>
  <div class="sec">Moods</div>
  <div class="moods">${MOODS.map(([m, h], i) => `<button class="mood press" data-act="mood" data-v="${m}" style="background:hsl(${h} 55% 38%)">${esc(m)}<i style="background:${art([h, h + 40], i + 7)}"></i></button>`).join('')}</div>
  <div class="sec">New releases <small>See all</small></div>
  <div class="list">${[8, 9, 10, 11].map(trackLi).join('')}</div>
  <div class="sec" style="margin-top:22px">Because you like ${esc(cur.a)}</div>
  <div class="hs">${because.map(i => card(TR[i].t, TR[i].a, art(TR[i].h, i), `data-act="play" data-i="${i}"`)).join('')}</div>`;
}
function libraryV() {
  const f = S.libFilter;
  let body;
  if (f === 'Playlists') body = PL.map((p, i) => `<button class="li" data-act="pl" data-i="${i}"><div class="art" style="background:${art(p.h, i + 20)}"></div><div class="tx"><b>${esc(p.t)}</b><span>${esc(p.s)}</span></div></button>`).join('');
  else if (f === 'Artists') body = ARTISTS.map(a => { const i = TR.findIndex(t => t.a === a); return `<button class="li" data-act="artist" data-v="${esc(a)}"><div class="art round" style="background:${art(TR[i].h, i + 3)}"></div><div class="tx"><b>${esc(a)}</b><span>Artist</span></div></button>`; }).join('');
  else if (f === 'Albums') body = TR.slice(0, 8).map((t, i) => `<button class="li" data-act="play" data-i="${i}"><div class="art" style="background:${art(t.h, i)}"></div><div class="tx"><b>${esc(t.t)}</b><span>Album · ${esc(t.a)}</span></div></button>`).join('');
  else body = `<div class="empty"><b>Nothing downloaded yet</b>Download playlists to listen without a connection.</div>`;
  return `<div class="hrow"><h1 class="big">Your library</h1><button class="ibtn glass press" aria-label="New playlist">${ic('plus')}</button></div>
  <div class="chips">${['Playlists', 'Artists', 'Albums', 'Downloaded'].map(c => `<button class="chip glass press${f === c ? ' on' : ''}" data-act="lib" data-v="${c}">${c}</button>`).join('')}</div>
  <div class="list">${body}</div>`;
}
function histRow(h, n, act) {
  const it = itemInfo(h);
  const pic = it.icon ? `<div class="qi glass">${ic('history')}</div>` : `<div class="art${it.round ? ' round' : ''}" style="background:${it.bg}"></div>`;
  return `<div class="li" style="cursor:pointer" data-act="${act}" data-n="${n}" data-h='${esc(JSON.stringify(h))}'>${pic}<div class="tx"><b>${esc(it.title)}</b><span>${esc(it.sub)}</span></div>${act === 'hopen' ? `<button class="x" data-act="hdel" data-n="${n}" aria-label="Remove">${ic('x')}</button>` : ''}</div>`;
}
function resultsHTML() {
  if (!S.q.trim()) {
    const recent = S.hist.length
      ? `<div class="rhead"><div class="sec" style="margin:0">Recent searches</div><button data-act="hclear">Clear</button></div><div class="list" style="margin-bottom:22px">${S.hist.map((h, n) => histRow(h, n, 'hopen')).join('')}</div>`
      : `<div class="empty"><b>Search for music</b>Your past searches show up here.</div>`;
    return recent + `<div class="sec">Browse all</div><div class="moods">${MOODS.map(([m, h], i) => `<button class="mood press" data-act="mood" data-v="${m}" style="background:hsl(${h} 55% 38%)">${esc(m)}<i style="background:${art([h, h + 40], i + 7)}"></i></button>`).join('')}</div>`;
  }
  const r = search(S.q);
  if (!r.length) return `<div class="empty"><b>No results for “${esc(S.q)}”</b>Check the spelling or try another word.</div>`;
  return `<div class="list">${r.map((h, n) => histRow(h, n, 'res')).join('')}</div>`;
}
function searchV() {
  return `<h1 class="big">Search</h1>
  <label class="sfield glass">${ic('search')}<input id="q" placeholder="Songs, artists, or playlists" value="${esc(S.q)}" autocomplete="off"><button class="x" data-act="qclear" id="qx" ${S.q ? '' : 'hidden'} aria-label="Clear">${ic('x')}</button></label>
  <div id="sres">${resultsHTML()}</div>`;
}
function loginV() {
  const cols = [0, 1, 2, 3].map(c => `<div class="col">${[...Array(12)].map((_, k) => { const i = (c * 5 + k) % TR.length; return `<div class="art" style="background:${art(TR[i].h, i + c)}"></div>`; }).join('')}</div>`).join('');
  return `<div class="login"><div class="collage">${cols}</div><div class="lfade"></div>
  <div class="lcard glass"><div class="logo"></div><h1>Music, minus the clutter</h1>
  <p>Log in with your Spotify account. Wavelet plays everything through the official web player, out of sight.</p>
  <button class="wbtn light press" data-act="sheet" data-v="web">Log in</button>
  <button class="lbtn" data-act="spdc">Paste an sp_dc cookie instead</button>
  <div class="spbox" id="spbox" hidden><input id="spdc" placeholder="AQBx7…" autocomplete="off"><div class="err" id="spdcerr"></div><button class="wbtn light press" data-act="spdcgo">Continue</button></div></div></div>`;
}

const VIEWS = {home: homeV, discover: discoverV, library: libraryV, search: searchV};
function renderPhone() {
  const p = $('#pScreen');
  phone.classList.toggle('out', !S.phoneLogged);
  p.innerHTML = S.phoneLogged ? VIEWS[S.tab]() : loginV();
  p.style.overflowY = S.phoneLogged ? 'auto' : 'hidden';
  const idx = ['home', 'discover', 'library'].indexOf(S.tab);
  $$('#tabbar .tab').forEach(t => t.classList.toggle('on', t.dataset.v === S.tab));
  $('.sbtn').classList.toggle('on', S.tab === 'search');
  const ind = $('#tabind');
  ind.style.opacity = idx < 0 ? 0 : '';
  if (idx >= 0) ind.style.transform = `translateX(${idx * 100}%)`;
  updateNow();
}
function refreshSearch() {
  const r = $('#sres'); if (r) r.innerHTML = resultsHTML();
  const x = $('#qx'); if (x) x.hidden = !S.q;
  if (typeof refreshTvSearch === 'function') refreshTvSearch();
}

// Sheets
function nowSheetHTML() {
  return `<div class="nowbg" data-b="artbg"></div><div class="nowshade"></div><div class="nowin">
  <div class="nowtop"><button class="ibtn glass press" data-act="close" aria-label="Close">${ic('down')}</button><div class="from">Playing from<b data-b="from"></b></div><button class="ibtn glass press" data-act="sheet" data-v="settings" aria-label="Settings">${ic('settings')}</button></div>
  <div class="artwrap"><div class="bigart art" data-b="art"></div><div class="adov" data-b="adov" hidden><b>Advertisement</b><span>Ad blocker is off. Turn it on in settings to skip these.</span></div></div>
  <canvas class="viz" data-n="36" width="676" height="80"></canvas>
  <div class="tinfo"><div class="tx"><b data-b="title"></b><span data-b="artist"></span></div><button class="ibtn glass press" data-act="like" data-b="likeicon" aria-label="Like"></button></div>
  <div class="scrub"><div class="track" data-act="seek"><i data-b="prog"></i></div><div class="times"><span data-b="time"></span><span data-b="dur"></span></div></div>
  <div class="ctrls"><button class="sm press" data-act="shuffle" data-b="shuf" aria-label="Shuffle">${ic('shuffle')}</button><button class="mid press" data-act="prev" aria-label="Previous">${ic('prev')}</button><button class="big glass lens press" data-act="toggle" data-b="playicon" aria-label="Play or pause"></button><button class="mid press" data-act="next" aria-label="Next">${ic('next')}</button><button class="sm press" data-act="repeat" data-b="rep" aria-label="Repeat">${ic('repeat')}</button></div>
  <div class="nowbot"><button class="pill glass press" data-act="devpick">${ic('cast')}<span data-b="dev"></span></button><button class="pill glass press" data-act="sheet" data-v="settings" data-b="abpill"></button></div></div>`;
}
const ENG = {auto: 'Auto', webview: 'System WebView', spotifuck: 'Spotifuck'};
const ENG_NOTE = {
  auto: 'Uses the system WebView when it can play protected audio (Widevine). Otherwise switches to Spotifuck. This phone: WebView 131, Widevine L1, so it uses the system WebView.',
  webview: 'Fastest. Needs Android 7+ with an up-to-date Android System WebView.',
  spotifuck: 'Legacy mode for Android 6 phones and older TV boxes whose WebView can’t play protected audio.',
};
function settingsHTML() {
  const row = (color, icon, title, sub, right, act = '', cls = '') => `<div class="row ${cls}" ${act ? `data-act="${act}" style="cursor:pointer"` : ''}><div class="rico" style="background:${color}">${ic(icon)}</div><div class="tx"><b>${title}</b>${sub ? `<span>${sub}</span>` : ''}</div>${right}</div>`;
  const tog = on => `<span class="tog${on ? ' on' : ''}"><i></i></span>`;
  return `<div class="sin"><div class="hrow" style="margin-bottom:14px"><h1 class="big" style="margin:0">Settings</h1><button class="ibtn glass press" data-act="close" aria-label="Close">${ic('x')}</button></div>
  <div class="gl">Playback</div><div class="group glass">
    ${row('#34c759', S.adblock ? 'shield' : 'shieldoff', 'Ad blocker', S.adblock ? `${S.blocked} ads blocked so far` : 'Off · audio and banner ads will play', tog(S.adblock), 'adblock')}
    ${row('#5e5ce6', 'cpu', 'Player engine', 'How the hidden web player runs', '')}
    <div class="eng">${Object.keys(ENG).map(k => `<button class="${S.engine === k ? 'on' : ''}" data-act="engine" data-v="${k}">${ENG[k]}</button>`).join('')}</div>
    <div class="note">${ENG_NOTE[S.engine]}</div>
  </div>
  <div class="gl">Search</div><div class="group glass">
    ${row('#ff9f0a', 'history', 'Search history', `${S.hist.length} saved · keeps the last 20 · synced to your TV`, `<span class="act">Clear</span>`, 'hclear')}
  </div>
  <div class="gl">Devices</div><div class="group glass">
    ${row('#af52de', 'qr', 'Log in a TV', S.tvLogged ? 'Living room TV is logged in' : 'Scan the code on your TV', ic('chev'), 'scan')}
    ${row('#0a84ff', 'cast', 'Playing on', S.device === 'tv' ? 'Living room TV' : 'This phone', ic('chev'), 'devpick')}
  </div>
  <div class="gl">Account</div><div class="group glass">
    ${row('#8e8e93', 'cookie', 'Session cookie', 'sp_dc ••••••••3f9a · stored on this device only', '')}
    ${row('#ff453a', 'logout', 'Log out', '', '', 'logout', 'danger')}
  </div>
  <div class="foot">Wavelet 0.1 preview · not affiliated with Spotify</div></div>`;
}
function webHTML() {
  return `<div class="wbar"><button class="ibtn" data-act="close" aria-label="Close">${ic('x')}</button><div class="url">${ic('lock')}accounts.spotify.com</div><button class="ibtn" aria-label="Reload">${ic('refresh')}</button></div>
  <div class="wpage"><div class="sk c"></div><div class="sk" style="width:60%"></div><div class="sk" style="width:40%;margin-bottom:34px"></div>
  <div class="sk in"></div><div class="sk in"></div><div class="sk in" style="width:100%;background:#d8d8de"></div>
  <p>The real Spotify login page loads here in a WebView. After you log in, Wavelet reads the <b>sp_dc</b> cookie and closes this page.</p>
  <button class="wbtn press" data-act="fakelogin">Simulate login</button></div>`;
}
function scanHTML() {
  return `<div class="cam"><div class="minitv"><canvas id="camqr" width="224" height="224"></canvas></div></div>
  <div class="frame" id="frame"><i></i><i></i><i></i><i></i><div class="laser"></div></div>
  <div class="scantop"><button class="ibtn glass press" data-act="close" aria-label="Close">${ic('x')}</button>Scan the code on your TV</div>
  <div class="scanst pill glass" id="scanst">${ic('scan')}Looking for a code…</div>`;
}
let scanTimers = [];
function openSheet(v) {
  if (!S.phoneLogged && v !== 'web') return;
  ['now', 'settings', 'web', 'scan'].forEach(k => { if (k !== v && k !== 'now') sheetEl(k).classList.remove('open'); });
  if (v === 'settings') sheetEl(v).innerHTML = settingsHTML();
  if (v === 'web') sheetEl(v).innerHTML = webHTML();
  if (v === 'scan') { sheetEl(v).innerHTML = scanHTML(); drawQR($('#camqr'), S.qrSeed); runScan(); }
  S.sheet = v; sheetEl(v).classList.add('open'); updateNow();
}
function closeSheet() {
  scanTimers.forEach(clearTimeout); scanTimers = [];
  const top = ['scan', 'web', 'settings', 'now'].find(k => sheetEl(k).classList.contains('open'));
  if (top) sheetEl(top).classList.remove('open');
  S.sheet = ['settings', 'now'].find(k => sheetEl(k).classList.contains('open')) || null;
}
const sheetEl = k => ({now: $('#sNow'), settings: $('#sSet'), web: $('#sWeb'), scan: $('#sScan')})[k];
function runScan() {
  const st = t => { const e = $('#scanst'); if (e) e.innerHTML = t; };
  scanTimers.push(setTimeout(() => { $('#frame')?.classList.add('lock'); st(`${ic('check')}Code found · sending login to TV…`); }, 1700));
  scanTimers.push(setTimeout(() => { st(`${ic('check')}Your TV is logged in`); tvLogin('phone'); }, 3000));
  scanTimers.push(setTimeout(() => { closeSheet(); island(ic('tv'), 'Living room TV is logged in'); }, 4200));
}

// Dynamic Island toasts
function island(iconHtml, text, ms = 2400) {
  const el = $('#island'); el.querySelector('.it').innerHTML = iconHtml + `<span>${esc(text)}</span>`;
  el.classList.add('wide'); clearTimeout(island.t); island.t = setTimeout(() => el.classList.remove('wide'), ms);
}
function toastAll(icon, text) { island(ic(icon), text); if (typeof tvToast === 'function') tvToast(icon, text); }

// Playback
function maybeAd() {
  S.plays++;
  if (S.adblock) { if (S.plays % 3 === 0) { S.blocked++; LS.set('blocked', S.blocked); toastAll('shield', 'Blocked an audio ad'); } }
  else if (S.plays % 2 === 0) S.ad = 6;
}
function play(i, from) {
  S.cur = i; S.pos = 0; if (from) S.from = from;
  maybeAd(); S.playing = true; audioOn(); updateNow();
}
function togglePlay() { S.playing = !S.playing; S.playing ? audioOn() : audioOff(); updateNow(); }
function next() {
  if (S.ad > 0) return;
  play(S.shuffle ? (S.cur + 1 + Math.floor(Math.random() * (TR.length - 1))) % TR.length : (S.cur + 1) % TR.length);
}
function prev() { if (S.ad > 0) return; if (S.pos > 3) { S.pos = 0; updateNow(); } else play((S.cur + TR.length - 1) % TR.length); }
function openItem(h) {
  if (h.k === 'q') { S.q = h.q; const q = $('#q'); if (q) q.value = h.q; addHist(h); refreshSearch(); return; }
  addHist(h);
  if (h.k === 't') play(h.i, 'Search');
  else if (h.k === 'a') play(TR.findIndex(t => t.a === h.a), h.a);
  else play((h.i * 5 + 1) % TR.length, PL[h.i].t);
  refreshSearch();
}

let lastAcc = '';
function updateNow() {
  const tr = TR[S.cur], ad = S.ad > 0;
  const acc = `hsl(${tr.h[0]} 95% 80%)`;
  if (acc !== lastAcc) {
    lastAcc = acc;
    [phone, $('#tv')].forEach(d => d.style.setProperty('--acc', acc));
    $$('.b1').forEach(b => b.style.background = `hsl(${tr.h[0]} 85% 52%)`);
    $$('.b2').forEach(b => b.style.background = `hsl(${tr.h[1]} 85% 50%)`);
    $$('.b3').forEach(b => b.style.background = `hsl(${(tr.h[0] + tr.h[1]) / 2} 70% 40%)`);
  }
  const bg = art(tr.h, S.cur), liked = S.liked.has(S.cur);
  const pct = ad ? (6 - S.ad) / 6 * 100 : S.pos / tr.d * 100;
  const B = {
    title: ad ? 'Advertisement' : tr.t,
    artist: ad ? `Ad · ${Math.ceil(S.ad)}s left · ad blocker is off` : tr.a,
    time: ad ? fmt(6 - S.ad) : fmt(S.pos), dur: ad ? '0:06' : '-' + fmt(tr.d - S.pos),
    from: S.from, dev: S.device === 'tv' ? 'Living room TV' : 'This phone',
    playlabel: S.playing ? 'Pause' : 'Play',
    herok: ad ? 'Advertisement' : S.playing ? 'Now playing' : 'Paused',
  };
  for (const el of $$('[data-b]')) {
    const k = el.dataset.b;
    if (k in B) { if (el.textContent !== B[k]) el.textContent = B[k]; }
    else if (k === 'art' || k === 'artbg') { if (el.dataset.s !== bg) { el.style.background = bg; el.dataset.s = bg; } }
    else if (k === 'prog') el.style.width = pct + '%';
    else if (k === 'playicon') { const s = S.playing ? 'pause' : 'play'; if (el.dataset.s !== s) { el.innerHTML = ic(s); el.dataset.s = s; } }
    else if (k === 'nexticon') { if (!el.innerHTML) el.innerHTML = ic('next'); }
    else if (k === 'likeicon') { const s = liked ? 'y' : 'n'; if (el.dataset.s !== s) { el.innerHTML = ic('heart', liked); el.classList.toggle('liked', liked); el.dataset.s = s; } }
    else if (k === 'adov') el.hidden = !ad;
    else if (k === 'shuf') el.classList.toggle('on', S.shuffle);
    else if (k === 'rep') el.classList.toggle('on', S.repeat);
    else if (k === 'abpill') { const h = S.adblock ? ic('shield') + `${S.blocked} ads blocked` : ic('shieldoff') + 'Ad blocker off'; if (el.dataset.s !== h) { el.innerHTML = h; el.dataset.s = h; el.classList.toggle('ok', S.adblock); } }
  }
  [phone, $('#tv')].forEach(d => { d.classList.toggle('paused', !S.playing); d.classList.toggle('adbreak', ad); });
  phone.classList.toggle('live', S.playing && S.phoneLogged);
  $$('[data-tr]').forEach(e => e.classList.toggle('on', +e.dataset.tr === S.cur));
}

// Actions (shared by phone and TV)
const A = {
  view(el) { S.view = el.dataset.v; LS.set('view', S.view); fit(); },
  reset() { try { Object.keys(localStorage).filter(k => k.startsWith('wv_')).forEach(k => localStorage.removeItem(k)); } catch (e) {} location.reload(); },
  tab(el) {
    S.tab = el.dataset.v; $('#pScreen').scrollTop = 0; phone.classList.remove('compact'); renderPhone();
    const ind = $('#tabind'); ind.classList.remove('squish'); void ind.offsetWidth; ind.classList.add('squish');
  },
  sheet(el) { openSheet(el.dataset.v); },
  close() { closeSheet(); },
  toggle() { togglePlay(); }, next() { next(); }, prev() { prev(); },
  play(el) { play(+el.dataset.i, 'Recently played'); },
  pl(el) { const src = el.dataset.d != null ? DISC[+el.dataset.d] : PL[+el.dataset.i]; const i = (src.t.length * 7) % TR.length; play(i, src.t); island(ic('play'), 'Playing ' + src.t); },
  mood(el) { const v = el.dataset.v; play((v.length * 5) % TR.length, v + ' mix'); island(ic('play'), v + ' mix'); },
  artist(el) { openItem({k: 'a', a: el.dataset.v}); },
  chip(el) { S.homeChip = el.dataset.v; renderPhone(); },
  lib(el) { S.libFilter = el.dataset.v; renderPhone(); },
  seek(el, e) { if (S.ad > 0) return; const r = el.getBoundingClientRect(); S.pos = Math.max(0, Math.min(1, (e.clientX - r.left) / r.width)) * TR[S.cur].d; updateNow(); },
  like() { const had = S.liked.has(S.cur); had ? S.liked.delete(S.cur) : S.liked.add(S.cur); updateNow(); toastAll('heart', had ? 'Removed from Liked songs' : 'Added to Liked songs'); },
  shuffle() { S.shuffle = !S.shuffle; updateNow(); },
  repeat() { S.repeat = !S.repeat; updateNow(); },
  adblock() {
    S.adblock = !S.adblock; LS.set('adblock', S.adblock);
    if (S.adblock && S.ad > 0) { S.ad = 0; S.blocked++; LS.set('blocked', S.blocked); }
    toastAll(S.adblock ? 'shield' : 'shieldoff', S.adblock ? 'Ad blocker on' : 'Ad blocker off');
    if (S.sheet === 'settings') sheetEl('settings').innerHTML = settingsHTML();
    if (S.tvSec === 'settings') renderTV(); updateNow();
  },
  engine(el) { S.engine = el.dataset.v; LS.set('engine', S.engine); sheetEl('settings').innerHTML = settingsHTML(); },
  hclear() { S.hist = []; LS.set('hist', S.hist); refreshSearch(); if (S.sheet === 'settings') sheetEl('settings').innerHTML = settingsHTML(); if (S.tvSec === 'settings') renderTV(); },
  hdel(el, e) { e.stopPropagation(); S.hist.splice(+el.dataset.n, 1); LS.set('hist', S.hist); refreshSearch(); },
  hopen(el) { openItem(JSON.parse(el.dataset.h)); },
  res(el) { openItem(JSON.parse(el.dataset.h)); },
  qclear() { S.q = ''; const q = $('#q'); q.value = ''; q.focus(); refreshSearch(); },
  scan() { openSheet('scan'); },
  devpick() {
    if (!S.tvLogged) { island(ic('tv'), 'Log in your TV first'); return; }
    S.device = S.device === 'tv' ? 'phone' : 'tv'; updateNow();
    toastAll('cast', 'Now playing on ' + (S.device === 'tv' ? 'Living room TV' : 'this phone'));
    if (S.sheet === 'settings') sheetEl('settings').innerHTML = settingsHTML();
  },
  logout() { while (S.sheet) closeSheet(); S.phoneLogged = false; S.playing = false; audioOff(); S.tab = 'home'; renderPhone(); },
  fakelogin() { closeSheet(); S.phoneLogged = true; renderPhone(); setTimeout(() => island(ic('cookie'), 'sp_dc saved · you’re logged in'), 400); },
  spdc() { const b = $('#spbox'); b.hidden = false; $('#spdc').focus(); },
  spdcgo() {
    const v = $('#spdc').value.trim();
    if (v.length < 20) { $('#spdcerr').textContent = 'That doesn’t look like an sp_dc value. It’s usually over 100 characters.'; return; }
    A.fakelogin();
  },
};

document.addEventListener('click', e => {
  const el = e.target.closest('[data-act]'); if (!el) return;
  const f = A[el.dataset.act]; if (f) f(el, e);
});
document.addEventListener('input', e => {
  if (e.target.id === 'q') { S.q = e.target.value; refreshSearch(); }
  if (e.target.id === 'spdc') $('#spdcerr').textContent = '';
});
document.addEventListener('keydown', e => {
  if (e.target.id === 'q' && e.key === 'Enter' && S.q.trim()) { addHist({k: 'q', q: S.q.trim()}); e.target.blur(); refreshSearch(); }
  if (e.target.id === 'spdc' && e.key === 'Enter') A.spdcgo();
});
document.addEventListener('pointermove', e => {
  const g = e.target.closest && e.target.closest('.glass'); if (!g) return;
  const r = g.getBoundingClientRect();
  g.style.setProperty('--mx', ((e.clientX - r.left) / r.width * 100) + '%');
  g.style.setProperty('--my', ((e.clientY - r.top) / r.height * 100) + '%');
});
