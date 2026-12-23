// node shot2.mjs <html> <outdir> [dpr]  - hidden headless shell, temp profile; one PNG per .phone (412x892 dp at 2x)
import { spawn } from "node:child_process"; import fs from "node:fs"; import os from "node:os"; import path from "node:path";
const [,, html, outdir, dprArg] = process.argv; const dpr = +(dprArg || 2);
const HS = (process.env.CHROME_SHELL ?? `${process.env.USERPROFILE}/.cache/hyperframes/chrome/chrome-headless-shell/win64-152.0.7977.30/chrome-headless-shell-win64/chrome-headless-shell.exe`);
const prof = fs.mkdtempSync(path.join(os.tmpdir(), "loom-mock-"));
const p = spawn(HS, ["--remote-debugging-port=0", `--user-data-dir=${prof}`, "--hide-scrollbars", "--mute-audio", "about:blank"], { windowsHide: true });
const ws0 = await new Promise((ok, no) => { p.stderr.on("data", d => { const m = /ws:\/\/\S+/.exec(d); if (m) ok(m[0]); }); setTimeout(() => no(new Error("no start")), 15000); });
const port = new URL(ws0).port; const sleep = ms => new Promise(r => setTimeout(r, ms));
const tab = await (await fetch(`http://127.0.0.1:${port}/json/new?about:blank`, { method: "PUT" })).json();
const ws = new WebSocket(tab.webSocketDebuggerUrl); await new Promise(r => ws.onopen = r); let id = 0; const wait = {};
ws.onmessage = e => { const m = JSON.parse(e.data); if (m.id) wait[m.id]?.(m); else if (m.method === "Runtime.exceptionThrown") console.log("PAGE ERROR", JSON.stringify(m.params.exceptionDetails).slice(0, 300)); };
const cmd = (method, params = {}) => new Promise(r => { wait[++id] = r; ws.send(JSON.stringify({ id, method, params })); });
await cmd("Runtime.enable"); await cmd("Page.enable");
await cmd("Emulation.setDeviceMetricsOverride", { width: 1400, height: 1000, deviceScaleFactor: dpr, mobile: false });
await cmd("Page.navigate", { url: "file:///" + html.replace(/\\/g, "/").replace(/ /g, "%20") }); await sleep(2500);
const ev = await cmd("Runtime.evaluate", { expression: "JSON.stringify({r:[...document.querySelectorAll('.phone')].map(e=>{const b=e.getBoundingClientRect();return [e.id,b.x+scrollX,b.y+scrollY,b.width,b.height]}),fonts:[...document.fonts].map(f=>f.family+':'+f.status)})", returnByValue: true });
const info = JSON.parse(ev.result.result.value); console.log("fonts", info.fonts.join(","));
fs.mkdirSync(outdir, { recursive: true });
for (const [pid, x, y, w, h] of info.r) {
  const r = await cmd("Page.captureScreenshot", { format: "png", captureBeyondViewport: true, clip: { x, y, width: w, height: h, scale: 1 } });
  fs.writeFileSync(path.join(outdir, pid + ".png"), Buffer.from(r.result.data, "base64"));
}
console.log("shots", info.r.length); ws.close(); p.kill(); process.exit(0);
