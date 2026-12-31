// Home: the one Durable Object that holds accounts, devices, keys, invites, handles, message
// queues, pairing boxes and game rooms.
import { DurableObject } from "cloudflare:workers";
import { Obj, drain, readBytes, readJson } from "./body.ts";
import { loadConfig, shardOf, type Config, type Env } from "./config.ts";
import { bad, conflict, errAuth, errFull, errInvite, errLimited, errNoToken, errNotFound, errTooLarge, errTooMany, errTaken, Fail, failBody } from "./errors.ts";
import { invitationPage } from "./page.ts";
import { beginOf, dateOf, dayOf, numbersKey } from "./numbers.ts";
import { numbersPage } from "./numberspage.ts";
import { issueNonce, powOk, readNonce, SIGNUP_NONCE_LIFE_MS } from "./pow.ts";
import { Rooms, type RoomHost } from "./rooms.ts";
import {
  DAY_MS, Store, TOKEN_LIFETIME_MS,
  type Delivery, type Envelope, type NewDevice, type Passed, type Prekey,
  phone,
} from "./store.ts";
import { TurnSource, expressGrants, relayOpen, reserveGrants, turnFault, turnGrants } from "./turn.ts";
import { fault } from "./log.ts";
import { anyBad, checkAdmin, checkBackupKey, checkExpress, checkMetered, checkTurn } from "./checks.ts";
import { exportKept, importKept, type Plain } from "./backup.ts";
import { lock } from "./lock.ts";
import { migrations } from "./schema.ts";
import { Waker, readKey } from "./wake.ts";
import { addressKey, b64, equalBytes, hmac, hmacKey, randomId, secretEquals, sha256, unb64url, utf8, verifyP256, importP256 } from "./util.ts";

const MAX_BODY = 256 << 10; // one encrypted envelope
const MAX_ENVELOPES = 500;
const PAGE_SIZE = 50; // deliveries in flight before an acknowledgement is needed
const FRAME_BYTES = 1_000_000; // a page is also cut at about this many bytes
const PAIR_MAX = 64 << 10;
/** An app that says "?can=1" when it connects takes news of groups of more than fifty people. */
const LARGE_GROUPS = 1;
const SOCKET_MAX = 512 << 10; // a message sent over the live connection; larger ones come as a request
const SMALL_MAX = 64 << 10; // everything else a phone says there
const SEEN_MOST = 1000; // so many contacts can be told when somebody was last here
const BUSY_MOST = 7200; // so many seconds a phone can say at once that its person is in another call
const BLOBS_AT_ONCE = 100;
const HOUSEKEEP_MS = 6 * 3600000;
const HANDLE_RE = /^[a-z][a-z0-9_]{2,23}$/;

/** How many phone numbers one account may look for in a day. */
const PHONE_SEARCHES = 50;

/** What a request handler sees. */
interface Req {
  req: Request;
  url: URL;
  params: Record<string, string>;
  account: string;
  device: number;
  who: string; // the address (IPv6: its /64), or the account once signed in
  ip: string;
}

interface Route {
  method: string;
  pattern: string;
  re: RegExp;
  names: string[];
  perMinute: number;
  auth: boolean;
  run: (r: Req) => Promise<Response> | Response;
}

interface Att {
  account: string;
  device: number;
  after: number;
  flight: number;
  idle: boolean;
  /** Since when something on its way has not been confirmed (while flight > 0). */
  asked?: number;
  /** The day (India's) on which this line was last counted as in touch. */
  day?: number;
  /** The table this phone has open right now ("" none): its person is "here" at that table. */
  room?: string;
  /** The app is on the screen of this phone. */
  open?: boolean;
}

/** A message on its way to a connected phone, until that phone confirms it. */
interface Handing {
  ws: WebSocket;
  done: (ok: boolean) => void;
}

export interface GateInput {
  method: string;
  id: string;
  authorization: string;
  ip: string;
}

export type GateResult =
  | { ok: true; size: number; created: number; owner: string; complete: boolean }
  | { ok: false; status: number; body: string; retryAfter: boolean };

const SECURITY_HEADERS: Record<string, string> = {
  "X-Content-Type-Options": "nosniff",
  "Referrer-Policy": "no-referrer",
  "Cache-Control": "no-store",
  "Strict-Transport-Security": "max-age=31536000",
};

/** The next upkeep: every six hours, and right when a new day begins in India, so that the lines that stay open count on it. */
export const nextUpkeep = (now: number): number => Math.min(now + HOUSEKEEP_MS, beginOf(dayOf(now) + 1) + 1000);

function json(status: number, v: unknown, extra?: Record<string, string>): Response {
  return new Response(JSON.stringify(v), { status, headers: { ...SECURITY_HEADERS, "Content-Type": "application/json", ...extra } });
}

/** A token bucket per key, held in memory only: lost when the object is evicted, which is fine for per-minute limits. */
class Limiter {
  private m = new Map<string, { tokens: number; last: number }>();
  constructor(private readonly off: boolean) {}

  allow(key: string, perMinute: number): boolean {
    if (this.off) return true;
    const now = Date.now();
    if (this.m.size > 4096) for (const [k, b] of this.m) if (now - b.last > 120000) this.m.delete(k);
    let b = this.m.get(key);
    if (!b) {
      b = { tokens: perMinute, last: now };
      this.m.set(key, b);
    }
    b.tokens = Math.min(perMinute, b.tokens + ((now - b.last) / 60000) * perMinute);
    b.last = now;
    if (b.tokens < 1) return false;
    b.tokens--;
    return true;
  }

  clear(): void {
    this.m.clear();
  }
}

function compile(method: string, pattern: string, perMinute: number, auth: boolean, run: Route["run"]): Route {
  const names: string[] = [];
  const path = pattern.split(" ")[1]!;
  const re = path === "/" ? /^\/$/ : new RegExp("^" + path.replace(/\{(\w+)\}/g, (_, n: string) => (names.push(n), "([^/]+)")) + "$");
  return { method, pattern, re, names, perMinute, auth, run };
}

export class Home extends DurableObject<Env> implements RoomHost {
  readonly cfg: Config;
  readonly store: Store;
  private readonly limiter: Limiter;
  private rooms: Rooms;
  private readonly turnSource: TurnSource;
  readonly waker: Waker;
  private readonly routes: Route[];
  private readonly waiters = new Map<string, Set<() => void>>();
  private readonly closed = new WeakSet<WebSocket>();
  private readonly told = new WeakMap<WebSocket, number[]>(); // when each phone last sent a fleeting signal
  private readonly underway = new Map<string, Promise<void>>(); // messages that wait for a phone's confirmation right now
  private readonly handing = new Map<string, Handing>(); // by "account|device|message id"
  private missDone = 0; // only tests: so many reports of a finished file get lost
  private readonly silent = new WeakSet<WebSocket>(); // did not confirm in time: nothing goes straight there until it speaks again
  private macKey: CryptoKey | null = null;
  private alarmAt: number | null = null;
  private housekeepAt = 0;
  private requests = 0;
  private wsMessages = 0;

  constructor(ctx: DurableObjectState, env: Env) {
    super(ctx, env);
    this.cfg = loadConfig(env);
    this.store = new Store(ctx.storage, ctx.storage.sql);
    if (this.cfg.testHooks) this.store.clockShift = Number(new TextDecoder().decode(this.store.setting("test_clock") ?? utf8("0")));
    this.limiter = new Limiter(this.cfg.noLimits);
    this.rooms = new Rooms(this);
    this.turnSource = new TurnSource(env, this.cfg, this.store, (p) => ctx.waitUntil(p));
    this.waker = new Waker(readKey(env.FCM_KEY), this.store, (p) => ctx.waitUntil(p));
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
    this.routes = this.buildRoutes();
    ctx.blockConcurrencyWhile(async () => {
      this.alarmAt = await ctx.storage.getAlarm();
      const hk = this.store.setting("housekeep");
      this.housekeepAt = hk ? Number(new TextDecoder().decode(hk)) : 0;
      if (this.housekeepAt === 0) {
        this.housekeepAt = nextUpkeep(Date.now());
        this.store.setSetting("housekeep", utf8(String(this.housekeepAt)));
      }
      if (this.alarmAt === null) this.wantAlarm(this.housekeepAt);
    });
  }

  // ---- RoomHost

  online(account: string): boolean {
    return this.sockets(`a:${account}`).length > 0;
  }

  pushRoom(account: string, room: unknown, not = 0): void {
    for (const ws of this.sockets(`a:${account}`)) if (not === 0 || (ws.deserializeAttachment() as Att | null)?.device !== not) this.send(ws, { t: "room", room });
  }

