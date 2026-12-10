// Checks "Part 0" of app/src/main/assets/wavelet.js: the functions it adds on an old WebView.
// A current Chromium has them all, so each one is taken away first, the script is run, and the
// stand-in's answers are compared with what the real function gave for the same input.
//
//   cd tests/page-script && npm install && node test_fill.js
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');

const SRC = process.env.WAVELET_JS || path.join(__dirname, '..', '..', 'app', 'src', 'main', 'assets', 'wavelet.js');

// Runs in the page, once with the browser's own functions and once with the stand-ins.
const CASES = `async function cases() {
  var out = {};
  var run = async function (name, fn) {
    try { out[name] = JSON.stringify(await fn()); } catch (e) { out[name] = 'threw ' + e.name; }
  };
  var sets = function (s) { return Array.from(s).sort(); };
  var a = [3, 1, 2], A = new Set([1, 2, 3]), B = new Set([3, 4]);
  await run('findLast', function () { return [a.findLast(function (x) { return x < 3; }), a.findLastIndex(function (x) { return x > 5; })]; });
  await run('toReversed', function () { return [a.toReversed(), a]; });
  await run('toSorted', function () { return [a.toSorted(), a.toSorted(function (x, y) { return y - x; }), a]; });
  await run('toSorted bad', function () { return a.toSorted(1); });
  await run('toSpliced', function () { return [a.toSpliced(1, 1, 'x', 'y'), a.toSpliced(0, 0), a]; });
  await run('with', function () { return [a.with(-1, 9), a.with(0, 7), a]; });
  await run('with out of range', function () { return a.with(3, 0); });
  await run('typed', function () {
    var t = new Uint8Array([3, 1, 2]);
    return [Array.from(t.toReversed()), Array.from(t.toSorted()), Array.from(t.with(1, 5)), Array.from(t), t.toSorted() instanceof Uint8Array];
  });
  await run('fromAsync', async function () {
    return [
      await Array.fromAsync([1, Promise.resolve(2), 3]),
      await Array.fromAsync(new Set([1, 2]), function (x, i) { return x * 10 + i; }),
      await Array.fromAsync({ length: 2, 0: 'a', 1: 'b' }),
    ];
  });
  await run('fromAsync fails', function () { return Array.fromAsync([Promise.reject(new RangeError('no'))]); });
  await run('wellFormed', function () {
    return ['ab\\uD83D\\uDE00'.isWellFormed(), 'ab\\uD83D'.isWellFormed(), '\\uDE00x'.isWellFormed(),
      'ab\\uD83Dc\\uDE00\\uD83D\\uDE00'.toWellFormed(), 'plain'.toWellFormed()];
  });
  await run('groupBy', function () {
    var g = Object.groupBy([1, 2, 3, 4], function (x, i) { return x % 2 ? 'odd' : 'even' + (i > 2 ? '!' : ''); });
    var m = Map.groupBy([1, 2, 3], function (x) { return x % 2; });
    return [g, Object.getPrototypeOf(g) === null, Array.from(m)];
  });
  await run('withResolvers', async function () {
    var r = Promise.withResolvers(), q = Promise.withResolvers();
    r.resolve(5); q.reject(new Error('x'));
    return [await r.promise, await q.promise.then(null, function (e) { return e.message; }), r.promise instanceof Promise];
  });
  await run('try', async function () {
    return [await Promise.try(function (x, y) { return x + y; }, 1, 2), await Promise.try(function () { throw new Error('t'); }).then(null, function (e) { return e.message; })];
  });
  await run('sets', function () {
    return [sets(A.union(B)), sets(A.intersection(B)), sets(A.difference(B)), sets(A.symmetricDifference(B)),
      new Set([1]).isSubsetOf(A), A.isSubsetOf(B), A.isSupersetOf(new Set([2, 3])), A.isSupersetOf(B),
      A.isDisjointFrom(new Set([9])), A.isDisjointFrom(B), sets(A), sets(A.union(new Map([[7, 1]])))];
  });
  await run('url', function () {
    return [URL.canParse('https://a.b/c'), URL.canParse('/c'), URL.canParse('/c', 'https://a.b'), URL.canParse('::'),
      URL.parse('x', 'https://a.b/').href, URL.parse('::')];
  });
  await run('signal', async function () {
    var c = new AbortController(), d = new AbortController();
    var any = AbortSignal.any([c.signal, d.signal]), before = any.aborted;
    d.abort('why');
    var gone = AbortSignal.any([c.signal, d.signal]);
    var threw = '';
    try { any.throwIfAborted(); } catch (e) { threw = String(e); }
    var t = AbortSignal.timeout(20);
    await new Promise(function (r) { setTimeout(r, 80); });
    return [before, any.aborted, any.reason, gone.aborted, gone.reason, threw, t.aborted, t.reason.name];
  });
  await run('storage access', async function () { return [await document.hasStorageAccess(), typeof document.requestStorageAccess]; });
  await run('yield', async function () { return [await scheduler.yield()]; });
  await run('html', function () {
    var d = document.createElement('div');
    d.setHTMLUnsafe('<b>x</b><i>y</i>');
    return [d.children.length, d.textContent, Document.parseHTMLUnsafe('<p id="q">z</p>').getElementById('q').textContent];
  });
  await run('transfer', function () {
    var b = new Uint8Array([1, 2, 3, 4]).buffer;
    return [Array.from(new Uint8Array(b.transfer(6))), Array.from(new Uint8Array(new Uint8Array([1, 2, 3]).buffer.transfer(2))),
      new Uint8Array([9]).buffer.transferToFixedLength().byteLength];
  });
  await run('stream', async function () {
    var make = function () { return new ReadableStream({ start: function (c) { c.enqueue('a'); c.enqueue('b'); c.close(); } }); };
    var got = [], it = make()[Symbol.asyncIterator](), r;
    while (!(r = await it.next()).done) got.push(r.value);
    var s = make(), first = await s.values().next();
    return [got, first.value, typeof s.values];
  });
  await run('bodies', async function () {
    var r = Response.json({ a: 1 }, { status: 201 });
    return [r.status, r.headers.get('content-type'), await r.json(), Array.from(await new Blob(['hi']).bytes()), Array.from(await new Response('ok').bytes())];
  });
  await run('locale', function () { var l = new Intl.Locale('en-GB'); return [l.getWeekInfo().firstDay, l.getTextInfo().direction, l.getHourCycles()]; });
  await run('symbols', function () { return [typeof Symbol.dispose, typeof Symbol.asyncDispose]; });
  return out;
}`;

