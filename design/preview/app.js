// Data, state, helpers, audio engine
const $ = s => document.querySelector(s), $$ = s => [...document.querySelectorAll(s)];
const esc = s => String(s).replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const fmt = s => { s = Math.max(0, Math.floor(s)); return Math.floor(s / 60) + ':' + String(s % 60).padStart(2, '0'); };

const IC = {
  home: 'M3 11l9-8 9 8M5 10v10h5v-6h4v6h5V10',
  discover: 'M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18zM15.5 8.5l-2 5-5 2 2-5z',
  library: 'M4 4v16M9 4v16M14 4l5 16',
  search: 'M10 3a7 7 0 1 0 0 14a7 7 0 1 0 0-14zM21 21l-5.2-5.2',
  settings: 'M4 6h9M17 6h3M15 4v4M4 12h3M11 12h9M9 10v4M4 18h11M19 18h1M17 16v4',
  play: 'M7 4.5v15l13-7.5z', pause: 'M6.5 4h4v16h-4zM13.5 4h4v16h-4z',
  next: 'M5 5v14l10-7zM16 5h2.5v14H16z', prev: 'M19 5v14L9 12zM5.5 5H8v14H5.5z',
  heart: 'M12 20s-7-4.5-9-9a5 5 0 0 1 9-3a5 5 0 0 1 9 3c-2 4.5-9 9-9 9z',
  x: 'M6 6l12 12M18 6L6 18', down: 'M6 9l6 6 6-6', chev: 'M9 6l6 6-6 6',
  history: 'M12 7v5l3 2M3.5 12a8.5 8.5 0 1 0 2.5-6M3 4v4h4',
  qr: 'M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h2v2h-2zM18 18h2v2h-2zM14 18h2M18 14h2',
  shield: 'M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6zM9 12l2 2 4-4',
  shieldoff: 'M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6zM4 4l16 16',
  tv: 'M3 7h18v12H3zM8 3l4 4 4-4', logout: 'M14 8V5H4v14h10v-3M9 12h12M18 9l3 3-3 3',
  cpu: 'M7 7h10v10H7zM10 3v4M14 3v4M10 17v4M14 17v4M3 10h4M3 14h4M17 10h4M17 14h4',
  shuffle: 'M3 7h4l10 10h4M3 17h4l3-3M14 10l3-3h4M18 4l3 3-3 3M18 14l3 3-3 3',
  repeat: 'M4 12V9a3 3 0 0 1 3-3h13M17 3l3 3-3 3M20 12v3a3 3 0 0 1-3 3H4M7 21l-3-3 3-3',
  cast: 'M3 18a3 3 0 0 1 3 3M3 14a7 7 0 0 1 7 7M3 10V5h18v14h-7', plus: 'M12 5v14M5 12h14',
  scan: 'M4 8V4h4M16 4h4v4M20 16v4h-4M8 20H4v-4M4 12h16', lock: 'M6 11h12v9H6zM8 11V8a4 4 0 0 1 8 0v3',
  check: 'M5 12l5 5L20 7', phone: 'M8 3h8v18H8zM11 18h2', cookie: 'M12 3a9 9 0 1 0 9 9 4 4 0 0 1-5-4 4 4 0 0 1-4-5zM8 11h.01M12 15h.01M15 17h.01',
  refresh: 'M20 11a8 8 0 1 0-2 6M20 4v7h-7', trash: 'M4 7h16M10 11v6M14 11v6M5 7l1 13h12l1-13M9 7V4h6v3',
};
const FILLED = new Set(['play', 'pause', 'next', 'prev']);
const ic = (n, fill) => `<svg class="i${fill || FILLED.has(n) ? ' f' : ''}" viewBox="0 0 24 24" aria-hidden="true"><path d="${IC[n]}"/></svg>`;