  wakeFor(account: string, room: string): void {
    if (!this.waker.on) return;
    // A phone that is connected but shows something else is woken, too: its line may look open and be dead. A live one only looks once.
    if (this.sockets(`a:${account}`).some((ws) => (ws.deserializeAttachment() as Att | null)?.room === room && !this.quiet(ws))) return;
    for (const d of this.store.devices(account)) this.waker.want(account, d.id, 1);
  }

  here(account: string, room: string): boolean {
    return this.sockets(`a:${account}`).some((ws) => (ws.deserializeAttachment() as Att | null)?.room === room);
  }

  pushLive(account: string, room: string, frame: unknown): void {
    for (const ws of this.sockets(`a:${account}`)) if ((ws.deserializeAttachment() as Att | null)?.room === room) this.send(ws, frame);
  }

  wantAlarm(at: number): void {
    const t = Math.max(at, Date.now() + 1);
    if (this.alarmAt === null || this.alarmAt < Date.now() - 1000 || t < this.alarmAt) {
      this.alarmAt = t;
      this.store.meter.rowsWritten++; // setting an alarm is billed as one row written
      void this.ctx.storage.setAlarm(t);
    }
  }

  // ---- alarm: computer moves, timeouts and upkeep

  override async alarm(): Promise<void> {
    this.requests++;
    this.alarmAt = null;
    this.newDay();
    try {
      this.rooms.runDue(Date.now());
    } catch (e) {
      fault("rooms", e);
    }
    if (Date.now() >= this.housekeepAt) {
      try {
        this.store.upkeep(this.cfg.blobLifeMs, this.cfg.pairLifeMs);
        this.rooms.expire();
        this.rooms.wordsDay(Date.now());
      } catch (e) {
        fault("upkeep", e);
      }
      this.housekeepAt = nextUpkeep(Date.now());
      this.store.setSetting("housekeep", utf8(String(this.housekeepAt)));
    }
    const due = this.rooms.nextDue();
    this.wantAlarm(due > 0 && due < this.housekeepAt ? due : this.housekeepAt);
  }

  // ---- who was in touch today (the owner's numbers)

  /**
   * Called before anything a phone does: on the first call of a new day the ended one is counted, and every phone whose line is
   * open counts on the new day too. Counting never stands in the way of a message.
   */
  private newDay(): void {
    try {
      if (!this.store.turnDay()) return;
    } catch (e) {
      return fault("new day", e); // tried again at the next call; until then the phones are counted on the old day
    }
    for (const ws of this.ctx.getWebSockets()) if (!this.closed.has(ws) && ws.readyState <= 1 && !this.quiet(ws)) this.hereOver(ws);
    this.turnSource.prepare();
  }

  private inTouch(account: string, device: number): void {
    try {
      this.store.here(account, device);
    } catch (e) {
      fault("in touch", e);
    }
  }

  /** The phone at the other end of this line is there; written once a day. */
  private hereOver(ws: WebSocket): void {
    const att = ws.deserializeAttachment() as Att | null;
    const day = this.store.countedDay();
    if (!att || att.day === day) return;
    ws.serializeAttachment({ ...att, day });
    this.inTouch(att.account, att.device);
  }

  /** The sums, for the key in the owner's link only. The operator's token does not open this door, and the key opens no other. */
  private async numbers(r: Req): Promise<Response> {
    const token = this.env.ADMIN_TOKEN;
    // From a token that can be guessed the key could be guessed too, and the other way round: then there is no such door.
    if (!token || checkAdmin(token).state !== "ok") throw errNotFound();
    const given = /^Bearer (.+)$/.exec(r.req.headers.get("Authorization") ?? "")?.[1] ?? "";
    if (!(await secretEquals(given, await numbersKey(token)))) {
      if (!this.limiter.allow(`numbers|${r.who}`, 10)) throw errLimited();
      throw errNoToken();
    }
    const n = this.store.numbers();
    return json(200, { at: this.store.countedNow(), today: dateOf(n.today), now: n.now, left: n.left, days: n.days, words: this.rooms.wordSums(Date.now()) });
  }

  private numbersPage(): Response {
    const { html, csp } = numbersPage(this.cfg.name, this.cfg.download);
    return new Response(html, { headers: { ...SECURITY_HEADERS, "Content-Type": "text/html; charset=utf-8", "Content-Security-Policy": csp, "X-Robots-Tag": "noindex, nofollow" } });
  }

  // ---- RPC for the Worker (files)

  /** Checks a file request: token, rate limit, ownership. Returns what the Files object needs. */
  async gateBlob(a: GateInput): Promise<GateResult> {
    this.requests++;
    const route = a.method === "HEAD" ? "HEAD /v1/blobs/{id}" : a.method === "PATCH" ? "PATCH /v1/blobs/{id}" : a.method === "GET" ? "GET /v1/blobs/{id}" : "DELETE /v1/blobs/{id}";
    const per = a.method === "HEAD" ? 600 : a.method === "DELETE" ? 240 : 1200;
    this.newDay();
    try {
      const who = addressKey(a.ip);
      const t = await this.authenticate(a.authorization, who);
      if (!this.limiter.allow(`${route}|${t.account}`, per)) throw errLimited();
      const b = this.store.blob(a.id);
      if (!b || (a.method !== "GET" && b.owner !== t.account)) throw errNotFound();
      if (a.method === "DELETE") {
        this.store.deleteBlob(b.id, b.size);
      }
      return { ok: true, size: b.size, created: b.created, owner: b.owner, complete: b.complete };
    } catch (e) {
      const f = this.toFail(e, route);
      return { ok: false, status: f.status, body: failBody(f), retryAfter: f.status === 429 };
    }
  }

  /** The Worker reports that an upload finished, so unfinished ones can be told apart and expired. */
  blobDone(id: string): void {
    this.requests++;
    if (this.missDone > 0 && this.missDone--) throw new Error("not reached"); // only tests
    this.store.markBlobComplete(id);
  }

  // ---- HTTP

  override async fetch(req: Request): Promise<Response> {
    this.requests++;
    const url = new URL(req.url);
    const ip = req.headers.get("x-relay-ip") ?? "";
    let route = `${req.method} ${url.pathname}`;
    try {
      if (url.pathname.startsWith("/admin/")) {
        if (req.headers.get("x-relay-admin") !== "1") throw errNotFound();
        return await this.admin(req, url);
      }
      this.newDay();
      let found: Route | undefined;
      let params: Record<string, string> = {};
      let pathMatched = false;
      for (const r of this.routes) {
        const m = r.re.exec(url.pathname);
        if (!m) continue;
        pathMatched = true;
        if (r.method !== req.method) continue;
        found = r;
        params = {};
        try {
          r.names.forEach((n, i) => (params[n] = decodeURIComponent(m[i + 1]!)));
        } catch {
          throw errNotFound(); // a damaged address
        }
        break;
      }
      if (!found) {
        // A person with a damaged invitation gets words, not code.
        if (req.method === "GET" && !url.pathname.startsWith("/v1/") && (req.headers.get("Accept") ?? "").includes("text/html")) return this.page(404);
        return pathMatched ? json(405, { error: "method_not_allowed" }) : json(404, { error: "not_found" });
      }
      route = found.pattern;
      const r: Req = { req, url, params, account: "", device: 0, who: addressKey(ip), ip };
      if (found.auth) {
        const t = await this.authenticate(req.headers.get("Authorization") ?? "", r.who);
        r.account = t.account;
        r.device = t.device;
        r.who = t.account;
      }
      if (found.perMinute > 0 && !this.limiter.allow(`${found.pattern}|${r.who}`, found.perMinute)) throw errLimited();
      // What writes counts toward the account's daily share, like a message: nobody can use up the day of everybody. Messages count
      // themselves; what gives something back (deleting, leaving) is always possible.
      if (found.auth && !this.cfg.noLimits && (req.method === "POST" || req.method === "PUT" || req.method === "PATCH" || found.pattern === "GET /v1/keys/{account}") && !found.pattern.includes("/messages") && params.op !== "leave") {
        this.store.spend(r.account, this.cfg.senderPerDay);
      }
      return await found.run(r);
    } catch (e) {
      await drain(req.body);
      const f = this.toFail(e, route);
      return json(f.status, JSON.parse(failBody(f)), f.status === 429 ? { "Retry-After": "30" } : undefined);
    }
  }

  /** Errors the client may see keep their code; everything else becomes "internal". */
  private toFail(e: unknown, route: string): Fail {
    if (e instanceof Fail) return e;
    // Only the route pattern is logged: never ids, addresses or bodies.
    fault("request failed", e, route);
    return new Fail(500, "internal");
  }

  private async authenticate(header: string, who: string): Promise<{ account: string; device: number }> {
    const bearer = header.startsWith("Bearer ") ? header.slice(7) : null;
    if (bearer === null) throw errNoToken();
    const ok = await this.checkToken(bearer);
    if (!ok) {
      if (!this.limiter.allow(`badtoken|${who}`, 120)) throw errLimited();
      throw errNoToken();
    }
    return ok;
  }

