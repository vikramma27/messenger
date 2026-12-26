// Circles: what a group is for the service. A message to many lies here once, encrypted once, and each phone keeps its place in
// the row of them. The service knows a number for the group and whose phones belong to it, never its name or what is said.
// Rows written for a message do not grow with the number of people (see README and docs/audits/EDGES-BIGGROUPS.md).
import { Obj } from "./body.ts";
import type { Config } from "./config.ts";
import { bad, errFull, errLimited, Fail } from "./errors.ts";
import { fault } from "./log.ts";
import { MESSAGE_TTL_MS, type Store } from "./store.ts";
import { ab, b64 } from "./util.ts";
import type { Waker } from "./wake.ts";

/** How many circles one account may sit in. */
const SEATS_EACH = 500;
/** Keys for new phones lie in rows of so many, so that a phone that fetches its own reads one row. */
const PARTS_IN_ROW = 64;
const PAGE = 50;
const PAGE_BYTES = 1_000_000;
/** So many sleeping phones are woken along with the message itself; more go in waves of [WAVE], each from an alarm of its own: the free plan allows 50 calls outwards at a time. */
const AT_ONCE = 30;
const WAVE = 40;
/** What comes back each minute of a circle's allowance of wake-ups ([Config.circleWakes]): a talkative group of 500 would otherwise use up the day of everybody. */
const WAKES_A_MINUTE = 10;
const LONGEST_PAUSE_MS = 60_000;
const CACHED = 200;

/** A phone as the roll names it: number, registration, whether its app knows circles, and since which message it is in. */
type Line = [device: number, registration: number, can: number, since: number];
interface Roll { l: string[]; s: Record<string, Line[]> }
interface Wave { from: string; upTo: number; n: number; left: number; at: number }

/** One phone, as places and keys are filed. */
export const key = (account: string, device: number): string => `${account}.${device}`;
const split = (k: string): [string, number] => { const i = k.lastIndexOf("."); return [k.slice(0, i), Number(k.slice(i + 1))]; };
const owner = (k: string): string => k.slice(0, k.lastIndexOf("."));

function slot(k: string, n: number): number {
  let h = 0;
  for (let i = 0; i < k.length; i++) h = (h * 31 + k.charCodeAt(i)) >>> 0;
  return h % n;
}

class Circle {
  readonly id: string;
  version = 0;
  roll: Roll = { l: [], s: {} };
  last = 0;
  places: Record<string, number> = {};
  marks: Record<string, string> = {};
  wakeAt = 0;
  wave: Wave = { from: "", upTo: 0, n: 0, left: 0, at: 0 }; // time 0: the allowance is full
  timer: ReturnType<typeof setTimeout> | null = null;
  pause = 0;
  flushed = 0;
  floor = 0;
  private reach: string[] | null = null;
  private every: string[] | null = null;
  constructor(id: string) { this.id = id; }

  /** The phones that get the common copy: all of an account, or none while one of them has an older app. Always in the same order. */
  open(): string[] {
    return (this.reach ??= Object.entries(this.roll.s).filter(([, d]) => d.length > 0 && d.every((x) => x[2] === 1)).flatMap(([a, d]) => d.map((x) => key(a, x[0]))).sort());
  }

  /** Every phone that knows circles, also those of an account that gets copies of its own at the moment: older messages may still wait for it. */
  all(): string[] {
    return (this.every ??= Object.entries(this.roll.s).flatMap(([a, d]) => d.filter((x) => x[2] === 1).map((x) => key(a, x[0]))));
  }

  changed(): void { this.reach = this.every = null; }

  place(k: string): number {
    const [account, device] = split(k);
    return Math.max(this.places[k] ?? 0, this.roll.s[account]?.find((x) => x[0] === device)?.[3] ?? 0);
  }

