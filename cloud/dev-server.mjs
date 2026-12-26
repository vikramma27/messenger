// Runs the Worker on this computer, so the Android tests can use it:
//   node dev-server.mjs serve  --data DIR          (also: node dev-server.mjs --data DIR)
//   node dev-server.mjs invite --data DIR [-uses 1] [-days 7] [-admin]
// Nothing is sent to Cloudflare. The Worker runs in workerd through Miniflare; a small TLS front
// with a self-signed certificate listens on the address from config.json, and invitation links
// carry the key pin of that certificate, A deployed Worker has
// normal certificates and needs no pin.
// Google is played by a stand-in (test/standin.ts): every wake-up it would deliver is written to wakes.txt in the data folder.
import { build } from "esbuild";
import { convertV4MiniflareOptions, Miniflare } from "miniflare";
import { createHash, createPrivateKey, createPublicKey, generateKeyPairSync, randomBytes, sign as dsaSign } from "node:crypto";
import { appendFileSync, existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import net from "node:net";
import { networkInterfaces } from "node:os";
import { dirname, join, resolve } from "node:path";
import tls from "node:tls";
import { fileURLToPath } from "node:url";
import { standInGoogle } from "./test/standin.ts";

process.env.WRANGLER_SEND_METRICS = "false";
const here = dirname(fileURLToPath(import.meta.url));
const SCHEME = "relayapp"; // brand.properties of the app

// ---- command line

function parse(argv) {
  let cmd = "serve";
  const rest = [...argv];
  if (rest[0] && !rest[0].startsWith("-")) cmd = rest.shift();
  const o = { data: "", uses: 1, days: 7, admin: false };
  for (let i = 0; i < rest.length; i++) {
    const k = rest[i].replace(/^--?/, "");
    if (k === "data") o.data = rest[++i] ?? "";
    else if (k === "uses") o.uses = Number(rest[++i]);
    else if (k === "days") o.days = Number(rest[++i]);
    else if (k === "admin") o.admin = true;
    else fail(`unknown option ${rest[i]}`);
  }
  if (!o.data) fail("--data DIR is required");
  return { cmd, ...o, data: resolve(o.data) };
}

function fail(msg) {
  console.error("error:", msg);
  process.exit(1);
}

// ---- config.json

const TIMER_VARS = ["PROTOCOL", "CLOCK_SECOND_MS", "CLOCK_ALLOWANCE_MS", "CLOCK_GRACE_MS", "ABSENT_MS", "NUDGE_AFTER_MS", "BOT_DELAY_MS", "COUNT_IN_MS", "LOOK_MS", "PAIR_LIFE_MS", "CIRCLE_MAX", "CIRCLE_WAIT_MS", "CIRCLE_FLUSH_MS"];

const DEFAULTS = { name: "Private relay", listen: ":8443", publicHost: "", maxAttachmentMB: 100, attachmentDays: 30 };

function loadConfig(dir) {
  const path = join(dir, "config.json");
  mkdirSync(dir, { recursive: true });
  if (!existsSync(path)) {
    writeFileSync(path, JSON.stringify(DEFAULTS, null, 2) + "\n");
    return { ...DEFAULTS };
  }
  let c;
  try {
    c = { ...DEFAULTS, ...JSON.parse(readFileSync(path, "utf8")) };
  } catch (e) {
    fail(`${path} is not valid JSON: ${e.message}`);
  }
  if (!/^(\[[^\]]*\]|[^:]*):\d+$/.test(c.listen)) fail(`config: listen "${c.listen}" must look like :8443`);
  if (!(c.maxAttachmentMB >= 1) || !(c.attachmentDays >= 1)) fail("config: maxAttachmentMB and attachmentDays must be at least 1");
  return c;
}

const splitHost = (s) => {
  const m = /^(\[[^\]]*\]|[^:]*):(\d+)$/.exec(s);
  return m ? { host: m[1].replace(/^\[|\]$/g, ""), port: Number(m[2]) } : null;
};

function localIP() {
  for (const list of Object.values(networkInterfaces())) {
    for (const a of list ?? []) if (a.family === "IPv4" && !a.internal) return a.address;
  }
  return "127.0.0.1";
}

/** What phones connect to: publicHost with the port added when it has none, else this computer's address. */
function hostOf(c) {
  const port = splitHost(c.listen).port;
  if (c.publicHost) return splitHost(c.publicHost) ? c.publicHost : `${c.publicHost}:${port}`;
  return `${localIP()}:${port}`;
}

// ---- a self-signed certificate: ECDSA P-256, CN "private relay", name relay.invalid, 20 years

