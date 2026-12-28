// The numbers page in a real browser (Chrome without a window, as GitHub's machines have it; skipped where there is none).
// The service and GitHub's list are stand-ins with invented numbers. Every look is kept as a picture in
// android/app/build/shots/numbers, from where a run with `check` hands them out.
import { after, before, describe, it } from "node:test";
import assert from "node:assert/strict";
import { spawn, type ChildProcess } from "node:child_process";
import { existsSync, mkdirSync, mkdtempSync, writeFileSync } from "node:fs";
import { createServer, type Server as Http } from "node:http";
import type { AddressInfo } from "node:net";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { numbersPage } from "../src/numberspage.ts";

const PICTURES = join(dirname(fileURLToPath(import.meta.url)), "../../android/app/build/shots/numbers");
const CHROME = ["/usr/bin/google-chrome", "/usr/bin/google-chrome-stable", "/usr/bin/chromium", "/usr/bin/chromium-browser"].find((p) => existsSync(p));
const KEY = "k".repeat(43), OTHER = "o".repeat(43);
const TODAY = Date.UTC(2026, 11, 26) / 86400000;
const iso = (day: number): string => new Date(day * 86400000).toISOString().slice(0, 10);

/** Invented sums: [n] whole days before today, growing to [top] accounts. */
function sums(n: number, top: number, gap = false): Record<string, unknown> {
  const of = (i: number): Record<string, number> => {
    const accounts = Math.max(1, Math.round(top * Math.pow((i + 1) / (n + 1), 1.4)));
    const today = Math.max(0, Math.round(accounts * (0.42 + 0.12 * Math.sin(i * 0.9) + 0.05 * Math.cos(i * 2.3))));
    return { accounts, fresh: Math.max(0, Math.round(accounts / (i + 4))), today, week: Math.min(accounts, Math.round(today * 1.5)), month: Math.min(accounts, Math.round(today * 1.9)), phones: Math.round(accounts * 1.1) };
  };
  const days = Array.from({ length: n }, (_, i) => ({ date: iso(TODAY - n + i), ...of(i) })).filter((_, i) => !gap || i < n / 2 || i > n / 2 + 3);
  return { at: Date.UTC(2026, 11, 26, 8, 35), today: iso(TODAY), now: { ...of(n), today: Math.round(of(n).today! * 0.6) }, left: 27, days, words: { open: 2163, waiting: 1260, opened: 20 } };
}
const release = (name: string, n: number, date: string, file = "app.apk"): unknown => ({ name, tag_name: name, published_at: `${date}T10:00:00Z`, assets: [{ name: file, download_count: n }, { name: "SHA256SUMS", download_count: 999 }] });
const SMALL = { status: 200, json: { at: Date.UTC(2026, 11, 26, 8, 35), today: iso(TODAY), left: 27, days: [], now: { accounts: 1, fresh: 0, today: 1, week: 1, month: 1, phones: 1 } } };
const LARGE = { status: 200, json: sums(120, 48213) };
const FEW = { status: 200, json: [release("1.0.0", 13, "2026-12-26"), release("videos-1", 40, "2026-12-26", "clip.mp4")] };
const MANY = { status: 200, json: [["2.1.0", 81234, "2026-12-20"], ["2.0.0", 40021, "2026-11-02"], ["1.2.0", 9120, "2026-09-14"], ["1.1.1", 800, "2026-08-30"], ["1.1.0", 12, "2026-08-29"], ["1.0.1", 0, "2026-08-02"], ["1.0.0", 3112, "2026-07-01"]].map(([v, n, d]) => release(String(v), Number(n), String(d))) };

interface Answer { status: number; json: unknown; after?: number }