const TR = [
  {t:'Neon Tidal', a:'Aurora Vale', h:[265,320], d:214},
  {t:'Paper Satellites', a:'The Low Orbits', h:[200,160], d:187},
  {t:'Glasshouse', a:'Mira Kade', h:[175,230], d:201},
  {t:'Midnight Arcade', a:'Pixel Saints', h:[300,20], d:176},
  {t:'Slow Bloom', a:'Juniper and Ash', h:[340,40], d:233},
  {t:'Coastline FM', a:'Sunday Drivers', h:[30,190], d:198},
  {t:'Velvet Static', a:'Noor', h:[350,260], d:222},
  {t:'Afterglow District', a:'Kitsune Club', h:[15,280], d:205},
  {t:'Heliotrope', a:'Lumen', h:[280,210], d:189},
  {t:'Cold Brew Mornings', a:'Sola', h:[45,120], d:171},
  {t:'Low Tide Letters', a:'Harbor Lights', h:[195,250], d:208},
  {t:'Satellite Hearts', a:'Aurora Vale', h:[320,200], d:196},
];
const PL = [
  {t:'Liked songs', s:'248 songs', h:[255,300]}, {t:'Daily mix 1', s:'Aurora Vale, Noor and more', h:[20,330]},
  {t:'Chill vibes', s:'Playlist · 64 songs', h:[170,220]}, {t:'Gym', s:'Playlist · 41 songs', h:[350,30]},
  {t:'Late night drive', s:'Playlist · 88 songs', h:[230,280]}, {t:'Focus flow', s:'Playlist · 120 songs', h:[140,190]},
];
const DISC = [
  {t:'Discover weekly', s:'Fresh picks every Monday', h:[260,190]}, {t:'Release radar', s:'New from artists you follow', h:[200,320]},
  {t:'Time capsule', s:'Songs you used to love', h:[35,350]}, {t:'On repeat', s:'What you play most', h:[310,250]},
  {t:'Blend', s:'You and a friend', h:[150,40]},
];
const MOODS = [['Chill',190],['Party',320],['Focus',150],['Workout',10],['Sleep',240],['Indie',40],['Electronic',275],['R&B',340]];
const ARTISTS = [...new Set(TR.map(t => t.a))];

function art(h, seed = 0) {
  const [a, b] = h, x = (seed * 37 + 15) % 100, y = (seed * 53 + 25) % 100;
  const ring = seed % 3 === 0 ? `radial-gradient(circle at 50% 50%,transparent 28%,rgba(255,255,255,.18) 29%,transparent 31%,transparent 40%,rgba(255,255,255,.1) 41%,transparent 43%),` : '';
  const lines = seed % 3 === 1 ? `repeating-linear-gradient(${seed * 23}deg,rgba(255,255,255,.07) 0 2px,transparent 2px 14px),` : '';
  return `${ring}${lines}radial-gradient(circle at ${x}% ${y}%,hsl(${a} 92% 66%),transparent 55%),radial-gradient(circle at ${100 - x}% ${100 - y}%,hsl(${b} 92% 60%),transparent 60%),conic-gradient(from ${seed * 40}deg,hsl(${a} 70% 30%),hsl(${b} 70% 20%),hsl(${a} 70% 30%))`;
}

const LS = {
  get(k, d) { try { const v = localStorage.getItem('wv_' + k); return v == null ? d : JSON.parse(v); } catch (e) { return d; } },
  set(k, v) { try { localStorage.setItem('wv_' + k, JSON.stringify(v)); } catch (e) {} },
};

const S = {
  view: LS.get('view', 'both'), tab: 'home', cur: 0, pos: 37, playing: false, ad: 0, plays: 0, skips: 0,
  adblock: LS.get('adblock', true), blocked: LS.get('blocked', 14), engine: LS.get('engine', 'auto'),
  hist: LS.get('hist', [{k:'a', a:'Aurora Vale'}, {k:'t', i:2}, {k:'q', q:'lofi beats'}, {k:'t', i:6}, {k:'p', i:4}]),
  phoneLogged: true, tvLogged: false, liked: new Set([0, 2, 5]), sheet: null, q: '', from: 'Daily mix 1',
  tvSec: 'home', tvQ: '', tvFk: null, tvWeb: false, shuffle: false, repeat: false, device: 'phone',
  homeChip: 'All', libFilter: 'Playlists', qrSeed: 4821, qrExp: 300,
};

