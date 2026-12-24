// Shows the errors of the running service for half a minute: node look.mjs
// Only outcome, path, errors and log lines are printed. No addresses, no headers, nothing about people.
import { spawn } from "node:child_process";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

const here = fileURLToPath(new URL(".", import.meta.url));
const host = /^server=(.*)$/m.exec(readFileSync(`${here}../brand.properties`, "utf8"))[1].trim();
const tail = spawn(process.execPath, [`${here}node_modules/wrangler/bin/wrangler.js`, "tail", "private-relay", "--format", "json"], {
  cwd: here, stdio: ["ignore", "pipe", "inherit"], env: { ...process.env, WRANGLER_SEND_METRICS: "false" },
});
let text = "";
tail.stdout.on("data", (d) => {
  text += d;
  for (;;) { // one JSON object after the other, over several lines each
    const end = text.search(/^}\s*$/m);
    if (end < 0) return;
    const one = text.slice(text.indexOf("{"), end + 1);
    text = text.slice(end + 1);
    try {
      const e = JSON.parse(one);
      const path = e.event?.request ? new URL(e.event.request.url).pathname.replace(/[A-Za-z0-9_-]{12,}/g, "*") : Object.keys(e.event ?? {}).join(",");
      console.log(e.entrypoint ?? "worker", e.outcome, path, JSON.stringify(e.exceptions ?? []), JSON.stringify((e.logs ?? []).map((l) => l.message)));
    } catch (x) {
      console.log("unreadable log entry", String(x));
    }
  }
});
for (let i = 0; i < 6; i++) {
  await new Promise((r) => setTimeout(r, 5000));
  for (const p of ["/healthz", "/v1/server"]) console.log(p, await fetch(`https://${host}${p}`).then((r) => r.status, (e) => e.cause?.code ?? String(e)));
}
tail.kill();
process.exit(0);
