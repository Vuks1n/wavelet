// Android TV UI, D-pad navigation, layout, init
const tv = $('#tv');
let tvScale = 1;

const tcard = (t, s, bg, attrs, fk) => `<button class="tcard f" ${attrs} data-fk="${fk}"><div class="art" style="background:${bg}"></div><b>${esc(t)}</b><span>${esc(s)}</span></button>`;
const trow = (title, cards) => `<div class="trow"><h3>${title}</h3><div class="tcards">${cards.join('')}</div></div>`;
const qrCode = () => 'WAVE-' + String(S.qrSeed % 10000).padStart(4, '0');

function tvHome() {
  return `<div class="thero"><div class="art" data-b="art"></div><div><div class="k" data-b="herok"></div><h1 data-b="title"></h1><p data-b="artist"></p>
    <div class="tbtns"><button class="tbtn glass f" data-act="toggle" data-fk="h-play"><span data-b="playicon"></span><span data-b="playlabel"></span></button>
    <button class="tbtn glass f" data-act="next" data-fk="h-next">${ic('next')}Next</button>
    <button class="tbtn glass f" data-act="like" data-fk="h-like" data-b="likeicon" aria-label="Like"></button></div></div></div>
  ${trow('Your playlists', PL.map((p, i) => tcard(p.t, p.s, art(p.h, i + 20), `data-act="pl" data-i="${i}"`, 'pl' + i)))}
  ${trow('Discover', DISC.map((d, i) => tcard(d.t, d.s, art(d.h, i + 30), `data-act="pl" data-d="${i}"`, 'd' + i)))}
  ${trow('Jump back in', TR.slice(0, 9).map((t, i) => tcard(t.t, t.a, art(t.h, i), `data-act="play" data-i="${i}"`, 't' + i)))}`;
}
function tvResults() {
  const items = S.tvQ.trim() ? search(S.tvQ).slice(0, 6) : S.hist.slice(0, 6);
  const head = S.tvQ.trim() ? (items.length ? 'Results' : `No results for “${esc(S.tvQ)}”`) : (items.length ? 'Recent searches · synced from your phone' : 'Your recent searches show up here');
  return `<div class="tsub">${head}</div>` + items.map((h, n) => {
    const it = itemInfo(h);
    const pic = it.icon ? `<div class="qi">${ic('history')}</div>` : `<div class="art${it.round ? ' round' : ''}" style="background:${it.bg}"></div>`;
    return `<button class="trw f" data-act="tvres" data-h='${esc(JSON.stringify(h))}' data-fk="r${n}">${pic}<div class="tx"><b>${esc(it.title)}</b><span>${esc(it.sub)}</span></div></button>`;
  }).join('');
}
function tvSearch() {
  const keys = [...'ABCDEFGHIJKLMNOPQRSTUVWXYZ'].map(k => `<button class="key glass f" data-act="key" data-v="${k}" data-fk="k${k}">${k}</button>`).join('')
    + `<button class="key glass f wide" data-act="key" data-v="space" data-fk="kspace">Space</button><button class="key glass f wide" data-act="key" data-v="del" data-fk="kdel">Delete</button><button class="key glass f wide" data-act="key" data-v="clear" data-fk="kclear">Clear</button>`;
  return `<h2 class="tvh">Search</h2><div class="tsearch"><div class="kb">${keys}</div><div class="tsr">
    <div class="tq glass">${ic('search')}<span id="tvq"></span><span class="cur"></span></div><div id="tvres">${tvResults()}</div></div></div>`;
}
function tvLibrary() {
  const cards = PL.map((p, i) => tcard(p.t, p.s, art(p.h, i + 20), `data-act="pl" data-i="${i}"`, 'l' + i))
    .concat(ARTISTS.slice(0, 9).map((a, n) => { const i = TR.findIndex(t => t.a === a); return tcard(a, 'Artist', art(TR[i].h, i + 3), `data-act="artist" data-v="${esc(a)}"`, 'la' + n); }));
  return `<h2 class="tvh">Your library</h2><div class="tgrid">${cards.join('')}</div>`;
}
function tvSettings() {
  const eff = S.engine === 'auto' ? 'Auto → Spotifuck' : ENG[S.engine];
  const row = (color, icon, title, sub, val, act, fk) => `<button class="trw f" data-act="${act}" data-fk="${fk}"><div class="rico" style="background:${color}">${ic(icon)}</div><div class="tx"><b>${title}</b><span>${sub}</span></div><div class="val">${val}</div></button>`;
  return `<h2 class="tvh">Settings</h2><div class="tset">
    ${row('#34c759', S.adblock ? 'shield' : 'shieldoff', 'Ad blocker', S.adblock ? `${S.blocked} ads blocked so far` : 'Off · ads will play', `<span class="tog${S.adblock ? ' on' : ''}"><i></i></span>`, 'adblock', 's-ab')}
    ${row('#5e5ce6', 'cpu', 'Player engine', 'This TV: Android 6.0 · WebView 66 · no Widevine', eff, 'engcycle', 's-eng')}
    ${row('#ff9f0a', 'history', 'Search history', `${S.hist.length} saved · shared with your phone`, 'Clear', 'hclear', 's-h')}
    ${row('#0a84ff', 'phone', 'Logged in with your phone', 'sp_dc sent over your Wi-Fi when you scanned the code', 'Log out', 'tvlogout', 's-out')}
  </div>`;
}
function tvMain() {
  const secs = {home: 'home', search: 'search', library: 'library', settings: 'settings'};
  return `<div class="rail glass">${Object.keys(secs).map(v => `<button class="ri f${S.tvSec === v ? ' cur' : ''}" data-act="tvsec" data-v="${v}" data-fk="rail-${v}" aria-label="${v}">${ic(secs[v])}</button>`).join('')}</div>
  <div class="tvclock"><span class="pill glass" data-b="abpill"></span><span data-clock></span></div>
  <div class="tvmain"><div class="tvscroll" id="tvscroll">${{home: tvHome, search: tvSearch, library: tvLibrary, settings: tvSettings}[S.tvSec]()}</div></div>
  <div class="tbar glass lens"><div class="art spin" data-b="art"></div><div class="tx"><b data-b="title"></b><span data-b="artist"></span></div>
    <canvas class="viz" data-n="7" width="140" height="60"></canvas><div class="tprog"><i data-b="prog"></i></div><div class="tm"><span data-b="time"></span></div>
    <button class="tb f" data-act="prev" data-fk="b-prev" aria-label="Previous">${ic('prev')}</button><button class="tb glass f" data-act="toggle" data-fk="b-play" data-b="playicon" aria-label="Play or pause"></button><button class="tb f" data-act="next" data-fk="b-next" aria-label="Next">${ic('next')}</button></div>
  <div class="ttoast glass" id="ttoast"></div>`;
}
function tvQR() {
  return `<div class="tqr"><div class="l"><div class="brand"><div class="logo"></div>Wavelet</div>
    <h1>Log in with<br>your phone</h1>
    <ol class="steps"><li>Open Wavelet on your phone</li><li>Go to Settings › Log in a TV and scan this code</li><li>Your phone sends its login to this TV</li></ol>
    <div class="tbtns"><button class="tbtn glass f" data-act="tvscan" data-fk="q-scan">${ic('scan')}Simulate phone scan</button><button class="tbtn glass f" data-act="tvweb" data-fk="q-web">${ic('lock')}Log in on this TV</button></div></div>
    <div class="qrcard glass"><canvas id="tvqr" width="640" height="640"></canvas><div class="code">${qrCode()}</div>
    <div class="wait">Waiting for your phone<span class="dots"><i>.</i><i>.</i><i>.</i></span></div><div class="exp">Code expires in <span id="qrexp">${fmt(S.qrExp)}</span></div></div></div>
  <div class="engchip glass">${ic('cpu')}Android 6.0 · WebView 66 · no Widevine → using Spotifuck engine</div>
  ${S.tvWeb ? `<div class="tweb"><div class="twin"><div class="wbar"><span style="width:36px"></span><div class="url">${ic('lock')}accounts.spotify.com</div><span class="eng2">Spotifuck</span></div>
    <div class="wpage"><div class="sk c"></div><div class="sk" style="width:50%"></div><div class="sk in"></div><div class="sk in"></div>
    <p>The real login page loads here. Use the remote or a USB keyboard to type, then Wavelet saves the sp_dc cookie.</p>
    <div class="tbtns center"><button class="tbtn light f" data-act="tvfakelogin" data-fk="w-ok" style="background:#111;color:#fff">Simulate login</button><button class="tbtn glass f" data-act="tvwebclose" data-fk="w-x">Cancel</button></div></div></div></div>` : ''}
  <div class="ttoast glass" id="ttoast"></div>`;
}

