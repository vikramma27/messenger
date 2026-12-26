// What all films share: 1080 x 1920, one canvas, and every picture drawn afresh from the moment t alone. So any moment can be looked at,
// and the parts of a film can be filmed side by side. The edges stay free of words: 220 above, 420 below, 60 left, 140 right (there the apps draw theirs).
const W = 1080, H = 1920, CREAM = "#F8F6F1", GOLD = "#F4B93F", INK = "#17150F", PAPER = "#F8F6F1", TAU = Math.PI * 2;
const DYE = { madder: ["#B5391F", "#3A0D05"], woad: ["#0F5E96", "#041A2C"], indigo: ["#4B49A8", "#12112F"], spruce: ["#06705F", "#011F1A"], plum: ["#7B3F86", "#220F27"], marigold: ["#9A5D08", "#2C1802"], moss: ["#47701B", "#131F06"], rose: ["#A5345A", "#310A19"], night: ["#2B3C78", "#05060F"] };
const clamp = (v, a = 0, b = 1) => Math.min(b, Math.max(a, v)), mix = (a, b, u) => a + (b - a) * u, part = (t, a, b) => clamp((t - a) / (b - a));
const out = u => 1 - (1 - u) ** 3, into = u => u ** 3, soft = u => u * u * (3 - 2 * u), over = u => { const c = 1.9; return 1 + (c + 1) * (u - 1) ** 3 + c * (u - 1) ** 2; };
const ring = (t, f = 7, d = 5) => t < 0 ? 0 : Math.exp(-d * t) * Math.sin(f * TAU * t / 2); // something plucked that comes to rest
const seed = n => () => { n |= 0; n = n + 0x6D2B79F5 | 0; let t = Math.imul(n ^ n >>> 15, 1 | n); t = t + Math.imul(t ^ t >>> 7, 61 | t) ^ t; return ((t ^ t >>> 14) >>> 0) / 4294967296; };
const hex = c => [1, 3, 5].map(i => parseInt(c.slice(i, i + 2), 16)), rgba = (c, a) => `rgba(${hex(c).join()},${a})`, tone = (a, b, u) => { const x = hex(a), y = hex(b); return "#" + x.map((v, i) => Math.round(mix(v, y[i], u)).toString(16).padStart(2, "0")).join(""); };

// ---- words
const face = (g, o = {}) => { g.font = `${o.weight ?? 700} ${o.size ?? 80}px ${o.font || "Anek"}`; g.fontStretch = o.wide === false ? "normal" : "expanded"; g.letterSpacing = `${o.space || 0}px`; g.textBaseline = "alphabetic"; };
const wide = (g, s, o) => { face(g, o); return g.measureText(s).width; };
/** One line of words. o: size, weight, wide (false: the narrow cut), color, align, alpha, turn, scale */
function say(g, s, x, y, o = {}) {
  if ((o.alpha ?? 1) <= 0) return; g.save(); g.globalAlpha *= o.alpha ?? 1; g.translate(x, y); if (o.turn) g.rotate(o.turn); if (o.scale !== undefined) g.scale(o.scale, o.scale);
  face(g, o); g.textAlign = o.align || "center"; g.fillStyle = o.color || CREAM; if (o.shadow) { g.shadowColor = "rgba(0,0,0,.45)"; g.shadowBlur = 24; g.shadowOffsetY = 6; } g.fillText(s, 0, 0); g.restore();
}
/** The largest letters with which s keeps to a width. */
const fit = (g, s, max, o = {}) => Math.min(o.size ?? 200, (o.size ?? 200) * max / wide(g, s, { ...o, size: o.size ?? 200 }));
function wrap(g, s, max, o) { const rows = []; let row = ""; for (const w of s.split(" ")) { const next = row ? row + " " + w : w; if (row && wide(g, next, o) > max) { rows.push(row); row = w; } else row = next; } rows.push(row); return rows; }
function block(g, s, x, y, max, o = {}) { const r = wrap(g, s, max, o), step = (o.size ?? 80) * (o.lead || 1.16); r.forEach((l, i) => say(g, l, x, y + i * step, o)); return r.length * step; }