  view(): unknown {
    return { version: this.version, last: this.last, leads: this.roll.l, seats: Object.fromEntries(Object.entries(this.roll.s).map(([a, d]) => [a, d.map((x) => [x[0], x[1], x[2]])])) };
  }
}

/** A message for a circle, as a phone hands it in. */
export interface Cast {
  circle: string;
  version: number;
  guid: string;
  body: Uint8Array;
  /** The sender's key for the phones that do not have it yet, sealed for each of them: kind and bytes. */
  parts: Record<string, [string, string]>;
  /** Seated, but not in the group as the sender knows it: they get nothing. */
  skip: Set<string>;
  /** Who is named or answered: woken at once. */
  call: Set<string>;
  /** Sent before, and no answer came. */
  again: boolean;
}

export interface CircleHost {
  readonly store: Store;
  readonly cfg: Config;
  readonly waker: Waker;
  lines(account: string, device: number): WebSocket[];
  tell(ws: WebSocket, text: string): boolean;
  /** Open, but it did not answer in time. */
  quiet(ws: WebSocket): boolean;
  /** It did not answer in time: nothing counts as delivered over it until it speaks again. */
  dead(ws: WebSocket): void;
  allow(what: string, perMinute: number): boolean;
  wantAlarm(at: number): void;
  /** Everything has been handed out: the phone may hear that nothing waits any more. */
  caughtUp(ws: WebSocket): void;
}

const ID = /^[A-Za-z0-9_-]{16,64}$/;
const names = (a: unknown[], most: number): string[] => {
  if (a.length > most || !a.every((x) => typeof x === "string" && x.length > 0 && x.length <= 40)) throw bad("accounts");
  return [...new Set(a as string[])];
};
/** What a phone keeps in its line: the circles of which it has not been given everything yet. */
const behind = (ws: WebSocket): string[] => (ws.deserializeAttachment() as { behind?: string[] } | null)?.behind ?? [];

export class Circles {
  private readonly cache = new Map<string, Circle>();
  private readonly h: CircleHost;
  constructor(host: CircleHost) { this.h = host; }

  private get store(): Store { return this.h.store; }

  // ---- the roll

  private load(id: string): Circle | undefined {
    const had = this.cache.get(id);
    if (had) return had;
    const r = this.store.one("SELECT version,roll,last,places,marks,wake,wave FROM circles WHERE id=?", id);
    if (!r) return undefined;
    const c = new Circle(id);
    c.version = Number(r.version);
    c.roll = JSON.parse(String(r.roll)) as Roll;
    c.places = JSON.parse(String(r.places)) as Record<string, number>;
    c.marks = JSON.parse(String(r.marks)) as Record<string, string>;
    c.wakeAt = Number(r.wake);
    c.wave = { ...c.wave, ...(JSON.parse(String(r.wave)) as Partial<Wave>) };
    c.last = Math.max(Number(r.last), Number(this.store.one("SELECT MAX(id) AS n FROM casts WHERE circle=?", id)?.n ?? 0));
    if (this.cache.size >= CACHED) for (const [k, x] of this.cache) if (!x.timer) { this.cache.delete(k); if (this.cache.size < CACHED) break; }
    this.cache.set(id, c);
    return c;
  }

  private phones(account: string): [number, number, number][] {
    return this.store.all("SELECT id,registration_id,can FROM devices WHERE account=? ORDER BY id", account).map((r) => [Number(r.id), Number(r.registration_id), Number(r.can)]);
  }

