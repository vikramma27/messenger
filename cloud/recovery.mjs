// The owner's tool for backups and for putting the service back after a loss. Runs the same on Windows and Linux.
//   node recovery.mjs key [FOLDER]              a new pair of backup keys: backup-public.jwk (for the service) and backup-private.jwk (only for you)
//   node recovery.mjs token                     a new random operator token (ADMIN_TOKEN)
//   node recovery.mjs fetch HOST FILE           saves a locked backup of the running service (needs ADMIN_TOKEN)
//   node recovery.mjs open FILE PRIVATE.jwk     shows what a backup holds, counted per table (nothing is changed)
//   node recovery.mjs restore FILE PRIVATE.jwk HOST   puts a backup into a service that has no accounts yet (needs ADMIN_TOKEN)
//   node recovery.mjs numbers HOST [FILE]       writes a small page with the link to the owner's numbers and its square code (needs ADMIN_TOKEN)
//   node recovery.mjs check HOST                the running service checks its optional parts and the steps of its stored part
// HOST is a workers.dev name such as private-relay.example.workers.dev, or a whole http(s) address.
import { randomBytes } from "node:crypto";
import { existsSync, readFileSync, writeFileSync } from "node:fs";
import { homedir } from "node:os";
import { join, resolve } from "node:path";
import { newOwnerKeys, unlock } from "./src/lock.ts";
import { checkAdmin, words } from "./src/checks.ts";
import { numbersKey } from "./src/numbers.ts";
import { qrSvg } from "./src/qr.ts";