// ---- cloth and cord, the two materials of the app
let weave;
function ground(g, dye, t = 0, o = {}) {
  const [lit, deep] = Array.isArray(dye) ? dye : DYE[dye], x = W * (o.x ?? .3 + .14 * Math.sin(t * .5)), y = H * (o.y ?? .22 + .07 * Math.cos(t * .37));
  const s = g.createRadialGradient(x, y, 0, x, y, H * .95); s.addColorStop(0, tone(lit, "#ffffff", .1)); s.addColorStop(.3, lit); s.addColorStop(1, deep); g.fillStyle = s; g.fillRect(-W, -H, W * 3, H * 3);
  for (let i = 0; i < 3; i++) { // folds
    const u = (i + .5) / 3 * W * 1.3 - W * .15 + Math.sin(t * .4 + i * 2) * 70, f = g.createLinearGradient(u - 210, 0, u + 210, 130); f.addColorStop(0, "rgba(0,0,0,0)"); f.addColorStop(.42, "rgba(0,0,0,.17)"); f.addColorStop(.6, "rgba(255,255,255,.06)"); f.addColorStop(1, "rgba(0,0,0,0)"); g.fillStyle = f; g.fillRect(-W, -H, W * 3, H * 3);
  }
  if (!weave) { weave = document.createElement("canvas"); weave.width = weave.height = 8; const w = weave.getContext("2d"); w.fillStyle = "rgba(0,0,0,.13)"; w.fillRect(0, 0, 8, 2); w.fillRect(0, 4, 8, 2); w.fillStyle = "rgba(255,255,255,.055)"; w.fillRect(0, 0, 2, 8); w.fillRect(4, 0, 2, 8); }
  g.fillStyle = g.createPattern(weave, "repeat"); g.fillRect(-W, -H, W * 3, H * 3);
}
/** Points along a smooth line through a few given ones. */
function curve(p, n = 220) {
  const q = [], at = (a, b, c, d, u) => .5 * (2 * b + (c - a) * u + (2 * a - 5 * b + 4 * c - d) * u * u + (3 * b - a - 3 * c + d) * u ** 3);
  for (let i = 0; i < n; i++) { const v = i / (n - 1) * (p.length - 1), k = Math.min(p.length - 2, Math.floor(v)), a = p[Math.max(0, k - 1)], b = p[k], c = p[k + 1], d = p[Math.min(p.length - 1, k + 2)]; q.push([at(a[0], b[0], c[0], d[0], v - k), at(a[1], b[1], c[1], d[1], v - k)]); }
  return q;
}
/** A twisted cord. o: from, to (0 to 1 of its length), one, two (its colours from end to end), roll, shade (false: throws no shadow) */
function cord(g, pts, w, o = {}) {
  const n = pts.length, a = Math.floor((o.from || 0) * (n - 1)), e = (o.to ?? 1) * (n - 1), b = Math.floor(e); if (e - a < .5) return;
  const q = pts.slice(a, b + 1); if (b < n - 1) q.push([mix(pts[b][0], pts[b + 1][0], e - b), mix(pts[b][1], pts[b + 1][1], e - b)]);
  const line = new Path2D(); line.moveTo(...q[0]); for (const p of q.slice(1)) line.lineTo(...p);
  const one = o.one || CREAM, two = o.two || GOLD, dye = f => { const s = g.createLinearGradient(...pts[0], pts[n - 1][0] + .01, pts[n - 1][1]); s.addColorStop(0, tone(one, "#000000", f)); s.addColorStop(.38, tone(one, "#000000", f)); s.addColorStop(.62, tone(two, "#000000", f)); s.addColorStop(1, tone(two, "#000000", f)); return s; };
  const lay = (s, k, dx, dy) => { g.save(); g.translate(dx * w, dy * w); g.strokeStyle = s; g.lineWidth = k * w; g.stroke(line); g.restore(); };
  g.save(); g.lineCap = o.cap || "round"; g.lineJoin = "round";
  if (o.shade !== false) for (const [d, s, y] of [[.09, 1.75, .66], [.1, 1.45, .5], [.12, 1.2, .36]]) lay(`rgba(0,0,0,${d})`, s, y * .34, y);
  for (let i = 0; i < 6; i++) { const k = i / 5; lay(dye(.56 * (1 - k) ** 1.5), mix(1, .34, k), -.11 * k, -.15 * k); }
  if (w > 5) {
    const step = w * .56, h = w * .46, lean = w * .34, marks = new Path2D(), shine = new Path2D(); let gone = 0; for (let i = 1; i <= a; i++) gone += Math.hypot(pts[i][0] - pts[i - 1][0], pts[i][1] - pts[i - 1][1]);
    const roll = o.roll || 0; let k = Math.ceil(gone / step - roll), at = (k + roll) * step - gone;
    for (let i = 1; i < q.length; i++) {
      const dx = q[i][0] - q[i - 1][0], dy = q[i][1] - q[i - 1][1], d = Math.hypot(dx, dy); if (d < .01) continue; const c = dx / d, s = dy / d;
      for (; at < d; at += step) for (const [m, off] of [[marks, 0], [shine, w * .13]]) {
        const x = q[i - 1][0] + c * (at + off), y = q[i - 1][1] + s * (at + off); m.moveTo(x - c * lean + s * h, y - s * lean - c * h);
        m.bezierCurveTo(x - c * lean * .1 + s * h * .62, y - s * lean * .1 - c * h * .62, x + c * lean * .1 - s * h * .62, y + s * lean * .1 + c * h * .62, x + c * lean - s * h, y + s * lean + c * h);
      }
      at -= d;
    }
    g.lineCap = "round"; g.strokeStyle = "rgba(60,20,0,.34)"; g.lineWidth = w * .085; g.stroke(marks); g.strokeStyle = "rgba(255,255,255,.3)"; g.lineWidth = w * .05; g.stroke(shine);
  }
  g.lineCap = "butt"; lay("rgba(255,255,255,.3)", .13, -.2, -.25); g.restore();
}
const LOOP = [[-2.2, 1.17], [-1.3, 1.16], [-.6, 1.04], [.1, .8], [.65, .5], [.95, 0], [.72, -.55], [0, -.75], [-.62, -.5], [-.94, .05], [-.65, .6], [0, .95], [.6, 1.13], [1.4, 1.18], [2.3, 1.17]];
/** The sign: the thread comes in from the left, ties one loop and goes on. to: how much of it is there. */
function knot(g, cx, cy, R, w, to = 1, o = {}) {
  const far = Math.max(2.3, cx / R + .4, (W - cx) / R + .4), p = curve([[-far, 1.17], ...LOOP, [far, 1.17]].map(([x, y]) => [cx + x * R, cy + y * R]), 420); cord(g, p, w, { ...o, to });
  if (to > .7) cord(g, p, w, { ...o, from: .62, to, shade: false, cap: "butt" }); // the second half lies on the first
}
/** Two lights that meet on the thread. */
function light(g, x, y, r, a = 1, c = "#FFE9B8") { const s = g.createRadialGradient(x, y, 0, x, y, r); s.addColorStop(0, rgba("#ffffff", a)); s.addColorStop(.12, rgba(c, .85 * a)); s.addColorStop(.4, rgba(c, .22 * a)); s.addColorStop(1, rgba(c, 0)); g.save(); g.globalCompositeOperation = "lighter"; g.fillStyle = s; g.fillRect(x - r, y - r, 2 * r, 2 * r); g.restore(); }
function card(g, x, y, w, h, r, fill, shade = .35) { g.save(); if (shade) { g.shadowColor = `rgba(0,0,0,${shade})`; g.shadowBlur = 50; g.shadowOffsetY = 22; } g.fillStyle = fill; g.beginPath(); g.roundRect(x, y, w, h, r); g.fill(); g.restore(); }