function tvScope() { return $('#tv .tweb') || $('#tvIn'); }
function renderTV() {
  $('#tvIn').innerHTML = S.tvLogged ? tvMain() : tvQR();
  if (!S.tvLogged) drawQR($('#tvqr'), S.qrSeed);
  const tq = $('#tvq'); if (tq) tq.innerHTML = S.tvQ ? esc(S.tvQ) : '<em>Type with the remote or your keyboard</em>';
  const scope = tvScope();
  const el = (S.tvFk && scope.querySelector(`[data-fk="${S.tvFk}"]`)) || scope.querySelector('.tvscroll .f, .tqr .f, .tweb .f');
  if (el) tvFocus(el, true);
  updateNow(); tickClock();
}
function refreshTvSearch() {
  const r = $('#tvres'); if (!r) return;
  r.innerHTML = tvResults();
  $('#tvq').innerHTML = S.tvQ ? esc(S.tvQ) : '<em>Type with the remote or your keyboard</em>';
}
function tvFocus(el, noScroll) {
  $$('#tv .focused').forEach(e => e.classList.remove('focused'));
  el.classList.add('focused'); S.tvFk = el.dataset.fk;
  if (noScroll) return;
  const row = el.closest('.tcards');
  if (row) row.scrollTo({left: Math.max(0, el.offsetLeft - 20)});
  const sc = el.closest('.tvscroll');
  if (sc) {
    const top = (el.getBoundingClientRect().top - sc.getBoundingClientRect().top) / tvScale + sc.scrollTop;
    sc.scrollTo({top: el.closest('.thero') ? 0 : Math.max(0, top - 220)});
  }
}
function tvMove(dir) {
  const scope = tvScope();
  const all = [...scope.querySelectorAll('.f')];
  const cur = scope.querySelector('.focused');
  if (!cur) { if (all[0]) tvFocus(all[0]); return; }
  const cr = cur.getBoundingClientRect(), cx = cr.left + cr.width / 2, cy = cr.top + cr.height / 2;
  const vert = dir === 'up' || dir === 'down';
  const c = all.filter(e => e !== cur).map(e => {
    const r = e.getBoundingClientRect(), dx = r.left + r.width / 2 - cx, dy = r.top + r.height / 2 - cy;
    const p = {up: -dy, down: dy, left: -dx, right: dx}[dir];
    return {e, r, p, s: vert ? Math.abs(dx) : Math.abs(dy)};
  }).filter(o => o.p > 8);
  if (!c.length) return;
  let pool;
  if (vert) { const minP = Math.min(...c.map(o => o.p)); pool = c.filter(o => o.p < minP + 40); }
  else { pool = c.filter(o => o.r.top < cr.bottom && o.r.bottom > cr.top); if (!pool.length) pool = c; }
  pool.sort((a, b) => vert ? a.s - b.s : (a.p + a.s * 2) - (b.p + b.s * 2));
  tvFocus(pool[0].e);
}
let tvToastT;
function tvToast(icon, text) {
  const t = $('#ttoast'); if (!t) return;
  t.innerHTML = ic(icon) + esc(text); t.classList.add('show');
  clearTimeout(tvToastT); tvToastT = setTimeout(() => t.classList.remove('show'), 2400);
}
function tvLogin(src) {
  S.tvLogged = true; S.tvWeb = false; S.tvSec = 'home'; S.tvFk = 'h-play'; renderTV();
  setTimeout(() => tvToast(src === 'phone' ? 'phone' : 'cookie', src === 'phone' ? 'Logged in from your phone' : 'sp_dc saved · logged in'), 350);
  if (S.sheet === 'settings') sheetEl('settings').innerHTML = settingsHTML();
}
function tvType(v) {
  if (v === 'space') S.tvQ += ' '; else if (v === 'del') S.tvQ = S.tvQ.slice(0, -1); else if (v === 'clear') S.tvQ = ''; else S.tvQ += v.toLowerCase();
  refreshTvSearch();
}

