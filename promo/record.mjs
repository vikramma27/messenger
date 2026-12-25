// Films a page picture by picture, so that every picture is there however slow the computer is. No window, no screen recorder: a hidden
// Chrome whose clock stands still between two pictures, and ffmpeg, which only packs the pictures into a film.
//   node record.mjs PAGE OUT.mp4 1080x1920 [--fps 30] [--from S] [--to S] [--sound FILE.wav] [--part 2/4] [--still 1.5,4] [--drive FILE.js] [--cues FILE.json]
// A page of this folder says how long it is and draws any moment of itself: window.film = { seconds, at(t) }.
// A page that runs by itself (the website) gets a driver (--drive): the same two words, laid over the page; its clock is ours too.
import { spawn } from "node:child_process"; import fs from "node:fs"; import http from "node:http"; import os from "node:os"; import path from "node:path"; import { fileURLToPath } from "node:url";

const here = path.dirname(fileURLToPath(import.meta.url)), args = process.argv.slice(2), given = {};
for (let i = 0; i < args.length; i++) if (args[i].startsWith("--")) { given[args[i].slice(2)] = args[i + 1]; args.splice(i--, 2); }
const [page, out, size] = args, [w, h] = size.split("x").map(Number), fps = +(given.fps || 30), root = path.resolve(given.root || path.join(here, ".."));
const kinds = { ".html": "text/html; charset=utf-8", ".css": "text/css", ".js": "text/javascript", ".mjs": "text/javascript", ".json": "application/json", ".webp": "image/webp", ".svg": "image/svg+xml", ".png": "image/png", ".woff2": "font/woff2" };
const server = http.createServer((q, r) => {
  const file = path.join(root, decodeURIComponent(new URL(q.url, "http://x").pathname).replace(/\/$/, "/index.html"));
  if (!file.startsWith(root)) return r.writeHead(403).end();
  fs.readFile(file, (e, d) => { r.writeHead(e ? 404 : 200, { "content-type": kinds[path.extname(file)] || "application/octet-stream" }); r.end(d); });
}); await new Promise(r => server.listen(0, "127.0.0.1", r));

const chrome = process.env.CHROME || ["/usr/bin/google-chrome", "C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe"].find(f => fs.existsSync(f));
const home = fs.mkdtempSync(path.join(os.tmpdir(), "promo-"));
const browser = spawn(chrome, ["--headless=new", "--no-sandbox", "--enable-unsafe-swiftshader", "--use-angle=swiftshader", "--no-first-run", "--remote-debugging-port=0", `--user-data-dir=${home}`, "--hide-scrollbars", "--mute-audio", "--force-color-profile=srgb", "about:blank"], { stdio: ["ignore", "ignore", "pipe"] });
const door = await new Promise((ok, no) => { browser.stderr.on("data", d => { const m = /ws:\/\/\S+/.exec(d); if (m) ok(new URL(m[0]).port); }); setTimeout(() => no(new Error("the browser does not start")), 30000); });
const tab = await (await fetch(`http://127.0.0.1:${door}/json/new?about:blank`, { method: "PUT" })).json();
const line = new WebSocket(tab.webSocketDebuggerUrl); await new Promise(r => line.onopen = r);
let count = 0, bad = 0; const waiting = new Map();
line.onmessage = e => {
  const m = JSON.parse(e.data); if (m.id) { waiting.get(m.id)?.(m); waiting.delete(m.id); }
  else if (m.method === "Runtime.exceptionThrown") { bad++; console.log("PAGE:", (m.params.exceptionDetails.exception?.description || m.params.exceptionDetails.text).slice(0, 400)); }
};
const ask = (method, params = {}) => new Promise(r => { waiting.set(++count, r); line.send(JSON.stringify({ id: count, method, params })); });
const run = async expression => { const { result } = await ask("Runtime.evaluate", { expression, returnByValue: true, awaitPromise: true }); if (result.exceptionDetails) throw new Error(result.exceptionDetails.exception?.description || result.exceptionDetails.text); return result.result.value; };
const end = async code => { line.close(); browser.kill(); server.close(); await new Promise(r => setTimeout(r, 400)); try { fs.rmSync(home, { recursive: true, force: true }); } catch {} process.exit(code); };