// ---- speech: lines/NAME.json says what is said, voices/NAME.json how long each word takes (made by voice.py at GitHub); without it the words are guessed
const speech = {};
/** What is said at this moment, big and word by word; the word that is being said is gold. o: y, size, max, words (at most in one picture), paper (dark letters, for a light page) */
function spoken(g, t, o = {}) {
  const l = Object.values(speech).find(l => t >= l.at - .05 && t < l.end + .25); if (!l || l.show === "") return;
  const most = o.words || 4, words = l.words; let k = words.findIndex(w => t < l.at + w.b); if (k < 0) k = words.length - 1;
  // Groups end at a comma or a full stop, or when they are full.
  const groups = [[]]; words.forEach((w, i) => { const last = groups[groups.length - 1]; last.push(i); if (/[,.?!:;]$/.test(w.w) || last.length === most) groups.push([]); });
  const now = groups.find(x => x.includes(k)) || [k], size = o.size || 92, y = o.y ?? H * .68, max = o.max || 860, rows = [[]]; let long = 0; face(g, { size, weight: 700 }); const gap = size * .26;
  for (const i of now) { const w = g.measureText(words[i].w).width; if (long && long + w > max) { rows.push([]); long = 0; } rows[rows.length - 1].push([i, w]); long += w + gap; }
  const born = l.at + words[now[0]].a, pop = over(part(t, born - .04, born + .16));
  if (o.plate) { const wide = Math.max(...rows.map(r => r.reduce((s, [, w]) => s + w + gap, -gap))) + size * 1.1, high = rows.length * size * 1.12 + size * .5; g.save(); g.translate(o.x ?? W / 2 - 30, y - size * .9); g.scale(mix(.9, 1, pop), mix(.9, 1, pop)); card(g, -wide / 2, -size * .32, wide, high, size * .34, "#14130F", .3); g.restore(); } // where something is written behind it
  rows.forEach((row, r) => { let x = (o.x ?? W / 2 - 30) - (row.reduce((s, [, w]) => s + w + gap, -gap)) / 2; for (const [i, w] of row) { g.save(); g.translate(x + w / 2, y + r * size * 1.12); g.scale(mix(.8, 1, pop), mix(.8, 1, pop)); g.lineWidth = size * .2; g.lineJoin = "round"; g.strokeStyle = "rgba(10,8,6,.82)"; face(g, { size, weight: 700 }); g.textAlign = "center"; if (!o.paper) g.strokeText(words[i].w, 0, 0); g.fillStyle = i === k && t < l.end ? (o.paper ? "#BF3D24" : GOLD) : o.paper ? (i <= k ? INK : "rgba(23,21,15,.32)") : i <= k ? CREAM : "rgba(248,246,241,.55)"; g.fillText(words[i].w, 0, 0); g.restore(); x += w + gap; } });
}