function itemInfo(h) {
  if (h.k === 't') { const t = TR[h.i]; return {title: t.t, sub: 'Song · ' + t.a, bg: art(t.h, h.i)}; }
  if (h.k === 'a') { const i = TR.findIndex(t => t.a === h.a); return {title: h.a, sub: 'Artist', bg: art(TR[i].h, i + 3), round: true}; }
  if (h.k === 'p') { const p = PL[h.i]; return {title: p.t, sub: 'Playlist', bg: art(p.h, h.i + 20)}; }
  return {title: h.q, sub: 'Search', icon: true};
}
function search(q) {
  q = q.toLowerCase().trim(); const out = [];
  if (!q) return out;
  ARTISTS.forEach(a => a.toLowerCase().includes(q) && out.push({k:'a', a}));
  TR.forEach((t, i) => (t.t + ' ' + t.a).toLowerCase().includes(q) && out.push({k:'t', i}));
  PL.forEach((p, i) => p.t.toLowerCase().includes(q) && out.push({k:'p', i}));
  return out;
}
function addHist(h) {
  const key = JSON.stringify(h);
  S.hist = [h, ...S.hist.filter(x => JSON.stringify(x) !== key)].slice(0, 20);
  LS.set('hist', S.hist);
}

// QR-looking code (decorative: the real app encodes the TV's local pairing URL)
function drawQR(c, seed) {
  if (!c) return;
  const ctx = c.getContext('2d'), N = 29, W = c.width, m = W / (N + 4);
  let r = seed || 1; const rnd = () => (r = (r * 16807) % 2147483647) / 2147483647;
  ctx.fillStyle = '#fff'; ctx.fillRect(0, 0, W, W); ctx.fillStyle = '#111';
  const inFinder = (x, y) => (x < 8 && y < 8) || (x > N - 9 && y < 8) || (x < 8 && y > N - 9);
  for (let y = 0; y < N; y++) for (let x = 0; x < N; x++) {
    if (inFinder(x, y)) continue;
    if (Math.abs(x - N / 2 + .5) < 4 && Math.abs(y - N / 2 + .5) < 4) continue;
    const on = (y === 6 || x === 6) ? (x + y) % 2 === 0 : rnd() > .52;
    if (on) ctx.fillRect((x + 2) * m, (y + 2) * m, m + .6, m + .6);
  }
  const fin = (x, y) => {
    ctx.fillStyle = '#111'; ctx.fillRect((x + 2) * m, (y + 2) * m, 7 * m, 7 * m);
    ctx.fillStyle = '#fff'; ctx.fillRect((x + 3) * m, (y + 3) * m, 5 * m, 5 * m);
    ctx.fillStyle = '#111'; ctx.fillRect((x + 4) * m, (y + 4) * m, 3 * m, 3 * m);
  };
  fin(0, 0); fin(N - 7, 0); fin(0, N - 7);
  const cx = W / 2, s = m * 6.4;
  const g = ctx.createConicGradient ? ctx.createConicGradient(3.5, cx, cx) : null;
  if (g) { ['#8b7bff', '#ff7ab6', '#ffb36b', '#6be3ff', '#8b7bff'].forEach((col, i) => g.addColorStop(i / 4, col)); }
  ctx.fillStyle = '#fff'; ctx.beginPath(); ctx.roundRect(cx - s / 2 - m * .6, cx - s / 2 - m * .6, s + m * 1.2, s + m * 1.2, m * 1.6); ctx.fill();
  ctx.fillStyle = g || '#8b7bff'; ctx.beginPath(); ctx.roundRect(cx - s / 2, cx - s / 2, s, s, m * 1.3); ctx.fill();
}