  /** A token is "<account>.<device>.<secret>": the device row is found by key, and only the secret's hash is stored. */
  private async checkToken(token: string): Promise<{ account: string; device: number } | null> {
    const parts = token.split(".");
    if (parts.length !== 3) return null;
    const device = Number(parts[1]);
    if (!Number.isSafeInteger(device) || device < 1 || parts[0]!.length > 40) return null;
    const row = this.store.tokenRow(parts[0]!, device);
    if (!row || row.expires <= Date.now()) return null;
    if (!equalBytes(row.hash, await sha256(parts[2]!))) return null;
    if (row.hereDay !== this.store.countedDay()) this.inTouch(parts[0]!, device);
    return { account: parts[0]!, device };
  }

  private async newSecret(): Promise<{ secret: string; hash: Uint8Array; expires: number }> {
    const secret = randomId(32);
    return { secret, hash: await sha256(secret), expires: Date.now() + TOKEN_LIFETIME_MS };
  }

  private async key(): Promise<CryptoKey> {
    if (this.macKey) return this.macKey;
    let raw = this.store.setting("mac_key");
    if (!raw) {
      raw = crypto.getRandomValues(new Uint8Array(32));
      this.store.setSetting("mac_key", raw);
    }
    this.macKey = await hmacKey(raw);
    return this.macKey;
  }

  private buildRoutes(): Route[] {
    const open = (m: string, p: string, n: number, run: Route["run"]) => compile(m, `${m} ${p}`, n, false, run);
    const auth = (m: string, p: string, n: number, run: Route["run"]) => compile(m, `${m} ${p}`, n, true, run);
    return [
      open("GET", "/", 60, () => this.page()),
      open("GET", "/numbers", 60, () => this.numbersPage()),
      open("GET", "/v1/numbers", 30, (r) => this.numbers(r)),
      open("GET", "/v1/server", 60, () => this.info()),
      open("POST", "/v1/accounts", 10, (r) => this.register(r)),
      open("GET", "/v1/accounts/challenge", 60, (r) => this.signupChallenge(r)),
      // Whether an account still exists: a phone that was signed out asks before it opens a new account with its chats. Ids are random.
      open("GET", "/v1/accounts/{id}/known", 60, (r) => json(200, { known: this.store.accountExists(r.params.id!) })),
      open("POST", "/v1/auth/challenge", 60, () => this.challenge()),
      open("POST", "/v1/auth/token", 60, (r) => this.token(r)),
      open("POST", "/v1/auth/recover", 10, (r) => this.recover(r)),

      auth("POST", "/v1/pair", 10, () => this.createPair()),
      auth("POST", "/v1/pair/{id}/keep", 30, (r) => this.keepPair(r)),
      auth("POST", "/v1/halves", 10, (r) => this.putHalf(r)),
      auth("GET", "/v1/halves/{id}", 30, (r) => { const left = this.store.halfLeft(r.params.id!, r.account); if (left === null) throw errNotFound(); return json(200, { left }); }),
      auth("DELETE", "/v1/halves", 10, (r) => { this.store.dropHalves(r.account, "", new URL(r.req.url).searchParams.get("but") ?? ""); return json(200, {}); }),
      open("POST", "/v1/halves/{id}/open", 10, (r) => this.openHalf(r)),
      open("PUT", "/v1/pair/{id}/{slot}", 20, (r) => this.putPair(r)),
      open("GET", "/v1/pair/{id}/{slot}", 60, (r) => this.getPair(r)),

      auth("GET", "/v1/accounts/me", 60, (r) => this.me(r)),
      auth("PATCH", "/v1/accounts/me", 20, (r) => this.updateMe(r)),
      auth("DELETE", "/v1/accounts/me", 5, (r) => this.deleteMe(r)),
      auth("GET", "/v1/devices", 60, (r) => this.devices(r)),
      auth("DELETE", "/v1/devices/{id}", 20, (r) => this.removeDevice(r)),
      auth("GET", "/v1/handles/{handle}", 20, (r) => this.lookup(r)),
      auth("GET", "/v1/phone", 30, (r) => json(200, { set: this.store.hasPhone(r.account) })),
      auth("PUT", "/v1/phone", 5, (r) => this.putPhone(r)),
      auth("POST", "/v1/phone/find", 10, (r) => this.findPhone(r)),
      auth("POST", "/v1/invites", 10, (r) => this.invite(r)),

      auth("GET", "/v1/keys", 60, (r) => this.keyCounts(r)),
      auth("PUT", "/v1/keys", 30, (r) => this.putKeys(r)),
      auth("GET", "/v1/keys/{account}", 120, (r) => this.bundles(r)),
      // Before a group grows past fifty people: who has a phone with an app that takes no news of so large a group.
      auth("POST", "/v1/older", 30, async (r) => {
        const all = (await readJson(r.req, 16 << 10)).arr("accounts");
        if (all.length > 200 || !all.every((x) => typeof x === "string" && x.length > 0 && x.length <= 40)) throw bad("accounts");
        return json(200, { older: this.store.older([...new Set(all as string[])], LARGE_GROUPS) });
      }),

      auth("POST", "/v1/messages", 1200, (r) => this.sendMessages(r)),
      auth("GET", "/v1/ws", 60, (r) => this.socket(r)),
      auth("GET", "/v1/turn", 60, (r) => this.turn(r)),
      auth("PUT", "/v1/wake", 20, (r) => this.putWake(r)),
      auth("DELETE", "/v1/wake", 20, (r) => { this.store.dropWake(r.account, r.device); return json(200, {}); }),

      auth("POST", "/v1/blobs", 240, (r) => this.createBlob(r)),

      auth("GET", "/v1/duels", 60, (r) => json(200, { duels: this.store.duels(r.account) })),
      auth("GET", "/v1/rooms", 60, (r) => this.listRooms(r)),
      auth("POST", "/v1/rooms", 20, (r) => this.createRoom(r)),
      auth("GET", "/v1/rooms/{id}", 120, (r) => this.getRoom(r)),
      auth("POST", "/v1/rooms/{id}/{op}", 600, (r) => this.roomOp(r)),
    ];
  }

  // ---- open pages

  private page(status = 200): Response {
    const { html, csp } = invitationPage(this.cfg.name, this.cfg.scheme, this.cfg.download);
    return new Response(html, { status, headers: { ...SECURITY_HEADERS, "Content-Type": "text/html; charset=utf-8", "Content-Security-Policy": csp } });
  }

  private openSignupNow(): boolean {
    return this.cfg.openSignup && this.store.countAccounts() < this.cfg.accountCeiling;
  }

  private info(): Response {
    return json(200, {
      name: this.cfg.name, version: this.cfg.version, protocol: this.cfg.protocol, openSignup: this.openSignupNow(),
      maxBlob: this.cfg.maxBlob, blobDays: Math.floor(this.cfg.blobLifeMs / 86400000), turn: relayOpen(this.env, this.cfg, this.store),
      powDifficulty: this.cfg.powDifficulty,
    });
  }

  // ---- accounts

  private decodePrekey(o: Obj): Prekey {
    const k: Prekey = { id: o.int("id"), key: o.str("key") };
    const sig = o.str("sig");
    if (sig) k.sig = sig;
    return k;
  }

  private decodeDevice(o: Obj): NewDevice {
    return {
      name: o.str("name"), authKey: o.bytes("authKey"), registrationId: o.int("registrationId"),
      signedPreKey: this.decodePrekey(o.obj("signedPreKey")), kyberPreKey: this.decodePrekey(o.obj("kyberPreKey")),
      preKeys: o.arr("preKeys").map((x) => this.decodePrekey(Obj.from(x))),
      kyberPreKeys: o.arr("kyberPreKeys").map((x) => this.decodePrekey(Obj.from(x))),
    };
  }

  private checkSigned(...keys: (Prekey | null)[]): void {
    for (const k of keys) {
      if (k && (k.id < 1 || k.key === "" || !k.sig || k.key.length > 3000 || k.sig.length > 200)) throw bad("signed_keys");
    }
  }

  private checkPrekeys(ec: Prekey[], kem: Prekey[]): void {
    if (ec.length > 200 || kem.length > 200) throw bad("too_many_keys");
    for (const k of ec) if (k.id < 1 || k.key === "" || k.key.length > 100) throw bad("pre_keys");
    for (const k of kem) this.checkSigned(k);
  }

  private async checkDevice(d: NewDevice): Promise<void> {
    const n = utf8(d.name).length;
    if (n === 0 || n > 60) throw bad("device_name");
    if (!(await importP256(d.authKey))) throw bad("auth_key");
    if (d.registrationId < 1 || d.registrationId > 0x3fff) throw bad("registration_id");
    this.checkSigned(d.signedPreKey, d.kyberPreKey);
    this.checkPrekeys(d.preKeys, d.kyberPreKeys);
  }