/** The end of every film: the knot is tied, the name, what it is. from: when it begins; it needs three seconds. */
function closing(g, t, from, o = {}) {
  const u = t - from; if (u < 0) return false; g.save();
  const r = out(part(u, 0, .45)); if (r < 1) { g.beginPath(); g.arc(W / 2, H * .4, r * H, 0, TAU); g.clip(); } // it opens like the eye of the knot
  ground(g, o.dye || "madder", t); knot(g, W / 2, 640, 210, 58, out(part(u, .15, 1.05)), { roll: -u * .5 }); const shake = ring(u - 1.05, 9, 5) * 12;
  if (u > 1) light(g, W / 2 - 40, 640 + 205, 190, Math.exp(-(u - 1) * 2.2));
  const size = fit(g, "Wagtongue", 900, { size: 200 }); [..."Wagtongue"].reduce((x, c, i) => { const k = over(part(u, .7 + i * .035, 1.15 + i * .035)); say(g, c, x, 1130 + shake + (1 - k) * 120, { size, align: "left", alpha: clamp(k) }); return x + wide(g, c, { size }); }, W / 2 - wide(g, "Wagtongue", { size }) / 2);
  const a = soft(part(u, 1.3, 1.7)); say(g, o.line || "A private messenger for the people you know.", W / 2, 1222, { size: 42, weight: 560, wide: false, alpha: a });
  say(g, "Free for Android", W / 2, 1340, { size: 58, color: GOLD, alpha: a }); say(g, "No phone number. No e-mail. No password.", W / 2, 1404, { size: 38, weight: 520, wide: false, alpha: a * .92 }); g.restore(); return true;
}