  private save(c: Circle, fresh = false): void {
    c.changed();
    c.version++;
    if (Object.keys(c.roll.s).length === 0) {
      this.store.run("DELETE FROM circles WHERE id=?", c.id);
      this.store.run("DELETE FROM casts WHERE circle=?", c.id);
      this.store.run("DELETE FROM parts WHERE circle=?", c.id);
      if (c.timer) clearTimeout(c.timer);
      c.timer = null;
      this.cache.delete(c.id);
      return;
    }
    // The same rule as in the app: a group is never without somebody who can change it.
    c.roll.l = c.roll.l.filter((a) => a in c.roll.s);
    if (c.roll.l.length === 0) c.roll.l = [Object.keys(c.roll.s).sort()[0]!];
    if (fresh) this.store.run("INSERT INTO circles(id,version,roll) VALUES(?,?,?)", c.id, c.version, JSON.stringify(c.roll));
    else this.store.run("UPDATE circles SET version=?,roll=?,last=?,places=?,marks=? WHERE id=?", c.version, JSON.stringify(c.roll), c.last, JSON.stringify(c.places), JSON.stringify(c.marks), c.id);
  }

  private unseat(c: Circle, account: string): void {
    delete c.roll.s[account];
    delete c.marks[account];
    for (const k of Object.keys(c.places)) if (owner(k) === account) delete c.places[k];
    this.store.run("DELETE FROM seats WHERE account=? AND circle=?", account, c.id);
  }

  see(account: string, id: string): unknown {
    const c = this.load(id);
    if (!c) throw new Fail(409, "no_circle");
    if (!c.roll.s[account]) throw new Fail(409, "no_seat");
    return c.view();
  }

  /**
   * Opens a circle or changes who sits in it. Whoever has a seat may give one to somebody else, for they could hand on what they
   * read anyway; taking one away is for the leads, and everybody may give up their own. Only differences are said, so two who
   * change it at the same moment both count. [gone]: accounts that do not exist any more.
   */
  change(account: string, id: string, q: Obj): unknown {
    if (!ID.test(id)) throw bad("circle");
    const most = this.h.cfg.circleMax;
    const add = names(q.arr("add"), most), drop = names(q.arr("drop"), most);
    const leads = q.has("leads") ? names(q.arr("leads"), most) : null;
    const gone: string[] = [];
    let c: Circle;
    try { c = this.store.tx(() => {
      const had = this.load(id);
      const c = had ?? new Circle(id);
      if (had && !had.roll.s[account]) throw new Fail(409, "no_seat");
      if (!had && drop.length > 0 && add.length === 0) return c; // it is gone already
      const lead = !had || had.roll.l.includes(account);
      if (!lead && (leads !== null || drop.some((a) => a !== account))) throw new Fail(409, "not_lead");
      let moved = false;
      for (const a of drop) if (c.roll.s[a]) { this.unseat(c, a); moved = true; }
      for (const a of had ? add : [account, ...add]) {
        if (c.roll.s[a] || drop.includes(a)) continue;
        const d = this.phones(a);
        if (d.length === 0) { gone.push(a); continue; }
        if (Object.keys(c.roll.s).length >= most) throw new Fail(409, "circle_full");
        if (Number(this.store.one("SELECT COUNT(*) AS n FROM seats WHERE account=?", a)!.n) >= SEATS_EACH) throw new Fail(409, "too_many_circles", a);
        c.roll.s[a] = d.map((x): Line => [...x, c.last]);
        this.store.run("INSERT INTO seats(account,circle) VALUES(?,?)", a, id);
        moved = true;
      }
      if (leads !== null && JSON.stringify([...leads].sort()) !== JSON.stringify([...c.roll.l].sort())) { c.roll.l = leads; moved = true; }
      if (moved) this.save(c, !had);
      return c;
    }); } catch (e) { this.cache.delete(id); throw e; } // nothing was written, so nothing half done stays in memory either
    if (Object.keys(c.roll.s).length > 0) this.cache.set(id, c);
    return { ...(c.view() as object), gone };
  }