  private session(account: string, device: number, secret: string, expires: number): Response {
    const a = this.store.account(account);
    if (!a) throw errNotFound();
    return json(200, { accountId: account, deviceId: device, handle: a.a.handle, token: `${account}.${device}.${secret}`, expiresAt: expires, serverTime: Date.now() });
  }

  private async register(r: Req): Promise<Response> {
    const q = await readJson(r.req, 1 << 20);
    const handle = q.str("handle");
    const identity = q.bytes("identityKey");
    const recovery = q.bytes("recoveryKey");
    const invite = q.str("invite");
    const device = this.decodeDevice(q.obj("device"));
    const pow = q.obj("pow");
    if (!HANDLE_RE.test(handle)) throw bad("handle_invalid");
    if (identity.length !== 33) throw bad("identity_key");
    if (!(await importP256(recovery))) throw bad("recovery_key");
    await this.checkDevice(device);
    // The same sign-up again: the answer to the first one was lost. The phone then signs in to the account that is there; that
    // takes its own key, so this gives nothing away.
    const own = this.store.sameSignup(handle, identity, recovery, device.authKey);
    if (own) throw new Fail(409, "already_yours", own);

    const needInvite = !this.cfg.openSignup;
    const inv = this.store.peekInvite(invite);
    if ((needInvite || invite) && !inv) throw errInvite();
    const ownerInvite = inv?.admin === true; // the operator's own invitation: no proof of work, no limits
    let powNonce = "";
    const addr = addressKey(r.ip);
    if (!ownerInvite) {
      const difficulty = this.cfg.powDifficulty;
      if (difficulty > 0) {
        powNonce = pow.str("nonce");
        const n = powNonce ? await readNonce(await this.key(), powNonce, "signup", addr) : null;
        if (!n || n.difficulty < difficulty) throw new Fail(403, "pow_required");
        if (!(await powOk(powNonce, handle, pow.str("solution"), n.difficulty)) || this.store.nonceUsed(`s:${powNonce}`)) throw new Fail(403, "pow_invalid");
      }
      if (this.store.countAccounts() >= this.cfg.accountCeiling) throw new Fail(403, "signup_full");
      if (!this.cfg.noLimits && this.store.signupsToday(addr) >= this.cfg.signupPerAddressPerDay) throw new Fail(429, "signup_today");
    }
    const t = await this.newSecret();
    const id = this.store.createAccount({
      id: randomId(16), handle, identity, recovery, device, invite, needInvite, tokenHash: t.hash, tokenExpires: t.expires,
      extra: () => {
        if (powNonce) this.store.useNonce(`s:${powNonce}`, Date.now() + SIGNUP_NONCE_LIFE_MS + 60000);
        if (!ownerInvite) this.store.countSignup(addr);
      },
    });
    return this.session(id, 1, t.secret, t.expires);
  }

  private async signupChallenge(r: Req): Promise<Response> {
    const d = this.cfg.powDifficulty;
    const n = await issueNonce(await this.key(), "signup", addressKey(r.ip), d);
    return json(200, { nonce: n.nonce, difficulty: d, expires: n.expires });
  }

  private async challenge(): Promise<Response> {
    return json(200, { nonce: (await issueNonce(await this.key(), "login", "", 0)).nonce });
  }

  /** Checks a login nonce without using it up. */
  private async freshLoginNonce(nonce: string): Promise<number | null> {
    const n = await readNonce(await this.key(), nonce, "login", "");
    if (!n || this.store.nonceUsed(`l:${nonce}`)) return null;
    return n.expires;
  }

  private authText(purpose: string, nonce: string, account: string, device: number): string {
    return ["relay-auth-v1", purpose, nonce, account, String(device)].join("|");
  }

  private async token(r: Req): Promise<Response> {
    const q = await readJson(r.req, 8 << 10);
    const account = q.str("accountId");
    const device = q.int("deviceId");
    const nonce = q.str("nonce");
    const sig = q.bytes("signature");
    const exp = await this.freshLoginNonce(nonce);
    if (exp === null) throw errAuth();
    const key = this.store.authKey(account, device);
    // Told apart on purpose: this device was removed and the app must say so.
    // Account ids are random 128-bit values, so this reveals nothing guessable.
    if (!key) throw new Fail(403, "device_removed");
    if (!(await verifyP256(key, this.authText("token", nonce, account, device), sig))) throw errAuth();
    const t = await this.newSecret();
    this.store.tx(() => {
      if (!this.store.useNonce(`l:${nonce}`, exp + 60000)) throw errAuth();
      this.store.setToken(account, device, t.hash, t.expires);
    });
    return this.session(account, device, t.secret, t.expires);
  }

  /** Adds a device with the recovery key, held in a backup or handed over by a linked phone. */
  private async recover(r: Req): Promise<Response> {
    const q = await readJson(r.req, 1 << 20);
    const account = q.str("accountId");
    const nonce = q.str("nonce");
    const sig = q.bytes("signature");
    const replace = q.bool("replace");
    const device = this.decodeDevice(q.obj("device"));
    await this.checkDevice(device);
    const exp = await this.freshLoginNonce(nonce);
    if (exp === null) throw errAuth();
    const a = this.store.account(account);
    if (!a) throw errAuth();
    if (!(await verifyP256(a.recovery, this.authText("recover", nonce, account, 0), sig))) throw errAuth();
    const t = await this.newSecret();
    const id = this.store.tx(() => {
      if (!this.store.useNonce(`l:${nonce}`, exp + 60000)) throw errAuth();
      return this.store.addDevice(account, device, replace, t.hash, t.expires);
    });
    if (replace) {
      this.drop(account, 0);
      this.dropFiles(this.store.phonesGone(account));
    }
    return this.session(account, id, t.secret, t.expires);
  }

  private me(r: Req): Response {
    const a = this.store.account(r.account);
    if (!a) throw errNotFound();
    return json(200, a.a);
  }

  private async updateMe(r: Req): Promise<Response> {
    const q = await readJson(r.req, 4 << 10);
    const handle = q.str("handle");
    if (!HANDLE_RE.test(handle)) throw bad("handle_invalid");
    this.store.updateAccount(r.account, handle, q.bool("discoverable"));
    return this.me(r);
  }

  private deleteMe(r: Req): Response {
    this.removeAccount(r.account);
    return json(200, {});
  }

  private removeAccount(account: string): void {
    this.rooms.leaveAll(account);
    this.dropFiles([...this.store.deleteAccount(account), ...this.store.phonesGone(account)]);
    this.drop(account, 0);
  }

  private dropFiles(ids: string[]): void {
    const byShard = new Map<number, string[]>();
    for (const id of ids) {
      const s = shardOf(id, this.cfg.fileShards);
      byShard.set(s, [...(byShard.get(s) ?? []), id]);
    }
    for (const [s, list] of byShard) {
      const stub = this.env.FILES.get(this.env.FILES.idFromName(`f${s}`), { locationHint: "apac" });
      this.ctx.waitUntil(stub.removeBlobs(list).catch((e: unknown) => fault("remove blobs", e)));
    }
  }

  private devices(r: Req): Response {
    return json(200, { devices: this.store.devices(r.account), current: r.device });
  }

  private removeDevice(r: Req): Response {
    const id = Number(r.params.id);
    if (!/^-?\d+$/.test(r.params.id!) || !Number.isSafeInteger(id)) throw bad("device_id");
    this.store.removeDevice(r.account, id);
    this.dropFiles(this.store.phonesGone(r.account));
    this.drop(r.account, id);
    return json(200, {});
  }

  private lookup(r: Req): Response {
    const a = this.store.accountByHandle(r.params.handle!);
    if (!a) throw errNotFound();
    return json(200, { accountId: a.accountId, handle: a.handle, identityKey: a.identityKey });
  }

  /** The number in the form +914412345678, hashed with a key only this service has: a stolen store tells no numbers. */
  private async phoneHash(number: string): Promise<Uint8Array> {
    if (!/^\+[1-9]\d{6,14}$/.test(number)) throw bad("number");
    return hmac(await this.key(), `phone|${number}`);
  }

  /** {number}: who types it finds this account; "": no longer. */
  private async putPhone(r: Req): Promise<Response> {
    const number = (await readJson(r.req, 1 << 10)).str("number");
    this.store.setPhone(r.account, number === "" ? null : await this.phoneHash(number));
    return json(200, { set: number !== "" });
  }

  /** {number} in the body, never in an address: addresses are written into logs. */
  private async findPhone(r: Req): Promise<Response> {
    const n = await this.phoneHash((await readJson(r.req, 1 << 10)).str("number"));
    if (!this.store.maySeek(r.account, Math.floor(Date.now() / DAY_MS), PHONE_SEARCHES)) throw new Fail(429, "rate_limited");
    return json(200, { people: this.store.accountsByPhone(n, r.account).map((a) => ({ accountId: a.accountId, handle: a.handle, identityKey: a.identityKey })) });
  }

