/* The film of the landing page: one thread leads through every act, on a stage of moving cloth.
   Nothing is loaded from elsewhere and nothing is remembered. For people who ask for less movement the page stays as film.css lays it out. */
(() => {
'use strict';
const root = document.documentElement;
const calm = matchMedia('(prefers-reduced-motion: reduce)');
calm.addEventListener('change', () => location.reload());
if (calm.matches) return;
root.classList.add('film');
// On paper the page is as film.css lays it out without the film; afterwards it begins anew.
addEventListener('beforeprint', () => root.classList.remove('film'));
addEventListener('afterprint', () => location.reload());

const $ = (q, e = document) => e.querySelector(q), $$ = (q, e = document) => [...e.querySelectorAll(q)];
const clamp = (x, a = 0, b = 1) => x < a ? a : x > b ? b : x;
const mix = (a, b, t) => a + (b - a) * t;
const part = (x, a, b) => clamp((x - a) / (b - a));
const ease = t => t * t * (3 - 2 * t);
const out = t => 1 - (1 - t) ** 3;
const TAU = Math.PI * 2;
const make = (tag, name, into) => { const e = document.createElement(tag); if (name) e.className = name; if (into) into.append(e); return e; };
const rgb = h => [1, 3, 5].map(i => parseInt(h.slice(i, i + 2), 16) / 255);
const css = (c, a = 1) => `rgba(${c.map(v => Math.round(clamp(v) * 255)).join()},${a})`;
const tone = (a, b, t) => a.map((v, i) => mix(v, b[i], t));
const CREAM = rgb('#F6EFE2'), GOLD = rgb('#F4B93F'), DYES = ['#D9553A', '#2F8AD0', '#7674E0', '#1F9C86', '#A760B4', '#D08A22', '#6E9C35', '#D4537C'].map(rgb);

/* ---------- The cloth: folds, light and the hem of the next act, in one shader ---------- */
const VERTEX = 'attribute vec2 a;void main(){gl_Position=vec4(a,0.,1.);}';
const FRAGMENT = `
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform vec2 R,L;uniform float T,S,E,W,Z;uniform vec3 A0,A1,B0,B1,H,N0,N1;
float f(vec2 p){float t=T*.16;p+=.3*vec2(sin(p.y*1.9+t*1.3),cos(p.x*1.4-t));
 float h=sin(p.x*2.7+sin(p.y*1.2+t)*1.5+t*1.6)*.55;
 h+=sin(p.x*5.3-p.y*2.1+t*2.1+sin(p.y*2.4)*.9)*.24;
 return h+sin(p.x*9.1+p.y*4.3-t*1.8)*.075;}
vec3 cloth(vec2 p,vec2 l,vec3 lit,vec3 deep,float d){
 const float e=.014;float h=f(p),x=f(p+vec2(e,0.)),y=f(p+vec2(0.,e));
 vec3 n=normalize(vec3((h-x)/e*d,(h-y)/e*d,1.));
 vec3 v=normalize(vec3(l,.62));float q=dot(l,l);float o=1./(1.+1.15*q);
 float k=max(dot(n,v),0.);float g=pow(max(dot(normalize(v+vec3(0.,0.,1.)),n),0.),26.);
 vec3 c=mix(deep,lit,clamp(k*o*1.55*smoothstep(-1.15,.75,h),0.,1.));
 return c+(lit*.75+vec3(.10,.075,.05))*g*o*.42;}
void main(){
 vec2 u=gl_FragCoord.xy/R;u.y=1.-u.y;float r=R.x/R.y;vec2 p=vec2(u.x*r,u.y);vec2 m=vec2(L.x*r,L.y);
 float b=E+W*(sin(u.x*r*3.1+T*.9)*.022+sin(u.x*r*7.3-T*1.3)*.009);
 vec2 w=p*Z+vec2(0.,S);vec3 c;
 if(u.y<b){c=cloth(w,m-p,A0,A1,.2);c*=1.-W*.62*exp((u.y-b)*15.);}
 else{float d=u.y-b;c=cloth(w+vec2(2.3,.7),m-p,B0,B1,.2);
  c*=1.+W*(.5*exp(-d*130.)-.28*exp(-abs(d-.018)*120.));
  float s=smoothstep(.0021,.0011,abs(d-.034))*smoothstep(.42,.5,abs(fract(u.x*r*34.)-.5)*2.);
  c=mix(c,vec3(.95,.72,.25),W*s*.9);}
 vec2 g=vec2((u.x-H.x)*r,u.y-H.y);float q=length(g);
 if(H.z>.001){float i=smoothstep(H.z,H.z*.985-.0015,q);
  vec3 n=cloth(p*.8+vec2(5.,S*.6),m-p,N0,N1,.16);
  vec2 a=g-H.z*vec2(-.3+.05*sin(T*.7),.12+.06*cos(T*.9)),z=g-H.z*vec2(.32+.05*cos(T*.6),-.1+.06*sin(T*.8));
  float y=.022*min(H.z*3.,1.);n+=vec3(1.,.72,.32)*(y*y*1.6/(dot(a,a)+y*y*.5))*.32+vec3(1.,.9,.75)*(y*y*1.6/(dot(z,z)+y*y*.5))*.26;
  n*=mix(.35,1.,smoothstep(0.,.32,1.-q/H.z));c=mix(c,n,i);}
 vec2 v=u-.5;c*=1.-dot(v,v)*.78;
 c+=(fract(sin(dot(gl_FragCoord.xy,vec2(12.9898,78.233)))*43758.5453)-.5)*.014;
 gl_FragColor=vec4(c,1.);}`;

function weaver(canvas) {
  let gl = null;
  try { gl = canvas.getContext('webgl', { alpha: false, antialias: false, depth: false, powerPreference: 'low-power', failIfMajorPerformanceCaveat: !/[?&]soft\b/.test(location.search) }); } catch { /* no picture card: the still cloth of film.css stays */ }
  if (!gl) return null;
  const piece = (kind, text) => { const s = gl.createShader(kind); gl.shaderSource(s, text); gl.compileShader(s); return s; };
  const at = {}; let lost = false;
  function begin() {
    const p = gl.createProgram(); gl.attachShader(p, piece(gl.VERTEX_SHADER, VERTEX)); gl.attachShader(p, piece(gl.FRAGMENT_SHADER, FRAGMENT)); gl.linkProgram(p);
    if (!gl.getProgramParameter(p, gl.LINK_STATUS)) return false;
    gl.useProgram(p); gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer()); gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW);
    gl.enableVertexAttribArray(0); gl.bindAttribLocation(p, 0, 'a'); gl.vertexAttribPointer(gl.getAttribLocation(p, 'a'), 2, gl.FLOAT, false, 0, 0);
    for (const n of ['R', 'L', 'T', 'S', 'E', 'W', 'Z', 'A0', 'A1', 'B0', 'B1', 'H', 'N0', 'N1']) at[n] = gl.getUniformLocation(p, n);
    return true;
  }
  if (!begin()) return null;
  canvas.addEventListener('webglcontextlost', e => { e.preventDefault(); lost = true; });
  canvas.addEventListener('webglcontextrestored', () => { lost = !begin(); });
  return {
    size(w, h) { canvas.width = Math.max(2, Math.round(w)); canvas.height = Math.max(2, Math.round(h)); gl.viewport(0, 0, canvas.width, canvas.height); },
    draw(o) {
      if (lost) return;
      gl.uniform2f(at.R, canvas.width, canvas.height); gl.uniform2f(at.L, o.light[0], o.light[1]);
      gl.uniform1f(at.T, o.time); gl.uniform1f(at.S, o.slide); gl.uniform1f(at.E, o.edge); gl.uniform1f(at.W, o.hem); gl.uniform1f(at.Z, o.zoom);
      gl.uniform3fv(at.A0, o.a[0]); gl.uniform3fv(at.A1, o.a[1]); gl.uniform3fv(at.B0, o.b[0]); gl.uniform3fv(at.B1, o.b[1]);
      gl.uniform3fv(at.H, o.hole); gl.uniform3fv(at.N0, o.night[0]); gl.uniform3fv(at.N1, o.night[1]);
      gl.drawArrays(gl.TRIANGLES, 0, 3);
    },
    end() { canvas.remove(); },
  };
}

