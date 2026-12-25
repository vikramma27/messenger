/* One thread through the page. Without this file the page is complete; this only draws the thread. */
(() => {
  'use strict';
  // A browser that cannot tell what is in sight shows the page as it is, whole: without this check it would stay hidden.
  if (!('IntersectionObserver' in window) || !('addEventListener' in matchMedia('print'))) return;
  const d = document, root = d.documentElement, NS = 'http://www.w3.org/2000/svg';
  root.classList.add('js');
  const reduce = matchMedia('(prefers-reduced-motion: reduce)');

  // Content rises in as it arrives.
  const rise = new IntersectionObserver((es) => es.forEach((e) => {
    if (e.isIntersecting) { e.target.classList.add('in'); rise.unobserve(e.target); }
  }), { rootMargin: '0px 0px -10% 0px' });
  d.querySelectorAll('[data-rise]').forEach((el) => rise.observe(el));

  // The NOW line shows the reader's own time.
  const t = d.querySelector('[data-now-time]');
  if (t) {
    const n = new Date();
    t.textContent = n.toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
    t.setAttribute('datetime', n.toISOString());
  }

  const mk = (tag, attrs, parent) => {
    const el = d.createElementNS(NS, tag);
    for (const k in attrs) el.setAttribute(k, attrs[k]);
    if (parent) parent.appendChild(el);
    return el;
  };
  const svg = mk('svg', { class: 'thread', 'aria-hidden': 'true', focusable: 'false' });
  d.body.insertBefore(svg, d.body.firstChild);
  const defs = mk('defs', {}, svg);
  const grad = mk('linearGradient', { id: 'thr', gradientUnits: 'userSpaceOnUse', x1: 0, x2: 0 }, defs);
  const stops = [0, 1, 2, 3, 4, 5].map(() => mk('stop', {}, grad));
  const g = mk('g', {}, svg);
  const ribStart = mk('path', { class: 'rib-start' }, g);
  // The ribbon appears once the opening sign has been pulled through (1.3 s).
  if (!reduce.matches) { ribStart.setAttribute('visibility', 'hidden'); setTimeout(() => ribStart.removeAttribute('visibility'), 1150); }
  const solid = mk('path', { class: 'solid', stroke: 'url(#thr)' }, g);
  const ply = mk('path', { class: 'ply' }, g);
  const future = mk('path', { class: 'future', stroke: 'url(#thr)' }, g);
  const cords = mk('g', { class: 'cords' }, g);
  const ribEnd = mk('path', {}, g);
  const knotsG = mk('g', {}, g);
  const tip = mk('circle', { class: 'tip', r: 4.5, cx: -20, cy: -20 }, g);

  let knots = [], samples = [], braid = null, H = 0, W = 0, revealTo = 0, tipOn = false;
  const css = (name) => getComputedStyle(root).getPropertyValue(name).trim();

  // A filled ribbon along a cubic, its width easing from w0 to w1 (a thick tail thinning into a strand).
  function ribbon(p, w0, w1) {
    const n = 48, L = [], R = [];
    const at = (u) => {
      const v = 1 - u;
      return [
        v * v * v * p[0] + 3 * v * v * u * p[2] + 3 * v * u * u * p[4] + u * u * u * p[6],
        v * v * v * p[1] + 3 * v * v * u * p[3] + 3 * v * u * u * p[5] + u * u * u * p[7],
      ];
    };
    for (let i = 0; i <= n; i++) {
      const u = i / n, a = at(Math.max(0, u - 0.002)), b = at(Math.min(1, u + 0.002)), c = at(u);
      let dx = b[0] - a[0], dy = b[1] - a[1]; const m = Math.hypot(dx, dy) || 1; dx /= m; dy /= m;
      const e = u * u * (3 - 2 * u), w = (w0 + (w1 - w0) * e) / 2;
      L.push(`${(c[0] - dy * w).toFixed(1)} ${(c[1] + dx * w).toFixed(1)}`);
      R.push(`${(c[0] + dy * w).toFixed(1)} ${(c[1] - dx * w).toFixed(1)}`);
    }
    return `M${L.join('L')}L${R.reverse().join('L')}Z`;
  }

  function sampleCubic(p, out) {
    for (let i = 0; i <= 24; i++) {
      const u = i / 24, v = 1 - u;
      out.push([
        v * v * v * p[0] + 3 * v * v * u * p[2] + 3 * v * u * u * p[4] + u * u * u * p[6],
        v * v * v * p[1] + 3 * v * v * u * p[3] + 3 * v * u * u * p[5] + u * u * u * p[7],
      ]);
    }
  }

  // The wordmark stays on one line: shrink it if a long name would overflow.
  const mark = d.querySelector('.wordmark');
  function fitMark() {
    if (!mark) return;
    mark.style.fontSize = '';
    const r = d.createRange(); r.selectNodeContents(mark);
    const tw = r.getBoundingClientRect().width, room = mark.clientWidth;
    if (tw > room) mark.style.fontSize = (parseFloat(getComputedStyle(mark).fontSize) * room / tw * 0.98).toFixed(1) + 'px';
  }

  function build() {
    fitMark();
    const sy = scrollY;
    W = root.clientWidth; H = d.body.scrollHeight;
    svg.setAttribute('width', W); svg.setAttribute('height', H); svg.setAttribute('viewBox', `0 0 ${W} ${H}`);
    const narrow = W < 860, tw = narrow ? 3.5 : 4.5;
    const box = (el) => { const r = el.getBoundingClientRect(); return { l: r.left, t: r.top + sy, w: r.width, h: r.height, b: r.bottom + sy }; };

    const hero = box(d.querySelector('.hero'));
    const sB = box(d.querySelector('[data-start]')), s0 = sB.w / 108;
    const end = box(d.querySelector('[data-end]'));
    const eB = box(d.querySelector('[data-endsign]')), s1 = eB.w / 108;
    const now = box(d.querySelector('[data-now]'));

    // Start: the gold tail of the sign bends down and thins into the page's thread.
    const x0 = sB.l + 107.5 * s0, y0 = sB.t + 78.48 * s0;
    const dropX = Math.min(x0 + (narrow ? 34 : 64), W - (narrow ? 16 : 28));
    const bend = narrow ? 110 : 170;
    const rs = [x0, y0, x0 + (dropX - x0) * 0.9 + 20, y0, dropX, y0 + bend * 0.35, dropX, y0 + bend];
    ribStart.setAttribute('d', ribbon(rs, 7.5 * s0, tw));
    ribStart.setAttribute('fill', css('--gold'));

    // Nodes down the page.
    const nodes = [{ x: dropX, y: y0 + bend }, { x: dropX, y: hero.b + 20 }];
    knots = []; braid = null;
    d.querySelectorAll('[data-ch]').forEach((ch) => {
      const k = box(ch.querySelector('[data-knot]')), c = box(ch);
      const kx = narrow ? 20 : k.l + k.w / 2, ky = k.t + k.h / 2;
      const later = ch.classList.contains('future');
      nodes.push({ x: kx, y: ky, knot: true, later });
      knots.push({ x: kx, y: ky, later });
      if (ch.hasAttribute('data-braid')) braid = { x: kx, y0: ky + 26, y1: c.b - 70 };
      nodes.push({ x: kx, y: c.b - 40, braidEnd: ch.hasAttribute('data-braid') });
      if (ch.nextElementSibling && ch.nextElementSibling.hasAttribute('data-now')) { nodes.push({ x: kx, y: now.t, now: true }); knots.push({ x: kx, y: now.t + 1, nowk: true }); }
    });
    const last = nodes[nodes.length - 1];
    nodes.push({ x: last.x, y: end.t, cloth: true });

    // Paths: solid down to NOW, dashed after it, braid replaces the straight run in the call chapter.
    let ds = '', df = '', inFuture = false, pen = null;
    samples = [];
    for (let i = 0; i < nodes.length - 1; i++) {
      const a = nodes[i], b = nodes[i + 1];
      if (a.now) inFuture = true;
      const h = (b.y - a.y) * 0.5;
      const p = [a.x, a.y, a.x, a.y + h, b.x, b.y - h, b.x, b.y];
      sampleCubic(p, samples);
      if (braid && b.braidEnd) { pen = null; continue; } // gap: the cords take over
      const seg = `C${p[2].toFixed(1)} ${p[3].toFixed(1)} ${p[4].toFixed(1)} ${p[5].toFixed(1)} ${p[6].toFixed(1)} ${p[7].toFixed(1)}`;
      const start = `M${a.x.toFixed(1)} ${a.y.toFixed(1)}`;
      if (inFuture) df += (pen === 'f' ? '' : start) + seg, pen = 'f';
      else ds += (pen === 's' ? '' : start) + seg, pen = 's';
    }
    if (braid) { // straight bits above and below the braid
      ds += `M${braid.x} ${braid.y0 - 26}V${braid.y0}M${braid.x} ${braid.y1}V${braid.y1 + 30}`;
    }
    solid.setAttribute('d', ds); ply.setAttribute('d', ds); future.setAttribute('d', df);
    solid.setAttribute('stroke-width', tw); future.setAttribute('stroke-width', tw);

    // End: the dashed thread reaches the cloth and thickens into the sign's left tail.
    const ex = eB.l - 1.5 * s1, ey = eB.t + 78.41 * s1, c = nodes[nodes.length - 1];
    const re = [c.x, c.y, c.x, c.y + (ey - c.y) * 0.75, ex - Math.max(60, (ex - c.x) * 0.4), ey, ex + 6, ey];
    ribEnd.setAttribute('d', ribbon(re, tw, 7.5 * s1));
    ribEnd.setAttribute('fill', css('--on-cloth'));
    sampleCubic(re, samples);

    // Colour along the thread: gold in the opening cloth, the app's madder on paper.
    grad.setAttribute('y1', 0); grad.setAttribute('y2', H);
    const th = css('--thread'), gold = css('--gold'), cr = css('--on-cloth');
    const st = [[0, gold], [hero.b - 10, gold], [hero.b + 150, th], [end.t - 1, th], [end.t, cr], [H, cr]];
    st.forEach(([y, col], i) => { stops[i].setAttribute('offset', Math.min(1, Math.max(0, y / H))); stops[i].setAttribute('stop-color', col); });

    knotsG.textContent = '';
    knots.forEach((k) => { k.el = mk('circle', { class: 'knot' + (k.later ? ' later' : '') + (k.nowk ? ' nowk' : ''), cx: k.x, cy: k.y, r: narrow ? 6 : 7.5 }, knotsG); });
    tip.setAttribute('r', tw * 1.15);
    samples.sort((p, q) => p[1] - q[1]);
    drawBraid(performance.now());
    update(true);
  }

  // Two cords braid in the call chapter (x = c +/- a sin(y/lambda + phase)); crossings are left as gaps.
  let phase = 0, lastT = 0, braidSeen = false, raf = 0;
  function drawBraid(now) {
    if (!braid) { cords.textContent = ''; return; }
    const a = W < 860 ? 8 : 13, lam = 17, step = 3;
    const amp = a * (reduce.matches ? 1 : 0.8 + 0.2 * Math.sin(now / 900) * Math.sin(now / 2300));
    const pieces = { under: [], over: [] };
    const t0 = braid.y0 / lam + phase, t1 = braid.y1 / lam + phase;
    for (let k = Math.floor(t0 / Math.PI); k * Math.PI < t1; k++) {
      const ya = Math.max(braid.y0, (k * Math.PI - phase) * lam), yb = Math.min(braid.y1, ((k + 1) * Math.PI - phase) * lam);
      if (yb <= ya) continue;
      let A = '', B = '';
      for (let y = ya; y <= yb + 0.01; y += step) {
        const yy = Math.min(y, yb), s = Math.sin(yy / lam + phase) * amp;
        A += (A ? 'L' : 'M') + (braid.x + s).toFixed(1) + ' ' + yy.toFixed(1);
        B += (B ? 'L' : 'M') + (braid.x - s).toFixed(1) + ' ' + yy.toFixed(1);
      }
      if (k % 2) { pieces.under.push(['a', A]); pieces.over.push(['b', B]); } else { pieces.under.push(['b', B]); pieces.over.push(['a', A]); }
    }
    // Ends of the braid meet the single thread.
    const tw = W < 860 ? 3.5 : 4.5;
    let html = '';
    for (const [w, dd] of pieces.under) html += `<path class="cord-${w}" stroke-width="${tw}" d="${dd}"/>`;
    for (const [w, dd] of pieces.over) html += `<path class="halo" stroke-width="${tw + 4}" d="${dd}"/><path class="cord-${w}" stroke-width="${tw}" d="${dd}"/>`;
    cords.innerHTML = html;
  }
  function loop(now) {
    raf = 0;
    if (!braidSeen || reduce.matches) return;
    const dt = Math.max(0, Math.min(64, now - (lastT || now))); lastT = now;
    phase -= dt * 0.0011;
    drawBraid(now);
    raf = requestAnimationFrame(loop);
  }
  const callCh = d.querySelector('[data-braid]');
  if (callCh) new IntersectionObserver((es) => {
    braidSeen = es[0].isIntersecting; lastT = 0;
    if (braidSeen && !raf && !reduce.matches) raf = requestAnimationFrame(loop);
  }).observe(callCh);

  // The thread grows with the reader; knots tie as it passes them.
  function update(force) {
    const y = reduce.matches ? H : Math.min(H, scrollY + innerHeight * 0.86);
    if (!force && Math.abs(y - revealTo) < 1) return;
    revealTo = y;
    svg.style.clipPath = `inset(-20px -20px ${Math.max(0, H - y - 8).toFixed(0)}px -20px)`;
    for (const k of knots) k.el.classList.toggle('tied', k.y < y - 4);
    // Tip bead: where the thread is being drawn.
    let lo = 0, hi = samples.length - 1;
    if (!samples.length || reduce.matches || y >= samples[hi][1] || y < samples[0][1]) { tip.setAttribute('cx', -20); return; }
    while (hi - lo > 1) { const m = (lo + hi) >> 1; if (samples[m][1] < y) lo = m; else hi = m; }
    const p = samples[lo], q = samples[hi], f = (y - p[1]) / ((q[1] - p[1]) || 1);
    tip.setAttribute('cx', (p[0] + (q[0] - p[0]) * f).toFixed(1)); tip.setAttribute('cy', y.toFixed(1));
  }
  // Pluck: touch or sweep across the cream tail in the opening cloth and it twangs (a standing wave, held at both ends).
  const heroEl = d.querySelector('.hero'), signEl = d.querySelector('[data-start]'), tail = signEl && signEl.querySelector('.tail-l');
  let pluckT = -1e9, pluckA = 0, pluckRaf = 0, lastY = null;
  function tailPath(disp) {
    const r = signEl.getBoundingClientRect(), s = r.width / 108, xl = -r.left / s - 2, n = 64;
    let p = '';
    for (let i = 0; i <= n; i++) {
      const u = i / n, x = xl + (1 - xl) * u;
      p += (i ? 'L' : 'M') + x.toFixed(2) + ' ' + (78.41 + disp * Math.sin(Math.PI * u) / s).toFixed(2);
    }
    return p;
  }
  function twang(now) {
    const e = (now - pluckT) / 1000;
    if (e > 0.62 || e < 0) { tail.setAttribute('d', 'M-4000 78.41H1'); pluckRaf = 0; return; }
    tail.setAttribute('d', tailPath(pluckA * Math.exp(-7 * e) * Math.sin(2 * Math.PI * 7.5 * e)));
    pluckRaf = requestAnimationFrame(twang);
  }
  function pluck(strength) {
    const now = performance.now();
    if (!tail || reduce.matches || now - pluckT < 400) return;
    pluckT = now; pluckA = 6 + 6 * Math.min(1, strength);
    if (!pluckRaf) pluckRaf = requestAnimationFrame(twang);
  }
  if (heroEl && tail) {
    const lineY = () => { const r = signEl.getBoundingClientRect(); return r.top + r.width / 108 * 78.41; };
    const leftOfSign = (x) => x < signEl.getBoundingClientRect().left + 4;
    heroEl.addEventListener('pointermove', (e) => {
      const ly = lineY();
      if (lastY !== null && leftOfSign(e.clientX) && (lastY - ly) * (e.clientY - ly) < 0) pluck(Math.abs(e.clientY - lastY) / 40);
      lastY = e.clientY;
    }, { passive: true });
    heroEl.addEventListener('pointerleave', () => { lastY = null; });
    heroEl.addEventListener('pointerdown', (e) => { if (leftOfSign(e.clientX) && Math.abs(e.clientY - lineY()) < 36) pluck(0.6); }, { passive: true });
    setTimeout(() => pluck(0.3), 1250); // once, as the sign finishes tying
  }

  let ticking = false;
  addEventListener('scroll', () => { if (!ticking) { ticking = true; requestAnimationFrame(() => { ticking = false; update(false); }); } }, { passive: true });

  let rt = 0;
  const rebuild = () => { clearTimeout(rt); rt = setTimeout(build, 80); };
  addEventListener('resize', rebuild);
  if ('ResizeObserver' in window) new ResizeObserver(rebuild).observe(d.body);
  reduce.addEventListener('change', build);
  matchMedia('(prefers-color-scheme: dark)').addEventListener('change', build);
  if (d.fonts && d.fonts.ready) d.fonts.ready.then(build);
  build();
})();