  private invite(r: Req): Response {
    const days = 7;
    const code = this.store.createInvite(r.account, 1, false, days * DAY_MS);
    return json(200, { code, days });
  }

  private async turn(r: Req): Promise<Response> {
    // ?reserve=1: a voice call that found no way asks for the small reserve. Older apps never ask for it.
    return json(200, await (r.url.searchParams.get("reserve") === "1" ? this.turnSource.reserve(r.account) : this.turnSource.credentials(r.account)));
  }

  // ---- wake-ups through Google

  /** {address}: where Google can wake this phone. Checked with Google first (without waking anybody). */
  private async putWake(r: Req): Promise<Response> {
    const address = (await readJson(r.req, 8 << 10)).str("address");
    if (address.length < 8 || address.length > 4096 || /\s/.test(address)) throw bad("address");
    if (!this.waker.on) throw new Fail(409, "wake_off");
    const o = await this.waker.send(address, true);
    this.waker.note(o);
    if (o === "dead") throw bad("address");
    if (o === "refused") throw new Fail(503, "wake_refused");
    this.store.setWake(r.account, r.device, address); // "later": Google is away for a moment; the address is still kept
    return json(200, { ok: true });
  }

  // ---- keys

  private keyCounts(r: Req): Response {
    return json(200, this.store.prekeyCounts(r.account, r.device));
  }

  private async putKeys(r: Req): Promise<Response> {
    const q = await readJson(r.req, 1 << 20);
    const signed = q.has("signedPreKey") ? this.decodePrekey(q.obj("signedPreKey")) : null;
    const kyberLast = q.has("kyberPreKey") ? this.decodePrekey(q.obj("kyberPreKey")) : null;
    const ec = q.arr("preKeys").map((x) => this.decodePrekey(Obj.from(x)));
    const kem = q.arr("kyberPreKeys").map((x) => this.decodePrekey(Obj.from(x)));
    this.checkPrekeys(ec, kem);
    this.checkSigned(signed, kyberLast);
    this.store.addKeys(r.account, r.device, signed, kyberLast, ec, kem);
    return this.keyCounts(r);
  }

  private bundles(r: Req): Response {
    const account = r.params.account!;
    // Limited per target as well, so nobody can drain one person's one-time keys.
    if (!this.limiter.allow(`bundle|${r.account}|${account}`, 20)) throw errLimited();
    const only: number[] = [];
    for (const x of r.url.searchParams.getAll("device")) {
      if (!/^-?\d+$/.test(x)) throw bad("device_id");
      only.push(Number(x));
    }
    const skip = account === r.account ? r.device : 0;
    return json(200, this.store.bundles(account, skip, only));
  }

  // ---- messages

  private async sendMessages(r: Req): Promise<Response> {
    return json(200, { ts: await this.accept(r.account, r.device, await readJson(r.req, 24 << 20)) });
  }

  /** Takes a message from a request or from the live connection. Once it returns, the message cannot be lost. */
  private async accept(account: string, device: number, q: Obj): Promise<number> {
    const envs: Envelope[] = q.arr("envelopes").map((x) => {
      const o = Obj.from(x);
      return {
        guid: o.str("guid"), to: o.str("to"), device: o.int("device"), registrationId: o.int("registrationId"), kind: o.str("kind"),
        body: o.bytes("body"), ephemeral: o.bool("ephemeral"), ttl: o.int("ttl"),
        wake: o.has("wake") ? Math.max(0, Math.min(2, o.int("wake"))) : 1,
      };
    });
    if (envs.length === 0 || envs.length > MAX_ENVELOPES) throw bad("envelopes");
    for (const e of envs) {
      if ((e.kind !== "pre" && e.kind !== "msg") || e.body.length === 0 || e.body.length > MAX_BODY || e.guid.length < 8 || e.guid.length > 64 || e.ttl < 0) throw bad("envelope");
    }
    // The same message again while the first request still waits for a phone: its outcome is this one's, too.
    const marks = envs.filter((e) => !e.ephemeral).map((e) => this.store.mark(account, device, e));
    for (let busy; (busy = marks.map((m) => this.underway.get(m)).filter((x) => x !== undefined)).length > 0; ) await Promise.all(busy);
    const { mismatch, ts, passed } = this.store.enqueue(account, device, envs, {
      perDay: this.cfg.noLimits ? Infinity : this.cfg.senderPerDay, mailQuota: this.cfg.mailQuotaBytes, mailbox: this.cfg.mailboxLimit, share: this.cfg.mailboxShare, blobs: this.ids(q, "blobs"),
      live: (to, d) => this.ready(to, d),
    });
    if (mismatch.length > 0) throw new Fail(409, "device_mismatch", mismatch);
    const straight = new Set(passed.map((p) => p.env));
    const wire = (e: Envelope, id?: number): Delivery => ({ ...(id ? { id } : {}), guid: e.guid, from: account, fromDevice: device, kind: e.kind, body: b64(e.body), ts });
    const answers = this.hand(passed, wire);
    for (const e of envs) {
      if (straight.has(e)) continue;
      const there = this.sockets(`d:${e.to}:${e.device}`);
      for (const ws of there) {
        if (e.ephemeral) this.send(ws, { t: "msgs", msgs: [wire(e)] });
        else this.pump(ws);
      }
      // Nobody listens there: Google wakes the phone (if it gave an address), which then fetches.
      if (!e.ephemeral && there.every((ws) => this.quiet(ws))) this.waker.want(e.to, e.device, e.wake ?? 1, account);
    }
    if (passed.length > 0) {
      let done = (): void => undefined;
      const outcome = new Promise<void>((r) => { done = r; });
      const own = passed.map((p) => this.store.mark(account, device, p.env));
      for (const m of own) this.underway.set(m, outcome);
      try {
        await this.settle(account, device, passed, await answers, ts);
      } finally {
        for (const m of own) this.underway.delete(m);
        done();
      }
    }
    return ts;
  }

  /** What was confirmed is done; the rest is stored. */
  private settle(account: string, device: number, passed: Passed[], ok: boolean[], ts: number): void {
    const late = passed.filter((_, i) => !ok[i]);
    if (late.length > 0) {
      this.store.keep(account, device, late, ts);
      for (const { env } of late) {
        for (const ws of this.sockets(`d:${env.to}:${env.device}`)) {
          ws.serializeAttachment({ ...(ws.deserializeAttachment() as Att), idle: false }); // something waits again
          this.pump(ws); // it may have connected anew
        }
        this.waker.want(env.to, env.device, env.wake ?? 1, account); // the line was open but did not answer
      }
    }
    this.store.remember(account, device, passed.map((p) => p.env), ts);
  }

  private ids(q: Obj, k: string): string[] {
    const a = q.arr(k);
    if (a.length > BLOBS_AT_ONCE || !a.every((x) => typeof x === "string" && x.length > 0 && x.length <= 64)) throw bad(k);
    return [...new Set(a as string[])];
  }

  /** Connected, answering, and nothing older is waiting for it. */
  private ready(account: string, device: number): boolean {
    const ws = this.sockets(`d:${account}:${device}`)[0];
    return ws !== undefined && !this.quiet(ws) && (ws.deserializeAttachment() as Att).flight < PAGE_SIZE;
  }

  /** This line looks open, but what went over it has not been confirmed in time: the phone may be asleep, and nobody was told. */
  private quiet(ws: WebSocket): boolean {
    if (this.silent.has(ws)) return true;
    const att = ws.deserializeAttachment() as Att | null;
    return !!att && att.flight > 0 && !!att.asked && Date.now() - att.asked > this.cfg.handMs;
  }

  /** Gives messages to connected phones and waits a moment for each to confirm. */
  private async hand(list: Passed[], wire: (e: Envelope, id: number) => Delivery): Promise<boolean[]> {
    if (list.length === 0) return [];
    const mine: { key: string; h: Handing }[] = [];
    const answers = list.map(({ id, env }) => {
      const ws = this.sockets(`d:${env.to}:${env.device}`)[0];
      if (!ws || !this.send(ws, { t: "msgs", msgs: [wire(env, id)] })) return false;
      const att = ws.deserializeAttachment() as Att;
      ws.serializeAttachment({ ...att, after: Math.max(att.after, id), flight: att.flight + 1, asked: att.flight > 0 && att.asked ? att.asked : Date.now() });
      return new Promise<boolean>((done) => {
        const key = `${env.to}|${env.device}|${id}`;
        mine.push({ key, h: { ws, done } });
        this.handing.set(key, { ws, done });
      });
    });
    const timer = setTimeout(() => {
      for (const { key, h } of mine) {
        if (!this.handing.delete(key)) continue;
        this.silent.add(h.ws);
        h.done(false);
      }
    }, this.cfg.handMs);
    try {
      return await Promise.all(answers);
    } finally {
      clearTimeout(timer);
    }
  }