/* ---------- The thread: where it lies is a row of points; how it looks is drawn here ---------- */
const N = 168;
/** A smooth way through a few points [x, y, z], cut into N pieces of the same length. */
function way(c) {
  const X = [], Y = [], Z = [], D = [0], q = 14;
  for (let i = 0; i < c.length - 1; i++) {
    const a = c[Math.max(i - 1, 0)], b = c[i], d = c[i + 1], e = c[Math.min(i + 2, c.length - 1)];
    for (let k = i ? 1 : 0; k <= q; k++) {
      const t = k / q, t2 = t * t, t3 = t2 * t;
      const at = j => .5 * (2 * b[j] + (d[j] - a[j]) * t + (2 * a[j] - 5 * b[j] + 4 * d[j] - e[j]) * t2 + (3 * b[j] - a[j] - 3 * d[j] + e[j]) * t3);
      X.push(at(0)); Y.push(at(1)); Z.push(c[0].length > 2 ? at(2) : -1);
    }
  }
  for (let i = 1; i < X.length; i++) D.push(D[i - 1] + Math.hypot(X[i] - X[i - 1], Y[i] - Y[i - 1]));
  const p = { x: new Float32Array(N), y: new Float32Array(N), z: new Float32Array(N), w: 10, from: 0, to: 1 }, all = D[D.length - 1] || 1;
  for (let i = 0, k = 1; i < N; i++) {
    const s = all * i / (N - 1); while (k < D.length - 1 && D[k] < s) k++;
    const t = clamp((s - D[k - 1]) / ((D[k] - D[k - 1]) || 1));
    p.x[i] = mix(X[k - 1], X[k], t); p.y[i] = mix(Y[k - 1], Y[k], t); p.z[i] = mix(Z[k - 1], Z[k], t);
  }
  return p;
}
/** From one place to another; the front end goes first and the rest follows. */
function blend(a, b, t) {
  if (t <= 0) return a; if (t >= 1) return b;
  const p = { x: new Float32Array(N), y: new Float32Array(N), z: new Float32Array(N), w: mix(a.w, b.w, ease(t)), from: mix(a.from, b.from, t), to: mix(a.to, b.to, t) };
  for (let i = 0; i < N; i++) { const k = ease(clamp(t * 1.5 - .5 * (1 - i / N))); p.x[i] = mix(a.x[i], b.x[i], k); p.y[i] = mix(a.y[i], b.y[i], k); p.z[i] = mix(a.z[i], b.z[i], k); }
  return p;
}

