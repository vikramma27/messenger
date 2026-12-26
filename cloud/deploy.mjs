// Puts the service on Cloudflare: node deploy.mjs
// Needs CLOUDFLARE_API_TOKEN (template "Edit Cloudflare Workers"). Optional: ADMIN_TOKEN, TURN_KEY_ID, TURN_KEY_TOKEN, EXPRESSTURN_USERNAME, EXPRESSTURN_PASSWORD, METERED_SECRET_KEY, BACKUP_KEY, FCM_KEY (wake-up signal).
// The optional ones are tried first: a bad one stops the deploy with the reason, it is never quietly left out.
// It gives the account a workers.dev name if it has none (or the one in ADDRESS, if no other Worker would move with it), deploys, stores the secrets, waits until the
// service answers, and writes its address into brand.properties, from where the app is built.
import { spawnSync } from "node:child_process";
import { randomBytes } from "node:crypto";
import { appendFileSync, readFileSync, writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { anyBad, checkAdmin, checkBackupKey, checkMetered, checkTurn, settled, words } from "./src/checks.ts";
import { express } from "./relaytry.mjs";

const here = fileURLToPath(new URL(".", import.meta.url));
const brandFile = fileURLToPath(new URL("../brand.properties", import.meta.url));
const brand = readFileSync(brandFile, "utf8");
const value = (k) => new RegExp(`^${k}=(.*)$`, "m").exec(brand)?.[1]?.trim() ?? "";
const WORKER = "private-relay";

const token = process.env.CLOUDFLARE_API_TOKEN;
if (!token) stop("CLOUDFLARE_API_TOKEN is not set.");

function stop(text) {
  console.error(text);
  process.exit(1);
}

async function api(method, path, body) {
  const r = await fetch(`${process.env.CLOUDFLARE_API_BASE_URL ?? "https://api.cloudflare.com/client/v4"}${path}`, {
    method, headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" }, body: body && JSON.stringify(body),
  });
  const j = await r.json().catch(() => ({}));
  return { ok: r.ok && j.success !== false, status: r.status, result: j.result, text: (j.errors ?? []).map((e) => `${e.code} ${e.message}`).join("; ") };
}

function wrangler(args, input) {
  const r = spawnSync(process.execPath, [`${here}node_modules/wrangler/bin/wrangler.js`, ...args], {
    cwd: here, input, stdio: [input === undefined ? "ignore" : "pipe", "inherit", "inherit"],
    env: { ...process.env, CLOUDFLARE_ACCOUNT_ID: account, WRANGLER_SEND_METRICS: "false" },
  });
  if (r.status !== 0) stop(`wrangler ${args[0]} failed.`);
}

const optional = [checkAdmin(process.env.ADMIN_TOKEN), await checkTurn(process.env.TURN_KEY_ID, process.env.TURN_KEY_TOKEN, fetch), await express(), await checkMetered(value("metered"), process.env.METERED_SECRET_KEY, fetch), checkBackupKey(process.env.BACKUP_KEY)];
console.log(words(optional));
if (anyBad(optional)) stop("A part above is BAD. Put it right (or remove that secret), then run this again. Nothing was deployed.");

let account = process.env.CLOUDFLARE_ACCOUNT_ID ?? "";
if (!account) {
  const a = await api("GET", "/accounts?per_page=5");
  if (!a.ok) stop(`Cloudflare did not accept the token (${a.status}). ${a.text}`);
  if (a.result.length !== 1) stop(`The token reaches ${a.result.length} accounts. Set CLOUDFLARE_ACCOUNT_ID, or make a token for one account.`);
  account = a.result[0].id;
}

let sub = (await api("GET", `/accounts/${account}/workers/subdomain`)).result?.subdomain;
if (!sub) {
  sub = `relay-${randomBytes(4).toString("hex")}`;
  const made = await api("PUT", `/accounts/${account}/workers/subdomain`, { subdomain: sub });
  if (!made.ok) stop(`No workers.dev name could be made (${made.status}). ${made.text} Open "Workers & Pages" once in the Cloudflare dashboard, then run this again.`);
}
const wish = process.env.ADDRESS ?? "";
if (wish && wish !== sub) {
  if (!/^[a-z0-9][a-z0-9-]{1,61}[a-z0-9]$/.test(wish)) stop("ADDRESS may have small letters, digits and dashes only.");
  const all = await api("GET", `/accounts/${account}/workers/scripts`);
  if (!all.ok) stop(`The Workers of this account could not be read (${all.status}). ${all.text}`);
  const others = all.result.filter((w) => w.id !== WORKER).length;
  if (others > 0) stop(`${others} other Workers on this account would get a new address too. Nothing was changed.`);
  // A name cannot be changed, only given up and taken anew. If the new one is not to be had, the old one comes back.
  const path = `/accounts/${account}/workers/subdomain`;
  const old = sub;
  const freed = await api("DELETE", path);
  if (!freed.ok) stop(`The name "${old}" could not be given up (${freed.status}). ${freed.text} Nothing was changed.`);
  sub = "";
  for (const name of [wish, `${wish}-app`, old]) {
    const made = await api("PUT", path, { subdomain: name });
    if (made.ok) { sub = name; break; }
    console.error(`The name "${name}" was not accepted (${made.status}). ${made.text}`);
  }
  if (!sub) stop("The account has no workers.dev name now. Run this again.");
  if (sub === old) stop(`"${wish}" is taken. The old name is back.`);
}
const host = `${WORKER}.${sub}.workers.dev`;

wrangler(["deploy", "--name", WORKER, "--var", `NAME:${value("name")}`, `VERSION:${value("version")}`, `SCHEME:${value("scheme")}`, `DOWNLOAD:${value("download")}`, `APP_ID:${value("id")}`, `APP_CERT:${value("cert")}`, `PUBLIC_HOST:${host}`, `METERED_HOST:${value("metered")}`]);

const secrets = Object.fromEntries(["ADMIN_TOKEN", "TURN_KEY_ID", "TURN_KEY_TOKEN", "EXPRESSTURN_USERNAME", "EXPRESSTURN_PASSWORD", "METERED_SECRET_KEY", "BACKUP_KEY", "FCM_KEY"].filter((k) => process.env[k]).map((k) => [k, process.env[k]]));
if (Object.keys(secrets).length > 0) wrangler(["secret", "bulk", "--name", WORKER], JSON.stringify(secrets));

// A new workers.dev name can take some minutes until every name server knows it.
// /healthz is answered without the stored part; /v1/server needs it. Only both together mean that the service works.
let ok = false, last = "";
for (let i = 0; i < 60 && !ok; i++) {
  last = await fetch(`https://${host}/v1/server`).then(async (r) => (r.ok && (await r.json()).protocol ? "ok" : String(r.status)), (e) => e.cause?.code ?? "no answer");
  ok = last === "ok";
  if (!ok) await new Promise((r) => setTimeout(r, 5000));
}
if (!ok) stop(`Deployed, but https://${host}/v1/server does not answer (${last}). With 500 run this workflow with "look" to see the error; otherwise run it again in some minutes.`);

// The running service checks its own secrets too: what was stored is what is used.
if (process.env.ADMIN_TOKEN) {
  const r = await settled(() => fetch(`https://${host}/admin/integrations`, { headers: { Authorization: `Bearer ${process.env.ADMIN_TOKEN}` } }).then((x) => x.json()));
  if (!r) stop("Deployed, but after two minutes the service still does not accept its ADMIN_TOKEN or does not answer the check of its optional parts.");
  console.log(words(r.integrations));
  if (!r.ok) stop("Deployed, but the running service finds a part BAD (above).");
}

const before = value("server");
if (before !== host) writeFileSync(brandFile, brand.replace(/^server=.*$/m, `server=${host}`));
if (process.env.GITHUB_OUTPUT) appendFileSync(process.env.GITHUB_OUTPUT, `host=${host}\nchanged=${before !== host}\n`);
console.log(`The service runs at https://${host}`);