  /** The connection is gone: what it did not confirm is stored at once. */
  private giveUp(ws: WebSocket): void {
    for (const [key, h] of this.handing) {
      if (h.ws !== ws) continue;
      this.handing.delete(key);
      h.done(false);
    }
  }

  // ---- WebSocket (hibernation API: no timers, state in the socket's attachment)

  private sockets(tag: string): WebSocket[] {
    return this.ctx.getWebSockets(tag).filter((w) => !this.closed.has(w) && w.readyState <= 1);
  }

  private send(ws: WebSocket, v: unknown): boolean {
    try {
      ws.send(JSON.stringify(v));
      return true;
    } catch {
      return false;
    }
  }

  private socket(r: Req): Response {
    if (r.req.headers.get("Upgrade")?.toLowerCase() !== "websocket") return new Response("expected a WebSocket upgrade", { status: 426 });
    for (const old of this.sockets(`d:${r.account}:${r.device}`)) this.closeSocket(old, 1001); // the newest connection wins
    const pair = new WebSocketPair();
    const [client, server] = [pair[0], pair[1]];
    this.ctx.acceptWebSocket(server, [`a:${r.account}`, `d:${r.account}:${r.device}`]);
    const att: Att = { account: r.account, device: r.device, after: 0, flight: 0, idle: false, day: this.store.countedDay() };
    server.serializeAttachment(att);
    this.waker.came(r.account, r.device);
    try { this.store.can(r.account, r.device, r.url.searchParams.get("can") === "1" ? LARGE_GROUPS : 0); } catch (e) { fault("can", e); } // nothing can be written today: the line opens all the same
    // Whether this service can wake this phone through Google: the phone keeps its own line open until it knows it can.
    this.send(server, { t: "wake", known: this.waker.works && this.store.wakeAddress(r.account, r.device) !== "" });
    this.pump(server);
    this.rooms.presence(r.account);
    return new Response(null, { status: 101, webSocket: client });
  }

  private closeSocket(ws: WebSocket, code: number): void {
    this.closed.add(ws);
    this.giveUp(ws);
    try {
      ws.close(code, "");
    } catch {
      // already closed
    }
  }

  /** Disconnects a device, or all devices of an account when device is 0. */
  private drop(account: string, device: number): void {
    const list = device === 0 ? this.sockets(`a:${account}`) : this.sockets(`d:${account}:${device}`);
    for (const ws of list) this.closeSocket(ws, 1001);
    if (list.length > 0) this.rooms.presence(account);
  }

  /** Sends what is waiting, up to a page that has not been acknowledged yet. */
  private pump(ws: WebSocket): void {
    const att = ws.deserializeAttachment() as Att | null;
    if (!att) return;
    let { after, flight, idle, asked = 0 } = att;
    while (flight < PAGE_SIZE) {
      const rows = this.store.pending(att.account, att.device, after, PAGE_SIZE - flight);
      if (rows.length === 0) {
        // Nothing to send and nothing on its way, but something counts as waiting: it ran out of time (the signs of an old call).
        // Left there, every new message would be stored first instead of going straight to the phone.
        if (flight === 0 && this.store.waiting(att.account, att.device) > 0) this.store.sweep(att.account, att.device);
        if (flight === 0 && !idle) {
          idle = true;
          if (!this.send(ws, { t: "idle" })) return; // the queue is empty: the app is up to date
        }
        break;
      }
      idle = false;
      const take: typeof rows = [];
      let bytes = 0;
      for (const x of rows) {
        if (take.length > 0 && bytes + x.size > FRAME_BYTES) break;
        take.push(x);
        bytes += x.size;
      }
      if (!this.send(ws, { t: "msgs", msgs: take.map((x) => x.d) })) return;
      after = take[take.length - 1]!.d.id!;
      if (flight === 0) asked = Date.now();
      flight += take.length;
    }
    ws.serializeAttachment({ ...att, after, flight, idle, asked });
  }

  override async webSocketMessage(ws: WebSocket, message: string | ArrayBuffer): Promise<void> {
    this.wsMessages++;
    this.newDay();
    this.hereOver(ws);
    const att = ws.deserializeAttachment() as Att | null;
    if (!att) return;
    const text = typeof message === "string" ? message : new TextDecoder().decode(message);
    if (text.length > SOCKET_MAX) return this.closeSocket(ws, 1009);
    let q: unknown;
    try {
      q = JSON.parse(text);
    } catch {
      return;
    }
    if (q === null || typeof q !== "object") return;
    const o = q as { t?: unknown; ids?: unknown };
    // Neither may hold up this connection: its next frame can be the confirmation somebody else waits for.
    if (o.t === "send") return void this.sendOver(ws, att, q);
    if (text.length > SMALL_MAX) return this.closeSocket(ws, 1009);
    if (o.t === "got") return void this.got(ws, att, q);
    if (o.t === "clock") return void this.send(ws, { t: "clock", n: typeof (q as { n?: unknown }).n === "number" ? (q as { n: number }).n : 0 });
    if (o.t === "at") return void this.at(ws, att, q);
    if (o.t === "tell") return void this.tellOver(ws, att, q);
    if (o.t === "seen") return void this.seen(ws, att, q);
    if (o.t === "busy") return void this.busy(att, q);
    if (o.t === "ask") return void this.askBusy(ws, att, q);
    if (o.t !== "ack" || !Array.isArray(o.ids)) return;
    const ids = o.ids as unknown[];
    if (ids.length === 0 || ids.length > 4 * PAGE_SIZE || !ids.every((x) => typeof x === "number" && Number.isSafeInteger(x))) return;
    this.silent.delete(ws);
    const stored = (ids as number[]).filter((id) => {
      const key = `${att.account}|${att.device}|${id}`;
      const h = this.handing.get(key);
      if (!h) return true;
      this.handing.delete(key);
      h.done(true);
      return false;
    });
    // First the line, then the store: when nothing can be written (the day's share of the plan is used up), the line still goes on.
    ws.serializeAttachment({ ...att, flight: Math.max(0, att.flight - ids.length), asked: Date.now() });
    try {
      if (stored.length > 0) this.store.ack(att.account, att.device, stored);
    } catch (e) {
      fault("ack", e); // what could not be crossed out comes once more over the next line, and the phone knows it already
    }
    if (stored.length > 0 || this.store.waiting(att.account, att.device) > 0) this.pump(ws);
  }

  /** A message over the live connection: {t:"send", n, envelopes, blobs} is answered with {t:"sent", n, ts} or {t:"no", n, status, error, detail}. */
  private async sendOver(ws: WebSocket, att: Att, q: unknown): Promise<void> {
    let n = 0;
    try {
      const o = Obj.from(q);
      n = o.int("n");
      if (!this.limiter.allow(`POST /v1/messages|${att.account}`, 1200)) throw errLimited();
      this.send(ws, { t: "sent", n, ts: await this.accept(att.account, att.device, o) });
    } catch (e) {
      const f = this.toFail(e, "ws send");
      this.send(ws, { t: "no", n, status: f.status, ...(JSON.parse(failBody(f)) as object) });
    }
  }

  /** {t:"at", room}: this phone has the table open now ("" when it leaves the page, the screen goes off or the app goes away). */
  private at(ws: WebSocket, att: Att, q: unknown): void {
    try {
      const room = Obj.from(q).str("room");
      if (room.length > 64) return;
      const was = att.room ?? "";
      if (room === was) return;
      if (!this.limiter.allow(`at|${att.account}`, 120)) return;
      ws.serializeAttachment({ ...att, room });
      this.rooms.seen(att.account, [was, room].filter((x) => x !== ""));
    } catch (e) {
      this.toFail(e, "ws at");
    }
  }

  /**
   * {t:"seen", on, to}: the app came on the screen of this phone, or left it. to: the contacts who may know when that was last; nobody:
   * nothing is kept. Who comes hears at once when those of them were last here who let this person know: {t:"last", of: {account: time}}.
   * Whoever has the app open right now is left out: their phone says so itself.
   */
  private seen(ws: WebSocket, att: Att, q: unknown): void {
    try {
      const o = q as { on?: unknown; to?: unknown };
      if (typeof o.on !== "boolean" || !this.limiter.allow(`seen|${att.account}`, 120)) return;
      if (!o.on) {
        if (!att.open) return;
        ws.serializeAttachment({ ...att, open: false });
        return this.store.seenNow(att.account, att.device, Date.now());
      }
      if (!Array.isArray(o.to) || o.to.length > SEEN_MOST || !o.to.every((x) => typeof x === "string" && /^[\w-]{1,64}$/.test(x))) return;
      const to = o.to as string[];
      ws.serializeAttachment({ ...att, open: to.length > 0 });
      this.store.seenBy(att.account, att.device, to);
      const of: Record<string, number> = {};
      for (const who of to) {
        const at = this.openNow(who) ? 0 : this.store.lastSeen(who, att.account);
        if (at > 0) of[who] = at;
      }
      this.send(ws, { t: "last", of });
      const calls: Record<string, number> = {};
      const now = Date.now();
      for (const who of to) {
        const left = this.store.busyFor(who, now, att.account);
        if (left > 0) calls[who] = left;
      }
      if (Object.keys(calls).length > 0) this.send(ws, { t: "busy", of: calls });
    } catch (e) {
      this.toFail(e, "ws seen");
    }
  }