/** One cord from point [a] to point [b] (of 0..N-1), with its shadow, its twist and its shine. */
function cord(g, p, a, b, w, one, two, roll = 0, o = {}) {
  a = Math.max(0, a); b = Math.min(N - 1, b); if (b - a < .5 || w < .3) return;
  const i0 = Math.floor(a), i1 = Math.ceil(b), n = i1 - i0 + 1, x = new Float32Array(n), y = new Float32Array(n);
  for (let i = 0; i < n; i++) { x[i] = p.x[i0 + i]; y[i] = p.y[i0 + i]; }
  const cut = (i, j, t) => { x[i] = mix(x[i], x[j], t); y[i] = mix(y[i], y[j], t); };
  if (n > 1) { cut(0, 1, a - i0); cut(n - 1, n - 2, i1 - b); }
  const line = new Path2D(); line.moveTo(x[0], y[0]);
  for (let i = 1; i < n - 1; i++) line.quadraticCurveTo(x[i], y[i], (x[i] + x[i + 1]) / 2, (y[i] + y[i + 1]) / 2);
  line.lineTo(x[n - 1], y[n - 1]);
  const over = (s, wide, dx, dy) => { g.save(); g.translate(dx * w, dy * w); g.strokeStyle = s; g.lineWidth = wide * w; g.stroke(line); g.restore(); };
  const shade = f => { if (!two) return css(tone(one, [0, 0, 0], f)); const s = g.createLinearGradient(p.x[0], p.y[0], p.x[N - 1], p.y[N - 1]); s.addColorStop(0, css(tone(one, [0, 0, 0], f))); s.addColorStop(.38, css(tone(one, [0, 0, 0], f))); s.addColorStop(.7, css(tone(two, [0, 0, 0], f))); s.addColorStop(1, css(tone(two, [0, 0, 0], f))); return s; };
  g.lineCap = o.dash ? 'round' : o.cap || 'round'; g.lineJoin = 'round'; if (o.dash) g.setLineDash(o.dash);
  if (!o.bare) {
    if (o.on) { // where the cord lies on itself, the shadow falls on the cord alone, and only near the crossing
      const k = clamp(Math.round(o.on - i0), 0, n - 2), fall = new Path2D(); fall.moveTo(x[k], y[k]); for (let i = k + 1; i < n; i++) fall.lineTo(x[i], y[i]);
      g.save(); g.globalCompositeOperation = 'source-atop'; g.translate(w * .08, w * .24); for (const [d, s] of [[.16, 1.6], [.2, 1.3]]) { g.strokeStyle = `rgba(0,0,0,${d})`; g.lineWidth = s * w; g.stroke(fall); } g.restore();
    } else for (const [d, s, e] of [[.09, 1.75, .66], [.1, 1.45, .5], [.12, 1.2, .36]]) over(`rgba(0,0,0,${d})`, s, e * .34, e);
  }
  const round = w > 34 ? 8 : w > 16 ? 5 : 3; // the thicker, the finer its shading
  for (let i = 0; i < round; i++) { const k = i / (round - 1); over(shade(.56 * (1 - k) ** 1.5), mix(1, .34, k), -.11 * k, -.15 * k); }
  if (!o.dash && w > 5) {
    // The twist: short curves across the cord, each a little further along it.
    const step = w * .56, h = w * .46, lean = w * .34, marks = new Path2D(), shine = new Path2D(), hair = new Path2D(); let gone = 0; for (let i = 1; i <= i0; i++) gone += Math.hypot(p.x[i] - p.x[i - 1], p.y[i] - p.y[i - 1]);
    let k = Math.ceil(gone / step - roll), at = (k + roll) * step - gone; // counted from the cord's beginning, so that a part drawn again matches
    for (let i = 1; i < n; i++) {
      const dx = x[i] - x[i - 1], dy = y[i] - y[i - 1], d = Math.hypot(dx, dy); if (d < .01) continue;
      const c = dx / d, s = dy / d;
      for (; at < d; at += step, k++) {
        const px = x[i - 1] + c * at, py = y[i - 1] + s * at;
        for (const [q, off] of [[marks, 0], [shine, w * .13]]) {
          const mx = px + c * off, my = py + s * off;
          q.moveTo(mx - c * lean + s * h, my - s * lean - c * h);
          q.bezierCurveTo(mx - c * lean * .1 + s * h * .62, my - s * lean * .1 - c * h * .62, mx + c * lean * .1 - s * h * .62, my + s * lean * .1 + c * h * .62, mx + c * lean - s * h, my + s * lean + c * h);
        }
        if (w > 22) { const f = Math.sin(k * 12.9) * .5, e = k & 1 ? 1 : -1; hair.moveTo(px + s * h * e, py - c * h * e); hair.quadraticCurveTo(px + s * h * e * 1.18 + c * w * .1, py - c * h * e * 1.18 + s * w * .1, px + s * h * e * (1.2 + f * .16) + c * w * (.24 + f * .2), py - c * h * e * (1.2 + f * .16) + s * w * (.24 + f * .2)); }
      }
      at -= d;
    }
    g.lineCap = 'round';
    g.strokeStyle = 'rgba(60,20,0,.34)'; g.lineWidth = w * .085; g.stroke(marks);
    g.strokeStyle = 'rgba(255,255,255,.3)'; g.lineWidth = w * .05; g.stroke(shine);
    if (w > 22) { g.strokeStyle = shade(.05); g.lineWidth = Math.max(.7, w * .014); g.stroke(hair); }
  }
  g.lineCap = 'butt'; over('rgba(255,255,255,.3)', .13, -.2, -.25); g.setLineDash([]);
}

/** The sign of the app: the thread comes in from the left, ties one loop and goes on to the right. Its line is at cy + 1.17 R. */
const LOOP = [[-2.2, 1.17], [-1.3, 1.16], [-.6, 1.04], [.1, .8], [.65, .5], [.95, 0], [.72, -.55], [0, -.75], [-.62, -.5], [-.94, .05], [-.65, .6], [0, .95], [.6, 1.13], [1.4, 1.18], [2.3, 1.17]];
const FOOT = 1.17;