// Takes away everything Part 0 knows how to add. Returns what the browser had, for the summary.
const STRIP = `(function () {
  var had = [];
  var drop = function (obj, names) {
    names.forEach(function (n) {
      if (!obj || !(n in obj)) return;
      had.push(typeof n === 'symbol' ? n.toString() : n);
      delete obj[n];
    });
  };
  drop(Array.prototype, ['findLast', 'findLastIndex', 'toReversed', 'toSorted', 'toSpliced', 'with']);
  drop(Object.getPrototypeOf(Int8Array.prototype), ['toReversed', 'toSorted', 'with']);
  drop(Array, ['fromAsync']);
  drop(String.prototype, ['isWellFormed', 'toWellFormed']);
  drop(Object, ['groupBy']); drop(Map, ['groupBy']);
  drop(Promise, ['withResolvers', 'try']);
  drop(Set.prototype, ['union', 'intersection', 'difference', 'symmetricDifference', 'isSubsetOf', 'isSupersetOf', 'isDisjointFrom']);
  drop(URL, ['canParse', 'parse']);
  drop(AbortSignal, ['any', 'timeout']); drop(AbortSignal.prototype, ['throwIfAborted']);
  drop(Document.prototype, ['hasStorageAccess', 'requestStorageAccess']);
  drop(Object.getPrototypeOf(window.scheduler), ['yield']);
  drop(HTMLElement.prototype, ['showPopover', 'hidePopover', 'togglePopover']);
  drop(Element.prototype, ['setHTMLUnsafe']); drop(Document, ['parseHTMLUnsafe']);
  drop(ArrayBuffer.prototype, ['transfer', 'transferToFixedLength']);
  drop(ReadableStream.prototype, ['values', Symbol.asyncIterator]);
  drop(Response, ['json']);
  drop(Blob.prototype, ['bytes']); drop(Response.prototype, ['bytes']); drop(Request.prototype, ['bytes']);
  // Old browsers have these as properties (weekInfo), new ones as functions (getWeekInfo()): turn the clock back.
  ['Calendars', 'Collations', 'HourCycles', 'NumberingSystems', 'TextInfo', 'TimeZones', 'WeekInfo'].forEach(function (n) {
    var LP = Intl.Locale.prototype, fn = LP['get' + n];
    if (typeof fn !== 'function') return;
    Object.defineProperty(LP, n.charAt(0).toLowerCase() + n.slice(1), { get: function () { return fn.call(this); }, configurable: true });
    drop(LP, ['get' + n]);
  });
  return had;
})()`;

(async () => {
  const source = fs.readFileSync(SRC, 'utf8');
  let failed = 0;
  const check = (name, ok, detail) => {
    if (!ok) failed++;
    console.log((ok ? 'ok   ' : 'FAIL ') + name + (ok || !detail ? '' : '\n       ' + detail));
  };

  const browser = await chromium.launch();
  const page = await (await browser.newContext()).newPage();
  // Not a Spotify address: only Part 0 and the spoof run, which is all this test is about.
  await page.route('**/*', (route) => route.fulfill({ contentType: 'text/html', body: '<!doctype html><title>t</title><body></body>' }));

  await page.goto('https://accounts.spotify.com/');
  await page.evaluate(source);
  check('a current browser gets nothing added', (await page.evaluate('window.__wvFill.length')) === 0, await page.evaluate('window.__wvFill.join()'));
  const real = await page.evaluate('(' + CASES + ')()');

  await page.goto('https://accounts.spotify.com/again');
  const had = await page.evaluate(STRIP);
  await page.evaluate(source);
  const added = await page.evaluate('window.__wvFill');
  check('every function taken away was put back', added.length === had.length, `taken ${had.length}, added ${added.length}: ${added.join(', ')}`);
  const mine = await page.evaluate('(' + CASES + ')()');

  for (const name of Object.keys(real)) {
    // A browser too old for one of these can't say what is right; nothing to compare then.
    if (/^threw TypeError/.test(real[name]) && !/bad|range|fails/.test(name)) { console.log('skip ' + name + ' (this browser lacks it)'); continue; }
    check(name, real[name] === mine[name], `browser: ${real[name]}\n       stand-in: ${mine[name]}`);
  }
  // Not comparable with a real one: a popover on a page nobody sees only has to not throw.
  check('popover calls do nothing', await page.evaluate(`(function () {
    var d = document.createElement('div'); document.body.appendChild(d);
    d.showPopover(); d.hidePopover(); return d.togglePopover() === false;
  })()`));
  check('running the script twice adds nothing twice', await page.evaluate((src) => {
    const before = window.__wvFill.length, f = Array.prototype.toSorted;
    (0, eval)(src);
    return window.__wvFill.length === before && Array.prototype.toSorted === f;
  }, source));

  await browser.close();
  console.log(failed ? `\n${failed} failed` : '\nall passed');
  process.exit(failed ? 1 : 0);
})();