/** film({ name, make(speech) -> { seconds, draw(g, t), cues } }): speech holds the lines with their times (at, end, words). */
async function start(o) {
  const c = document.createElement("canvas"); c.width = W; c.height = H; document.body.style.cssText = "margin:0;background:#000;overflow:hidden"; document.body.append(c); const g = c.getContext("2d");
  const anek = new FontFace("Anek", "url(/site/anek.woff2)", { weight: "360 700", stretch: "100% 125%" }); document.fonts.add(await anek.load());
  if (o.lines !== false) {
    const lines = await (await fetch(`/promo/lines/${o.name}.json`)).json(), r = await fetch(`/promo/voices/${o.name}.json`), made = r.ok ? await r.json() : {}; let at = 0;
    for (const l of lines) {
      const m = made[l.id], text = l.show ?? l.say; let words = m?.words, seconds = m?.seconds;
      if (!words) { let x = .06; words = text.split(" ").map(w => { const d = (.13 + .052 * w.length + (/[,.?!:;]$/.test(w) ? .24 : 0)) / (l.speed || 1), k = { w, a: x, b: x + d }; x += d; return k; }); seconds = x + .1; }
      at += l.gap ?? .25; speech[l.id] = { ...l, at, seconds, end: at + seconds, words }; at += seconds;
    }
  }
  const f = await o.make(speech), cues = [...(f.cues || []), ...Object.values(speech).map(l => ({ at: l.at, voice: l.id, gain: l.gain ?? 1 }))].sort((a, b) => a.at - b.at);
  return { seconds: f.seconds, cues, at(t) { g.setTransform(1, 0, 0, 1, 0, 0); g.globalAlpha = 1; g.globalCompositeOperation = "source-over"; g.clearRect(0, 0, W, H); f.draw(g, t); } };
}
function film(o) { window.film = { ready: start(o).then(f => { Object.assign(window.film, f); if (/[?&]play\b/.test(location.search)) { const b = performance.now(), go = () => { f.at((performance.now() - b) / 1000 % f.seconds); requestAnimationFrame(go); }; go(); } else f.at(0); }) }; }