Object.assign(A, {
  tvsec(el) { S.tvSec = el.dataset.v; S.tvFk = 'rail-' + el.dataset.v; renderTV(); },
  key(el) { tvType(el.dataset.v); },
  tvres(el) {
    const h = JSON.parse(el.dataset.h);
    if (h.k === 'q') { S.tvQ = h.q; refreshTvSearch(); return; }
    if (S.tvQ.trim()) addHist({k: 'q', q: S.tvQ.trim()});
    openItem(h); refreshTvSearch(); tvToast('play', 'Playing ' + itemInfo(h).title);
  },
  engcycle() { const k = Object.keys(ENG); S.engine = k[(k.indexOf(S.engine) + 1) % k.length]; LS.set('engine', S.engine); renderTV(); },
  tvlogout() { S.tvLogged = false; S.tvFk = null; if (S.device === 'tv') S.device = 'phone'; renderTV(); },
  tvscan() { tvToast('phone', 'Phone found · receiving login…'); setTimeout(() => tvLogin('phone'), 1100); },
  tvweb() { S.tvWeb = true; S.tvFk = 'w-ok'; renderTV(); },
  tvwebclose() { S.tvWeb = false; S.tvFk = 'q-web'; renderTV(); },
  tvfakelogin() { tvLogin('web'); },
});