  /** A phone was added, removed or renewed, or an account deleted: every circle it sits in says so from now on. */
  phonesChanged(account: string): void {
    const d = this.phones(account);
    for (const r of this.store.all("SELECT circle FROM seats WHERE account=?", account)) {
      const c = this.load(String(r.circle));
      if (!c) continue;
      const had = c.roll.s[account] ?? [];
      if (d.length === 0) this.unseat(c, account);
      else {
        // A phone that is new here gets nothing from before.
        c.roll.s[account] = d.map((x): Line => [...x, had.find((y) => y[0] === x[0] && y[1] === x[1])?.[3] ?? c.last]);
        for (const x of had) if (!d.some((y) => y[0] === x[0] && y[1] === x[1])) delete c.places[key(account, x[0])];
      }
      this.save(c);
    }
  }

  /** What the app on this phone can do. Written down only when it is something else than before. */
  can(account: string, device: number, can: number): void {
    this.store.tx(() => {
      this.store.run("UPDATE devices SET can=? WHERE account=? AND id=?", can, account, device);
      this.phonesChanged(account);
    });
  }

  // ---- a message

  read(o: Obj, guid: string): Cast {
    o.obj("parts"); // an object, or this is refused
    const parts: Cast["parts"] = {};
    const all = Object.entries((o.value("parts") ?? {}) as Record<string, unknown>);
    if (all.length > this.h.cfg.circleMax * 5) throw bad("parts");
    for (const [k, v] of all) {
      if (!Array.isArray(v) || v.length !== 2 || (v[0] !== "pre" && v[0] !== "msg") || typeof v[1] !== "string" || v[1].length === 0 || v[1].length > 12_000 || k.length > 60) throw bad("parts");
      parts[k] = [v[0], v[1]];
    }
    const c: Cast = {
      circle: o.str("c"), version: o.int("v"), guid, body: o.bytes("body"), parts,
      skip: new Set(names(o.arr("skip"), this.h.cfg.circleMax)), call: new Set(names(o.arr("call"), this.h.cfg.circleMax)), again: o.bool("again"),
    };
    if (!ID.test(c.circle) || c.body.length === 0 || c.body.length > 256 << 10 || guid.length < 8 || guid.length > 64) throw bad("cast");
    return c;
  }

  /** Whether this message may lie here. The time it was given when it is here already; otherwise throws what stands against it. */
  check(account: string, device: number, x: Cast, perDay: number): { known: number; phones: number } {
    const c = this.load(x.circle);
    if (!c) throw new Fail(409, "no_circle");
    if (!c.roll.s[account]) throw new Fail(409, "no_seat");
    const known = this.store.castKnown(x.circle, account, device, x.guid, x.again);
    if (known > 0) return { known, phones: 0 };
    if (x.version !== c.version) throw new Fail(409, "circle_changed", c.view());
    // A flood: from one person, and in one group.
    if (!this.h.allow(`cast|${c.id}|${account}`, 90) || !this.h.allow(`cast|${c.id}`, 600)) throw errLimited();
    const phones = c.open().filter((k) => k !== key(account, device) && !x.skip.has(owner(k))).length;
    if (!this.store.mayCast(account, phones, x.body.length, perDay, this.h.cfg.mailQuotaBytes)) throw errFull();
    return { known: 0, phones };
  }

  lastOf(id: string): number {
    return this.load(id)?.last ?? 0;
  }

  /** The phones this message is for, for the lists of files (store.ts). */
  audience(x: Cast, account: string, device: number): string[] {
    return this.load(x.circle)!.open().filter((k) => k !== key(account, device) && !x.skip.has(owner(k)));
  }

