// The front page as a film: a calm hand scrolls it from the first knot to the last. [act, how far through it, seconds to get there, seconds to stay]
(() => {
  const shots = document.querySelectorAll(".reel .shot").length, HOLD = .6;
  const shot = i => (i + HOLD * .45) / (shots - 1 + HOLD);
  const way = [["overture", 0, 0, 4.6], ["overture", .55, 2.4, .5], ["none", .1, 2.4, 0], ["none", .9, 3.6, .7], ["say", .12, 1.8, .9], ["say", .5, 2.2, 1.1], ["say", .92, 2.2, 1],
    ...Array.from({ length: shots }, (_, i) => ["reel", shot(i), i ? 1.7 : 2.2, 1.9]),
    ["parade", .12, 2.2, .9], ["parade", .95, 10, .8], ["roll", .15, 1.8, .4], ["roll", .9, 5, .3], ["truth", .1, 1.8, 1.4], ["truth", .9, 2.6, 1], ["getting", .1, 1.8, 2.2], ["finale", 1, 3, 4]];
  const place = ([a, p]) => { const e = document.querySelector(`[data-act="${a}"]`), hold = e.querySelector(".hold"); return e.getBoundingClientRect().top + scrollY + p * Math.max(0, e.offsetHeight - (hold ? hold.offsetHeight : innerHeight)); };
  const STEP = 1000 / 60; let marks = [], done = 0;
  function measure() { let t = 0, y = 0; marks = []; for (const s of way) { const to = place(s); if (s[2]) marks.push({ t, y, till: t + s[2], to }); t += s[2]; marks.push({ t, y: to, till: t + s[3], to }); t += s[3]; y = to; } return t; }
  const soft = u => u * u * u * (u * (u * 6 - 15) + 10);
  const at = t => { const m = marks.find(m => t < m.till) || marks[marks.length - 1]; return m.y + (m.to - m.y) * soft(Math.min(1, Math.max(0, (t - m.t) / (m.till - m.t || 1)))); };
  const go = (t, drawn) => { while (done + STEP / 2 < t * 1000) { done += STEP; scrollTo({ top: at(done / 1000), behavior: "instant" }); dispatchEvent(new Event("scroll")); clock.tick(STEP, drawn && done + STEP / 2 >= t * 1000); } };
  document.documentElement.style.scrollBehavior = "auto"; clock.tick(0, false);
  window.film = { seconds: Math.ceil(measure()), ready: clock.settle(), at: t => { go(t, true); return clock.settle(); }, skip: t => go(t, false) };
})();