  /**
   * {t:"busy", for}: the person of this phone is in another call, for so many seconds unless it is said again; 0: is not; -1: does not let
   * it be known (any more). It goes at once
   * to those with the app open who may know when this person was last here, as {t:"busy", of: {account: ms}}. Nothing says what call it is.
   */
  private busy(att: Att, q: unknown): void {
    try {
      const n = (q as { for?: unknown }).for;
      if (typeof n !== "number" || !Number.isInteger(n) || n < -1 || n > BUSY_MOST || !this.limiter.allow(`busy|${att.account}`, 30)) return;
      const now = Date.now();
      const who = this.store.mayKnow(att.account);
      const was = this.store.busyFor(att.account, now);
      this.store.busyUntil(att.account, att.device, n > 0 ? now + n * 1000 : n);
      const left = this.store.busyFor(att.account, now);
      if (left === 0 && was === 0) return;
      for (const id of who) for (const ws of this.sockets(`a:${id}`)) if ((ws.deserializeAttachment() as Att | null)?.open === true) this.send(ws, { t: "busy", of: { [att.account]: left } });
    } catch (e) {
      this.toFail(e, "ws busy");
    }
  }

  /**
   * {t:"ask", who}: this person looks at the chat with that one. Is that one in another call? Answered with {t:"busy"} when it is known; a phone
   * of theirs that lets it be known and has no line open is asked quietly and says so itself. Whoever may not know gets no answer at all.
   */
  private askBusy(ws: WebSocket, att: Att, q: unknown): void {
    try {
      const who = (q as { who?: unknown }).who;
      if (typeof who !== "string" || !/^[\w-]{1,64}$/.test(who) || !this.limiter.allow(`ask|${att.account}`, 30)) return;
      const says = this.store.busySayers(who);
      if (says.length === 0 || !this.store.mayKnow(who).includes(att.account)) return;
      const left = this.store.busyFor(who, Date.now());
      if (left > 0) this.send(ws, { t: "busy", of: { [who]: left } });
      for (const device of says) if (this.sockets(`d:${who}:${device}`).length === 0) this.waker.look(who, device, left > 0);
    } catch (e) {
      this.toFail(e, "ws ask");
    }
  }

  private openNow(account: string): boolean {
    return this.sockets(`a:${account}`).some((ws) => (ws.deserializeAttachment() as Att | null)?.open === true);
  }

  /** {t:"tell", room, what, value}: a fleeting signal for the others at the table; at most four a second from a phone. */
  private tellOver(ws: WebSocket, att: Att, q: unknown): void {
    try {
      const o = Obj.from(q);
      const now = Date.now();
      const times = (this.told.get(ws) ?? []).filter((t) => now - t < 1000);
      if (times.length >= 4) return; // dropped: a newer one follows
      times.push(now);
      this.told.set(ws, times);
      if (!this.limiter.allow(`tell|${att.account}`, 600)) return;
      this.rooms.tell(att.account, o.str("room"), o.str("what"), o.value("value"));
    } catch (e) {
      this.toFail(e, "ws tell");
    }
  }

  /** {t:"got", ids, drop}: this phone needs the files in ids no longer; the owner takes back those in drop. */
  private got(ws: WebSocket, att: Att, q: unknown): void {
    try {
      const o = Obj.from(q);
      const ids = this.ids(o, "ids");
      const drop = this.ids(o, "drop");
      if (!this.limiter.allow(`got|${att.account}`, 600)) throw errLimited();
      const gone = [...this.store.gotBlobs(att.account, att.device, ids), ...this.store.dropBlobs(att.account, drop)];
      if (gone.length > 0) this.dropFiles(gone);
      this.send(ws, { t: "got", ids: [...ids, ...drop] });
    } catch (e) {
      this.toFail(e, "ws got"); // the phone says it again the next time it connects
    }
  }

  override webSocketClose(ws: WebSocket, code: number): void {
    this.requests++;
    this.closed.add(ws);
    this.giveUp(ws);
    try {
      ws.close(code >= 1000 && code < 5000 && code !== 1005 && code !== 1006 ? code : 1000, "");
    } catch {
      // already closed
    }
    const att = ws.deserializeAttachment() as Att | null;
    if (!att) return;
    if (att.open) {
      // The line broke while the app was open, and nobody said goodbye.
      try {
        this.store.seenNow(att.account, att.device, Date.now());
      } catch (e) {
        fault("seen", e);
      }
    }
    this.waker.came(att.account, att.device); // it was here until now: a wake-up it got meanwhile does not hold back the next
    this.rooms.presence(att.account);
  }

  override webSocketError(ws: WebSocket): void {
    this.webSocketClose(ws, 1011);
  }

  // ---- pairing: a short-lived box in which two phones leave each other sealed notes

  private createPair(): Response {
    const id = randomId(24);
    this.store.pairCreate(id);
    return json(200, { id, seconds: Math.floor(this.cfg.pairLifeMs / 1000) });
  }

  /** The old phone still makes the copy for the new one, which can take long: the box stays open for its whole time again. */
  private keepPair(r: Req): Response {
    if (!this.store.pairKeep(r.params.id!, this.cfg.pairLifeMs)) throw errNotFound();
    return json(200, {});
  }

  private async putHalf(r: Req): Promise<Response> {
    const q = await readJson(r.req, 8 << 10);
    const proof = q.bytes("proof"), half = q.bytes("half");
    if (proof.length !== 32) throw bad("proof");
    if (half.length !== 32) throw bad("half");
    const id = randomId(24);
    this.store.putHalf(id, r.account, proof, half);
    return json(200, { id });
  }

  /** From a phone that has no account yet. The id is long and random and stands only beside the copy, in the person's own cloud. */
  private async openHalf(r: Req): Promise<Response> {
    const o = this.store.openHalf(r.params.id!, (await readJson(r.req, 8 << 10)).bytes("proof"));
    if (!o) throw errNotFound();
    if ("left" in o) throw new Fail(403, "wrong_code", { left: o.left });
    return json(200, { half: b64(o.half) });
  }

  private pairSlot(r: Req): "new" | "old" {
    const s = r.params.slot;
    if (s !== "new" && s !== "old") throw errNotFound();
    return s;
  }

  private async putPair(r: Req): Promise<Response> {
    const slot = this.pairSlot(r);
    let body: Uint8Array;
    try {
      body = await readBytes(r.req, PAIR_MAX);
    } catch (e) {
      if (e instanceof Fail && e.code === "too_large") throw bad("note");
      throw e;
    }
    if (body.length === 0) throw bad("note");
    const box = this.store.pairGet(r.params.id!, this.cfg.pairLifeMs);
    if (!box) throw errNotFound();
    if (box[slot] && equalBytes(new Uint8Array(box[slot]), body)) return json(200, {}); // sent again after a lost answer
    if (box[slot]) throw conflict("already_used"); // a second phone cannot replace the first one
    this.store.pairPut(r.params.id!, slot, body);
    for (const wake of this.waiters.get(r.params.id!) ?? []) wake();
    return json(200, {});
  }

  /** Waits a while for the note, so phones need not ask in a loop. */
  private async getPair(r: Req): Promise<Response> {
    const slot = this.pairSlot(r);
    const id = r.params.id!;
    const end = Date.now() + this.cfg.pairWaitMs;
    for (;;) {
      const box = this.store.pairGet(id, this.cfg.pairLifeMs);
      if (!box) throw errNotFound();
      const note = box[slot];
      if (note) return new Response(note, { headers: { ...SECURITY_HEADERS, "Content-Type": "application/octet-stream" } });
      const left = end - Date.now();
      if (left <= 0) return new Response(null, { status: 204, headers: SECURITY_HEADERS });
      await new Promise<void>((resolve) => {
        let set = this.waiters.get(id);
        if (!set) this.waiters.set(id, (set = new Set()));
        const done = (): void => {
          clearTimeout(timer);
          set!.delete(done);
          if (set!.size === 0) this.waiters.delete(id);
          resolve();
        };
        const timer = setTimeout(done, left);
        set.add(done);
      });
    }
  }

  // ---- files: the ledger lives here, the bytes in the Files objects