await ask("Runtime.enable"); await ask("Page.enable");
await ask("Emulation.setDeviceMetricsOverride", { width: Math.round(w / (+given.dpr || 1)), height: Math.round(h / (+given.dpr || 1)), deviceScaleFactor: +given.dpr || 1, mobile: false });
if (given.drive) await ask("Page.addScriptToEvaluateOnNewDocument", { source: fs.readFileSync(path.join(here, "clock.js"), "utf8") });
await ask("Page.navigate", { url: `http://127.0.0.1:${server.address().port}/${page}` });
for (let i = 0; ; i++) { if (await run("document.readyState === 'complete'").catch(() => false)) break; if (i > 200) { console.log("the page does not load"); await end(1); } await new Promise(r => setTimeout(r, 100)); }
if (given.drive) await run(fs.readFileSync(path.join(here, given.drive), "utf8"));
await run("Promise.all([document.fonts.ready, window.film?.ready].filter(Boolean)).then(() => 1)");
const seconds = await run("window.film.seconds"), all = Math.round(seconds * fps);
const picture = async (quality = 96) => Buffer.from((await ask("Page.captureScreenshot", { format: "jpeg", quality, optimizeForSpeed: false })).result.data, "base64");

if (given.cues) { fs.writeFileSync(given.cues, JSON.stringify(await run("({ seconds: film.seconds, cues: film.cues })"), null, 1)); if (!given.still && size === "cues") await end(0); }
if (given.still) {
  fs.mkdirSync(out, { recursive: true }); console.log("seconds:", seconds);
  for (const s of given.still.split(",").map(Number)) { await run(`film.at(${s})`); fs.writeFileSync(path.join(out, `${s.toFixed(2).padStart(6, "0")}.jpg`), await picture(80)); }
  await end(bad ? 1 : 0);
}
const [part, parts] = (given.part || "1/1").split("/").map(Number);
const first = given.from ? Math.round(given.from * fps) : Math.round(all * (part - 1) / parts), last = given.to ? Math.round(given.to * fps) : Math.round(all * part / parts);
const sound = given.sound ? ["-ss", String(first / fps), "-i", given.sound] : [];
const film = spawn("ffmpeg", ["-y", "-loglevel", "error", "-f", "image2pipe", "-c:v", "mjpeg", "-framerate", String(fps), "-i", "-", ...sound, "-c:v", "libx264", "-preset", "slow", "-crf", given.crf || "17", "-pix_fmt", "yuv420p",
  "-vf", "scale=in_range=full:out_range=tv:out_color_matrix=bt709", "-color_primaries", "bt709", "-color_trc", "bt709", "-colorspace", "bt709", ...(given.sound ? ["-c:a", "aac", "-b:a", "192k", "-shortest"] : ["-an"]), "-movflags", "+faststart", out], { stdio: ["pipe", "inherit", "inherit"] });
const done = new Promise(r => film.on("close", r)), began = Date.now();
if (first && given.drive) await run(`film.skip(${(first - 1) / fps})`); // a page with a clock of its own has to live through what came before; nothing is drawn meanwhile
for (let i = first; i < last; i++) {
  await run(`film.at(${i / fps})`);
  if (!film.stdin.write(await picture())) await new Promise(r => film.stdin.once("drain", r));
  if ((i - first) % 150 === 149) console.log(`${i + 1 - first} of ${last - first} pictures, ${((Date.now() - began) / (i + 1 - first)).toFixed(0)} ms each`);
}
film.stdin.end(); const code = await done; console.log(`${out}: ${last - first} pictures, ${((Date.now() - began) / 1000).toFixed(0)} s`);
await end(code || (bad ? 1 : 0));