  /** Writes it down. From here on it cannot be lost. */
  put(account: string, device: number, x: Cast, ts: number): void {
    const c = this.load(x.circle)!;
    const keys = Object.keys(x.parts);
    const n = Math.ceil(keys.length / PARTS_IN_ROW);
    const rows: Record<string, [string, string]>[] = Array.from({ length: n }, () => ({}));
    for (const k of keys) rows[slot(k, n)]![k] = x.parts[k]!;
    // An account with an older phone gets copies of its own instead, now and also should all its phones be new by the time they come.
    const open = new Set(c.open().map(owner));
    const skip = new Set([...x.skip, ...Object.keys(c.roll.s).filter((a) => !open.has(a))]);
    this.store.tx(() => {
      this.store.run("INSERT INTO casts(circle,id,sender,sender_device,guid,body,skip,parts) VALUES(?,?,?,?,?,?,?,?)", c.id, ts, account, device, x.guid, ab(x.body), [...skip].join(" "), n);
      rows.forEach((r, i) => this.store.run("INSERT INTO parts(circle,id,n,data) VALUES(?,?,?,?)", c.id, ts, i, JSON.stringify(r)));
    });
    const before = c.last;
    c.last = ts;
    // Whom it is not for, and who wrote it, have nothing to fetch: their place moves on when they had everything else.
    for (const k of c.all()) if ((k === key(account, device) || skip.has(owner(k))) && c.place(k) >= before) { c.places[k] = ts; this.touch(c); }
    this.store.castKept(x.circle, account, device, x.guid, ts, this.audience(x, account, device).length, x.body.length);
  }

  /** Hands it to who is connected and wakes the others. Returns at once; whether the lines live is looked at a little later. */
  spread(account: string, device: number, x: Cast, ts: number): Promise<void> | null {
    const c = this.load(x.circle);
    if (!c) return null;
    const one = { id: ts, guid: x.guid, from: account, device, body: b64(x.body) };
    const whole = (part?: [string, string]): string => JSON.stringify({ t: "casts", c: c.id, list: [part ? { ...one, part } : one], to: ts });
    const text = whole();
    const away: string[] = [];
    const given: { k: string; ws: WebSocket }[] = [];
    for (const k of this.audience(x, account, device)) {
      const [a, d] = split(k);
      const ws = this.h.lines(a, d)[0];
      if (!ws) { away.push(k); continue; }
      if (behind(ws).includes(c.id)) continue; // it comes with the next page
      const part = x.parts[k];
      if (!this.h.tell(ws, part ? whole(part) : text) || this.h.quiet(ws)) away.push(k);
      else given.push({ k, ws });
    }
    this.wake(c, away, x.call, account);
    if (given.length === 0) return null;
    return new Promise((done) => setTimeout(() => {
      try {
        const late = given.filter(({ k }) => c.place(k) < ts);
        for (const { ws } of late) this.h.dead(ws);
        this.wake(c, late.map((g) => g.k), x.call, account);
      } catch (e) {
        fault("circle", e);
      }
      done();
    }, this.h.cfg.circleWaitMs));
  }

  // ---- places and marks

  /** A phone connected: it gets what lies after its place, before it hears that nothing waits any more. */
  greet(ws: WebSocket, account: string, device: number): void {
    for (const r of this.store.all("SELECT circle FROM seats WHERE account=?", account)) {
      const c = this.load(String(r.circle));
      const k = key(account, device);
      if (c && c.last > c.place(k)) this.page(ws, c, k, c.place(k));
    }
  }

  private page(ws: WebSocket, c: Circle, k: string, from: number): void {
    const [account, device] = split(k);
    let after = from;
    for (;;) {
      const rows = this.store.all("SELECT id,sender,sender_device,guid,body,skip,parts FROM casts WHERE circle=? AND id>? ORDER BY id LIMIT ?", c.id, after, PAGE);
      const list: unknown[] = [];
      let bytes = 0, to = after, more = rows.length === PAGE;
      for (const r of rows) {
        const id = Number(r.id), size = (r.body as ArrayBuffer).byteLength;
        const his = (String(r.sender) === account && Number(r.sender_device) === device) || String(r.skip).split(" ").includes(account);
        if (!his && list.length > 0 && bytes + size > PAGE_BYTES) { more = true; break; }
        to = id;
        if (his) continue;
        bytes += size;
        const n = Number(r.parts);
        const part = n === 0 ? undefined : (JSON.parse(String(this.store.one("SELECT data FROM parts WHERE circle=? AND id=? AND n=?", c.id, id, slot(k, n))?.data ?? "{}")) as Cast["parts"])[k];
        list.push({ id, guid: String(r.guid), from: String(r.sender), device: Number(r.sender_device), body: b64(new Uint8Array(r.body as ArrayBuffer)), ...(part ? { part } : {}) });
      }
      if (list.length === 0) {
        if (to > c.place(k)) { c.places[k] = to; this.touch(c); }
        if (more) { after = to; continue; }
        return this.late(ws, c.id, false);
      }
      this.late(ws, c.id, more);
      this.h.tell(ws, JSON.stringify({ t: "casts", c: c.id, list, to, ...(more ? { more } : {}) }));
      return;
    }
  }