  private async createBlob(r: Req): Promise<Response> {
    const q = await readJson(r.req, 1 << 10);
    const size = q.int("size");
    if (size < 1) throw bad("size");
    if (size > this.cfg.maxBlob) throw errTooLarge();
    // A file sent again to one phone names it here; otherwise the message says who gets it.
    const to = q.str("to");
    const device = q.int("device");
    if (to && (!this.store.account(to) || device < 1)) throw bad("to");
    const id = this.store.createBlob(r.account, size, this.cfg.dailyBlobs, this.cfg.blobQuotaBytes, to ? phone(to, device) : "");
    return json(200, { id });
  }

  // ---- games

  private listRooms(r: Req): Response {
    return json(200, this.rooms.list(r.account));
  }

  private async createRoom(r: Req): Promise<Response> {
    const q = await readJson(r.req, 1 << 10);
    // older apps ask for "quick": a minute for a turn
    return json(200, this.rooms.create(r.account, q.str("kind"), q.has("clock") ? q.value("clock") : q.has("quick") && q.bool("quick") ? 60 : 0, q.has("four") && q.bool("four"), q.has("alone") && q.bool("alone"), q.has("turns") && q.bool("turns"), q.has("letters") ? q.value("letters") : 0));
  }

  private getRoom(r: Req): Response {
    return json(200, this.rooms.get(r.account, r.params.id!));
  }

  private async roomOp(r: Req): Promise<Response> {
    const q = await readJson(r.req, 16 << 10);
    return json(200, this.rooms.op(r.account, r.params.id!, r.params.op!, q, r.device));
  }

  // ---- operator tasks (the Worker has checked the token)

  private async admin(req: Request, url: URL): Promise<Response> {
    const p = url.pathname;
    if (req.method === "POST" && p === "/admin/invite") {
      const q = await readJson(req, 1 << 10).catch(() => new Obj());
      const uses = q.has("uses") ? q.int("uses") : 1;
      const days = q.has("days") ? q.int("days") : 7;
      if (uses < 1 || days < 1 || days > 365) throw bad("invite_options");
      const admin = q.bool("admin");
      const code = this.store.createInvite("", uses, admin, days * DAY_MS);
      const host = this.cfg.publicHost;
      const qs = [["c", code], ...(host ? [["h", host]] : []), ["n", this.cfg.name]]
        .sort((a, b) => (a[0]! < b[0]! ? -1 : 1))
        .map(([k, v]) => `${k}=${goEscape(v!)}`)
        .join("&");
      return json(200, { code, uses, days, admin, host, name: this.cfg.name, scheme: this.cfg.scheme, link: `${this.cfg.scheme}://join?${qs}` });
    }
    if (req.method === "GET" && p === "/admin/accounts") return json(200, { accounts: this.store.listAccounts() });
    if (req.method === "DELETE" && p.startsWith("/admin/accounts/")) {
      const key = decodeURIComponent(p.slice("/admin/accounts/".length));
      const id = this.store.account(key) ? key : this.store.accountIdByHandle(key);
      if (!id) throw errNotFound();
      this.removeAccount(id);
      return json(200, {});
    }
    if (req.method === "GET" && p === "/admin/stats") {
      const s = this.store.stats();
      const g = turnGrants(this.store);
      return json(200, {
        ...s, turnGrants: g.count, turnMonth: g.month, turnMonthlyGrants: this.cfg.turnMonthlyGrants,
        expressGrants: expressGrants(this.store).count, expressMonthlyGrants: this.cfg.expressMonthlyGrants,
        reserveGrants: reserveGrants(this.store).count, reserveMonthlyGrants: this.cfg.reserveMonthlyGrants,
        accountCeiling: this.cfg.accountCeiling, blobQuotaBytes: this.cfg.blobQuotaBytes,
        wakeOn: this.waker.on, wakePhones: this.store.wakeCount(), wakeSends: this.waker.sends, wakeLast: this.waker.last,
      });
    }
    if (req.method === "GET" && p === "/admin/meter") {
      const m = this.store.meter;
      return json(200, { ...m, requests: this.requests, wsMessages: this.wsMessages });
    }
    if (req.method === "POST" && p === "/admin/meter/reset") {
      Object.assign(this.store.meter, { rowsRead: 0, rowsWritten: 0, statements: 0 });
      this.requests = 0;
      this.wsMessages = 0;
      return json(200, {});
    }
    if (req.method === "GET" && p === "/admin/integrations") {
      // Each optional part is tried for real; a bad key is said, never quietly replaced.
      const all = [checkAdmin(this.env.ADMIN_TOKEN), await checkTurn(this.env.TURN_KEY_ID, this.env.TURN_KEY_TOKEN, (u, i) => fetch(u, i)),
        checkExpress(this.env.EXPRESSTURN_USERNAME, this.env.EXPRESSTURN_PASSWORD), await checkMetered(this.cfg.meteredHost, this.env.METERED_SECRET_KEY, (u, i) => fetch(u, i)), checkBackupKey(this.env.BACKUP_KEY)];
      // The steps of the stored part: every step the code knows must have been taken.
      const sv = this.store.setting("schema");
      const schema = { stored: sv ? Number(new TextDecoder().decode(sv)) : 0, code: migrations.length };
      return json(200, { ok: !anyBad(all) && schema.stored === schema.code, integrations: all, relayLastRefused: turnFault(this.store), schema });
    }
    if (req.method === "GET" && p === "/admin/backup") {
      // Never in the clear: without the owner's key there is no backup.
      const k = checkBackupKey(this.env.BACKUP_KEY);
      if (k.state !== "ok") throw new Fail(409, "backup_key", k.say);
      return json(200, await lock(exportKept(this.ctx.storage.sql), JSON.parse(this.env.BACKUP_KEY!) as JsonWebKey));
    }
    if (req.method === "POST" && p === "/admin/restore") {
      const plain = (await new Response(req.body).json().catch(() => null)) as Plain | null;
      let counts: Record<string, number>;
      try {
        counts = this.ctx.storage.transactionSync(() => importKept(this.ctx.storage.sql, plain as Plain));
      } catch (e) {
        throw new Fail(409, "restore", e instanceof Error ? e.message : "not a backup");
      }
      this.store.forgetMemory();
      this.macKey = null;
      return json(200, { restored: counts });
    }
    if (req.method === "POST" && p === "/admin/test/clock" && this.cfg.testHooks) { // the clock of the numbers goes {ms} ahead; {alarm}: the upkeep comes now
      const q = await readJson(req, 1 << 10);
      this.store.clockShift = q.int("ms");
      this.store.setSetting("test_clock", utf8(String(this.store.clockShift)));
      if (q.bool("alarm")) this.wantAlarm(this.housekeepAt = Date.now() + 20);
      return json(200, {});
    }
    if (req.method === "POST" && p === "/admin/test/later" && this.cfg.testHooks) { // the daily upkeep as it would be {days} from now
      const now = Date.now() + (await readJson(req, 1 << 10)).int("days") * DAY_MS;
      this.store.upkeep(this.cfg.blobLifeMs, this.cfg.pairLifeMs, now);
      this.rooms.expire(now);
      return json(200, {});
    }
    if (req.method === "POST" && p === "/admin/test/damage" && this.cfg.testHooks) { // a stored table that cannot be read any more
      const { id, text } = (await new Response(req.body).json()) as { id: string; text: string };
      this.store.saveRoom(id, text);
      return json(200, {});
    }
    if (req.method === "POST" && p === "/admin/test/old" && this.cfg.testHooks) { // every sign-in has run out; {schema}: written by another version
      const schema = (await readJson(req, 1 << 10)).int("schema");
      if (schema > 0) this.store.setSetting("schema", new TextEncoder().encode(String(schema)));
      else this.ctx.storage.sql.exec("UPDATE devices SET token_expires=1");
      return json(200, {});
    }
    if (req.method === "POST" && p === "/admin/test/miss" && this.cfg.testHooks) { // the next reports of a finished file do not arrive
      this.missDone = (await readJson(req, 1 << 10)).int("times");
      return json(200, {});
    }
    if (req.method === "POST" && p === "/admin/test/forget" && this.cfg.testHooks) {
      // As if the object had been evicted: everything that lives only in memory is gone.
      this.limiter.clear();
      this.store.forgetMemory();
      this.turnSource.forget();
      this.waker.forgetMemory();
      this.macKey = null;
      this.rooms = new Rooms(this);
      return json(200, {});
    }
    throw errNotFound();
  }
}

/** Everything but letters, digits and - _ . ~ ; a space becomes %20 as the invitation links have it. */
export function goEscape(s: string): string {
  return encodeURIComponent(s).replace(/[!'()*]/g, (c) => "%" + c.charCodeAt(0).toString(16).toUpperCase());
}

export { errFull, errTooMany, errTaken, unb64url };
