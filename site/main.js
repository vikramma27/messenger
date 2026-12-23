// "Two rings meet": the hero ring field, arrivals and the wordmark fit.
// No framework, no third-party request, no analytics.
(() => {
  "use strict";
  const doc = document, root = doc.documentElement;
  const reduce = matchMedia("(prefers-reduced-motion: reduce)");
  const setMotion = () => root.classList.toggle("motion", !reduce.matches);
  setMotion();

  // Arrivals: a section "arrives" once, the first time it comes into view.
  const seen = new IntersectionObserver((list) => {
    for (const e of list) if (e.isIntersecting) { e.target.classList.add("in"); seen.unobserve(e.target); }
  }, { rootMargin: "0px 0px -15% 0px" });
  doc.querySelectorAll("[data-arrive]").forEach((el) => seen.observe(el));

  // The packet in the server diagram travels only while it is on screen.
  const live = new IntersectionObserver((list) => {
    for (const e of list) e.target.classList.toggle("live", e.isIntersecting);
  });
  doc.querySelectorAll("[data-live]").forEach((el) => live.observe(el));

  // The wordmark stays on one line for any name: shrink it only if it overflows.
  const mark = doc.querySelector(".wordmark");
  const fit = () => {
    if (!mark) return;
    mark.style.removeProperty("font-size");
    const box = mark.parentElement.clientWidth, w = mark.getBoundingClientRect().width, size = parseFloat(getComputedStyle(mark).fontSize);
    const cap = Math.min(size * 1.6, innerWidth * 0.2, 6 * parseFloat(getComputedStyle(root).fontSize));
    const best = Math.min(cap, size * box * 0.92 / w);
    if (w > box || best > size) mark.style.setProperty("font-size", Math.max(Math.min(best, size * box * 0.98 / w), 24).toFixed(1) + "px");
  };
  fit();
  doc.fonts && doc.fonts.ready.then(fit);

  // Hero: two sources send hairline rings; scrolling the first screen brings them together into the mark.
  const hero = doc.querySelector(".hero"), canvas = doc.querySelector(".field");
  if (!hero || !canvas || !canvas.getContext) return;
  const ctx = canvas.getContext("2d");
  let W = 0, H = 0, dpr = 1, colour = "#2B3A9E", running = false, onScreen = true, raf = 0, last = 0, t = 0, nextEmit = 0;
  const rings = [];
  const PERIOD = 1.1;

  const readColour = () => { colour = getComputedStyle(root).getPropertyValue("--ring").trim() || colour; };
  const layout = () => {
    const r = canvas.getBoundingClientRect();
    dpr = Math.min(window.devicePixelRatio || 1, 2);
    W = r.width; H = r.height;
    canvas.width = Math.round(W * dpr); canvas.height = Math.round(H * dpr);
    fit();
  };
  const wide = () => W >= H;
  const spots = () => wide()
    ? { a: [0.16, 0.26], b: [0.95, 0.8], m: [0.72, 0.42] }
    : { a: [0.2, 0.19], b: [0.96, 0.5], m: [0.62, 0.27] };
  const ease = (x) => x < 0.5 ? 4 * x * x * x : 1 - Math.pow(-2 * x + 2, 3) / 2;
  const clamp = (x) => Math.max(0, Math.min(1, x));
  const progress = () => {
    const span = hero.offsetHeight - innerHeight;
    return span > 0 ? clamp(-hero.getBoundingClientRect().top / span) : 1;
  };
  const sources = (p) => {
    const s = spots(), e = ease(clamp(p / 0.85));
    const at = (k) => [(s[k][0] + (s.m[0] - s[k][0]) * e) * W, (s[k][1] + (s.m[1] - s[k][1]) * e) * H];
    return { a: at("a"), b: at("b"), m: [s.m[0] * W, s.m[1] * H] };
  };
  const reach = () => Math.hypot(W, H) * 0.75;
  const speed = () => reach() / 9; // a ring lives about nine seconds

  const emit = (x, y, strength, born) => rings.push({ x, y, born, strength });
  const warm = () => {
    rings.length = 0;
    const s = sources(progress());
    for (let k = 9; k >= 1; k--) { emit(s.a[0], s.a[1], 1, -k * PERIOD); emit(s.b[0], s.b[1], 1, -k * PERIOD + PERIOD / 2); }
    t = 0; nextEmit = 0;
  };

  const draw = () => {
    const p = progress(), s = sources(p), R = Math.max(28, Math.min(64, Math.min(W, H) * 0.07));
    const v = speed(), max = reach();
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.clearRect(0, 0, W, H);
    ctx.strokeStyle = colour; ctx.fillStyle = colour; ctx.lineWidth = 1;
    for (let i = rings.length - 1; i >= 0; i--) {
      const g = rings[i], r = 4 + (t - g.born) * v;
      if (r > max) { rings.splice(i, 1); continue; }
      if (r < 0) continue;
      ctx.globalAlpha = Math.min(1, 0.55 * g.strength * Math.pow(1 - r / max, 1.35));
      ctx.beginPath(); ctx.arc(g.x, g.y, r, 0, Math.PI * 2); ctx.stroke();
    }
    // The two sources, then the mark they become.
    const q = clamp((p - 0.7) / 0.3), dotR = 4.5 + (0.375 * R - 4.5) * q;
    ctx.globalAlpha = 1;
    if (q < 1) {
      ctx.globalAlpha = 1 - q;
      for (const c of [s.a, s.b]) { ctx.beginPath(); ctx.arc(c[0], c[1], 4.5, 0, Math.PI * 2); ctx.fill(); ctx.lineWidth = 1.5; ctx.beginPath(); ctx.arc(c[0], c[1], 11, 0, Math.PI * 2); ctx.stroke(); }
    }
    if (q > 0) {
      const [mx, my] = s.m, deg = Math.PI / 180;
      ctx.globalAlpha = q; ctx.lineCap = "round";
      ctx.beginPath(); ctx.arc(mx, my, dotR, 0, Math.PI * 2); ctx.fill();
      ctx.lineWidth = 0.35 * R;
      ctx.beginPath(); ctx.arc(mx, my, R, 165 * deg, (165 + 300 * q) * deg); ctx.stroke();
      ctx.lineWidth = 0.175 * R; ctx.globalAlpha = 0.6 * q;
      ctx.beginPath(); ctx.arc(mx, my, 1.55 * R, -75 * deg, (-75 + 70 * q) * deg); ctx.stroke();
    }
    ctx.globalAlpha = 1;
    return s;
  };

  const frame = (now) => {
    raf = 0;
    if (!running) return;
    const dt = Math.max(0, Math.min(0.05, (now - last) / 1000)); // clamp: rAF time can run behind
    last = now; t += dt;
    if (t >= nextEmit) {
      const s = sources(progress()), merged = Math.hypot(s.a[0] - s.b[0], s.a[1] - s.b[1]) < 2;
      emit(s.a[0], s.a[1], merged ? 1.4 : 1, t);
      if (!merged) emit(s.b[0], s.b[1], 1, t + PERIOD / 2);
      nextEmit = t + PERIOD;
    }
    draw();
    raf = requestAnimationFrame(frame);
  };
  const start = () => {
    if (running || reduce.matches || !onScreen || doc.hidden) return;
    running = true; last = performance.now(); raf = requestAnimationFrame(frame);
  };
  const stop = () => { running = false; if (raf) cancelAnimationFrame(raf); raf = 0; };

  new IntersectionObserver((list) => { onScreen = list[0].isIntersecting; onScreen ? start() : stop(); }).observe(hero);
  doc.addEventListener("visibilitychange", () => (doc.hidden ? stop() : start()));
  reduce.addEventListener("change", () => { setMotion(); if (reduce.matches) stop(); else { layout(); warm(); start(); } });
  matchMedia("(prefers-color-scheme: dark)").addEventListener("change", () => { readColour(); if (!running) draw(); });
  let resizeTimer = 0;
  addEventListener("resize", () => { clearTimeout(resizeTimer); resizeTimer = setTimeout(() => { layout(); warm(); if (!running) draw(); }, 120); });
  // A tap on the field sends one ring from that point.
  hero.addEventListener("pointerdown", (e) => {
    if (!running || e.target.closest("a, button")) return;
    const r = canvas.getBoundingClientRect();
    emit(e.clientX - r.left, e.clientY - r.top, 1.5, t);
  });

  if (reduce.matches) return;
  readColour(); layout(); warm(); draw(); start();
})();