// Tiny generative synth so the play button actually makes music
let AC = null, M = null, AN = null, NOISE = null, timer = null, step = 0, nextT = 0;
const mtof = m => 440 * Math.pow(2, (m - 69) / 12);
function audioOn() {
  try {
    if (!AC) {
      AC = new (window.AudioContext || window.webkitAudioContext)();
      M = AC.createGain(); M.gain.value = 0;
      const comp = AC.createDynamicsCompressor();
      AN = AC.createAnalyser(); AN.fftSize = 128; AN.smoothingTimeConstant = .82;
      M.connect(comp); comp.connect(AN); AN.connect(AC.destination);
      NOISE = AC.createBuffer(1, AC.sampleRate * .2, AC.sampleRate);
      const d = NOISE.getChannelData(0); for (let i = 0; i < d.length; i++) d[i] = Math.random() * 2 - 1;
    }
    AC.resume();
    M.gain.cancelScheduledValues(AC.currentTime);
    M.gain.setTargetAtTime(.16, AC.currentTime, .15);
    if (!timer) { nextT = AC.currentTime + .05; timer = setInterval(sched, 50); }
  } catch (e) {}
}
function audioOff() {
  if (!AC) return;
  M.gain.cancelScheduledValues(AC.currentTime);
  M.gain.setTargetAtTime(0, AC.currentTime, .08);
  clearInterval(timer); timer = null;
}
function sched() {
  const spb = 60 / 96 / 2;
  while (nextT < AC.currentTime + .15) { note(step, nextT, spb); nextT += spb; step++; }
}
function voice(m, t, type, g, dur, cut = 2600) {
  const o = AC.createOscillator(), v = AC.createGain(), f = AC.createBiquadFilter();
  o.type = type; o.frequency.value = mtof(m); f.type = 'lowpass'; f.frequency.value = cut;
  v.gain.setValueAtTime(0.0001, t); v.gain.exponentialRampToValueAtTime(g, t + .015);
  v.gain.exponentialRampToValueAtTime(0.0001, t + dur);
  o.connect(f); f.connect(v); v.connect(M); o.start(t); o.stop(t + dur + .05);
}
function note(s, t, spb) {
  const root = 48 + (S.cur * 7) % 12;
  if (S.ad > 0) { if (s % 2 === 0) voice(root + 24 + [0, 4, 7, 12, 7, 4][(s / 2) % 6], t, 'square', .05, .18, 4000); return; }
  const cr = root + [0, 8, 5, 10][Math.floor(s / 16) % 4];
  voice(cr + 12 + [0, 7, 12, 15, 19, 15, 12, 7][s % 8], t, 'triangle', .09, .4);
  if (s % 16 === 0) [0, 3, 7, 10].forEach(n => voice(cr + n, t, 'sawtooth', .025, spb * 16, 900));
  if (s % 4 === 0) {
    voice(cr - 12, t, 'sine', .22, .5, 400);
    const o = AC.createOscillator(), v = AC.createGain();
    o.frequency.setValueAtTime(120, t); o.frequency.exponentialRampToValueAtTime(42, t + .14);
    v.gain.setValueAtTime(.5, t); v.gain.exponentialRampToValueAtTime(.0001, t + .32);
    o.connect(v); v.connect(M); o.start(t); o.stop(t + .35);
  }
  if (s % 2 === 1) {
    const n = AC.createBufferSource(), f = AC.createBiquadFilter(), v = AC.createGain();
    n.buffer = NOISE; f.type = 'highpass'; f.frequency.value = 7000;
    v.gain.setValueAtTime(.05, t); v.gain.exponentialRampToValueAtTime(.0001, t + .05);
    n.connect(f); f.connect(v); v.connect(M); n.start(t); n.stop(t + .06);
  }
}

// Visualizers (phone sheet, Dynamic Island, TV bar) share one analyser
let FD = null;
function drawViz() {
  requestAnimationFrame(drawViz);
  if (AN && S.playing) { FD = FD || new Uint8Array(AN.frequencyBinCount); AN.getByteFrequencyData(FD); }
  const now = Date.now();
  for (const c of $$('canvas.viz')) {
    if (!c.offsetParent) continue;
    const ctx = c.getContext('2d'), w = c.width, h = c.height, n = +c.dataset.n || 32;
    ctx.clearRect(0, 0, w, h);
    const bw = w / n * .62, gap = w / n;
    ctx.fillStyle = getComputedStyle(c).getPropertyValue('--acc') || '#fff';
    for (let i = 0; i < n; i++) {
      let v = .05;
      if (S.playing) v = FD ? FD[Math.floor(2 + i * (FD.length * .6) / n)] / 255 : .25 + .2 * Math.sin(now / 250 + i);
      const bh = Math.max(bw, v * h);
      ctx.beginPath(); ctx.roundRect(i * gap + (gap - bw) / 2, (h - bh) / 2, bw, bh, bw / 2); ctx.fill();
    }
  }
}