const [what, ...args] = process.argv.slice(2);
const stop = (text) => { console.error(text); process.exit(1); };
const base = (host) => (/^https?:\/\//.test(host) ? host.replace(/\/$/, "") : `https://${host}`);
const admin = () => process.env.ADMIN_TOKEN || stop("Set ADMIN_TOKEN first (the operator token of the service).");
const readJson = (f, what) => { try { return JSON.parse(readFileSync(f, "utf8")); } catch { return stop(`${f} cannot be read as ${what}.`); } };

async function call(host, method, path, body) {
  const r = await fetch(base(host) + path, { method, headers: { Authorization: `Bearer ${admin()}`, ...(body ? { "Content-Type": "application/json" } : {}) }, body: body && JSON.stringify(body) })
    .catch((e) => stop(`${base(host)} cannot be reached (${e.cause?.code ?? "no answer"}).`));
  const j = await r.json().catch(() => ({}));
  if (r.status === 404) stop("The service has no operator door: set the ADMIN_TOKEN secret and deploy again.");
  if (r.status === 401) stop("The service does not accept this ADMIN_TOKEN.");
  return { status: r.status, json: j };
}

if (what === "key") {
  const dir = args[0] ?? ".";
  const pub = join(dir, "backup-public.jwk"), priv = join(dir, "backup-private.jwk");
  if (existsSync(priv)) stop(`${priv} exists already. Keep it: it is the only key to the backups made with it.`);
  const k = await newOwnerKeys();
  writeFileSync(pub, JSON.stringify(k.publicJwk));
  writeFileSync(priv, JSON.stringify(k.privateJwk), { mode: 0o600 });
  console.log(`Made ${pub} and ${priv}.
1. Put the content of backup-public.jwk into the repository secret BACKUP_KEY, then run the workflow Service.
2. Keep backup-private.jwk away from this computer and from GitHub: on a USB stick and in a password manager. Without it no backup can be opened; with it anyone can.`);
} else if (what === "token") {
  console.log(randomBytes(32).toString("base64url"));
} else if (what === "fetch") {
  const [host, file] = args;
  if (!host || !file) stop("node recovery.mjs fetch HOST FILE");
  const r = await call(host, "GET", "/admin/backup");
  if (r.status !== 200) stop(`No backup: ${r.json.detail ?? r.json.error ?? r.status}`);
  if (Object.keys(r.json).sort().join() !== "data,iv,key,kind,made,v") stop("The service gave something that is not a locked backup. Nothing was saved.");
  writeFileSync(file, JSON.stringify(r.json));
  console.log(`Saved a locked backup of ${r.json.made} in ${file}.`);
} else if (what === "open" || what === "restore") {
  const [file, keyFile, host] = args;
  if (!file || !keyFile || (what === "restore" && !host)) stop(`node recovery.mjs ${what} FILE PRIVATE.jwk${what === "restore" ? " HOST" : ""}`);
  const key = readJson(keyFile, "a key");
  if (!key.d) stop(`${keyFile} is not the private key.`);
  const plain = await unlock(readJson(file, "a backup"), key).catch(() => stop("This key does not open this backup."));
  for (const [t, rows] of Object.entries(plain.tables)) console.log(`${t}: ${rows.length}`);
  if (what === "restore") {
    const r = await call(host, "POST", "/admin/restore", plain);
    if (r.status !== 200) stop(`Not restored: ${r.json.detail ?? r.json.error}. ${r.json.detail === "not empty" ? "The service has accounts already; a restore never overwrites them." : ""}`);
    console.log(`Restored. Every phone signs in again by itself with its own key; messages that were waiting come again from the phones that sent them.`);
  }
} else if (what === "numbers") {
  const [host, file = join(homedir(), "numbers-link.html")] = args;
  if (!host) stop("node recovery.mjs numbers HOST [FILE]");
  if (checkAdmin(admin()).state !== "ok") stop("This ADMIN_TOKEN is too short or too simple: the numbers stay closed with it. Make a new one with: node recovery.mjs token");
  const key = await numbersKey(admin());
  const r = await fetch(`${base(host)}/v1/numbers`, { headers: { Authorization: `Bearer ${key}` } }).catch((e) => stop(`${base(host)} cannot be reached (${e.cause?.code ?? "no answer"}).`));
  if (r.status === 404) stop("The service does not have the numbers yet, or no ADMIN_TOKEN: deploy it again.");
  if (r.status === 401) stop("The service has another ADMIN_TOKEN than this one.");
  if (r.status !== 200) stop(`The service answered ${r.status}. Try again in a minute.`);
  const link = `${base(host)}/numbers#${key}`;
  writeFileSync(file, `<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="robots" content="noindex"><title>Your link to the numbers</title>
<style>body{margin:0;background:#F8F6F1;color:#17150F;font:18px/1.5 system-ui,sans-serif}main{max-width:34rem;margin:0 auto;padding:8vh 1.5rem}h1{font-size:2rem;line-height:1.15}svg{display:block;width:min(100%,20rem);height:auto;margin:1.5rem 0}a{display:inline-block;padding:.9rem 1.4rem;border-radius:1rem;background:#17150F;color:#F8F6F1;font-weight:600;text-decoration:none}</style>
<main><h1>Your link to the numbers</h1><p><b>On this computer:</b> open it here.</p><p><a href="${link}" rel="noreferrer">Open the numbers</a></p>
<p><b>On your phone:</b> point its camera at this square and open the address it shows.</p>${qrSvg(link)}
<p>Each device remembers the link, so you need this file only once for each. Whoever has the link or a picture of the square sees the numbers, and can do nothing else with it. Delete this file when your devices are set up; the same command makes it again.</p></main></html>
`, { mode: 0o600 });
  console.log(`Wrote ${resolve(file)}. Open it in a browser; it holds your private link, so send it to nobody.`);
} else if (what === "check") {
  const [host] = args;
  if (!host) stop("node recovery.mjs check HOST");
  const r = await call(host, "GET", "/admin/integrations");
  if (r.status !== 200) stop(`The service answered ${r.status}.`);
  console.log(words(r.json.integrations));
  const s = r.json.schema;
  console.log(s.stored === s.code ? `ok    stored part: all ${s.code} steps taken` : `BAD   stored part: ${s.stored} of ${s.code} steps taken. Deploy again; if it stays so, look at the errors with the workflow Service and "look".`);
  if (r.json.relayLastRefused) console.log(`      the relay was last refused at ${r.json.relayLastRefused}`);
  process.exit(r.json.ok ? 0 : 1);
} else {
  stop(readFileSync(new URL(import.meta.url), "utf8").split("\n").filter((l) => l.startsWith("//")).map((l) => l.slice(3)).join("\n"));
}