// ---- people made of yarn, and a pen
/** A ball of yarn with a face. o: dye, eyes (0 closed, 1 open), look [-1..1, -1..1], mouth (-1 sad, 0 flat, 1 glad), talk (0..1 open), squash, turn, brow */
function ball(g, x, y, R, o = {}) {
  const [lit, deep] = DYE[o.dye || "madder"], q = o.squash || 0; g.save(); g.translate(x, y); g.fillStyle = "rgba(0,0,0,.2)"; g.beginPath(); g.ellipse(0, R * (1.02 - q * .1), R * (.85 + q * .3), R * .13, 0, 0, TAU); g.fill(); g.translate(0, R * q * .4); g.scale(1 + q * .4, 1 - q * .4);
  g.save(); g.rotate(o.turn || 0); const f = g.createRadialGradient(-R * .35, -R * .42, R * .1, 0, 0, R * 1.05); f.addColorStop(0, tone(lit, "#ffffff", .32)); f.addColorStop(.55, lit); f.addColorStop(1, tone(lit, deep, .72)); g.fillStyle = f; g.beginPath(); g.arc(0, 0, R, 0, TAU); g.fill(); g.clip();
  g.lineWidth = R * .035; for (const [a, n, k] of [[.5, 9, .3], [-.75, 9, .22], [1.5, 7, .16]]) { g.save(); g.rotate(a); for (let i = -n; i <= n; i++) { g.strokeStyle = i & 1 ? `rgba(0,0,0,${k})` : `rgba(255,255,255,${k * .7})`; g.beginPath(); g.ellipse(0, i * R * .115 * 1.9 / 2, R * 1.1, R * .42, 0, Math.PI * .08, Math.PI * .92); g.stroke(); } g.restore(); } g.restore();
  const [lx, ly] = o.look || [0, 0], eye = o.eyes ?? 1; for (const s of [-1, 1]) { const ex = s * R * .3 + lx * R * .06, ey = -R * .12 + ly * R * .05; g.fillStyle = CREAM; g.beginPath(); g.ellipse(ex, ey, R * .185, Math.max(R * .02, R * .225 * eye), 0, 0, TAU); g.fill(); if (eye > .2) { g.save(); g.clip(); g.fillStyle = INK; g.beginPath(); g.arc(ex + lx * R * .08, ey + ly * R * .09, R * .1, 0, TAU); g.fill(); g.fillStyle = "#fff"; g.beginPath(); g.arc(ex + lx * R * .08 - R * .035, ey + ly * R * .09 - R * .04, R * .032, 0, TAU); g.fill(); g.restore(); } if (o.brow) { g.strokeStyle = tone(deep, "#000000", .3); g.lineWidth = R * .06; g.lineCap = "round"; g.beginPath(); g.moveTo(ex - R * .15, -R * .43 - s * o.brow * R * .08); g.lineTo(ex + R * .15, -R * .43 + s * o.brow * R * .08); g.stroke(); } }
  const m = o.mouth ?? .6, k = o.talk || 0, mx = lx * R * .05, my = R * .3; g.lineCap = "round"; g.strokeStyle = g.fillStyle = tone(deep, "#000000", .45); g.lineWidth = R * .055; g.beginPath(); if (k > .05) { g.ellipse(mx, my + R * .02, R * .15, R * .04 + R * .16 * k, 0, 0, TAU); g.fill(); g.fillStyle = "#E1715A"; g.beginPath(); g.ellipse(mx, my + R * .1 * k + R * .03, R * .08, R * .05 * k, 0, 0, TAU); g.fill(); } else { g.moveTo(mx - R * .2, my - m * R * .05); g.quadraticCurveTo(mx, my + m * R * .2, mx + R * .2, my - m * R * .05); g.stroke(); } g.restore();
}
const blink = (t, n = 0) => { const u = (t + n * 1.37) % 3.1; return u < .13 ? Math.abs(u - .065) / .065 : 1; };
/** How wide a mouth stands while line l is said: from its words. */
const talking = (l, t) => { if (!l || t < l.at || t > l.end) return 0; const w = l.words.find(w => t < l.at + w.b); return w && t >= l.at + w.a ? .35 + .65 * Math.abs(Math.sin((t - l.at - w.a) * 17)) : 0; };
/** A line by hand: it is drawn while u goes from 0 to 1 and trembles a little, eight times a second. */
function pen(g, pts, u, t, o = {}) {
  if (u <= 0) return; const r = seed((o.id || 1) * 77 + Math.floor(t * 7) % 3), w = o.w || 9, j = o.shake ?? 3; const p = curve(o.closed ? [...pts, pts[0]] : pts, Math.max(24, pts.length * 9)); if (o.straight) p.splice(0, p.length, ...pts.flatMap((a, i) => { const b = pts[i + 1] || (o.closed ? pts[0] : null); return b ? Array.from({ length: 9 }, (_, k) => [mix(a[0], b[0], k / 9), mix(a[1], b[1], k / 9)]) : [a]; }), ...(o.closed ? [pts[0]] : []));
  const n = Math.max(2, Math.ceil(p.length * u)); g.save(); g.lineCap = g.lineJoin = "round"; g.strokeStyle = o.color || INK; g.lineWidth = w; g.beginPath(); let dx = 0, dy = 0; for (let i = 0; i < n; i++) { if (i % 5 === 0) { dx = (r() - .5) * j * 2; dy = (r() - .5) * j * 2; } g.lineTo(p[i][0] + dx, p[i][1] + dy); } if (o.fill && u >= 1) { g.fillStyle = o.fill; g.fill(); } g.stroke(); g.restore();
}
const oval = (x, y, a, b = a, n = 12, s = -1.5) => Array.from({ length: n }, (_, i) => [x + a * Math.cos(s + i / n * TAU), y + b * Math.sin(s + i / n * TAU)]);
const box = (x, y, w, h) => [[x, y], [x + w, y], [x + w, y + h], [x, y + h]];