  private late(ws: WebSocket, id: string, on: boolean): void {
    const was = behind(ws);
    if (was.includes(id) === on) return;
    ws.serializeAttachment({ ...(ws.deserializeAttachment() as object), behind: on ? [...was, id] : was.filter((x) => x !== id) });
  }

  /** {t:"place", p:{circle:[id, mark]}}: the phone has everything up to [id]; [mark], sealed, says to the others up to when it was read. */
  placed(ws: WebSocket, account: string, device: number, p: unknown): void {
    if (p === null || typeof p !== "object") return;
    const k = key(account, device);
    let waited = false;
    for (const [id, v] of Object.entries(p as Record<string, unknown>).slice(0, SEATS_EACH)) {
      if (!Array.isArray(v) || typeof v[0] !== "number" || !Number.isSafeInteger(v[0]) || !ID.test(id)) continue;
      const c = this.load(id);
      if (!c?.roll.s[account]?.some((x) => x[0] === device)) continue;
      const at = Math.min(v[0], c.last);
      if (at > c.place(k)) { c.places[k] = at; this.touch(c); }
      const mark: unknown = v[1];
      if (typeof mark === "string" && mark.length > 0 && mark.length <= 80 && c.marks[account] !== mark) { c.marks[account] = mark; this.touch(c); }
      if (behind(ws).includes(id)) { waited = true; this.page(ws, c, k, Math.max(at, c.place(k))); }
    }
    if (waited && behind(ws).length === 0) this.h.caughtUp(ws);
  }

  /** How far the others are: their places, and their marks as they sealed them. */
  marks(account: string, id: string): unknown {
    const c = this.load(id);
    if (!c?.roll.s[account]) return { t: "marks", c: id, got: {}, read: {} };
    const got: Record<string, number> = {};
    for (const [a, d] of Object.entries(c.roll.s)) if (a !== account) got[a] = Math.max(...d.map((x) => c.places[key(a, x[0])] ?? 0));
    return { t: "marks", c: id, got, read: Object.fromEntries(Object.entries(c.marks).filter(([a]) => a !== account)) };
  }

  /** Places are written down together: soon after the first, then less and less often while more keep coming. What is lost with a restart the phones say again. */
  private touch(c: Circle): void {
    if (c.timer) return;
    const soon = this.h.cfg.circleFlushMs;
    c.pause = Date.now() - c.flushed < 2 * LONGEST_PAUSE_MS ? Math.min(LONGEST_PAUSE_MS, Math.max(soon, c.pause * 2)) : soon;
    c.timer = setTimeout(() => {
      c.timer = null;
      try { this.flush(c); } catch (e) { fault("circle", e); }
    }, c.pause);
  }

  private flush(c: Circle): void {
    if (this.cache.get(c.id) !== c) return;
    c.flushed = Date.now();
    this.store.run("UPDATE circles SET places=?,marks=?,last=? WHERE id=?", JSON.stringify(c.places), JSON.stringify(c.marks), c.last, c.id);
    // What everybody has, nobody needs any more.
    const floor = c.all().reduce((n, k) => Math.min(n, c.place(k)), c.last);
    if (floor <= c.floor) return;
    c.floor = floor;
    this.store.run("DELETE FROM casts WHERE circle=? AND id<=?", c.id, floor);
    this.store.run("DELETE FROM parts WHERE circle=? AND id<=?", c.id, floor);
  }

