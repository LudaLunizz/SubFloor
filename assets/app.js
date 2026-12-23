'use strict';
const $ = id => document.getElementById(id);
const KEY = 'subfloor-areas';
const COLORS = { solid: '#3fae6a', possible: '#e8a33d', likely: '#e0533d', hold: '#555' };
const LINE = { solid: '#3fae6a', possible: '#e8a33d', likely: '#e0533d', hold: '#aaaaaa' }; // hold grey is too dark for a line
const LABEL = { solid: 'sounds solid', possible: 'possibly hollow', likely: 'likely hollow', hold: 'unsure (hold)' };
const REF = '#4ea1e8';

const N = 9; // taps per tile: the 3x3 positions of POS
const fresh = (name, surface = 'floor') => ({ id: Date.now().toString(36), name, surface, created: new Date().toISOString(), rows: 6, cols: 6, spacing: 300,
  ref: [], refLocked: false, cells: {}, rej: {}, photos: [], cur: [0, 0] });
let A;
try { A = JSON.parse(localStorage[KEY]); } catch (e) { A = null; }
if (!A || !A.areas) {
  let old; // 0.1.x kept one project under 'subfloor': it becomes the first area (the old key stays as a backup)
  try { old = JSON.parse(localStorage.subfloor); } catch (e) { old = null; }
  const p = old && old.id ? Object.assign({ name: 'Area 1', rej: {}, photos: [] }, old) : fresh('Area 1');
  A = { cur: p.id, areas: { [p.id]: p }, v: old && old.id ? 0 : 3 }; // a new install has nothing to move
}
// 0.2.0 kept the files in taps/<id>/ and photos/<id>/ (Main.migrate() moved them): now every area has one folder
if (!A.v) {
  for (const p of Object.values(A.areas)) {
    p.dir = p.id;
    const tap = t => { t.wav = t.wav.replace(/^([^/]+)\//, '$1/taps/'); };
    p.ref.forEach(tap); Object.values(p.cells).forEach(a => a.forEach(tap));
    p.photos = p.photos.map(f => f.replace(/^photos\/([^/]+)\//, '$1/photos/'));
  }
  A.v = 3;
}
let P = A.areas[A.cur];
const store = () => { localStorage[KEY] = JSON.stringify(A); };
store();

let screen = 'setup', sel = null, armed = false;
const colName = c => (c >= 26 ? String.fromCharCode(64 + Math.floor(c / 26)) : '') + String.fromCharCode(65 + c % 26);
const name = (r, c) => colName(c) + (r + 1);
const key = (r, c) => r + ',' + c;
const rc = k => k.split(',').map(Number);
const row = t => [t.rLf, t.fPeak, t.centroid, t.t20];
const info = () => JSON.parse(Phone.info());
const esc = s => String(s).replace(/[&<>"']/g, c => '&#' + c.charCodeAt(0) + ';');
const scoreOf = (p, taps) => JSON.parse(Phone.score(JSON.stringify(p.ref.map(row)), JSON.stringify(taps.map(row))));
const fmtScore = s => s.score == null ? '–' : s.score.toFixed(1);
/** The area's folder under files/: fixed at the first file, so renaming the area later does not lose it. */
const D = p => {
  if (!p.dir) {
    const d = stamp() + '-' + (p.name.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '') || 'area');
    p.dir = Object.values(A.areas).some(o => o.dir === d) ? d + '-' + p.id : d;
    store();
  }
  return p.dir;
};
const measured = p => Object.keys(p.cells).filter(k => p.cells[k].length);
const surf = p => p.surface || 'floor'; // areas from before 0.4.0 are floors
// report wording per surface; the floor text is the one 0.3.x printed
const WORDS = {
  floor: { title: 'Tap test of the floor tiles', vs: 'the solid reference tiles', a1: 'A1 = top-left corner', refAs: 'tiles taken as solid',
    intro: 'Tapping a tile and listening is the usual way to find tiles that are not fully stuck to the floor below. A tile with a void or loose mortar under it sounds hollow',
    grid: 'A grid was marked on the floor. Each grid point (one tile)', ref: 'tiles taken to be well bonded',
    like: 'the reference tiles, in the way tiles with a void underneath do', one: 'A hollow tile', many: 'Hollow tiles',
    limits: 'Other layers under a tile, such as a soft underlay, can also sound hollow. Lifting one marked tile, or a check by a tiler, confirms the cause.' },
  wall: { title: 'Tap test of the wall', vs: 'the solid reference', a1: 'A1 = top-left corner as you face the wall', refAs: 'parts of the wall taken as solid',
    intro: 'Tapping a wall and listening is the usual way to find tiles, stones or plaster that are not fully stuck to the wall behind them. A spot with a void or loose mortar behind it sounds hollow',
    grid: 'A grid was marked on the wall. Each grid point (one tile, stone or patch of plaster)', ref: 'parts of the same wall taken to be solid',
    like: 'the reference, in the way a tile, stone or plaster with a void behind it does', one: 'A hollow spot', many: 'Hollow spots',
    limits: 'No depth limit has been proven, and old tests suggest a tap only reaches the first few centimetres: a cavity deep inside a thick wall can sound solid. Plasterboard on adhesive dabs or battens, stud walls, flues, pipes and sockets can also sound hollow. Opening one marked spot, or a check by a builder, confirms the cause.' },
};
const words = p => WORDS[surf(p)];

function show(s) {
  screen = s;
  document.querySelectorAll('nav button').forEach(b => b.classList.toggle('on', b.dataset.s === s));
  document.querySelectorAll('section').forEach(x => x.classList.toggle('on', x.id === s));
  idle();
}

/** Where the next tap's WAV goes (under files/), or '' when this screen takes no taps. */
const label = () => screen === 'cal' && !P.refLocked ? D(P) + '/taps/ref' : screen === 'measure' && P.refLocked ? D(P) + '/taps/' + name(P.cur[0], P.cur[1]) : '';
const relisten = () => Phone.listen(armed ? label() : '');
const setBadge = (text, cls) => { for (const id of ['calBadge', 'mBadge']) { $(id).className = 'badge ' + (cls || ''); $(id).textContent = text; } };
/** Not listening: every tap is started with its own press of Start, so the room only has to be quiet for that one tap. */
function idle() { armed = false; relisten(); setBadge('press Start'); render(); }
function toggle() { if (armed || !label()) return idle(); armed = true; relisten(); setBadge('wait…'); render(); }

// 3x3 positions on a tile, in a snake so the hand never jumps: row 1 left to right, row 2 right to left, row 3 left to right
const POS = [[0, 0], [1, 0], [2, 0], [2, 1], [1, 1], [0, 1], [0, 2], [1, 2], [2, 2]];
const POSN = ['top-left corner', 'top edge, middle', 'top-right corner', 'right edge, middle', 'middle', 'left edge, middle', 'bottom-left corner', 'bottom edge, middle', 'bottom-right corner'];
function tileGuide(n) {
  const i = n % N;
  let g = '<svg viewBox="0 0 90 90" width="90" height="90"><rect x=".5" y=".5" width="89" height="89" rx="6" fill="#15191e" stroke="#2c333b"/>';
  POS.forEach(([c, r], j) => {
    g += `<circle cx="${15 + 30 * c}" cy="${15 + 30 * r}" r="11" fill="${j === i ? '#4ea1e8' : j < i ? '#24313d' : '#1b2026'}" stroke="${j === i ? '#fff' : '#2c333b'}" stroke-width="${j === i ? 2.5 : 1}"/>`
      + `<text x="${15 + 30 * c}" y="${19 + 30 * r}" font-size="12" text-anchor="middle" fill="${j === i ? '#06121d' : '#8b97a3'}">${j + 1}</text>`;
  });
  return `<div class="guide">${g}</svg><div><b>Tap ${i + 1} of ${N}</b><br>${POSN[i]}</div></div>`;
}

/** Takes back the newest good tap of this screen (the recording stays on the phone), one step per press, newest first. */
function undo() {
  const pools = screen === 'cal' ? [['ref', P.ref]] : Object.keys(P.cells).map(k => [k, P.cells[k]]);
  const last = pools.filter(([, a]) => a.length).sort((x, y) => stampOf(y[1][y[1].length - 1].wav) - stampOf(x[1][x[1].length - 1].wav))[0];
  if (!last) return;
  last[1].pop();
  if (screen === 'measure') { if (!last[1].length) delete P.cells[last[0]]; P.cur = rc(last[0]); }
  store(); idle();
}

// ---------- events from Main.java ----------
window.onTap = t => {
  // the WAV is already saved; if the page moved on (other cell, Stop, Lock) while it was written, don't count it anywhere
  if (!armed || !t.wav.startsWith(label() + '/')) { if (armed) idle(); return; }
  armed = t.armed; // false after every tap: the next one needs Start again (only the emulator test keeps listening)
  setBadge(t.ok ? `good tap, peak ${Math.round(t.fPeak)} Hz` : t.why, t.ok ? 'ok' : 'no');
  drawSpec(screen === 'cal' ? $('calSpec') : $('mSpec'), t.spec);
  const k = screen === 'cal' ? 'ref' : key(P.cur[0], P.cur[1]);
  if (!t.ok) { P.rej[k] = (P.rej[k] || 0) + 1; store(); render(); return; }
  const keep = { rLf: t.rLf, fPeak: t.fPeak, centroid: t.centroid, t20: t.t20, snr: t.snr, wav: t.wav };
  if (screen === 'cal') P.ref.push(keep);
  else if (screen === 'measure') {
    (P.cells[k] = P.cells[k] || []).push(keep);
    if (P.cells[k].length >= N) {
      if (!nextCell()) { store(); show('map'); return; } // every cell done
      relisten();
    }
  }
  store();
  render();
};
window.onLevel = db => { $('calNoise').textContent = $('mNoise').textContent = `room ${db} dBFS`; };
window.onMic = ok => { if (!ok) alert('SubFloor needs the microphone to hear the taps.'); render(); };
window.onReady = () => { if (armed) setBadge('tap now', 'go'); };
window.onArm = (on, why) => { if (!on) { idle(); if (why) setBadge(why, 'no'); } }; // the app was left, or the mic did not start
let saving = false; // one save at a time: two in the same minute would share a file name
window.onSaved = (ok, rel) => { saving = false; $('saved').textContent = ok ? `Saved: ${rel} (on the phone under Android/data/tech.subfloor/files/)` : 'Not saved.'; };
window.onPhotos = (dir, list) => {
  const p = Object.values(A.areas).find(a => a.dir === dir);
  if (p) { p.photos.push(...list); store(); render(); }
};

/** false when every cell has its taps */
function nextCell() {
  const n = P.rows * P.cols;
  for (let i = 1; i < n; i++) {
    const j = (P.cur[0] * P.cols + P.cur[1] + i) % n, r = Math.floor(j / P.cols), c = j % P.cols;
    if ((P.cells[key(r, c)] || []).length < N) { P.cur = [r, c]; return true; }
  }
  return false;
}

// ---------- live drawing (canvas) ----------
function fit(cv, h) {
  const d = devicePixelRatio || 1, w = cv.clientWidth;
  cv.width = w * d; cv.height = h * d; cv.style.height = h + 'px';
  const g = cv.getContext('2d'); g.setTransform(d, 0, 0, d, 0, 0);
  return [g, w, h];
}

function drawSpec(cv, spec) {
  const [g, w, h] = fit(cv, 160), lx = f => 30 + (w - 34) * Math.log(f / 80) / Math.log(100);
  g.fillStyle = '#8b97a3'; g.font = '11px sans-serif'; g.strokeStyle = '#2c333b';
  for (const [f, t] of [[100, '100'], [300, '300'], [1000, '1k'], [3000, '3k'], [8000, '8k']]) {
    g.beginPath(); g.moveTo(lx(f), 0); g.lineTo(lx(f), h - 16); g.stroke(); g.fillText(t, lx(f) - 8, h - 3);
  }
  for (const db of [0, -20, -40, -60]) g.fillText(db, 0, 10 + (h - 30) * -db / 60);
  if (!spec) return;
  g.strokeStyle = '#4ea1e8'; g.lineWidth = 2; g.beginPath();
  spec.forEach((v, j) => {
    const x = 30 + (w - 34) * (j + 0.5) / spec.length, y = 6 + (h - 30) * Math.min(1, -v / 60);
    j ? g.lineTo(x, y) : g.moveTo(x, y);
  });
  g.stroke();
}

/** Measure grid: number = good taps so far. */
function drawGrid(cv) {
  const W = cv.clientWidth, cs = Math.max(18, Math.min(64, Math.floor((W - 24) / P.cols)));
  const [g] = fit(cv, cs * P.rows + 20);
  cv.cs = cs;
  g.font = '11px sans-serif'; g.textAlign = 'center'; g.textBaseline = 'middle';
  for (let c = 0; c < P.cols; c++) { g.fillStyle = '#8b97a3'; g.fillText(colName(c), 24 + c * cs + cs / 2, 8); }
  for (let r = 0; r < P.rows; r++) {
    g.fillStyle = '#8b97a3'; g.fillText(r + 1, 10, 20 + r * cs + cs / 2);
    for (let c = 0; c < P.cols; c++) {
      const x = 24 + c * cs, y = 20 + r * cs, n = (P.cells[key(r, c)] || []).length;
      g.fillStyle = n >= N ? '#24313d' : '#111417'; g.fillRect(x + 1, y + 1, cs - 2, cs - 2);
      if (P.cur[0] === r && P.cur[1] === c) { g.strokeStyle = '#fff'; g.lineWidth = 3; g.strokeRect(x + 2.5, y + 2.5, cs - 5, cs - 5); g.lineWidth = 1; }
      g.fillStyle = '#e8ecef'; g.fillText(n || '', x + cs / 2, y + cs / 2);
    }
  }
}

function cellAt(cv, e) {
  const b = cv.getBoundingClientRect(), c = Math.floor((e.clientX - b.left - 24) / cv.cs), r = Math.floor((e.clientY - b.top - 20) / cv.cs);
  return r >= 0 && c >= 0 && r < P.rows && c < P.cols ? [r, c] : null;
}

// ---------- evidence charts: SVG strings, the same on the phone and in the report ----------
const med = a => { const s = [...a].sort((x, y) => x - y), n = s.length; return n % 2 ? s[n >> 1] : (s[n / 2 - 1] + s[n / 2]) / 2; };
const TAPS = {}; // wav -> analysis of the saved file (+ sha256), or null if the file is gone
const an = w => w in TAPS ? TAPS[w] : (TAPS[w] = JSON.parse(Phone.tap(w)));
const LOGT = [0.1, 0.2, 0.5, 1, 2, 5, 10, 20, 50, 100, 200, 500, 1000, 2000, 5000, 10000];
const kHz = v => v >= 1000 ? v / 1000 + 'k' : '' + v;
const logTicks = (lo, hi, f = String) => LOGT.filter(v => v >= lo && v <= hi).map(v => [v, f(v)]);
const linTicks = (lo, hi, n) => Array.from({ length: n + 1 }, (_, i) => lo + (hi - lo) * i / n).map(v => [v, '' + +v.toPrecision(3)]);
const NICE = [2, 3, 5, 10, 15, 20, 30, 50, 75, 100, 150, 200];
const specPts = s => s.map((v, j) => [80 * 100 ** ((j + 0.5) / s.length), v]); // Dsp.logSpectrum bins: 80..8000 Hz

function axis(a, p0, p1) {
  const f = a.log ? Math.log : v => v, lo = f(a.min), hi = f(a.max);
  return v => (p0 + (p1 - p0) * (Math.min(hi, Math.max(lo, f(v))) - lo) / (hi - lo)).toFixed(1);
}

/** o = { h, x: {min, max, log, ticks, label}, y: {...}, lines: [{p: [[x, y]...], c, w, o, fill}], dots: [[x, y, colour]] } */
function chart(o) {
  const W = 340, H = o.h || 190, L = 44, R = 8, T = 8, B = 30, sx = axis(o.x, L, W - R), sy = axis(o.y, H - B, T);
  let s = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${W} ${H}" width="100%" font-family="sans-serif" font-size="10"><rect width="${W}" height="${H}" rx="4" fill="#15191e"/>`;
  for (const [v, t] of o.x.ticks) s += `<line x1="${sx(v)}" x2="${sx(v)}" y1="${T}" y2="${H - B}" stroke="#2c333b"/><text x="${sx(v)}" y="${H - B + 12}" fill="#8b97a3" text-anchor="middle">${t}</text>`;
  for (const [v, t] of o.y.ticks) s += `<line x1="${L}" x2="${W - R}" y1="${sy(v)}" y2="${sy(v)}" stroke="#2c333b"/><text x="${L - 4}" y="${+sy(v) + 3}" fill="#8b97a3" text-anchor="end">${t}</text>`;
  s += `<text x="${(L + W - R) / 2}" y="${H - 4}" fill="#8b97a3" text-anchor="middle">${o.x.label}</text>`;
  if (o.y.label) s += `<text transform="translate(10 ${(T + H - B) / 2}) rotate(-90)" fill="#8b97a3" text-anchor="middle">${o.y.label}</text>`;
  for (const l of o.lines || []) {
    const pts = l.p.map(([a, b]) => sx(a) + ',' + sy(b)).join(' ');
    s += l.fill ? `<polygon points="${pts}" fill="${l.c}" fill-opacity="${l.o || 0.9}"/>`
      : `<polyline points="${pts}" fill="none" stroke="${l.c}" stroke-width="${l.w || 2.5}" stroke-opacity="${l.o || 1}" stroke-linejoin="round"/>`;
  }
  for (const [a, b, c] of o.dots || []) s += `<circle cx="${sx(a)}" cy="${sy(b)}" r="2.6" fill="${c}" fill-opacity=".8"/>`;
  return s + '</svg>';
}

/** per-point median of curves on one shared x grid (decay curves end at different lengths) */
function medCurve(cs) {
  const out = [];
  for (let i = 0; ; i++) {
    const have = cs.filter(c => c.length > i);
    if (!have.length || have.length * 2 < cs.length) return out;
    out.push([have[0][i][0], med(have.map(c => c[i][1]))]);
  }
}

const closest = (taps, v) => taps.reduce((b, t) => Math.abs(t.t20 - v) < Math.abs(b.t20 - v) ? t : b);
const stampOf = w => +String(w).split('/').pop().split(/[-.]/)[0] || 0; // WAV name = ms since 1970
const day = ms => new Date(ms).toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' });
const hm = ms => new Date(ms).toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit' });
function when(ts) {
  if (!ts.length) return '';
  const a = Math.min(...ts), b = Math.max(...ts);
  return day(a) === day(b) ? `${day(a)} ${hm(a)}${hm(b) !== hm(a) ? '–' + hm(b) : ''}` : `${day(a)} ${hm(a)} – ${day(b)} ${hm(b)}`;
}

const FEATS = ['rLf', 'fPeak', 'centroid', 't20'];
const NAMES = { rLf: 'Low-band share (80–800 Hz)', fPeak: 'Peak frequency', centroid: 'Spectral centroid', t20: 'Ring-down time (20 dB)' };
const fmt = { rLf: v => v.toFixed(3), fPeak: v => Math.round(v) + ' Hz', centroid: v => Math.round(v) + ' Hz', t20: v => +(v * 1000).toPrecision(3) + ' ms' };
const pct = (c, r) => (c >= r ? '+' : '−') + Math.abs(Math.round(100 * (c / r - 1))) + ' %';
const DIFF = { rLf: (c, r) => (c >= r ? '+' : '−') + Math.abs(c - r).toFixed(2), fPeak: pct, centroid: pct, t20: (c, r) => (c / r).toFixed(1) + '×' };

function says(w, nm, cm, rm) {
  const ring = cm[3] / rm[3], pitch = cm[1] / rm[1];
  const rt = ring >= 1.15 ? `rings ${ring.toFixed(1)}× as long` : ring <= 0.87 ? `rings ${(1 / ring).toFixed(1)}× shorter` : 'rings about as long';
  const pt = pitch <= 0.9 ? `${Math.round(100 * (1 - pitch))} % lower` : pitch >= 1.1 ? `${Math.round(100 * (pitch - 1))} % higher` : 'about the same';
  return `Compared with ${w.vs}, ${nm} ${rt}, and its main pitch is ${pt}.`;
}

/** One grid point: result, numbers next to the reference, and (full) waveform, decay and spectrum graphs from its recordings. */
function cellBlock(p, k, phone, full) {
  const nm = name(...rc(k)), taps = p.cells[k] || [], s = scoreOf(p, taps), col = LINE[s.label];
  let h = `<h3><span class="sw" style="background:${COLORS[s.label]}"></span>${nm} · ${LABEL[s.label]}</h3>`;
  h += `<p class="dim">${taps.length} good taps${p.rej[k] ? `, ${p.rej[k]} rejected` : ''} · ${when(taps.map(t => stampOf(t.wav)))} · score ${fmtScore(s)}`
    + `${s.agree != null ? ` · ${Math.round(100 * s.agree)} % of taps agree` : ''}${s.why ? ' · ' + esc(s.why) : ''}</p>`;
  if (!p.ref.length) return h;
  const rm = FEATS.map(f => med(p.ref.map(t => t[f]))), cm = s.med;
  const nums = `<p class="say">${says(words(p), nm, cm, rm)}</p><table><tr><th></th><th>${nm}</th><th>reference</th><th></th></tr>`
    + FEATS.map((f, i) => `<tr><td>${NAMES[f]}</td><td>${fmt[f](cm[i])}</td><td>${fmt[f](rm[i])}</td><td>${DIFF[f](cm[i], rm[i])}</td></tr>`).join('') + '</table>';
  if (!full) return h + nums;
  const ca = taps.map(t => an(t.wav)).filter(Boolean), ra = p.ref.map(t => an(t.wav)).filter(Boolean);
  if (!ca.length || !ra.length) return h + nums + '<p class="dim">Its recordings or the reference recordings are missing or unreadable: no graphs.</p>';
  const W = NICE.find(v => v >= 3 * Math.max(cm[3], rm[3]) * 1000 + 1) || 200; // ms shown: 3 ring-downs
  const tc = closest(taps, cm[3]), tr = closest(p.ref, rm[3]); // the most typical tap of each
  const lane = (t, y0) => {
    const a = an(t.wav), w = a ? JSON.parse(Phone.wave(t.wav, a.on, W + 1, 260)) : [], x = i => (W + 1) * i / w.length - 1;
    return w.map(([, hi], i) => [x(i), y0 + hi]).concat(w.map(([lo], i) => [x(i), y0 + lo]).reverse());
  };
  const wave = chart({ h: 125, x: { min: -1, max: W, ticks: linTicks(0, W, 4), label: 'time after the tap (ms)' },
    y: { min: -2.25, max: 2.25, ticks: [[1.1, 'ref'], [-1.1, nm]] },
    lines: [{ p: lane(tr, 1.1), c: REF, fill: true }, { p: lane(tc, -1.1), c: col, fill: true }] });
  const decay = chart({ h: 135, x: { min: 0, max: W, ticks: linTicks(0, W, 4), label: 'time after the tap (ms)' },
    y: { min: -40, max: 0, ticks: [0, -10, -20, -30, -40].map(v => [v, v]), label: 'sound left (dB)' },
    lines: [...ca.map(a => ({ p: a.decay, c: col, w: 1, o: 0.35 })), { p: medCurve(ra.map(a => a.decay)), c: REF }, { p: medCurve(ca.map(a => a.decay)), c: col }] });
  const spec = chart({ h: 135, x: { min: 80, max: 8000, log: true, ticks: logTicks(80, 8000, kHz), label: 'pitch (Hz)' },
    y: { min: -60, max: 0, ticks: [0, -20, -40, -60].map(v => [v, v]), label: 'level (dB)' },
    lines: [...ca.map(a => ({ p: specPts(a.spec), c: col, w: 1, o: 0.35 })),
      { p: medCurve(ra.map(a => specPts(a.spec))), c: REF }, { p: medCurve(ca.map(a => specPts(a.spec))), c: col }] });
  h += `<div class="two"><div>${nums}</div><div><div class="ct">Pitch content (spectrum)</div>${spec}</div>`
    + `<div><div class="ct">One typical tap (waveform)</div>${wave}</div><div><div class="ct">How fast the sound dies away (decay)</div>${decay}</div></div>`;
  h += `<p class="key"><i style="background:${REF}"></i>solid reference (median of ${ra.length} taps)<i style="background:${col}"></i>${nm}: thick = median, thin = each of its ${ca.length} taps</p>`;
  h += phone ? `<p><button class="btn alt" data-play="${esc(tr.wav)}">▶ Reference tap</button><button class="btn alt" data-play="${esc(tc.wav)}">▶ ${nm} tap</button></p>`
    : `<p class="audio"><span>Reference tap <audio controls preload="none" src="${esc(tr.wav)}"></audio></span><span>${nm} tap <audio controls preload="none" src="${esc(tc.wav)}"></audio></span></p>`;
  return h;
}

function mapSvg(p, selK) {
  const cs = 44, L = 22, T = 18, W = L + p.cols * cs + 4, H = T + p.rows * cs + 4;
  let s = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${W} ${H}" width="100%" style="max-width:${Math.round(W * 1.5)}px" font-family="sans-serif" font-size="11" text-anchor="middle">`;
  for (let c = 0; c < p.cols; c++) s += `<text x="${L + c * cs + cs / 2}" y="12" fill="#8b97a3">${colName(c)}</text>`;
  for (let r = 0; r < p.rows; r++) {
    s += `<text x="10" y="${T + r * cs + cs / 2 + 4}" fill="#8b97a3">${r + 1}</text>`;
    for (let c = 0; c < p.cols; c++) {
      const k = key(r, c), taps = p.cells[k] || [], sc = taps.length ? scoreOf(p, taps) : null, x = L + c * cs, y = T + r * cs;
      s += `<rect data-k="${k}" x="${x + 1}" y="${y + 1}" width="${cs - 2}" height="${cs - 2}" rx="3" fill="${sc ? COLORS[sc.label] : '#1b2026'}"${k === selK ? ' stroke="#fff" stroke-width="3"' : ''}/>`;
      if (sc) s += `<text x="${x + cs / 2}" y="${y + cs / 2 + 4}" fill="#fff" pointer-events="none">${sc.label === 'hold' ? '?' : fmtScore(sc)}</text>`;
    }
  }
  return s + '</svg>';
}
const LEGEND = `<p class="legend dim">${Object.keys(COLORS).map(l => `<i style="background:${COLORS[l]}"></i>${LABEL[l]}`).join('')}</p>`;

function scatter(p, sc) {
  const dots = [];
  for (const k in sc) for (const t of p.cells[k]) dots.push([t.fPeak, t.t20 * 1000, LINE[sc[k].label]]);
  for (const t of p.ref) dots.push([t.fPeak, t.t20 * 1000, REF]); // on top
  const ys = dots.map(d => d[1]).filter(v => v > 0);
  if (!ys.length) return '';
  const lo = Math.min(...ys) / 1.5, hi = Math.max(...ys) * 1.5;
  return chart({ h: 230, x: { min: 80, max: 8000, log: true, ticks: logTicks(80, 8000, kHz), label: 'peak frequency (Hz)' },
    y: { min: lo, max: hi, log: true, ticks: logTicks(lo, hi), label: 'ring-down (ms)' }, dots });
}

// ---------- report ----------
const RANK = { likely: 0, possible: 1, hold: 2, solid: 3 };
const THUMB = {};
const thumb = f => f in THUMB ? THUMB[f] : (THUMB[f] = Phone.photo(f, 240));

function areaHtml(p) {
  const ks = measured(p), sc = Object.fromEntries(ks.map(k => [k, scoreOf(p, p.cells[k])]));
  const n = l => ks.filter(k => sc[k].label === l).length;
  let h = `<section class="area"><h2>${esc(p.name)}</h2>`;
  h += `<p>${ks.length} of ${p.rows * p.cols} grid points measured (${p.rows} rows × ${p.cols} columns, ${p.spacing} mm apart, ${words(p).a1}): `
    + `<b>${n('likely')} likely hollow</b>, ${n('possible')} possibly hollow, ${n('hold')} unsure, ${n('solid')} solid. `
    + `Reference: ${p.ref.length} taps on ${words(p).refAs}${p.rej.ref ? ` (${p.rej.ref} more rejected)` : ''}, ${when(p.ref.map(t => stampOf(t.wav)))}.</p>`;
  const ph = p.photos.map(f => Phone.photo(f, 1400)).filter(Boolean);
  if (ph.length) h += `<div class="ct">Photos of the area (originals, with the date they were taken, in the ZIP under ${esc(D(p))}/photos/)</div><div class="photos">${ph.map(d => `<img src="${d}">`).join('')}</div>`;
  h += `<div class="two"><div><div class="ct">Map: colour = result, number = score</div>${mapSvg(p)}${LEGEND}</div>`
    + `<div><div class="ct">Every tap: pitch against ring-down. Blue = reference. Hollow-sounding taps sit up (longer ring) and left (lower pitch).</div>${scatter(p, sc)}</div></div>`;
  ks.sort((a, b) => RANK[sc[a].label] - RANK[sc[b].label] || (sc[b].score || 0) - (sc[a].score || 0));
  return h + ks.map(k => `<div class="cell">${cellBlock(p, k, false, sc[k].label !== 'solid')}</div>`).join('') + '</section>';
}

const method = w => `<h2>How the test was done</h2>
<p>${w.intro}: lower and longer, like a drum. This report records that test with a phone, so anyone can check it.</p>
<ol><li>${w.grid} was tapped 9 times with the same tool, the phone at the same distance: in the middle, at the four corners and at the middle of the four edges.</li>
<li>First, ${w.ref} were tapped as the <b>reference</b>.</li>
<li>Every tap was recorded (the WAV files come with this report) and measured: its main pitch, its share of low sound (80–800 Hz), the centre of its spectrum, and how long it takes to die away by 20 dB.</li>
<li>Each grid point is compared with the reference. The <b>score</b> is how far it sits from the reference, in units of the reference's own tap-to-tap spread: 0 = like the reference, higher = lower and longer, the hollow direction. Score 2 or more = possibly hollow, 4 or more = likely hollow. When fewer than 70 % of a point's taps agree, it is marked unsure and gets no label.</li>
<li>Taps that were clipped (too loud) or too weak against the room noise were rejected and not used. They are kept in the same folders, marked "rejected".</li></ol>
<p><b>What this shows, and what it does not.</b> A marked point sounds measurably different from ${w.like}. The test cannot tell how big or deep a void is. ${w.limits}</p>
<h3>How to read the graphs</h3>
<ul><li><b>Map</b>: one square per grid point, coloured by result, with its score.</li>
<li><b>Every tap</b>: each dot is one tap. Blue dots are the reference.</li>
<li><b>Waveform</b>: the sound of one typical tap, reference above, the grid point below. ${w.one} keeps vibrating longer.</li>
<li><b>Decay</b>: how fast the sound dies away. A line that falls more slowly means a longer ring.</li>
<li><b>Spectrum</b>: how loud each pitch is. ${w.many} shift sound toward the low pitches (left).</li></ul>
<p>Every recording plays in any audio program. Each file's SHA-256 fingerprint is listed at the end (and in SHA256SUMS.txt in the ZIP), so anyone can check that the files were not changed after this report was made.</p>`;

const CSS = `/* dark-pdf */
@page { size: A4; margin: 0; } /* page margins would print white: the padding below repeats on every page instead */
html { background: #111417; color: #e8ecef; -webkit-print-color-adjust: exact; print-color-adjust: exact; }
body { margin: 0; padding: 10mm; box-decoration-break: clone; -webkit-box-decoration-break: clone; font: 10.5pt/1.45 Roboto, "DejaVu Sans", sans-serif; }
@media screen { body { max-width: 190mm; margin: 0 auto; } }
h1 { font-size: 20pt; margin: 0 0 2mm; color: #4ea1e8; }
h2 { font-size: 15pt; margin: 7mm 0 3mm; padding-bottom: 1mm; border-bottom: 1.5px solid #4ea1e8; break-after: avoid; }
h3 { font-size: 12pt; margin: 0 0 1mm; break-after: avoid; }
.area { break-before: page; }
.cell { break-inside: avoid; background: #1b2026; border-radius: 6px; padding: 3mm 4mm; margin: 3mm 0; }
.cell table { font-size: 9pt; }
.cell td, .cell th { padding: 1px 4px; }
.cell .say { margin: 0 0 1mm; }
.cell td + td, .cell th { white-space: nowrap; } /* a wrapped "−75 %" made blocks too tall for two per page */
.two { display: grid; grid-template-columns: 1fr 1fr; gap: 3mm 5mm; align-items: start; }
.ct { color: #8b97a3; font-size: 9pt; margin: 1mm 0; }
table { border-collapse: collapse; width: 100%; font-size: 9.5pt; }
td, th { padding: 2px 5px; border-bottom: 1px solid #2c333b; text-align: left; }
.dim { color: #8b97a3; font-size: 9.5pt; }
.say { font-weight: 600; margin: 1mm 0 2mm; }
.sw, .key i, .legend i { display: inline-block; width: 11px; height: 11px; border-radius: 2px; vertical-align: -1px; margin: 0 4px 0 10px; }
.sw { margin-left: 0; }
.key { font-size: 9pt; color: #8b97a3; }
.photos { display: grid; grid-template-columns: 1fr 1fr; gap: 3mm; margin-bottom: 4mm; }
.photos img { width: 100%; border-radius: 4px; break-inside: avoid; }
.mono td { font: 7pt/1.3 "DejaVu Sans Mono", monospace; white-space: nowrap; }
svg { display: block; }
.audio span { display: inline-flex; align-items: center; gap: 2mm; margin: 0 6mm 2mm 0; }
@media print { .audio { display: none; } }`;

function report(p) {
  const d = info(), areas = [p];
  const all = areas.flatMap(p => [...p.ref, ...Object.values(p.cells).flat()]).map(t => stampOf(t.wav)).filter(Boolean);
  let h = `<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>SubFloor report</title><style>${CSS}</style></head><body>`;
  h += `<h1>${words(p).title}</h1><p class="dim">Recorded ${when(all)}, report made ${when([Date.now()])} (phone's local time). `
    + `SubFloor ${esc(d.version)} on a ${esc(d.model)}, Android ${esc(d.android)}. Microphone: ${d.source === 'UNPROCESSED' ? 'raw (UNPROCESSED)' : 'filtered by the phone (VOICE_RECOGNITION)'}, ${d.rate} Hz. SubFloor &copy; 2026 LudaLunizz. Licensed under GPL-3.0.</p>`;
  h += '<table><tr><th>Area</th><th>Points measured</th><th>Likely hollow</th><th>Possibly hollow</th><th>Unsure</th><th>Solid</th></tr>';
  for (const p of areas) {
    const ls = measured(p).map(k => scoreOf(p, p.cells[k]).label), n = l => ls.filter(x => x === l).length;
    h += `<tr><td>${esc(p.name)}</td><td>${ls.length}</td><td><b>${n('likely')}</b></td><td>${n('possible')}</td><td>${n('hold')}</td><td>${n('solid')}</td></tr>`;
  }
  h += '</table>' + method(words(p)) + areas.map(areaHtml).join('');
  h += `<section class="area"><h2>Recordings and their fingerprints</h2><p class="dim">SHA-256 of every WAV file used above (32-bit float, mono). In the ZIP: &lt;area folder&gt;/taps/&lt;grid point&gt;/; the file name is the time of the tap (ms since 1970, UTC). Rejected taps (with "-rejected" in the name) and taps discarded with "Undo tap", "Redo cell" or "Start over" stay in the same folders; the results use only the files listed here. SHA256SUMS.txt lists every file in the ZIP.</p>`
    + '<table class="mono"><tr><th>Area</th><th>Point</th><th>Time</th><th>File</th><th>SHA-256</th></tr>';
  for (const p of areas)
    for (const [pt, taps] of [['ref', p.ref], ...measured(p).map(k => [name(...rc(k)), p.cells[k]])])
      for (const t of taps) {
        const a = an(t.wav), ms = stampOf(t.wav);
        h += `<tr><td>${esc(p.name)}</td><td>${pt}</td><td>${day(ms)} ${new Date(ms).toLocaleTimeString('en-GB')}</td><td>${esc(t.wav.split('/').pop())}</td><td>${a ? a.sha : 'file missing or unreadable'}</td></tr>`;
      }
  return h + '</table></section></body></html>';
}

function results(p) {
  const out = [];
  for (let r = 0; r < p.rows; r++) for (let c = 0; c < p.cols; c++) {
    const k = key(r, c), taps = p.cells[k];
    if (taps && taps.length) out.push({ area: p.name, cell: name(r, c), row: r, col: c, x_mm: c * p.spacing, y_mm: r * p.spacing, taps: taps.length, rejected: p.rej[k] || 0, ...scoreOf(p, taps) });
  }
  return out;
}
const q = v => /[",\n]/.test(v) ? `"${String(v).replace(/"/g, '""')}"` : v;
const csv = p => 'area,cell,row,col,x_mm,y_mm,taps,rejected,label,score,agree,rLf,fPeak_Hz,centroid_Hz,t20_s\n' + results(p).map(o =>
  [q(o.area), o.cell, o.row + 1, o.col + 1, o.x_mm, o.y_mm, o.taps, o.rejected, o.label, o.score == null ? '' : o.score.toFixed(2),
    o.agree == null ? '' : o.agree.toFixed(2), ...o.med.map(v => v == null ? '' : +v.toPrecision(5))].join(',')).join('\n') + '\n';
const stamp = () => { const d = new Date(); return new Date(d - d.getTimezoneOffset() * 60000).toISOString().slice(0, 16).replace(/[:T]/g, '-'); }; // local time

function build(then) {
  if (!measured(P).length) { $('saved').textContent = 'Nothing measured in this area yet.'; return; }
  $('saved').textContent = 'Building the report…';
  setTimeout(() => { try { then(report(P)); } catch (e) { $('saved').textContent = 'Report failed: ' + e.message; } }, 30); // let the text show first
}

// ---------- screens ----------
const cvar = a => { const m = a.reduce((x, y) => x + y, 0) / a.length; return Math.sqrt(a.reduce((x, y) => x + (y - m) ** 2, 0) / a.length) / m; };

function render() {
  if (screen === 'setup') {
    $('aname').value = P.name;
    $('asel').innerHTML = Object.values(A.areas).map(p => `<option value="${p.id}"${p === P ? ' selected' : ''}>${esc(p.name)}</option>`).join('');
    document.querySelectorAll('#surf button').forEach(b => { b.classList.toggle('on', b.dataset.v === surf(P)); b.setAttribute('aria-pressed', b.dataset.v === surf(P)); });
    $('photos').innerHTML = P.photos.map((f, i) => `<img data-i="${i}" src="${thumb(f)}" alt="photo ${i + 1}">`).join('');
    for (const k of ['rows', 'cols', 'spacing']) $(k).value = P[k];
    const d = info();
    $('dev').innerHTML = `<tr><td>Phone</td><td>${esc(d.model)}, Android ${esc(d.android)}</td></tr>
      <tr><td>Mic source</td><td>${d.source}${d.source === 'UNPROCESSED' ? ' (raw)' : ' (no raw mic: filtered by the phone)'}</td></tr>
      <tr><td>Sample rate</td><td>${d.rate} Hz</td></tr><tr><td>Mic permission</td><td>${d.mic ? 'yes' : 'NO'}</td></tr>`;
  } else if (screen === 'cal') {
    $('calN').textContent = P.ref.length;
    $('calRej').textContent = P.rej.ref ? `(${P.rej.ref} rejected)` : '';
    $('calStats').innerHTML = P.ref.length < 2 ? '' : FEATS.map(k => {
      const v = P.ref.map(t => t[k]);
      return `<tr><td>${NAMES[k]}</td><td>${fmt[k](med(v))} ± ${(100 * cvar(v)).toFixed(0)} %</td></tr>`;
    }).join('');
    $('calPos').innerHTML = P.refLocked ? '' : tileGuide(P.ref.length);
    $('calGo').disabled = P.refLocked; $('calGo').textContent = armed ? 'Stop' : 'Start';
    $('calUndo').disabled = P.refLocked || !P.ref.length;
    $('lock').disabled = P.refLocked || P.ref.length < N;
    $('lock').textContent = P.refLocked ? 'Locked' : 'Lock reference';
    $('calLocked').textContent = P.refLocked ? 'Reference locked. Start over to tap a new one (measured cells stay, their scores change).' : '';
    $('calBadge').style.display = P.refLocked ? 'none' : '';
  } else if (screen === 'measure') {
    $('needRef').style.display = P.refLocked ? 'none' : '';
    $('measureBody').style.display = P.refLocked ? '' : 'none';
    if (!P.refLocked) return;
    $('mArea').textContent = P.name;
    $('mCell').textContent = name(P.cur[0], P.cur[1]);
    const n = (P.cells[key(P.cur[0], P.cur[1])] || []).length;
    $('mCount').textContent = `${n} / ${N} good taps`;
    $('mPos').innerHTML = tileGuide(n);
    $('mGo').textContent = armed ? 'Stop' : 'Start';
    $('mUndo').disabled = !measured(P).length;
    drawGrid($('mGrid'));
  } else if (screen === 'map') {
    $('mapTitle').textContent = P.name;
    const k = sel && key(sel[0], sel[1]);
    $('mapGrid').innerHTML = mapSvg(P, k);
    $('detail').innerHTML = !sel ? '<p class="dim">Tap a square for its graphs and recordings.</p>'
      : !(P.cells[k] || []).length ? `<h3>${name(...sel)}</h3><p class="dim">Not measured yet.</p>` : cellBlock(P, k, true, true);
  }
}

// ---------- controls ----------
document.querySelectorAll('nav button').forEach(b => b.onclick = () => show(b.dataset.s));
for (const k of ['rows', 'cols', 'spacing']) $(k).onchange = e => {
  const v = Math.round(+e.target.value), lim = { rows: [1, 40], cols: [1, 40], spacing: [50, 2000] }[k];
  P[k] = Math.min(lim[1], Math.max(lim[0], v || P[k]));
  P.cur = [Math.min(P.cur[0], P.rows - 1), Math.min(P.cur[1], P.cols - 1)];
  store(); render();
};
const openArea = id => { A.cur = id; P = A.areas[id]; sel = null; store(); render(); };
$('aname').onchange = e => { P.name = e.target.value.trim().slice(0, 40) || P.name; store(); render(); };
$('asel').onchange = e => openArea(e.target.value);
$('anew').onclick = () => { const p = fresh('Area ' + (Object.keys(A.areas).length + 1), surf(P)); A.areas[p.id] = p; openArea(p.id); };
$('surf').onclick = e => {
  const b = e.target.closest('button'), v = b && b.dataset.v;
  if (!v || v === surf(P)) return;
  // the reference must come from the same surface as the cells: changing a tapped area is only for fixing a wrong pick
  if ((P.ref.length || measured(P).length) && !confirm(`"${P.name}" already has taps. Mark it as a ${v} anyway? Only if they were made on a ${v}. For a new ${v}, press New area first.`)) return;
  P.surface = v; store(); render();
};
$('adel').onclick = () => {
  if (!confirm(`Delete area "${P.name}" and its results? Its recordings and photos stay on the phone.`)) return;
  delete A.areas[P.id];
  if (!Object.keys(A.areas).length) { const p = fresh('Area 1'); A.areas[p.id] = p; }
  openArea(Object.keys(A.areas)[0]);
};
$('aphoto').onclick = () => Phone.addPhotos(D(P));
$('photos').onclick = e => {
  const i = e.target.dataset.i;
  if (i != null && confirm('Take this photo out of the area? The file stays on the phone.')) { P.photos.splice(+i, 1); store(); render(); }
};
$('calGo').onclick = $('mGo').onclick = toggle;
$('calUndo').onclick = $('mUndo').onclick = undo;
$('lock').onclick = () => { P.refLocked = true; store(); idle(); };
$('calReset').onclick = () => { if (confirm('Throw away the reference taps?')) { P.ref = []; P.refLocked = false; delete P.rej.ref; store(); idle(); } };
$('redo').onclick = () => {
  const k = key(P.cur[0], P.cur[1]);
  if ((P.cells[k] || []).length && !confirm(`Throw away all taps of ${name(P.cur[0], P.cur[1])}? Its recordings stay on the phone.`)) return;
  delete P.cells[k]; delete P.rej[k]; store(); idle();
};
$('next').onclick = () => { nextCell(); store(); idle(); };
$('mGrid').onclick = e => { const c = cellAt($('mGrid'), e); if (c) { P.cur = c; store(); idle(); } };
$('mapGrid').onclick = e => { const k = e.target.dataset && e.target.dataset.k; if (k) { sel = rc(k); render(); } };
$('detail').onclick = e => { const w = e.target.dataset && e.target.dataset.play; if (w) Phone.play(w); };
$('pdf').onclick = () => !saving && build(h => { if (saving) return; saving = true; Phone.savePdf(D(P), `report-${stamp()}.pdf`, h); $('saved').textContent = 'Writing the PDF…'; });
$('zip').onclick = () => !saving && build(h => {
  if (saving) return; saving = true;
  Phone.saveZip(D(P), `evidence-${stamp()}.zip`, h, csv(P),
    JSON.stringify({ app: 'SubFloor ' + info().version, device: info(), areas: { [P.id]: P }, results: results(P) }, null, 1));
  $('saved').textContent = 'Writing every recording into the ZIP can take a moment…';
});

show(measured(P).length ? 'map' : P.refLocked ? 'measure' : 'setup'); // never start out listening over results: footsteps would become taps
drawSpec($('calSpec')); drawSpec($('mSpec'));