describe("the numbers page in a browser", { skip: CHROME ? false : "no Chrome here" }, () => {
  let http: Http, chrome: ChildProcess, ws: WebSocket, base = "";
  let service: Answer | "off" = SMALL, github: Answer | "off" = FEW;
  let asked: string[] = [], faults: string[] = [], seq = 0;
  const wait = new Map<number, (m: any) => void>();
  const cmd = (method: string, params: object = {}): Promise<any> => new Promise((done, no) => {
    const id = ++seq;
    wait.set(id, (m) => (m.error ? no(new Error(`${method}: ${m.error.message}`)) : done(m.result)));
    ws.send(JSON.stringify({ id, method, params }));
  });
  const run = async (expression: string): Promise<any> => {
    const r = await cmd("Runtime.evaluate", { expression, returnByValue: true, awaitPromise: true, userGesture: true });
    assert.ok(!r.exceptionDetails, JSON.stringify(r.exceptionDetails));
    return r.result.value;
  };
  const until = async (what: string, ms = 10000): Promise<void> => {
    for (const end = Date.now() + ms; ; await new Promise((r) => setTimeout(r, 40))) {
      if (await run(`!!(${what})`).catch(() => false)) return;
      assert.ok(Date.now() < end, `never: ${what}\n${await run("document.body.innerText").catch(() => "")}`);
    }
  };
  const text = (id: string): Promise<string> => run(`document.getElementById('${id}').innerText`);
  const size = (width: number, dark = false, calm = true): Promise<unknown> => Promise.all([
    cmd("Emulation.setDeviceMetricsOverride", { width, height: width < 700 ? 800 : 900, deviceScaleFactor: width < 700 ? 2 : 1, mobile: width < 700 }),
    cmd("Emulation.setEmulatedMedia", { features: [{ name: "prefers-color-scheme", value: dark ? "dark" : "light" }, { name: "prefers-reduced-motion", value: calm ? "reduce" : "no-preference" }] }),
  ]);
  /** Opens the page anew; with a hash it is the owner's link. */
  const open = async (hash = `#${KEY}`): Promise<void> => {
    await cmd("Page.navigate", { url: "about:blank" });
    await cmd("Page.navigate", { url: `${base}/numbers${hash}` });
    await until("document.readyState === 'complete' && !document.querySelector('[aria-busy]')");
  };
  const fresh = async (hash?: string): Promise<void> => {
    await cmd("Storage.clearDataForOrigin", { origin: base, storageTypes: "all" });
    faults = [];
    asked = [];
    await open(hash);
  };
  const shoot = async (name: string): Promise<void> => {
    await run("document.fonts.ready.then(() => 1)");
    const { cssContentSize: c } = await cmd("Page.getLayoutMetrics");
    const r = await cmd("Page.captureScreenshot", { format: "png", captureBeyondViewport: true, clip: { x: 0, y: 0, width: c.width, height: c.height, scale: 1 } });
    writeFileSync(join(PICTURES, `${name}.png`), Buffer.from(r.data, "base64"));
  };
  /** Nothing is wider than the page, nothing is cut off, everything to touch is large enough. */
  const tidy = async (name: string): Promise<void> => {
    const r = await run(`(() => { const W = document.documentElement.clientWidth, out = [];
      if (document.documentElement.scrollWidth > W) out.push('scrolls sideways: ' + document.documentElement.scrollWidth);
      for (const e of document.querySelectorAll('main *, h1, .when')) { if (e.closest('.scroll, .sr, svg, noscript, .skip') || !e.offsetParent) continue; const b = e.getBoundingClientRect();
        if (b.width && (b.right > W + 1 || b.left < -1)) out.push(e.tagName + '.' + e.className + '#' + e.id + ' ' + Math.round(b.left) + '-' + Math.round(b.right));
        if (e.tagName === 'BUTTON' && (b.height < 44 || b.width < 44)) out.push('small: ' + e.textContent);
        if (e.scrollWidth > e.clientWidth + 1 && getComputedStyle(e).display !== 'inline' && !e.classList.contains('cloth-of')) out.push('too narrow: ' + e.tagName + '#' + e.id + ' ' + e.scrollWidth + '>' + e.clientWidth); }
      return out; })()`);
    assert.deepEqual(r, [], name);
    assert.deepEqual(faults, [], name);
  };

  before(async () => {
    mkdirSync(PICTURES, { recursive: true });
    http = createServer((q, r) => {
      if (q.url === "/numbers") {
        const { html, csp } = numbersPage("Wagtail", "https://github.com/example/app/releases/latest/download/app.apk");
        return void r.writeHead(200, { "Content-Type": "text/html; charset=utf-8", "Content-Security-Policy": csp }).end(html);
      }
      asked.push(`${q.url} ${q.headers.authorization ?? ""}`);
      if (q.url !== "/v1/numbers") return void r.writeHead(404).end();
      if (service === "off") return void q.socket.destroy();
      const ok = q.headers.authorization === `Bearer ${KEY}`;
      const now = service;
      setTimeout(() => r.writeHead(ok ? now.status : 401, { "Content-Type": "application/json" }).end(JSON.stringify(ok ? now.json : { error: "unauthorized" })), now.after ?? 0);
    });
    await new Promise<void>((r) => http.listen(0, "127.0.0.1", r));
    base = `http://127.0.0.1:${(http.address() as AddressInfo).port}`;
    chrome = spawn(CHROME!, ["--headless=new", "--no-sandbox", "--disable-gpu", "--hide-scrollbars", "--mute-audio", "--no-first-run", "--remote-debugging-port=0", `--user-data-dir=${mkdtempSync(join(tmpdir(), "numbers-chrome-"))}`, "about:blank"], { stdio: ["ignore", "ignore", "pipe"] });
    const port = await new Promise<string>((done, no) => {
      let said = "";
      chrome.stderr!.on("data", (d) => { said += d; const m = /ws:\/\/[^:]+:(\d+)\//.exec(said); if (m) done(m[1]!); });
      setTimeout(() => no(new Error(`Chrome did not start: ${said.slice(-400)}`)), 40000).unref();
    });
    const tab = (await (await fetch(`http://127.0.0.1:${port}/json/new?about:blank`, { method: "PUT" })).json()) as { webSocketDebuggerUrl: string };
    ws = new WebSocket(tab.webSocketDebuggerUrl);
    await new Promise((r) => ws.addEventListener("open", r));
    ws.addEventListener("message", (e) => {
      const m = JSON.parse(String(e.data));
      if (m.id) { wait.get(m.id)?.(m); wait.delete(m.id); return; }
      if (m.method === "Runtime.exceptionThrown") faults.push(m.params.exceptionDetails.exception?.description ?? m.params.exceptionDetails.text);
      if (m.method === "Log.entryAdded" && /Content Security|Refused/i.test(m.params.entry.text)) faults.push(m.params.entry.text);
      if (m.method === "Fetch.requestPaused") {
        const requestId = m.params.requestId as string;
        asked.push(`${m.params.request.url} ${m.params.request.headers.Authorization ?? ""} ${m.params.request.headers.Referer ?? ""}`);
        if (github === "off") void cmd("Fetch.failRequest", { requestId, errorReason: "InternetDisconnected" });
        else void cmd("Fetch.fulfillRequest", { requestId, responseCode: github.status, responseHeaders: [{ name: "Access-Control-Allow-Origin", value: "*" }, { name: "Content-Type", value: "application/json" }], body: Buffer.from(JSON.stringify(github.json)).toString("base64") });
      }
    });
    await cmd("Page.enable");
    await cmd("Runtime.enable");
    await cmd("Log.enable");
    await cmd("Fetch.enable", { patterns: [{ urlPattern: "https://*" }] });
    await size(412);
  });
  after(() => {
    ws?.close();
    chrome?.kill("SIGKILL");
    http?.close();
  });

  it("says that it is at work until the numbers are there", async () => {
    [service, github] = [{ ...SMALL, after: 700 }, FEW];
    await cmd("Storage.clearDataForOrigin", { origin: base, storageTypes: "all" });
    await cmd("Page.navigate", { url: "about:blank" });
    await cmd("Page.navigate", { url: `${base}/numbers#${KEY}` });
    await until("document.readyState === 'complete' && document.getElementById('gate-title')?.textContent === 'One moment'");
    assert.equal(await run("document.getElementById('main').getAttribute('aria-busy')"), "true", "still being fetched");
    await until("!document.querySelector('[aria-busy]')");
    assert.equal(await run("document.getElementById('all').hidden"), false, "not at work any more: the numbers are there");
  });

  it("takes the key out of the address, remembers it on this device, and forgets it when asked", async () => {
    [service, github] = [SMALL, FEW];
    await fresh();
    assert.equal(await run("location.href"), `${base}/numbers`);
    assert.equal(await run("document.getElementById('all').hidden"), false);
    await open("");
    assert.equal(await run("document.getElementById('all').hidden"), false, `opened again without the link: ${await text("gate")}`);
    assert.ok(asked.every((a) => !a.split(" ")[0]!.includes(KEY)), "the key is in no address");
    assert.ok(asked.filter((a) => a.startsWith("https://")).every((a) => !a.includes(KEY)), "GitHub never gets it");
    await run("document.getElementById('forget').click()");
    assert.equal(await run("localStorage.length"), 0);
    assert.equal(await text("gate-title"), "Open this page with your link");
    asked = [];
    await open("");
    assert.equal(await text("gate-title"), "Open this page with your link");
    assert.deepEqual(asked, [], "without a key nobody is asked for anything");
    await tidy("closed");
    await shoot("closed-412-day");
  });

  it("a wrong link says so, and does not take the place of a good one", async () => {
    [service, github] = [SMALL, FEW];
    await fresh(`#${OTHER}`);
    assert.equal(await text("gate-title"), "This link does not open the numbers");
    await tidy("refused");
    await shoot("refused-412-day");
    await fresh();
    await open(`#${OTHER}`);
    await until("!document.getElementById('all').hidden");
    assert.equal(await run("localStorage.getItem('numbers-key')"), KEY);
    await fresh("#half-a-link");
    assert.equal(await text("gate-title"), "Open this page with your link");
  });

  it("when the service or GitHub does not answer, it says which, and shows the rest", async () => {
    [service, github] = [LARGE, "off"];
    await fresh();
    await until("/does not answer/.test(document.getElementById('get-word').textContent)");
    assert.match(await text("accounts"), /48,213/);
    await tidy("without GitHub");
    await shoot("no-github-412-day");
    github = MANY;
    await open("");
    await until("document.querySelectorAll('.v').length > 5");
    github = { status: 403, json: { message: "rate limit" } };
    await open("");
    await until("/This is its count of/.test(document.getElementById('get-note').textContent)");
    assert.ok(!(await text("posts")).includes("downloaded"), "an old count is not offered for posting");
    service = "off";
    await run("document.getElementById('look').click()");
    await until("/does not answer/.test(document.getElementById('said').textContent)");
    assert.equal(await run("document.getElementById('all').hidden"), false, "what was there stays");
    await open("");
    assert.equal(await text("gate-title"), "The service does not answer");
    service = { status: 404, json: {} };
    await run("document.getElementById('again').click()");
    await until("/not switched on/.test(document.getElementById('gate-title').textContent)");
  });

  it("counts only installers, and offers a sentence only from numbers that are worth one", async () => {
    [service, github] = [SMALL, FEW];
    await fresh();
    await until("document.querySelectorAll('.v').length === 1");
    assert.match(await text("get"), /^13\b/);
    assert.match(await text("posts"), /^Not yet/);
    assert.equal(await run("document.querySelectorAll('.post').length"), 0);
    assert.match(await text("accounts-word"), /^account at this moment$/);
    assert.match(await text("no-days"), /begin tomorrow/);
    [service, github] = [LARGE, MANY];
    await fresh();
    await until("document.querySelectorAll('.post').length === 3");
    const said = await text("posts");
    assert.match(said, /Wagtail has been downloaded 134,299 times \(as of 26 December 2026\)\./);
    assert.match(said, /Wagtail has 48,213 accounts/);
    assert.ok(!/users|people/i.test(said));
    await run("document.querySelector('.post button').click()");
    await until("/^(Copied|Please copy it by hand)$/.test(document.getElementById('said').textContent)");
  });

  it("the line: 7 days, 30 days, all; the day that is not over is open; missing days are a gap; every day is in the table", async () => {
    [service, github] = [{ status: 200, json: sums(60, 900, true) }, MANY];
    await fresh();
    assert.equal(await run("document.querySelectorAll('#rows tr').length"), 57);
    const warps = (): Promise<number> => run("document.querySelectorAll('#line-today .fill').length");
    assert.equal(await run("document.querySelector('.pick [aria-pressed=true]').textContent"), "30 days");
    const month = await warps();
    await run("document.querySelector('[data-days=\"7\"]').click()");
    assert.equal(await warps(), 7);
    assert.equal(await run("document.querySelectorAll('#line-today .open').length"), 1);
    await run("document.querySelector('[data-days=\"0\"]').click()");
    assert.ok(month > 7);
    assert.equal(await run("(document.querySelector('#line-today .cord').getAttribute('d').match(/M/g) || []).length"), 2, "two pieces with a gap");
    await run("(() => { const s = document.querySelector('#line-today svg'), b = s.getBoundingClientRect(); s.dispatchEvent(new PointerEvent('pointermove', { clientX: b.right - 11, clientY: b.top + 50, bubbles: true })); })()");
    assert.match(await run("document.querySelector('#line-today .tip').innerText"), /so far\s+26 December 2026/);
    await tidy("line");
    await shoot("gap-tip-412-day");
  });

  it("counts up when movement is welcome, and ends on the true number", async () => {
    [service, github] = [LARGE, MANY];
    await size(412, false, false);
    await fresh();
    await run("document.getElementById('h-acc').scrollIntoView()");
    await until("document.querySelector('#accounts span').textContent === '48,213'");
    assert.equal(await run("document.querySelector('#accounts .sr').textContent"), "48,213");
    await size(412);
  });

  it("looks right on a small phone, a phone and a computer, by day and by night, with small and with large numbers", async () => {
    for (const [name, a, b] of [["small", SMALL, FEW], ["large", LARGE, MANY], ["week", { status: 200, json: sums(5, 64) }, FEW]] as [string, Answer, Answer][]) {
      [service, github] = [a, b];
      for (const width of [320, 412, 1366]) {
        for (const dark of [false, true]) {
          if (name === "week" && dark) continue;
          await size(width, dark);
          await fresh();
          await until("document.querySelectorAll('.v').length > 0");
          await tidy(`${name} ${width} ${dark ? "night" : "day"}`);
          await shoot(`${name}-${width}-${dark ? "night" : "day"}`);
        }
      }
    }
    [service, github] = [LARGE, MANY];
    for (const width of [360, 600, 780, 1024]) {
      await size(width);
      await fresh();
      await tidy(`large ${width}`);
    }
    await size(1366);
    await fresh();
    await run("document.getElementById('table-of').open = true");
    await tidy("table");
    await shoot("table-1366-day");
    await size(412);
  });
});