  // ---- waking

  private wake(c: Circle, away: string[], call: Set<string>, sender: string): void {
    if (!this.h.waker.on || away.length === 0) return;
    const named = away.filter((k) => call.has(owner(k))).slice(0, AT_ONCE);
    const rest = away.filter((k) => !named.includes(k));
    const now = named.length + rest.length <= AT_ONCE ? away : named;
    for (const k of now) this.h.waker.want(...split(k), 1, sender);
    if (now === away || c.wakeAt > 0) return; // a wave that is on its way looks once more at its end
    this.refill(c);
    this.next(c, rest.length);
  }

  private refill(c: Circle): void {
    const now = Date.now();
    c.wave.left = Math.min(this.h.cfg.circleWakes, c.wave.left + ((now - c.wave.at) / 60_000) * WAKES_A_MINUTE);
    c.wave.at = now;
  }

  /** Orders a wave for about [n] phones: at once while the allowance lasts, else when it is there again. */
  private next(c: Circle, n: number): void {
    c.wave = { ...c.wave, from: "", upTo: c.last, n: 0 };
    c.wakeAt = Date.now() + 1 + Math.max(0, Math.ceil(((n - c.wave.left) / WAKES_A_MINUTE) * 60_000));
    this.store.run("UPDATE circles SET wake=?,wave=? WHERE id=?", c.wakeAt, JSON.stringify(c.wave), c.id);
    this.h.wantAlarm(c.wakeAt);
  }

  /** When the next wave is due; 0: none. */
  nextWave(): number {
    return Number(this.store.one("SELECT wake AS n FROM circles WHERE wake>0 ORDER BY wake LIMIT 1")?.n ?? 0);
  }

  /** From the alarm: wakes the next phones of a wave. */
  waves(): void {
    const id = this.store.one("SELECT id FROM circles WHERE wake>0 AND wake<=? ORDER BY wake LIMIT 1", Date.now())?.id;
    const c = id === undefined ? undefined : this.load(String(id));
    if (!c) return;
    this.refill(c);
    if (c.wave.from === "") c.wave.upTo = c.last;
    let n = 0, whole = true;
    for (const k of c.open()) {
      if (k <= c.wave.from) continue;
      if (n >= WAVE) { whole = false; break; }
      c.wave.from = k;
      const [a, d] = split(k);
      const ws = this.h.lines(a, d)[0];
      if (c.place(k) >= c.last || (ws && !this.h.quiet(ws))) continue;
      if (this.h.waker.want(a, d, 1)) n++;
    }
    c.wave.n += n;
    c.wave.left -= n;
    if (whole && c.last > c.wave.upTo && c.wave.n > 0) return this.next(c, c.wave.n);
    c.wakeAt = whole ? 0 : Date.now() + 1;
    this.store.run("UPDATE circles SET wake=?,wave=? WHERE id=?", c.wakeAt, JSON.stringify(c.wave), c.id);
  }

  // ---- upkeep

  /** After thirty days a message goes, whoever has not come for it. */
  upkeep(now = Date.now()): void {
    for (const r of this.store.all("SELECT id FROM circles")) {
      this.store.run("DELETE FROM casts WHERE circle=? AND id<?", String(r.id), now - MESSAGE_TTL_MS);
      this.store.run("DELETE FROM parts WHERE circle=? AND id<?", String(r.id), now - MESSAGE_TTL_MS);
    }
  }

  /** Test hook: as if the object had been evicted. */
  forget(): void {
    for (const c of this.cache.values()) if (c.timer) clearTimeout(c.timer);
    this.cache.clear();
  }
}