function start() {
  const stage = $('.stage'), glass = $('.cloth'), back = $('.stage .rope'), front = $('.front'), bar = $('.bar'), float = $('.float');
  const g = back.getContext('2d'), v = front.getContext('2d'), weave = weaver(glass);
  if (!weave) glass.remove();
  const acts = $$('.act').map(el => ({ el, name: el.dataset.act, hold: $('.hold', el), dye: el.dataset.dye }));
  const act = Object.fromEntries(acts.map(a => [a.name, a]));
  const dyes = {}; $$('[data-dye]').forEach(e => { if (!dyes[e.dataset.dye]) { const s = getComputedStyle(e); dyes[e.dataset.dye] = [rgb(s.getPropertyValue('--lit').trim()), rgb(s.getPropertyValue('--deep').trim())]; } });
  let W = 0, H = 0, wide = true, dpr = 1, fine = weave ? .6 : 0;

  // ---- what the acts need
  const word = $('.wordmark'), letters = [...word.textContent.trim()];
  word.setAttribute('aria-label', word.textContent.trim()); word.textContent = '';
  const hung = letters.map(c => { const s = make('span', '', word); s.textContent = c; s.setAttribute('aria-hidden', 'true'); return s; });
  const hint = $('.hint'), no = $$('.none h2 span'), after = $('.none .after');
  const beats = $$('.beat'), line = $('.line'), own = $('#own'), carried = $('.carried');
  const shots = $$('.shot'), device = $('.device'), reelHold = act.reel.hold;
  for (let i = 1; i < 9; i++) make('i', '', device).style.transform = `translateZ(${-i * 2.2}px)`;
  const face = make('div', 'face', device), films = shots.map(s => { const i = make('img', '', face); i.alt = ''; i.decoding = 'async'; i.src = $('img', s).getAttribute('src'); return i; }), glare = make('div', 'glare', face);
  const giants = shots.map(s => { const e = make('div', 'giant'); e.textContent = s.dataset.word; reelHold.prepend(e); return e; });
  const flags = $$('.flag'), rail = $('.line-of-flags'), games = $('.parade .copy');
  const credits = $$('.credits li'), end = $('.finale h2'), wait = $$('[data-rise]');

  let glyphs = [];
  function spell(text) {
    line.textContent = '';
    glyphs = [...text].map((c, i) => { const s = make('span', '', line), t = make('i', '', s), b = make('b', '', s); t.textContent = c; return { s, t, b: [b, make('b', '', s), make('b', '', s)].map((b, j) => { const z = i * 3 + j; b.style.height = `${.3 + .56 * Math.abs(Math.sin(z * 7.7 + c.charCodeAt(0)))}em`; b.style.background = css(DYES[(z * 5 + c.charCodeAt(0)) % 8]); return b; }), x: 0 }; });
    if (W) for (const l of glyphs) l.x = l.s.offsetLeft + l.s.offsetWidth / 2;
  }
  spell(line.textContent.trim());
  own.addEventListener('input', () => { spell(own.value.trim() || own.placeholder); stir(); });

  /** Where a box lies in the act that holds it, whatever is moved on the screen just now. */
  const box = (e, hold) => { let x = 0, y = 0, n = e; while (n && n !== hold) { x += n.offsetLeft; y += n.offsetTop; n = n.offsetParent; } return { x, y, w: e.offsetWidth, h: e.offsetHeight }; };
  const at = {};
  function measure() {
    W = root.clientWidth; H = stage.clientHeight; wide = W / innerHeight >= 1.25;
    dpr = Math.min(devicePixelRatio || 1, wide ? 1.5 : 2);
    for (const c of [back, front]) { c.width = Math.round(W * dpr); c.height = Math.round(H * dpr); }
    weave?.size(W * fine, H * fine);
    const y0 = scrollY; for (const a of acts) { a.top = a.el.getBoundingClientRect().top + y0; a.h = a.el.offsetHeight; a.run = Math.max(1, a.h - (a.hold ? a.hold.offsetHeight : 0)); }
    const w = box(word, act.overture.hold), high = parseFloat(getComputedStyle(word).fontSize);
    const top = w.y + high * .04, room = top - (H < 560 ? 14 : wide ? 84 : 112), R = Math.min(room / 2.25, W * .3, 270);
    at.sign = { x: W / 2, y: top - R * .15 - high * .035 - FOOT * R, R };
    at.no = no.map(e => ({ ...box(e, act.none.hold) }));
    at.line = box(line, act.say.hold); at.lineY = at.line.y + at.line.h * .98 + 8;
    const d = box(device, reelHold); at.device = { x: d.x + d.w / 2, y: d.y, w: d.w, h: d.h };
    at.railY = Math.max(H < 560 ? 72 : 92, H * (wide ? .125 : .13)); at.pitch = flags[0].offsetWidth; at.rail = at.pitch * flags.length;
    hint.style.top = `${at.sign.y + FOOT * R - R * .14 - (wide ? 40 : 58)}px`;
    const e = box(end, act.finale.hold), F = Math.min((e.y - (H < 560 ? 20 : 100)) / 2.35, W * .28, 260); at.end = { x: W / 2, y: e.y - F * .3 - FOOT * F, R: F };
    at.spine = Math.max(13, wide ? W * .045 : 13);
    for (const l of glyphs) l.x = l.s.offsetLeft + l.s.offsetWidth / 2;
    credits.forEach(li => { li.at = li.offsetTop + li.offsetHeight / 2; });
  }

  // ---- moving things: only what changed is written
  const last = new WeakMap();
  function put(e, transform, opacity) {
    const was = last.get(e) || {}; if (was.t !== transform) e.style.transform = transform;
    if (opacity !== undefined) { opacity = Math.round(opacity * 100) / 100; if (was.o !== opacity) e.style.opacity = opacity; }
    last.set(e, { t: transform, o: opacity });
  }

  // ---- a plucked thread: a wave that runs to both ends and dies away
  const bend = new Float32Array(N), speed = new Float32Array(N); let alive = 0;
  function pluck(i, force, broad = 7) { for (let k = Math.max(1, Math.round(i - broad * 2.5)); k < Math.min(N - 1, i + broad * 2.5); k++) speed[k] += force * Math.exp(-(((k - i) / broad) ** 2)); alive = 1; }
  function swing(dt) {
    if (!alive) return; let most = 0;
    for (let s = 0; s < 3; s++) { const h = Math.min(dt, .034) / 3 * 60; for (let i = 1; i < N - 1; i++) speed[i] += (.2 * (bend[i - 1] + bend[i + 1] - 2 * bend[i]) - .012 * bend[i]) * h; for (let i = 1; i < N - 1; i++) { speed[i] *= 1 - .028 * h; bend[i] += speed[i] * h; } }
    for (let i = 0; i < N; i++) most = Math.max(most, Math.abs(bend[i]), Math.abs(speed[i]) * 4);
    if (most < .08) { alive = 0; bend.fill(0); speed.fill(0); }
  }
  function shake(p) {
    if (!alive) return p; const q = { ...p, x: Float32Array.from(p.x), y: Float32Array.from(p.y) };
    for (let i = 1; i < N - 1; i++) { const dx = p.x[i + 1] - p.x[i - 1], dy = p.y[i + 1] - p.y[i - 1], d = Math.hypot(dx, dy) || 1; q.x[i] -= dy / d * bend[i]; q.y[i] += dx / d * bend[i]; }
    return q;
  }

  // ---- the places of the thread
  const flat = (y, w, sag = 0) => Object.assign(way([[-60, y], [W * .25, y + sag * .7], [W * .5, y + sag], [W * .75, y + sag * .7], [W + 60, y]]), { w });
  function sign(s) {
    const l = -(s.x + 80) / s.R, r = (W - s.x + 80) / s.R, c = [];
    if (l < -4) c.push([l, FOOT], [(l - 3) / 2, FOOT], [-3, FOOT]); else c.push([Math.min(l, -3), FOOT]);
    c.push(...LOOP); if (r > 4) c.push([3.1, FOOT], [(r + 3) / 2, FOOT], [r, FOOT]); else c.push([Math.max(r, 3.1), FOOT]);
    return Object.assign(way(c.map(([x, y]) => [s.x + x * s.R, s.y + y * s.R])), { w: s.R * .27, knot: true });
  }
  function snake() {
    const [a, b, c] = at.no, r = Math.min(W + 30, Math.max(a.x + a.w, b.x + b.w) + W * .07), l = Math.max(-30, Math.min(b.x, c.x) - W * .07), m = q => q.y + q.h * .55, i = W * .03;
    return Object.assign(way([[-60, m(a) + 14], [a.x, m(a) + 4], [a.x + a.w * .5, m(a) - 5], [a.x + a.w, m(a) + 2], [r, (m(a) + m(b)) / 2], [b.x + b.w + i * .4, m(b) + 1], [b.x + b.w * .5, m(b) + 5], [b.x, m(b) - 2],
      [l, (m(b) + m(c)) / 2], [c.x - i * .4, m(c)], [c.x + c.w * .5, m(c) - 5], [c.x + c.w, m(c) + 3], [W + 60, m(c) - 10]]), { w: clamp(a.h * .13, 9, 24) });
  }
  const upright = (x, t, w) => Object.assign(way([0, 1, 2, 3, 4, 5].map(i => [x + Math.sin(i * 1.3 + t * .5) * 5, -60 + (H + 120) * i / 5])), { w });
  /** The coil round the phone: it lies under the phone, and climbs up and down it while the phone turns. */
  function coil(turn, t) {
    const d = at.device, up = Math.sin(Math.PI * turn), low = wide ? d.y + d.h * 1.03 : Math.min(d.y + d.h * 1.02, H + 70), y = mix(low, d.y + d.h * .06, ease(up)), rx = d.w * (.68 + .05 * up), ry = d.w * .13, c = [];
    c.push([-60, y + H * .1, -1], [d.x - rx - W * .16, y + ry * 1.4 + H * .02, -1]);
    for (let k = 0; k <= 14; k++) { const a = Math.PI - k / 14 * TAU * 1.5; c.push([d.x + Math.cos(a) * rx, y + Math.sin(a) * ry + (.5 - k / 14) * d.w * .16, k === 0 || k === 14 ? 0 : Math.sin(a)]); }
    c.push([d.x + rx + W * .1, y - ry + Math.sin(t) * 5, -1], [W + 60, y - H * .06, -1]);
    return Object.assign(way(c), { w: wide ? 15 : 11 });
  }
  const swell = shift => x => { const u = (x + shift) / at.pitch - .5; return at.railY + Math.cos(u * Math.PI) ** 2 * (wide ? 26 : 15); };
  function garland(shift) { const y = swell(shift), p = { x: new Float32Array(N), y: new Float32Array(N), z: new Float32Array(N).fill(-1), w: wide ? 13 : 10, from: 0, to: 1 }; for (let i = 0; i < N; i++) { p.x[i] = -60 + (W + 120) * i / (N - 1); p.y[i] = y(p.x[i]); } return p; }
  const parade = p => mix(-W * (wide ? .52 : .3), at.rail - W * (wide ? .9 : .84), p);

  const places = {
    overture: p => { const k = ease(part(p, .12, 1)), s = at.sign, z = 1 + (Math.exp(k * 3.3) - 1) * .8; return Object.assign(sign({ x: mix(s.x, W / 2, k), y: mix(s.y, H / 2 + s.R * .02, Math.min(1, k * 1.6)), R: s.R * z }), { zoom: z }); },
    none: p => { const a = Object.assign(snake(), { to: part(p, .02, .6) }); return blend(a, Object.assign(flat(at.lineY, 12), { to: 1 }), part(p, .66, .86)); },
    say: (p, t) => flat(at.lineY, 12, Math.sin(t * .8) * 4),
    reel: (p, t) => { const f = reel(p); return coil(f.turn, t); },
    parade: p => garland(parade(p)),
    roll: (p, t) => upright(at.spine, t, wide ? 13 : 9),
    truth: (p, t) => upright(at.spine, t, wide ? 13 : 9),
    getting: (p, t) => upright(W - at.spine, t, wide ? 13 : 9),
    finale: () => sign(at.end),
  };
  const HOLD = .6;
  function reel(p) { const u = clamp(p) * (shots.length - 1 + HOLD), s = Math.min(shots.length - 1, Math.floor(u)), r = u - s; return { s, turn: s < shots.length - 1 ? ease(part(r, HOLD, 1)) : 0, r, u }; }

  // ---- what the words and pictures of each act do
  const show = {
    overture(p, t) {
      const k = part(p, .12, .5), s = at.sign, P = pose, h = act.overture.hold;
      hung.forEach((e, i) => { const x = e.offsetLeft + e.offsetWidth / 2 + word.offsetLeft, j = clamp(Math.round((x + 80) / (W + 160) * N), 1, N - 2), born = out(part(t, .75 + i * .06, 1.75 + i * .06)), b = alive && p < .1 ? bend[nearX(P, x)] : 0;
        put(e, `translate(${(x - s.x) * k * 1.5}px,${(1 - born) * 190 + b + (H * .5) * k * k}px) rotate(${(Math.sin(t * 1.1 + i * .8) * .9 + b * .22 + (1 - born) * (i % 2 ? 13 : -13)).toFixed(2)}deg) scale(${1 + k * 1.3})`, born * (1 - k)); });
      const o = $('.opening', h); put(o, `translateY(${k * H * .3}px)`, 1 - part(p, .05, .3)); o.style.pointerEvents = p > .2 ? 'none' : '';
      hint.style.visibility = p > .03 ? 'hidden' : '';
    },
    none(p) {
      const d = part(p, .02, .6), q = ease(part(p, .64, .82));
      no.forEach((e, i) => { const c = part(d, .1 + i * .3, .34 + i * .3); put(e, `translateY(${(q * (i - 1) * -34 + q * 60).toFixed(1)}px) rotate(${(q * (i % 2 ? 5 : -4)).toFixed(2)}deg) scale(${(1 - q * .16).toFixed(3)})`, (1 - c * .56) * (1 - q)); });
      const a = ease(part(p, .76, .9)); put(after, `translateY(${(1 - a) * 46}px)`, a);
    },
    say(p, t) {
      [[-1, 0, .25, .32], [.36, .43, .57, .63], [.68, .75, 2, 3]].forEach(([a, b, c, d], i) => { const k = ease(part(p, a, b)), l = ease(part(p, c, d)), o = k * (1 - l); put(beats[i], `translateY(${((1 - k) * 52 - l * 52).toFixed(1)}px)`, o); beats[i].style.pointerEvents = o > .5 ? '' : 'none'; });
      const n = glyphs.length;
      glyphs.forEach((l, i) => {
        const lag = i / n * .5, a = ease(clamp(part(p, .24, .44) * 1.5 - lag)), b = ease(clamp(part(p, .58, .78) * 1.5 - lag)), y = a * (1 - b);
        const far = ((i + .5) / n * (W + 80) + t * 46) % (W + 80) - 40, x = (far - l.x) * y, hop = Math.sin(clamp(a) * Math.PI) * (b ? 0 : 1) + Math.sin(b * Math.PI);
        put(l.s, `translate(${x.toFixed(1)}px,${(-hop * H * .07).toFixed(1)}px) rotate(${(hop * (i % 2 ? 24 : -24)).toFixed(1)}deg)`);
        put(l.t, `scaleY(${(1 - y).toFixed(3)})`, 1 - y); const gap = (W + 80) / n / 3 * y; l.b.forEach((b, j) => put(b, `translateX(${((j - 1) * gap).toFixed(1)}px) scaleY(${(y * (.86 + .14 * Math.sin(t * 3 + i * 2.1 + j * 1.7))).toFixed(3)})`));
        l.t.style.color = b > .5 ? '#F4B93F' : '';
      });
      put(carried, 'none', ease(part(p, .4, .48)));
    },
    reel(p, t) {
      const { s, turn, r, u } = reel(p);
      shots.forEach((e, i) => {
        const inn = i === 0 ? 1 : i === s ? 1 : i === s + 1 ? ease(part(turn, .58, 1)) : 0, gone = i < s ? 1 : i === s ? ease(part(turn, 0, .4)) : 0, o = inn * (1 - gone), mid = wide ? '-50%' : '0px';
        const c = $('.copy', e); put(c, `translateY(calc(${mid} + ${((1 - inn) * 70 - gone * 70).toFixed(1)}px))`, o); e.classList.toggle('on', o > .6);
        const g = giants[i], near = clamp(1 - Math.abs(u - i - .3) * 1.5); put(g, `translate(${((.3 - (u - i)) * W * .55 + W * .1).toFixed(1)}px,-50%)`, near); g.style.visibility = near > 0 ? '' : 'hidden';
      });
      const face = turn > .5 ? s + 1 : s; films.forEach((f, i) => f.classList.toggle('on', i === face));
      const a = turn > .5 ? turn * 180 - 180 : turn * 180, come = 1 - ease(enter), rest = wide ? -17 : -9, k = Math.sin(Math.PI * turn);
      put(device, `translate3d(0,${(come * H * .7 - k * 14 + Math.sin(t * .9) * 5).toFixed(1)}px,${(-k * 120).toFixed(1)}px) rotateX(${(5 + (.5 - light[1]) * 7 + come * 26).toFixed(2)}deg) rotateY(${(a + (rest + (light[0] - .5) * 12) * (1 - k * .6) + come * 70).toFixed(2)}deg) rotateZ(${((1 - k) * 2.2).toFixed(2)}deg)`);
      glare.style.backgroundPosition = `${(60 - a * .8 + light[0] * 30 - r * 24).toFixed(1)}% 0`;
    },
    parade(p, t) {
      const x = parade(p), y = swell(x);
      put(rail, `translate3d(${-x.toFixed(1)}px,0,0)`);
      flags.forEach((f, i) => { const c = (i + .5) * at.pitch; if (Math.abs(c - x - W / 2) > W * .8 + at.pitch) return; put(f, `translateY(${(y(c - x) + 3).toFixed(1)}px) rotate(${(clamp(-rush * 16, -17, 17) + Math.sin(t * 1.25 + i * 1.7) * 1.5).toFixed(2)}deg)`); });
      const o = ease(part(enter, .55, 1)); put(games, `translateY(${(1 - o) * 60}px)`, o);
    },
    roll() {
      const m = y + H * .54; let best = -1, near = 1e9;
      credits.forEach((li, i) => { const d = Math.abs(li.at + act.roll.top + 0 - m); if (d < near) { near = d; best = i; } const k = clamp(1 - d / (H * .42)); put(li, `translateX(${(k * k * (wide ? 34 : 10)).toFixed(1)}px)`, .28 + .72 * k); });
      credits.forEach((li, i) => li.classList.toggle('now', i === best && near < H * .12));
    },
  };

  // ---- behind the phone: a small scene for each picture, spun from the same thread
  function behind(s, a, t) {
    if (a <= .01) return; g.save(); g.globalAlpha = a; const d = at.device, my = wide ? H * .5 : d.y + d.h * .2, L = wide ? 9 : 6, lane = k => wide ? mix(H * .095, my, ease(part(k, .36, .66))) : my; // beside the phone the threads keep above the words
    const run = (f, n = 9) => way(Array.from({ length: n }, (_, i) => f(i / (n - 1))));
    if (s === 0) for (let i = 0; i < 8; i++) { const x = W * (i + .5) / 8 + Math.sin(i * 9) * 20, low = x < W * .52 || !wide ? (wide ? H * (.1 + .05 * Math.sin(i * 5)) : at.device.y * .09) : H * (.62 + .3 * Math.sin(i * 5)); cord(g, run(k => [x + Math.sin(k * 3 + t * .8 + i) * 12 * k, -40 + (low + 40) * k * a], 5), 0, N - 1, L * .7, DYES[i], null, 0); const e = low * a; g.fillStyle = css(DYES[i]); g.beginPath(); g.arc(x + Math.sin(3 + t * .8 + i) * 12, e, L * 1.3, 0, TAU); g.fill(); }
    if (s === 1) { const q = run(k => [d.x - d.w * (wide ? .95 : .66) + Math.sin(k * 4 + t * .6) * (wide ? 10 : 5), wide ? -40 + (H + 80) * k * a : mix(H + 40, d.y - 10, k * a)]); cord(g, q, 0, N - 1, L * 1.2, DYES[3], null, 0); for (let i = 1; i < 6; i++) { const j = Math.round(N * i / 6.3); g.strokeStyle = css(DYES[3]); g.lineWidth = L * .8; g.lineCap = 'round'; g.beginPath(); g.moveTo(q.x[j], q.y[j]); g.lineTo(q.x[j] + d.w * .3 * a, q.y[j] - 6); g.stroke(); g.fillStyle = css(CREAM); g.beginPath(); g.arc(q.x[j], q.y[j], L * 1.25, 0, TAU); g.fill(); } }
    if (s === 2) { // two voices, twisted into one braid; it swells as people speak
      const talk = x => (.35 + .65 * Math.abs(Math.sin(x * 5 - t * 2.3) * Math.sin(x * 11 + t * 1.7))) * H * (wide ? .1 : .055), f = 7, cords = [0, 1].map(o => { const p = { x: new Float32Array(N), y: new Float32Array(N) }; for (let i = 0; i < N; i++) { const k = i / (N - 1); p.x[i] = -30 + (W + 60) * k; p.y[i] = lane(k) + Math.sin(k * TAU * f + t * 1.4 + o * Math.PI) * talk(k) * (wide ? mix(.5, 1, part(k, .4, .6)) : 1); } return p; });
      const cross = []; for (let i = 0; i <= f * 2 + 2; i++) { const k = (i * .5 - t * 1.4 / TAU % 1 + .25) / f; cross.push(clamp(k, 0, 1) * (N - 1)); }
      const col = [CREAM, DYES[7]], w = L * 2; for (let i = 0; i < cross.length - 1; i++) { const m = i & 1, A = cross[i] - .6, B = cross[i + 1] + .6; cord(g, cords[m], A, Math.min(B, a * N), w, col[m], null, 0, { cap: 'butt' }); cord(g, cords[1 - m], A, Math.min(B, a * N), w, col[1 - m], null, 0, { cap: 'butt' }); } }
    if (s === 3) for (let i = 0; i < 16; i++) { const u = i / 16 * TAU + t * .14, r = wide ? Math.min(H * .43, W * .3) : W * .47, x = d.x + Math.cos(u) * r * 1.08, e = my + Math.sin(u) * (wide || Math.sin(u) > 0 ? r : Math.max(0, my - d.y - 24)), hop = i % 4 === 0 ? Math.abs(Math.sin(t * 2 + i)) * 20 : 0; g.fillStyle = 'rgba(0,0,0,.3)'; g.beginPath(); g.ellipse(x + 5, e + 10, L * 2, L, 0, 0, TAU); g.fill(); g.fillStyle = i % 4 ? 'rgba(248,246,241,.34)' : css(DYES[i / 2]); g.beginPath(); g.arc(x, e - hop, i % 4 ? L * .8 : L * 2.3, 0, TAU); g.fill(); if (i % 4 === 0) { g.fillStyle = 'rgba(255,255,255,.4)'; g.beginPath(); g.arc(x - L * .7, e - hop - L * .8, L * .55, 0, TAU); g.fill(); } }
    if (s === 4) { const q = run(k => [-40 + (W + 80) * k, lane(k) + Math.sin(k * 5 + t * .5) * H * (wide ? .015 : .03)]), n = (wide ? .5 : .16) * N; cord(g, q, 0, Math.min(n, a * N), L * 1.5, CREAM, null, 0); if (a > .5) cord(g, q, n + 2, N - 1, L * 1.1, GOLD, null, 0, { dash: [L * 2.4, L * 3], bare: true }); const j = Math.round(n); g.fillStyle = css(GOLD); g.beginPath(); g.arc(q.x[j], q.y[j], L * (2 + .3 * Math.sin(t * 2)), 0, TAU); g.fill(); }
    if (s === 5) for (const i of [0, 1, 2, 3]) { const from = (i - 1.5) * H * .2, q = run(k => { const m = wide ? part(k, .42, .72) : clamp(k * 1.7 - .35), z = ease(m); return [-40 + (W + 80) * k * (.35 + .65 * a), (wide ? mix(H * (.045 + i * .034), my, z) : my + from * .4 * (1 - z)) + Math.sin(k * 34 + i * Math.PI / 2 - t * 1.2) * L * 1.7 * z]; }, 34); cord(g, q, 0, N - 1, L, DYES[[0, 1, 4, 6][i]], null, 0); }
    g.restore();
  }

  // ---- lights that run along the thread, as messages do
  const lamp = document.createElement('canvas'); lamp.width = lamp.height = 128; { const l = lamp.getContext('2d'), r = l.createRadialGradient(64, 64, 0, 64, 64, 64); r.addColorStop(0, 'rgba(255,246,220,1)'); r.addColorStop(.14, 'rgba(255,214,120,.8)'); r.addColorStop(.45, 'rgba(255,170,60,.2)'); r.addColorStop(1, 'rgba(255,150,40,0)'); l.fillStyle = r; l.fillRect(0, 0, 128, 128); }
  const news = []; let next = 3.2;
  const pace = { overture: 2.6, say: 1.7, parade: 2.4, roll: 2.2, truth: 2.6, getting: 2.2, finale: 1.6 };
  function lights(c, p, name, t, dt) {
    if (pace[name] && t > next) { news.push(0); next = t + pace[name]; }
    c.globalCompositeOperation = 'lighter';
    for (let k = news.length - 1; k >= 0; k--) { news[k] += dt * .34; if (news[k] >= 1) { news.splice(k, 1); continue; } const f = news[k] * (N - 1), i = Math.floor(f), x = mix(p.x[i], p.x[i + 1], f - i), e = mix(p.y[i], p.y[i + 1], f - i), z = Math.max(56, p.w * 4.2); if (f / N <= p.to) c.drawImage(lamp, x - z / 2, e - z / 2, z, z); }
    c.globalCompositeOperation = 'source-over';
  }

  // ---- the hand on the thread
  let light = [.3, .22], aim = null, pose = null, hand = null;
  function nearX(p, x) { let b = 0, m = 1e9; for (let i = 0; i < N; i++) { const d = Math.abs(p.x[i] - x) - p.y[i] * .2; if (d < m) { m = d; b = i; } } return b; }
  function nearest(x, y) { let b = -1, m = 1e9; if (pose) for (let i = 1; i < N - 1; i++) { const d = Math.hypot(pose.x[i] - x, pose.y[i] - y); if (d < m) { m = d; b = i; } } return m < pose.w * .5 + 26 ? b : -1; }
  const inScene = x => ['overture', 'say', 'parade', 'roll', 'truth', 'getting', 'finale'].includes(x);
  addEventListener('pointermove', e => {
    aim = [e.clientX / W, e.clientY / H]; stir();
    if (hand && inScene(now)) { const i = nearest(e.clientX, e.clientY); if (i > 0) { const dx = pose.x[i + 1] - pose.x[i - 1], dy = pose.y[i + 1] - pose.y[i - 1], d = Math.hypot(dx, dy) || 1, push = (-(e.clientX - hand[0]) * dy + (e.clientY - hand[1]) * dx) / d; pluck(i, clamp(push * .1, -5, 5)); } }
    hand = [e.clientX, e.clientY];
  }, { passive: true });
  addEventListener('pointerdown', e => { const i = nearest(e.clientX, e.clientY); if (i > 0 && inScene(now)) { pluck(i, 7); news.push(i / N); } stir(); }, { passive: true });
  root.addEventListener('pointerleave', () => { aim = null; hand = null; });

  // ---- the running film
  let y = scrollY, rush = 0, before = 0, stirred = 0, odd = false, born = 0, now = 'overture', enter = 0, slow = 0, counted = 0, frontUsed = false, rung = false;
  function stir() { stirred = performance.now(); }
  addEventListener('scroll', stir, { passive: true });

  function colours(a, p) {
    if (a.name === 'reel') { const { s, turn } = reel(p), i = dyes[shots[s].dataset.dye], j = dyes[shots[Math.min(s + 1, shots.length - 1)].dataset.dye]; return [tone(i[0], j[0], turn), tone(i[1], j[1], turn)]; }
    if (a.name === 'overture' && p >= .985) return dyes.night;
    return dyes[a.dye];
  }

  function frame(ms) {
    requestAnimationFrame(frame);
    if (document.hidden) { before = ms; return; }
    if (ms - stirred > 1600 && !alive && ms - born > 5200) { odd = !odd; if (odd) return; } // nobody touches anything: half as many pictures are enough
    if (!born) { born = before = ms; stirred = ms; }
    const took = ms - before, dt = Math.min(.05, took / 1000), t = (ms - born) / 1000; before = ms;
    // A phone that cannot keep up gets a coarser cloth, and at last a still one. The thread always moves.
    if (took < 200 && ms - stirred < 1600) { slow += took; if (++counted === 45) { const mean = slow / 45; if (mean > 25 && weave && glass.isConnected) { fine *= .72; if (fine < .2) weave.end(); else weave.size(W * fine, H * fine); } slow = counted = 0; } }

    const want = scrollY, was = y; y = Math.abs(want - y) > H * 2.5 ? want : y + (want - y) * (1 - Math.exp(-dt * 12)); if (Math.abs(want - y) < .4) y = want;
    rush = mix(rush, clamp((y - was) / H / Math.max(dt, .008) * .5, -1.2, 1.2), .16);
    const l = aim || [.34 + Math.sin(t * .31) * .16, .24 + Math.cos(t * .23) * .1]; light = [mix(light[0], l[0], .06), mix(light[1], l[1], .06)];
    swing(dt);

    let k = 0; while (k < acts.length - 1 && acts[k + 1].top <= y + 1) k++;
    const a = acts[k], b = acts[k + 1], p = clamp((y - a.top) / a.run), come = b ? clamp(1 - (b.top - y) / H) : 0; now = a.name;
    if (a.name === 'overture' && come === 0) enter = 1;

    // the thread
    let q = places[a.name](p, t); const intro = a.name === 'overture' ? out(part(t, .35, 2.3)) : 1;
    if (a.name === 'overture') { q.to = intro; if (t > 2.2 && !rung) { rung = true; pluck(N * .5, clamp(at.sign.R * .034, 2.5, 8), 9); } }
    const free = a.name === 'overture' && p >= .999;
    if (b && come > 0) { const o = places[b.name](0, t); q = free ? o : blend(q, o, come); }
    pose = q = shake(q);
    g.setTransform(dpr, 0, 0, dpr, 0, 0); g.clearRect(0, 0, W, H);
    if (frontUsed) { v.setTransform(1, 0, 0, 1, 0, 0); v.clearRect(0, 0, front.width, front.height); frontUsed = false; } v.setTransform(dpr, 0, 0, dpr, 0, 0);
    const end = q.to * (N - 1), roll = -y / 60 - t * .25;
    if (!(free && come === 0)) {
      if (a.name === 'reel' || b?.name === 'reel' && come > 0) {
        const { s, turn } = a.name === 'reel' ? reel(p) : { s: 0, turn: 0 }, there = a.name === 'reel' ? 1 - come : ease(come);
        behind(s, there * (1 - ease(part(turn, 0, .45))), t); if (turn > .5) behind(s + 1, there * ease(part(turn, .55, 1)), t);
        // The parts of the coil that lie before the phone are drawn before it.
        let i = 0; while (i < N - 1) { const near = q.z[i] > .02; let j = i; while (j < N - 1 && q.z[j] > .02 === near) j++; cord(near ? v : g, q, i - .8, j + .8, q.w, CREAM, GOLD, roll, { cap: 'butt', bare: near && false }); if (near) frontUsed = true; i = Math.max(j, i + 1); }
      } else if (q.knot || a.name === 'overture' || a.name === 'finale' || b?.name === 'finale') { // the loop crosses itself: the second half lies on the first
        cord(g, q, 0, end, q.w, CREAM, GOLD, roll); let m = 30; for (let i = 31; i < N - 30; i++) if (q.y[i] < q.y[m]) m = i; let c = m; while (c < N - 1 && q.y[c] < (q.y[m] + q.y[N - 1]) / 2) c++; if (end > c + 2) cord(g, q, c, end, q.w, CREAM, GOLD, roll, { cap: 'butt', on: c + 3 });
      } else { const c = a.name === 'none' || b?.name === 'none' && free ? v : g; if (c === v) frontUsed = true; cord(c, q, q.from * (N - 1), end, q.w, CREAM, GOLD, roll); } // the lines are struck through: there it lies on the words
      if (!(a.name === 'overture' && p > .3) && a.name !== 'reel' && intro >= 1) lights(g, q, a.name, t, dt); else news.length = 0;
    }

    // the cloth
    const A = colours(a, p), B = b ? colours(b, 0) : dyes.night, same = b && A === B;
    if (weave && glass.isConnected) {
      const s = at.sign, z = q.zoom || 1, last = a.name === 'finale' || b?.name === 'finale' && come > .9, open = a.name === 'overture' && p < .985 ? ease(part(t, 1.7, 2.9)) : last ? ease(part(a.name === 'finale' ? 1 + p : come, .9, 1.4)) : 0, cx = last ? at.end.x : a.name === 'overture' ? mix(s.x, W / 2, ease(part(p, .12, 1))) : 0, cy = last ? at.end.y : a.name === 'overture' ? mix(s.y, H / 2 + s.R * .02, Math.min(1, ease(part(p, .12, 1)) * 1.6)) : 0;
      weave.draw({ time: t + y / H * .7, slide: y / H * .42, light, zoom: 1.05, edge: b && come > 0 && !same ? 1 - come : 1.3, hem: same || !b ? 0 : Math.min(1, come * 8, (1 - come) * 8 + .001), a: A, b: B, hole: [cx / W, (cy + (last ? at.end.R : s.R * z) * .05) / H, open * (last ? at.end.R : s.R * z) * .835 / H], night: last ? dyes.madder : dyes.night });
    } else { stage.style.setProperty('--lit', css(come > .5 ? B[0] : A[0])); stage.style.setProperty('--deep', css(come > .5 ? B[1] : A[1])); }

    // the words
    enter = 1; show[a.name]?.(p, t); if (b && come > 0) { enter = come; show[b.name]?.(0, t); }
    bar.classList.toggle('away', y > H * .6 && rush > .02 || (bar.classList.contains('away') && rush > -.02 && y > H * .6));
    float.classList.toggle('on', y > acts[1].top && y < act.getting.top - H * .5);
    for (let i = wait.length - 1; i >= 0; i--) if (wait[i].getBoundingClientRect().top < H * .84) { wait[i].classList.remove('wait'); wait.splice(i, 1); }
  }

  // ---- getting about: a link leads to the moment its scene stands
  const goal = id => {
    const e = document.getElementById(id); if (!e) return null; const i = shots.indexOf(e); measure();
    if (i >= 0) return act.reel.top + act.reel.run * (i + HOLD * .45) / (shots.length - 1 + HOLD);
    const a = acts.find(a => a.el === e); if (!a) return null;
    return a.top + (a.name === 'parade' ? a.run * .16 : a.name === 'truth' || a.name === 'getting' ? H * .1 : 0);
  };
  const go = id => { const to = goal(id); if (to === null) return false; scrollTo(0, to); y = to; stir(); return true; };
  document.addEventListener('click', e => { const l = e.target.closest?.('a[href^="#"]'); if (!l || l.classList.contains('skip')) return; const id = l.getAttribute('href').slice(1); if (id && go(id)) { e.preventDefault(); history.replaceState(null, '', `#${id}`); } });
  document.addEventListener('focusin', e => { const s = e.target.closest?.('.shot'); if (s && !s.classList.contains('on')) go(s.id); if (e.target === own && now !== 'say') go('say'); });

  wait.forEach(e => e.classList.add('wait'));
  measure(); let sized = [W, innerHeight];
  addEventListener('resize', () => { if (root.clientWidth === sized[0] && Math.abs(innerHeight - sized[1]) < 140) return; sized = [root.clientWidth, innerHeight]; measure(); stir(); }); // the bar of a phone's browser coming and going is no new size
  document.fonts?.ready.then(() => { measure(); stir(); }); addEventListener('load', () => { measure(); if (location.hash.length > 1) go(location.hash.slice(1)); });
  requestAnimationFrame(frame);
}
if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start); else start();
})();
