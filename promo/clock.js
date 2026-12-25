// Laid under a page before its first line runs: its clock, its timers and its movements go on only when they are told to.
(() => {
  const start = 1000, real = { raf: requestAnimationFrame.bind(window), date: Date }; let now = start, id = 1; const frames = new Map(), timers = new Map(), known = new Map();
  performance.now = () => now;
  const epoch = 1782900000000; window.Date = class extends real.date { constructor(...a) { a.length ? super(...a) : super(epoch + now); } static now() { return epoch + now; } };
  window.requestAnimationFrame = f => { frames.set(++id, f); return id; }; window.cancelAnimationFrame = n => frames.delete(n);
  window.setTimeout = (f, ms = 0, ...a) => { timers.set(++id, { at: now + Math.max(0, +ms || 0), f, a }); return id; };
  window.setInterval = (f, ms = 0, ...a) => { timers.set(++id, { at: now + Math.max(1, +ms || 0), every: Math.max(1, +ms || 0), f, a }); return id; };
  window.clearTimeout = window.clearInterval = n => timers.delete(n);
  let draw = true; for (const c of [window.WebGLRenderingContext, window.WebGL2RenderingContext]) if (c) { const d = c.prototype.drawArrays; c.prototype.drawArrays = function (...a) { if (draw) d.apply(this, a); }; }
  const context = HTMLCanvasElement.prototype.getContext; HTMLCanvasElement.prototype.getContext = function (kind, o) { return context.call(this, kind, /webgl/.test(kind) ? { ...o, preserveDrawingBuffer: true } : o); };
  function moves() { // movements written in the style sheets: each begins when it is first seen and stands where our clock is
    for (const a of document.getAnimations()) {
      if (!known.has(a)) { known.set(a, now); a.pause(); }
      const t = now - known.get(a), e = a.effect?.getComputedTiming().endTime;
      if (known.get(a) < 0) continue; // over: one that keeps its last picture stays in the list for ever
      if (Number.isFinite(e) && t >= e) { known.set(a, -1); a.finish(); } else a.currentTime = t;
    }
  }
  window.clock = {
    get now() { return now - start; },
    tick(ms, drawn = true) {
      now += ms; draw = drawn;
      for (const [n, t] of [...timers].sort((a, b) => a[1].at - b[1].at)) if (t.at <= now && timers.has(n)) { if (t.every) t.at += t.every; else timers.delete(n); t.f(...t.a); }
      const due = [...frames.values()]; frames.clear(); for (const f of due) f(now);
      moves();
    },
    settle: () => new Promise(r => real.raf(() => real.raf(r))),
  };
})();
