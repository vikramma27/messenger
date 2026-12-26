// Test harness: the real Worker bundle runs in Miniflare (workerd) and is driven over HTTP and
// WebSocket as a phone does. Nothing is sent to Cloudflare. Data lives in a folder, so a restart
// keeps it.
import { build } from "esbuild";
import { convertV4MiniflareOptions, Miniflare } from "miniflare";
import { createHash, createPublicKey, generateKeyPairSync, randomBytes, sign as edSign, type KeyObject } from "node:crypto";
import { mkdtempSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import assert from "node:assert/strict";

const here = dirname(fileURLToPath(import.meta.url));
export const ADMIN = "test-admin-token-0123456789";

let bundled: Promise<string> | undefined;

/** The Worker as one script: what `wrangler deploy` uploads. */
export function bundle(src?: string): Promise<string> {
  if (src) return build({ // another version of the service, e.g. the one in use, to test an upgrade
    entryPoints: [join(src, "worker.ts")],
    bundle: true, write: false, format: "esm", platform: "neutral", target: "es2022",
    external: ["cloudflare:*"], mainFields: ["module", "main"], logLevel: "silent",
  }).then((r) => r.outputFiles[0]!.text);
  bundled ??= build({
    entryPoints: [join(here, "..", "src", "worker.ts")],
    bundle: true, write: false, format: "esm", platform: "neutral", target: "es2022",
    external: ["cloudflare:*"], mainFields: ["module", "main"], logLevel: "silent",
  }).then((r) => r.outputFiles[0]!.text);
  return bundled;
}

export const defaultVars: Record<string, string> = {
  NAME: "Test relay", VERSION: "test", OPEN_SIGNUP: "true", NO_LIMITS: "true", POW_DIFFICULTY: "0", TEST_HOOKS: "true",
  MAX_BLOB_MB: "1", BOT_DELAY_MS: "1", FILE_SHARDS: "4", HAND_MS: "200",
  CIRCLE_MAX: "500", CIRCLE_WAIT_MS: "400", CIRCLE_FLUSH_MS: "100",
};

/** Turn timers that run out at once: a game whose people do nothing is finished by the app. */
export const fastClock: Record<string, string> = { CLOCK_SECOND_MS: "0.02", CLOCK_ALLOWANCE_MS: "0", CLOCK_GRACE_MS: "0", ABSENT_MS: "1" };

export interface StartOptions {
  vars?: Record<string, string>;
  secrets?: Record<string, string>;
  dir?: string;
  /** The folder of another version's `src` to run instead of this one. */
  src?: string;
  outbound?: (req: Request) => Response | Promise<Response>;
}

export class Server {
  mf!: Miniflare;
  url = "";
  readonly dir: string;
  private opts: StartOptions;

  private constructor(opts: StartOptions) {
    this.opts = opts;
    this.dir = opts.dir ?? mkdtempSync(join(tmpdir(), "relay-test-"));
  }

  static async start(opts: StartOptions = {}): Promise<Server> {
    const s = new Server(opts);
    await s.up();
    return s;
  }

  private async up(): Promise<void> {
    const o = {
      host: "127.0.0.1", port: 0, resourcePersistencePath: this.dir, verbose: false,
      workers: [{
        modules: true, script: await bundle(this.opts.src), scriptPath: join(here, "worker.js"),
        compatibilityDate: "2026-08-01",
        durableObjects: { HOME: { className: "Home", useSQLite: true }, FILES: { className: "Files", useSQLite: true } },
        bindings: { ...defaultVars, ADMIN_TOKEN: ADMIN, ...this.opts.vars, ...this.opts.secrets },
        ...(this.opts.outbound ? { outboundService: (r: Request) => this.opts.outbound!(r) } : {}),
      }],
    };
    this.mf = new Miniflare(convertV4MiniflareOptions(o as unknown as Parameters<typeof convertV4MiniflareOptions>[0]));
    this.url = (await this.mf.ready).origin;
  }

  /** Stops the version given as `src` and starts this one on the same data, as a deployment would. */
  async upgrade(): Promise<void> {
    this.opts = { ...this.opts, src: undefined };
    await this.restart();
  }

  /** Stops the process and starts a new one on the same data, as a restart of the object would. */
  async restart(): Promise<void> {
    await this.mf.dispose();
    await this.up();
  }

  async stop(): Promise<void> {
    await this.mf.dispose();
  }

  admin(method: string, path: string, body?: unknown): Promise<{ status: number; json: any }> {
    return fetch(this.url + path, {
      method, headers: { Authorization: `Bearer ${ADMIN}`, ...(body ? { "Content-Type": "application/json" } : {}) },
      body: body ? JSON.stringify(body) : undefined,
    }).then(async (r) => ({ status: r.status, json: await r.json().catch(() => null) }));
  }

  async stats(): Promise<{ accounts: number; devices: number; queued: number; blobs: number; blobBytes: number; rooms: number; turnGrants: number }> {
    return (await this.admin("GET", "/admin/stats")).json;
  }

  async invite(admin = false, uses = 1): Promise<string> {
    return (await this.admin("POST", "/admin/invite", { admin, uses, days: 1 })).json.code;
  }

  async meter(): Promise<{ rowsRead: number; rowsWritten: number; requests: number; wsMessages: number }> {
    return (await this.admin("GET", "/admin/meter")).json;
  }

  async resetMeter(): Promise<void> {
    await this.admin("POST", "/admin/meter/reset");
  }

  async filesMeter(): Promise<{ rowsRead: number; rowsWritten: number; blobs: number; chunks: number }> {
    const { json } = await this.admin("GET", "/admin/files");
    return (json.shards as { rowsRead: number; rowsWritten: number; blobs: number; chunks: number }[]).reduce(
      (a, s) => ({ rowsRead: a.rowsRead + s.rowsRead, rowsWritten: a.rowsWritten + s.rowsWritten, blobs: a.blobs + s.blobs, chunks: a.chunks + s.chunks }),
      { rowsRead: 0, rowsWritten: 0, blobs: 0, chunks: 0 },
    );
  }
}

export function newKey(): { priv: KeyObject; spki: Uint8Array } {
  const { privateKey, publicKey } = generateKeyPairSync("ec", { namedCurve: "P-256" });
  return { priv: privateKey, spki: new Uint8Array(publicKey.export({ type: "spki", format: "der" })) };
}

export function sign(priv: KeyObject, text: string): Uint8Array {
  return new Uint8Array(edSign("sha256", Buffer.from(text), priv));
}

export const authText = (purpose: string, nonce: string, account: string, device: number): string => ["relay-auth-v1", purpose, nonce, account, String(device)].join("|");
export const b64 = (b: Uint8Array | Buffer): string => Buffer.from(b).toString("base64");
export const unb64 = (s: string): Buffer => Buffer.from(s, "base64");

export interface Reply {
  status: number;
  headers: Headers;
  bytes: Buffer;
  json: any;
}

/** Proof of work as a client does it: the first counter whose hash has enough leading zero bits. */
export function solve(nonce: string, handle: string, difficulty: number): string {
  for (let i = 0; ; i++) {
    const h = createHash("sha256").update(`relay-signup-v1|${nonce}|${handle}|${i}`).digest();
    let bits = 0;
    for (const b of h) {
      if (b === 0) bits += 8;
      else {
        bits += Math.clz32(b) - 24;
        break;
      }
    }
    if (bits >= difficulty) return String(i);
  }
}

export class Frame {
  t: string;
  msgs: any[];
  room: any;
  raw: any;
  constructor(t: string, msgs: any[], room: any, raw?: any) {
    this.t = t;
    this.msgs = msgs;
    this.room = room;
    this.raw = raw;
  }
}

/** A minimal client. */
export class Phone {
  auth = newKey();
  recovery = newKey();
  account = "";
  tok = "";
  device = 0;
  regID = 77;
  header = new Headers();
  ws?: WebSocket;
  private frames: any[] = [];
  /** Every frame with messages for many since it connected: [next] takes away what came before the frame it waits for. */
  private many: any[] = [];
  private waiting: (() => void)[] = [];
  closeCode: number | null = null;
  /** Confirms every message at once, as the app does. */
  eager = false;
  /** The app on this phone knows circles. */
  can = false;
  /** How far it is in each circle, and the version of the circle it knows. */
  places: Record<string, number> = {};
  versions: Record<string, number> = {};
  private seq = 0;

  w: Server;
  constructor(w: Server) {
    this.w = w;
  }

  deviceBody(): Record<string, unknown> {
    return {
      name: "Phone", authKey: b64(this.auth.spki), registrationId: this.regID,
      signedPreKey: { id: 1, key: "spk", sig: "sig" }, kyberPreKey: { id: 1, key: "last", sig: "sig" },
      preKeys: [{ id: 1, key: "one" }, { id: 2, key: "two" }], kyberPreKeys: [{ id: 2, key: "k-one", sig: "sig" }],
    };
  }

  static calls = 0; // HTTP requests sent by all phones, for the meter test

  async raw(method: string, path: string, body?: Uint8Array | string, headers: Record<string, string> = {}): Promise<Reply> {
    Phone.calls++;
    const h: Record<string, string> = { ...headers };
    if (this.tok) h.Authorization = `Bearer ${this.tok}`;
    const res = await fetch(this.w.url + path, { method, headers: h, body: body as BodyInit | undefined });
    const bytes = Buffer.from(await res.arrayBuffer());
    let json: any = undefined;
    try {
      json = JSON.parse(bytes.toString("utf8"));
    } catch {
      // not JSON
    }
    this.header = res.headers;
    return { status: res.status, headers: res.headers, bytes, json };
  }

  /** Sends JSON (or raw bytes). */
  do(method: string, path: string, body?: unknown, headers: Record<string, string> = {}): Promise<Reply> {
    if (body instanceof Uint8Array) return this.raw(method, path, body, headers);
    return this.raw(method, path, body === undefined || body === null ? undefined : JSON.stringify(body), body === undefined || body === null ? headers : { "Content-Type": "application/json", ...headers });
  }

  async fails(status: number, code: string, method: string, path: string, body?: unknown): Promise<Reply> {
    const r = await this.do(method, path, body);
    assert.equal(r.status, status, `${method} ${path}: ${r.status} ${r.bytes.toString()} (wanted ${status} ${code})`);
    assert.equal(r.json?.error, code, `${method} ${path}: ${r.bytes.toString()}`);
    return r;
  }

  async want(status: number, r: Reply | Promise<Reply> | number | Promise<number>): Promise<void> {
    const v = await r;
    const got = typeof v === "number" ? v : v.status;
    assert.equal(got, status, typeof v === "number" ? `answered ${got}, wanted ${status}` : v.bytes.toString());
  }

  async register(handle: string, invite = "", pow?: { nonce: string; solution: string }): Promise<number> {
    const r = await this.do("POST", "/v1/accounts", {
      handle, identityKey: b64(new Uint8Array(33).fill(5)), recoveryKey: b64(this.recovery.spki), invite, device: this.deviceBody(), ...(pow ? { pow } : {}),
    });
    if (r.status === 200) {
      this.account = r.json.accountId;
      this.device = r.json.deviceId;
      this.tok = r.json.token;
    }
    return r.status;
  }

  async nonce(): Promise<string> {
    const r = await this.do("POST", "/v1/auth/challenge");
    assert.equal(r.status, 200);
    return r.json.nonce;
  }

  /** Registers this phone as another device of an account. */
  async addTo(account: string, replace: boolean, key: { priv: KeyObject }): Promise<number> {
    const n = await this.nonce();
    const r = await this.do("POST", "/v1/auth/recover", {
      accountId: account, nonce: n, replace, signature: b64(sign(key.priv, authText("recover", n, account, 0))), device: this.deviceBody(),
    });
    if (r.status === 200) {
      this.account = r.json.accountId;
      this.device = r.json.deviceId;
      this.tok = r.json.token;
    }
    return r.status;
  }

  env(guid: string, to: Phone, body: string, extra: Record<string, unknown> = {}): Record<string, unknown> {
    return { guid, to: to.account, device: to.device, registrationId: to.regID, kind: "msg", body: b64(Buffer.from(body)), ...extra };
  }

  connect(): Promise<void> {
    const url = this.w.url.replace(/^http/, "ws") + "/v1/ws" + (this.can ? "?can=1" : "");
    // Node's WebSocket accepts request headers as an extension of the standard options.
    const ws = new (WebSocket as unknown as new (u: string, o: unknown) => WebSocket)(url, { headers: { Authorization: `Bearer ${this.tok}` } });
    this.ws = ws;
    this.frames = [];
    this.many = [];
    this.closeCode = null;
    ws.addEventListener("message", (e) => {
      if (this.ws !== ws) return;
      let f: any;
      try {
        f = JSON.parse(String(e.data));
      } catch {
        return; // "pong"
      }
      if (this.eager && f.t === "msgs") this.ack(f.msgs.filter((m: any) => m.id));
      if (f.t === "casts") this.many.push(f);
      if (this.eager && f.t === "casts") this.placed(f.c, f.to);
      this.frames.push(f);
      this.waiting.splice(0).forEach((f) => f());
    });
    ws.addEventListener("close", (e) => {
      if (this.ws !== ws) return;
      this.closeCode = e.code;
      this.waiting.splice(0).forEach((f) => f());
    });
    return new Promise((resolve, reject) => {
      ws.addEventListener("open", () => resolve());
      ws.addEventListener("error", () => reject(new Error("WebSocket did not open")));
    });
  }

  /** Sends one frame over the live connection as it is. */
  frame(o: unknown): void {
    this.ws!.send(JSON.stringify(o));
  }

  /** Takes every frame of this type that has arrived so far, without waiting. */
  take(kind: string): any[] {
    const got = this.frames.filter((f) => f.t === kind);
    this.frames = this.frames.filter((f) => f.t !== kind);
    return got;
  }

  /** The first frame of the wanted type; others are skipped. */
  async next(kind: string, ms = 8000): Promise<Frame> {
    const end = Date.now() + ms;
    for (;;) {
      const i = this.frames.findIndex((f) => f.t === kind);
      if (i >= 0) {
        const f = this.frames.splice(0, i + 1)[i];
        return new Frame(f.t, f.msgs ?? [], f.room, f);
      }
      if (this.closeCode !== null) throw new Error(`socket closed (${this.closeCode}) while waiting for ${kind}`);
      const left = end - Date.now();
      if (left <= 0) throw new Error(`timed out waiting for ${kind}`);
      await new Promise<void>((res) => {
        const t = setTimeout(res, left);
        this.waiting.push(() => {
          clearTimeout(t);
          res();
        });
      });
    }
  }

  /** Sends over the live connection and returns the answer to exactly this message. */
  async live(envelopes: unknown[], blobs: string[] = [], more: Record<string, unknown> = {}): Promise<any> {
    const n = ++this.seq;
    this.ws!.send(JSON.stringify({ t: "send", n, envelopes, blobs, ...more }));
    const end = Date.now() + 8000;
    for (;;) {
      const i = this.frames.findIndex((f) => f.n === n);
      if (i >= 0) return this.frames.splice(i, 1)[0];
      if (Date.now() > end || this.closeCode !== null) throw new Error("no answer");
      await new Promise((r) => setTimeout(r, 5));
    }
  }

  placed(circle: string, id: number, mark?: string): void {
    this.places[circle] = Math.max(id, this.places[circle] ?? 0);
    this.ws!.send(JSON.stringify({ t: "place", p: { [circle]: mark ? [id, mark] : [id] } }));
  }

  /** Opens a circle or changes it. */
  async circle(id: string, q: { add?: Phone[]; drop?: Phone[]; leads?: Phone[] }): Promise<Reply> {
    const r = await this.do("POST", `/v1/circles/${id}`, { add: (q.add ?? []).map((p) => p.account), drop: (q.drop ?? []).map((p) => p.account), ...(q.leads ? { leads: q.leads.map((p) => p.account) } : {}) });
    if (r.status === 200) this.versions[id] = r.json.version;
    return r;
  }

  /** One message for all in a circle, over the live connection when there is one. */
  async cast(circle: string, guid: string, text: string, o: { parts?: Record<string, string>; skip?: Phone[]; wake?: number; again?: boolean; envelopes?: unknown[]; blobs?: string[]; version?: number } = {}): Promise<any> {
    const q = {
      guid, envelopes: o.envelopes ?? [], blobs: o.blobs ?? [],
      cast: {
        c: circle, v: o.version ?? this.versions[circle] ?? 0, body: b64(Buffer.from(text)), skip: (o.skip ?? []).map((p) => p.account), wake: o.wake ?? 1, again: o.again ?? false,
        parts: Object.fromEntries(Object.entries(o.parts ?? {}).map(([k, v]) => [k, ["msg", b64(Buffer.from(v))]])),
      },
    };
    let a: any;
    if (this.ws?.readyState === 1 && JSON.stringify(q).length < 400_000) a = await this.live(q.envelopes, q.blobs, { guid, cast: q.cast });
    else {
      const r = await this.do("POST", "/v1/messages", q);
      a = r.status === 200 ? { t: "sent", ts: r.json.ts } : { t: "no", status: r.status, ...r.json };
    }
    if (a.error === "circle_changed") this.versions[circle] = a.detail.version;
    return a;
  }

  /** What came for all in a circle since it connected, as "text" or "text+part", without waiting. */
  casts(circle: string): string[] {
    return this.many.filter((f) => f.c === circle).flatMap((f) => f.list).map((m: any) => Buffer.from(m.body, "base64").toString() + (m.part ? `+${Buffer.from(m.part[1], "base64").toString()}` : ""));
  }

  /** What has arrived so far, as text, without waiting. */
  texts(): string[] {
    return this.frames.filter((f) => f.t === "msgs").flatMap((f) => f.msgs).map((m: any) => Buffer.from(m.body, "base64").toString());
  }

  ack(msgs: { id: number }[]): void {
    if (msgs.length === 0) return;
    this.ws!.send(JSON.stringify({ t: "ack", ids: msgs.map((m) => m.id) }));
  }

  async closed(ms = 8000): Promise<number> {
    const end = Date.now() + ms;
    while (this.closeCode === null) {
      if (Date.now() > end) throw new Error("socket did not close");
      await new Promise((r) => setTimeout(r, 20));
    }
    return this.closeCode;
  }

  close(): void {
    try {
      this.ws?.close();
    } catch {
      // ignore
    }
  }
}

export async function joined(w: Server, handle: string, invite = ""): Promise<Phone> {
  const p = new Phone(w);
  await p.want(200, p.register(handle, invite));
  return p;
}

export const randomData = (n: number): Buffer => randomBytes(n);
export const spkiOf = (k: KeyObject): Uint8Array => new Uint8Array(createPublicKey(k).export({ type: "spki", format: "der" }));