document.addEventListener('keydown', e => {
  if (S.view === 'phone' || /INPUT|TEXTAREA/.test(e.target.tagName)) return;
  const dir = {ArrowUp: 'up', ArrowDown: 'down', ArrowLeft: 'left', ArrowRight: 'right'}[e.key];
  if (dir) { e.preventDefault(); tvMove(dir); return; }
  if (e.key === 'Enter' || e.key === ' ') { const f = $('#tv .focused'); if (f) { e.preventDefault(); f.click(); } return; }
  if (e.key === 'Escape' || e.key === 'Backspace') {
    if (S.tvWeb) A.tvwebclose();
    else if (S.tvLogged && S.tvSec === 'search' && e.key === 'Backspace' && S.tvQ) tvType('del');
    else if (S.tvLogged && S.tvSec !== 'home') { S.tvSec = 'home'; S.tvFk = 'rail-home'; renderTV(); }
    e.preventDefault(); return;
  }
  if (S.tvLogged && S.tvSec === 'search' && /^[a-z0-9]$/i.test(e.key) && !e.metaKey && !e.ctrlKey) tvType(e.key);
});
tv.addEventListener('pointerover', e => { const f = e.target.closest('.f'); if (f && !f.classList.contains('focused') && tvScope().contains(f)) tvFocus(f, true); });

// Layout: fit devices to the window
function fit() {
  const stage = $('#stage'), W = innerWidth - 48, H = innerHeight - 64 - 44;
  const pw = 414, ph = 868, tw = 1312, th = 786, k = .86, gap = 48;
  const pb = $('#pbox'), tb = $('#tbox');
  pb.hidden = S.view === 'tv'; tb.hidden = S.view === 'phone';
  stage.style.flexDirection = 'row';
  let sp = 1, st = 1;
  if (S.view === 'phone') sp = Math.min(H / ph, W / pw, 1.1);
  else if (S.view === 'tv') st = Math.min(H / th, W / tw, 1);
  else {
    sp = Math.min(H / ph, (W - gap) / (pw + tw * k)); st = sp * k;
    if (sp < .45) { stage.style.flexDirection = 'column'; stage.style.justifyContent = 'flex-start'; sp = Math.min((H - gap) / (ph + th * k), W / pw, W / (tw * k)); st = sp * k; }
    else stage.style.justifyContent = 'center';
  }
  const set = (box, sc, w, h, s) => { box.style.width = w * s + 'px'; box.style.height = h * s + 'px'; $(sc).style.transform = `scale(${s})`; };
  set(pb, '#pscale', pw, ph, sp); set(tb, '#tscale', tw, th, st); tvScale = st;
  $$('#seg button').forEach(b => b.classList.toggle('on', b.dataset.v === S.view));
  const on = $('#seg button.on'), ind = $('#seg .ind');
  ind.style.left = on.offsetLeft + 'px'; ind.style.width = on.offsetWidth + 'px';
}
function tickClock() { const d = new Date(), t = d.getHours() + ':' + String(d.getMinutes()).padStart(2, '0'); $$('[data-clock]').forEach(e => e.textContent = t); }

// Init
$$('#tabbar .tab').forEach(t => { const v = t.dataset.v; t.innerHTML = ic(v) + `<span>${v[0].toUpperCase() + v.slice(1)}</span>`; });
$('.sbtn').innerHTML = ic('search');
$('#sNow').innerHTML = nowSheetHTML();
$('#pScreen').addEventListener('scroll', e => phone.classList.toggle('compact', e.target.scrollTop > 60 && S.phoneLogged));
renderPhone(); renderTV(); fit(); drawViz();
addEventListener('resize', fit);
setInterval(() => {
  if (S.playing) {
    if (S.ad > 0) { S.ad = Math.max(0, S.ad - .25); }
    else { S.pos += .25; if (S.pos >= TR[S.cur].d) { if (S.repeat) S.pos = 0; else next(); } }
  }
  updateNow();
}, 250);
setInterval(() => {
  tickClock();
  if (!S.tvLogged) {
    S.qrExp--;
    if (S.qrExp <= 0) { S.qrSeed = (S.qrSeed * 7 + 13) % 9973; S.qrExp = 300; renderTV(); }
    else { const e = $('#qrexp'); if (e) e.textContent = fmt(S.qrExp); }
  }
}, 1000);
setTimeout(() => island(ic('shield'), `Ad blocker on · ${S.blocked} ads blocked`), 900);