const der = (tag, ...parts) => {
  const body = Buffer.concat(parts);
  const n = body.length;
  const len = n < 128 ? Buffer.from([n]) : n < 256 ? Buffer.from([0x81, n]) : Buffer.from([0x82, n >> 8, n & 255]);
  return Buffer.concat([Buffer.from([tag]), len, body]);
};
const oid = (s) => {
  const p = s.split(".").map(Number);
  const out = [p[0] * 40 + p[1]];
  for (const v of p.slice(2)) {
    const b = [v & 127];
    for (let x = v >> 7; x > 0; x >>= 7) b.unshift((x & 127) | 128);
    out.push(...b);
  }
  return der(0x06, Buffer.from(out));
};
const utc = (d) => der(0x17, Buffer.from(d.toISOString().replace(/[-:T]/g, "").slice(2, 14) + "Z"));
const name = der(0x30, der(0x31, der(0x30, oid("2.5.4.3"), der(0x0c, Buffer.from("private relay")))));
const ext = (id, critical, value) => der(0x30, oid(id), ...(critical ? [der(0x01, Buffer.from([0xff]))] : []), der(0x04, value));

function selfSigned() {
  const { privateKey, publicKey } = generateKeyPairSync("ec", { namedCurve: "P-256" });
  const spki = publicKey.export({ type: "spki", format: "der" });
  const alg = der(0x30, oid("1.2.840.10045.4.3.2"));
  const serial = randomBytes(15);
  serial[0] &= 0x7f;
  serial[0] |= 0x01;
  const now = Date.now();
  const tbs = der(
    0x30,
    der(0xa0, der(0x02, Buffer.from([2]))),
    der(0x02, serial),
    alg,
    name,
    der(0x30, utc(new Date(now - 24 * 3600e3)), utc(new Date(now + 20 * 365 * 24 * 3600e3))),
    name,
    spki,
    der(
      0xa3,
      der(
        0x30,
        ext("2.5.29.15", true, der(0x03, Buffer.from([0x07, 0x80]))), // digital signature
        ext("2.5.29.37", false, der(0x30, oid("1.3.6.1.5.5.7.3.1"))), // server authentication
        ext("2.5.29.19", true, der(0x30)), // not a CA
        ext("2.5.29.17", false, der(0x30, der(0x82, Buffer.from("relay.invalid")))),
      ),
    ),
  );
  const sig = dsaSign("sha256", tbs, privateKey);
  const cert = der(0x30, tbs, alg, der(0x03, Buffer.concat([Buffer.from([0]), sig])));
  const pem = (label, b) => `-----BEGIN ${label}-----\n${b.toString("base64").match(/.{1,64}/g).join("\n")}\n-----END ${label}-----\n`;
  return { cert: pem("CERTIFICATE", cert), key: privateKey.export({ type: "pkcs8", format: "pem" }) };
}

function identity(dir) {
  const cp = join(dir, "tls-cert.pem");
  const kp = join(dir, "tls-key.pem");
  if (!existsSync(cp) || !existsSync(kp)) {
    const { cert, key } = selfSigned();
    writeFileSync(cp, cert);
    writeFileSync(kp, key, { mode: 0o600 });
  }
  const cert = readFileSync(cp, "utf8");
  const key = readFileSync(kp, "utf8");
  const spki = createPublicKey(createPrivateKey(key)).export({ type: "spki", format: "der" });
  return { cert, key, pin: createHash("sha256").update(spki).digest("base64url") };
}

// ---- the invitation link, in the form the app reads

/** Everything but letters, digits and - _ . ~ is escaped; a space becomes %20. */
const esc = (s) => encodeURIComponent(s).replace(/[!'()*]/g, (c) => "%" + c.charCodeAt(0).toString(16).toUpperCase());

function linkOf({ code, host, name: n, pin }) {
  const q = { c: code, h: host, n, ...(pin ? { p: pin } : {}) };
  return `${SCHEME}://join?` + Object.keys(q).sort().map((k) => `${k}=${esc(q[k])}`).join("&");
}

const plural = (n, w) => (n === 1 ? `1 ${w}` : `${n} ${w}s`);

function printInvite(link, days, uses) {
  console.log(`\nOpen this link on the phone (valid for ${plural(days, "day")}, ${plural(uses, "use")}):\n\n${link}\n`);
}

// ---- serve

async function bundle() {
  const r = await build({
    entryPoints: [join(here, "src", "worker.ts")], bundle: true, write: false, format: "esm", platform: "neutral",
    target: "es2022", external: ["cloudflare:*"], mainFields: ["module", "main"], logLevel: "silent",
  });
  return r.outputFiles[0].text;
}

async function serve(dir) {
  const cfg = loadConfig(dir);
  const host = hostOf(cfg);
  const { cert, key, pin } = identity(dir);
  const adminToken = randomBytes(24).toString("base64url");
  const bind = splitHost(cfg.listen);
  const google = standInGoogle();
  google.onWake = (w) => appendFileSync(join(dir, "wakes.txt"), w.address + "\n");

  const mf = new Miniflare(convertV4MiniflareOptions({
    host: "127.0.0.1", port: 0, resourcePersistencePath: join(dir, "state"), verbose: false,
    workers: [{
      modules: true, script: await bundle(), scriptPath: join(here, "worker.js"), compatibilityDate: "2026-08-01",
      durableObjects: { HOME: { className: "Home", useSQLite: true }, FILES: { className: "Files", useSQLite: true } },
      bindings: {
        NAME: cfg.name, VERSION: "dev", SCHEME, PUBLIC_HOST: host, OPEN_SIGNUP: "true", POW_DIFFICULTY: String(cfg.powDifficulty ?? 0),
        MAX_BLOB_MB: String(cfg.maxAttachmentMB), BLOB_DAYS: String(cfg.attachmentDays), FILE_SHARDS: "4",
        // Every phone of a test reaches the server from one address, so address limits stay off here.
        NO_LIMITS: "true", ADMIN_TOKEN: adminToken, FCM_KEY: google.key,
        // Tests of the app may shorten the turn timer and its waits ("vars" in config.json); nothing else can be set this way.
        ...Object.fromEntries(Object.entries(cfg.vars ?? {}).filter(([k]) => TIMER_VARS.includes(k)).map(([k, v]) => [k, String(v)])),
      },
      outboundService: (r) => google.outbound(r),
    }],
  }));
  let inner;
  try {
    inner = (await mf.ready).port;
  } catch (e) {
    await mf.dispose().catch(() => undefined);
    fail(`the Worker did not start: ${e.message}`);
  }

  const onConn = (s) => {
    const up = net.connect(inner, "127.0.0.1");
    s.on("error", () => up.destroy());
    up.on("error", () => s.destroy());
    s.pipe(up);
    up.pipe(s);
  };
  const server = tls.createServer({ cert, key, minVersion: "TLSv1.2" }, onConn);
  server.on("tlsClientError", () => undefined);
  await new Promise((ok, no) => {
    server.once("error", (e) => no(new Error(`cannot listen on ${cfg.listen} (is the server already running?): ${e.message}`)));
    server.listen(bind.port, bind.host || undefined, ok);
  }).catch(async (e) => {
    await mf.dispose().catch(() => undefined);
    fail(e.message);
  });

  writeFileSync(join(dir, "runtime.json"), JSON.stringify({ innerPort: inner, adminToken, host, name: cfg.name, pin }), { mode: 0o600 });

  const admin = (method, path, body) =>
    fetch(`http://127.0.0.1:${inner}${path}`, { method, headers: { Authorization: `Bearer ${adminToken}`, "Content-Type": "application/json" }, body: body ? JSON.stringify(body) : undefined });
  const stats = await (await admin("GET", "/admin/stats")).json();
  if (stats.accounts === 0) {
    console.log("\nNobody has joined yet. This invitation makes the first person the administrator:");
    const r = await (await admin("POST", "/admin/invite", { uses: 1, days: 7, admin: true })).json();
    printInvite(linkOf({ code: r.code, host, name: cfg.name, pin }), 7, 1);
  }
  console.log(`running version dev listen ${cfg.listen} phones connect to ${host}`);

  let stopping = false;
  const stop = async () => {
    if (stopping) return;
    stopping = true;
    server.close();
    await mf.dispose().catch(() => undefined);
    rmSync(join(dir, "runtime.json"), { force: true });
    process.exit(0);
  };
  for (const sig of ["SIGINT", "SIGTERM", "SIGBREAK"]) process.on(sig, stop);
}

// ---- invite

async function invite(dir, uses, days, admin) {
  if (!(uses >= 1) || !(days >= 1) || days > 365) fail("-uses must be at least 1 and -days between 1 and 365");
  const path = join(dir, "runtime.json");
  if (!existsSync(path)) fail("the server is not running: start it first (this server keeps its data inside the running Worker)");
  const rt = JSON.parse(readFileSync(path, "utf8"));
  let res;
  try {
    res = await fetch(`http://127.0.0.1:${rt.innerPort}/admin/invite`, {
      method: "POST", headers: { Authorization: `Bearer ${rt.adminToken}`, "Content-Type": "application/json" }, body: JSON.stringify({ uses, days, admin }),
    });
  } catch {
    fail("the server is not running: start it first");
  }
  if (!res.ok) fail(`the server answered ${res.status}`);
  const { code } = await res.json();
  printInvite(linkOf({ code, host: rt.host, name: rt.name, pin: rt.pin }), days, uses);
}

// ---- main

const a = parse(process.argv.slice(2));
process.chdir(here); // the runtime finds its modules only below the current folder
if (a.cmd === "serve") await serve(a.data);
else if (a.cmd === "invite") await invite(a.data, a.uses, a.days, a.admin);
else fail(`unknown command ${a.cmd}`);
