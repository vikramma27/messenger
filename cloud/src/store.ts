// The only persistence of the Home object: SQLite inside the Durable Object, written so
// that few rows change per message (see README: "Rows written").
import { ab, b64, equalBytes, randomId, utf8 } from "./util.ts";
import { errFull, errInvite, errNotFound, errTaken, errTooMany, Fail } from "./errors.ts";
import { migrations } from "./schema.ts";
import { dayOf, keepDay, keptDays, sumsOf, testAccounts, type Day, type Sums } from "./numbers.ts";

export const MAX_DEVICES = 5;
export const MESSAGE_TTL_MS = 30 * 86400000;
export const TOKEN_LIFETIME_MS = 86400000;
export const DAY_MS = 86400000;
const MAX_EC_KEYS = 500;
const MAX_KEM_KEYS = 300;
const DEDUPE_WINDOW_MS = 3600000;
/** How long the count of one sender's messages in a box is used before it is taken again. */
const SHARE_LIFE_MS = 600000;
/** The app's goodbye lives a week, and goes out right before the account is deleted. */
const GOODBYE_TTL_MS = 7 * 86400000;
const GOODBYE_AGE_MS = 600000;
/** Of the halves of one account so many stay, and so many wrong codes may be tried. */
const HALVES = 3;
const HALF_TRIES = 10;
const RECENT_MAX = 20000;
/** The daily allowance is counted in tenths: a message handed straight to a connected phone is one, a stored one is ten. */
const STORED = 10;
/** A big message takes as much of the daily share as several: one for each piece of this size that is begun. */
const PIECE = 8192;
const weight = (e: Envelope): number => STORED * Math.max(1, Math.ceil(e.body.length / PIECE));
/** Days without any contact are made up for, but never more than this at once. */
const DAYS_AT_ONCE = 60;
const TALLY_STEP = 25; // how many messages may be forgotten by the daily count when the object is evicted

interface Tally {
  day: number;
  n: number;
  saved: number;
}

export interface Meter {
  rowsRead: number;
  rowsWritten: number;
  statements: number;
}

type Row = Record<string, SqlStorageValue>;

/** What two people have made of one game so far, seen from one of them. `past` has the last results, the newest at the end: w, l or d. */
export interface Duel {
  with: string;
  kind: string;
  won: number;
  lost: number;
  drawn: number;
  past: string;
}
const duelPast = 20;
const duelOf = (r: Row): Duel => ({ with: str(r.other), kind: str(r.kind), won: int(r.won), lost: int(r.lost), drawn: int(r.drawn), past: str(r.past) });

const words = (s: string): string[] => s.split(" ").filter(Boolean);
/** One phone on the list of a file. */
export const phone = (account: string, device: number | ""): string => `${account.slice(0, 10)}.${device}`;

export interface Prekey {
  id: number;
  key: string;
  sig?: string;
}

export interface NewDevice {
  name: string;
  authKey: Uint8Array;
  registrationId: number;
  signedPreKey: Prekey;
  kyberPreKey: Prekey;
  preKeys: Prekey[];
  kyberPreKeys: Prekey[];
}

export interface Account {
  accountId: string;
  handle: string;
  identityKey: string; // base64
  discoverable: boolean;
  admin: boolean;
}

export interface DeviceInfo {
  id: number;
  name: string;
  created: number;
  seenDay: number;
}

export interface Envelope {
  guid: string;
  to: string;
  device: number;
  registrationId: number;
  kind: string;
  body: Uint8Array;
  ephemeral: boolean;
  ttl: number;
  /** Whether it may wake a sleeping phone: 0 never, 1 yes, 2 urgent (a call). Older apps do not say: 1. */
  wake?: number;
}

export interface Delivery {
  id?: number;
  guid: string;
  from: string;
  fromDevice: number;
  kind: string;
  body: string; // base64
  ts: number;
}

/** An envelope that is handed to a connected phone without being stored first. */
export interface Passed {
  id: number;
  env: Envelope;
}

export interface SendOptions {
  perDay?: number;
  mailQuota?: number;
  /** How many messages may wait for one phone. */
  mailbox?: number;
  /** How many of them may be from one sender. */
  share?: number;
  /** Files of this message: they may go once every phone it was sent to has them. */
  blobs?: string[];
  /** Whether this phone is connected and up to date, so the envelope can go straight to it. */
  live?: (to: string, device: number) => boolean;
}

export interface Mismatch {
  account: string;
  missing?: number[];
  extra?: number[];
  stale?: number[];
  gone?: boolean;
}

export interface BlobRow {
  id: string;
  owner: string;
  size: number;
  complete: boolean;
  created: number;
}

export const prekeyJSON = (k: Prekey): string => JSON.stringify(k.sig ? { id: k.id, key: k.key, sig: k.sig } : { id: k.id, key: k.key });

const str = (v: SqlStorageValue | undefined): string => (typeof v === "string" ? v : "");
const int = (v: SqlStorageValue | undefined): number => (typeof v === "number" ? v : v === null || v === undefined ? 0 : Number(v));
const bytes = (v: SqlStorageValue | undefined): Uint8Array => (v instanceof ArrayBuffer ? new Uint8Array(v) : new Uint8Array(0));

/** Thrown inside a transaction to roll it back when the sender's view of the devices is outdated. */
class Rollback extends Error {}

export class Store {
  readonly meter: Meter = { rowsRead: 0, rowsWritten: 0, statements: 0 };
  private lastMsgId = 0;
  private queueLens = new Map<string, number>();
  private shares = new Map<string, { n: number; at: number }>();
  private tallies = new Map<string, Tally>();
  private accountCount = -1;
  private openDay = 0; // India's day that is being counted now (0: not looked up yet)
  /** Only tests move the clock of the numbers. */
  clockShift = 0;
  private recent = new Map<string, number>(); // what was accepted lately, so a repeated request does nothing

  constructor(
    private readonly storage: DurableObjectStorage,
    private readonly sql: SqlStorage,
  ) {
    this.migrate();
  }

  // ---- plumbing

  all(q: string, ...b: SqlStorageValue[]): Row[] {
    const c = this.sql.exec(q, ...b);
    const rows = c.toArray() as Row[];
    this.meter.rowsRead += c.rowsRead;
    this.meter.rowsWritten += c.rowsWritten;
    this.meter.statements++;
    return rows;
  }

  one(q: string, ...b: SqlStorageValue[]): Row | undefined {
    return this.all(q, ...b)[0];
  }

  run(q: string, ...b: SqlStorageValue[]): void {
    this.all(q, ...b);
  }

  tx<T>(f: () => T): T {
    return this.storage.transactionSync(f);
  }

  private migrate(): void {
    const has = this.sql.exec("SELECT name FROM sqlite_master WHERE type='table' AND name='settings'").toArray().length > 0;
    let v = 0;
    if (has) {
      const r = this.sql.exec("SELECT v FROM settings WHERE k='schema'").toArray()[0];
      v = r ? Number(new TextDecoder().decode(r.v as ArrayBuffer)) : 0;
    }
    if (v > migrations.length) throw new Error(`written by a newer version (schema ${v}, this program knows ${migrations.length})`);
    for (; v < migrations.length; v++) {
      const step = migrations[v]!;
      const next = v + 1;
      this.storage.transactionSync(() => {
        this.sql.exec(step);
        this.sql.exec("INSERT INTO settings(k,v) VALUES('schema',?) ON CONFLICT(k) DO UPDATE SET v=excluded.v", ab(utf8(String(next))));
      });
    }
  }

  // ---- settings

  setting(k: string): Uint8Array | undefined {
    const r = this.one("SELECT v FROM settings WHERE k=?", k);
    return r ? bytes(r.v) : undefined;
  }

  setSetting(k: string, v: Uint8Array): void {
    this.run("INSERT INTO settings(k,v) VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v", k, ab(v));
  }

  // ---- accounts and devices

  countAccounts(): number {
    if (this.accountCount < 0) this.accountCount = int(this.one("SELECT COUNT(*) AS n FROM accounts")!.n);
    return this.accountCount;
  }

  /** Reads an invite without using it up. */
  peekInvite(code: string): { admin: boolean } | undefined {
    if (!code) return undefined;
    const r = this.one("SELECT admin FROM invites WHERE code=? AND expires>? AND uses_left>0", code, Date.now());
    return r ? { admin: int(r.admin) === 1 } : undefined;
  }

  /**
   * Registers an account with its first device. An invite is consumed when given and
   * required when needInvite is set. extra runs inside the same transaction.
   */
  createAccount(a: {
    id: string;
    handle: string;
    identity: Uint8Array;
    recovery: Uint8Array;
    device: NewDevice;
    invite: string;
    needInvite: boolean;
    tokenHash: Uint8Array;
    tokenExpires: number;
    extra?: () => void;
  }): string {
    const id = a.id;
    this.tx(() => {
      let admin = false;
      if (a.needInvite || a.invite) {
        const r = this.one("UPDATE invites SET uses_left=uses_left-1 WHERE code=? AND expires>? AND uses_left>0 RETURNING admin", a.invite, Date.now());
        if (!r) throw errInvite();
        admin = int(r.admin) === 1;
      }
      this.freeHandle(a.handle, "");
      this.run(
        "INSERT INTO accounts(id,handle,identity_key,recovery_key,admin,created) VALUES(?,?,?,?,?,?)",
        id, a.handle, ab(a.identity), ab(a.recovery), admin ? 1 : 0, this.countedNow(),
      );
      this.insertDevice(id, 1, a.device, a.tokenHash, a.tokenExpires);
      a.extra?.();
    });
    if (this.accountCount >= 0) this.accountCount++;
    return id;
  }

  /** The account that this very phone opened with this name, or "". */
  sameSignup(handle: string, identity: Uint8Array, recovery: Uint8Array, authKey: Uint8Array): string {
    const r = this.one("SELECT a.id, a.identity_key, a.recovery_key, d.auth_key FROM accounts a JOIN devices d ON d.account=a.id AND d.id=1 WHERE a.handle=?", handle);
    return r && equalBytes(bytes(r.identity_key), identity) && equalBytes(bytes(r.recovery_key), recovery) && equalBytes(bytes(r.auth_key), authKey) ? str(r.id) : "";
  }

  private freeHandle(handle: string, except: string): void {
    const r = this.one("SELECT COUNT(*) AS n FROM accounts WHERE handle=? AND id<>?", handle, except);
    if (int(r!.n) > 0) throw errTaken();
  }

  private insertDevice(account: string, id: number, d: NewDevice, tokenHash: Uint8Array | null, tokenExpires: number): void {
    this.run(
      "INSERT INTO devices(account,id,name,auth_key,registration_id,signed_prekey,kyber_prekey,token_hash,token_expires,created,seen_day,here_day) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
      account, id, d.name, ab(d.authKey), d.registrationId, prekeyJSON(d.signedPreKey), prekeyJSON(d.kyberPreKey),
      tokenHash ? ab(tokenHash) : null, tokenExpires, Date.now(), Math.floor(Date.now() / DAY_MS), this.countedDay(),
    );
    this.mergePrekeys(account, id, "ec", d.preKeys);
    this.mergePrekeys(account, id, "kem", d.kyberPreKeys);
  }

  /** The one-time keys of a device and kind are one row: a sorted JSON list. Existing ids win. */
  private mergePrekeys(account: string, device: number, kind: "ec" | "kem", add: Prekey[]): void {
    if (add.length === 0) return;
    const r = this.one("SELECT data FROM prekeys WHERE account=? AND device=? AND kind=?", account, device, kind);
    const list: Prekey[] = r ? (JSON.parse(str(r.data)) as Prekey[]) : [];
    const seen = new Set(list.map((k) => k.id));
    for (const k of add) {
      if (!seen.has(k.id)) {
        seen.add(k.id);
        list.push({ id: k.id, key: k.key, ...(k.sig ? { sig: k.sig } : {}) });
      }
    }
    if (list.length > (kind === "ec" ? MAX_EC_KEYS : MAX_KEM_KEYS)) throw new Fail(400, "too_many_keys");
    list.sort((x, y) => x.id - y.id);
    this.run(
      "INSERT INTO prekeys(account,device,kind,data) VALUES(?,?,?,?) ON CONFLICT(account,device,kind) DO UPDATE SET data=excluded.data",
      account, device, kind, JSON.stringify(list),
    );
  }

  /** Adds a device; replace removes all others first. Device ids are never reused. */
  addDevice(account: string, d: NewDevice, replace: boolean, tokenHash: Uint8Array, tokenExpires: number): number {
    return this.tx(() => {
      if (replace) this.removeDevices(account);
      const n = int(this.one("SELECT COUNT(*) AS n FROM devices WHERE account=?", account)!.n);
      if (n >= MAX_DEVICES) throw errTooMany();
      const r = this.one("UPDATE accounts SET next_device=next_device+1 WHERE id=? RETURNING next_device-1 AS id", account);
      if (!r) throw errNotFound();
      const id = int(r.id);
      this.insertDevice(account, id, d, tokenHash, tokenExpires);
      return id;
    });
  }

  private removeDevices(account: string): void {
    const rows = this.all("DELETE FROM devices WHERE account=? RETURNING id", account);
    this.run("DELETE FROM prekeys WHERE account=?", account);
    this.run("DELETE FROM messages WHERE account=?", account);
    this.run("DELETE FROM wake WHERE account=?", account);
    this.run("DELETE FROM seen WHERE account=?", account);
    this.run("DELETE FROM busy WHERE account=?", account);
    for (const r of rows) this.queueLens.delete(`${account}|${int(r.id)}`);
  }

  /** Returns the account, and also the public recovery key (never sent to clients). */
  account(id: string): { a: Account; recovery: Uint8Array } | undefined {
    const r = this.one("SELECT id,handle,identity_key,recovery_key,discoverable,admin FROM accounts WHERE id=?", id);
    if (!r) return undefined;
    return {
      a: { accountId: str(r.id), handle: str(r.handle), identityKey: b64(bytes(r.identity_key)), discoverable: int(r.discoverable) === 1, admin: int(r.admin) === 1 },
      recovery: bytes(r.recovery_key),
    };
  }

  accountByHandle(handle: string): Account | undefined {
    const r = this.one("SELECT id FROM accounts WHERE handle=? AND discoverable=1", handle);
    return r ? this.account(str(r.id))?.a : undefined;
  }

  /** Lets this account be found by a number ([n]: its keyed hash), or no longer. */
  setPhone(account: string, n: Uint8Array | null): void {
    if (!n) return this.run("DELETE FROM phone WHERE account=?", account);
    this.run("INSERT INTO phone(account,n) VALUES(?,?) ON CONFLICT(account) DO UPDATE SET n=excluded.n", account, ab(n));
  }

  hasPhone(account: string): boolean {
    return this.one("SELECT 1 AS x FROM phone WHERE account=?", account) !== undefined;
  }

  /** Counts one more search of this account today. False: that was too many. */
  maySeek(account: string, day: number, most: number): boolean {
    const r = this.one("SELECT day,n FROM sought WHERE account=?", account);
    const n = r && int(r.day) === day ? int(r.n) : 0;
    if (n >= most) return false;
    this.run("INSERT INTO sought(account,day,n) VALUES(?,?,?) ON CONFLICT(account) DO UPDATE SET day=excluded.day, n=excluded.n", account, day, n + 1);
    return true;
  }

  accountsByPhone(n: Uint8Array, but: string): Account[] {
    return this.all("SELECT account FROM phone WHERE n=? AND account<>? ORDER BY account LIMIT 5", ab(n), but).flatMap((r) => this.account(str(r.account))?.a ?? []);
  }

  updateAccount(id: string, handle: string, discoverable: boolean): void {
    this.tx(() => {
      this.freeHandle(handle, id);
      this.run("UPDATE accounts SET handle=?, discoverable=? WHERE id=?", handle, discoverable ? 1 : 0, id);
    });
  }

  /** Removes the account and everything stored for it. Returns the blob ids to remove from the Files objects. */
  deleteAccount(id: string): string[] {
    return this.tx(() => {
      const blobs = this.all("DELETE FROM blobs WHERE owner=? RETURNING id, size", id);
      let freed = 0;
      for (const b of blobs) freed += int(b.size);
      if (freed) this.addBlobBytes(-freed);
      this.run("DELETE FROM blob_day WHERE owner=?", id);
      this.run("DELETE FROM settings WHERE k IN (?,?)", `sent:${id}`, `words:${id}`); // the second: which words of Hushword they have met
      this.tallies.delete(id);
      this.removeDevices(id);
      // Its last word stays: the app says goodbye right before this, with a life of a week and nothing in it, and a contact whose phone
      // is off would otherwise never hear that the account is gone.
      this.run("DELETE FROM messages WHERE sender=? AND NOT (expires-ts=? AND ts>?)", id, GOODBYE_TTL_MS, Date.now() - GOODBYE_AGE_MS);
      this.run("DELETE FROM invites WHERE creator=?", id);
      for (const d of this.duels(id)) this.run("DELETE FROM duels WHERE me=? AND other=? AND kind=?", d.with, id, d.kind);
      this.run("DELETE FROM duels WHERE me=?", id);
      this.dropHalves(id);
      this.run("DELETE FROM phone WHERE account=?", id);
      this.run("DELETE FROM sought WHERE account=?", id);
      this.run("DELETE FROM accounts WHERE id=?", id);
      if (this.accountCount > 0) this.accountCount--;
      return blobs.map((b) => str(b.id));
    });
  }

  devices(account: string): DeviceInfo[] {
    return this.all("SELECT id,name,created,seen_day FROM devices WHERE account=? ORDER BY id", account).map((r) => ({
      id: int(r.id), name: str(r.name), created: int(r.created), seenDay: int(r.seen_day),
    }));
  }

  removeDevice(account: string, id: number): void {
    this.tx(() => {
      const r = this.all("DELETE FROM devices WHERE account=? AND id=? RETURNING id", account, id);
      if (r.length === 0) throw errNotFound();
      this.run("DELETE FROM prekeys WHERE account=? AND device=?", account, id);
      this.run("DELETE FROM messages WHERE account=? AND device=?", account, id);
      this.run("DELETE FROM wake WHERE account=? AND device=?", account, id);
      this.run("DELETE FROM seen WHERE account=? AND device=?", account, id);
      this.run("DELETE FROM busy WHERE account=? AND device=?", account, id);
      this.queueLens.delete(`${account}|${id}`);
    });
  }

  // ---- when somebody last had the app open

  /** Who may know when this person was last here. Nobody: nothing is kept. Written only when it changes. */
  seenBy(account: string, device: number, named: string[]): void {
    const list = named.length > 0 ? ` ${named.join(" ")} ` : "";
    const was = this.one("SELECT named FROM seen WHERE account=? AND device=?", account, device);
    if (list === "") {
      if (was) this.run("DELETE FROM seen WHERE account=?", account); // hidden on one phone, hidden on all
      this.run("DELETE FROM busy WHERE account=?", account);
    } else if (!was) this.run("INSERT INTO seen(account,device,at,named) VALUES(?,?,0,?)", account, device, list);
    else if (str(was.named) !== list) this.run("UPDATE seen SET named=? WHERE account=? AND device=?", list, account, device);
  }

  /** The app has just left the screen of this phone. */
  seenNow(account: string, device: number, at: number): void {
    this.run("UPDATE seen SET at=? WHERE account=? AND device=? AND at<?", at, account, device, at);
  }

  /** When [who] last had the app open, if [asker] may know; 0: not known, or not for them. */
  lastSeen(who: string, asker: string): number {
    let last = 0;
    for (const r of this.all("SELECT at, named FROM seen WHERE account=?", who)) if (str(r.named).includes(` ${asker} `)) last = Math.max(last, int(r.at));
    return last;
  }

  // ---- in another call

  /** The person of this phone is in another call until then; 0: is not, but would say so; below 0: does not let it be known. */
  busyUntil(account: string, device: number, until: number): void {
    if (until < 0) return this.run("DELETE FROM busy WHERE account=? AND device=?", account, device);
    this.run("INSERT INTO busy(account,device,until) VALUES(?,?,?) ON CONFLICT(account,device) DO UPDATE SET until=excluded.until WHERE until<>excluded.until", account, device, until);
  }

  /** The phones of this person that say when their person is in another call. */
  busySayers(account: string): number[] {
    return this.all("SELECT device FROM busy WHERE account=?", account).map((r) => int(r.device));
  }

  /** How much longer [who] is taken to be in another call, in ms; 0: is not. With [asker]: only if they may know when this person was last here. */
  busyFor(who: string, now: number, asker = ""): number {
    const r = this.one("SELECT MAX(until) until FROM busy WHERE account=? AND until>?", who, now);
    const left = r?.until ? int(r.until) - now : 0;
    if (left <= 0 || asker === "") return Math.max(0, left);
    return this.mayKnow(who).includes(asker) ? left : 0;
  }

  /** Whom this person lets know when they were last here. */
  mayKnow(who: string): string[] {
    const all = new Set<string>();
    for (const r of this.all("SELECT named FROM seen WHERE account=?", who)) for (const x of str(r.named).split(" ")) if (x !== "") all.add(x);
    return [...all];
  }

  // ---- wake-up addresses

  wakeAddress(account: string, device: number): string {
    return str(this.one("SELECT address FROM wake WHERE account=? AND device=?", account, device)?.address);
  }

  /** Stores the address; nothing is written when it is the same. */
  setWake(account: string, device: number, address: string): void {
    if (this.wakeAddress(account, device) === address) return;
    if (!this.one("SELECT 1 AS x FROM devices WHERE account=? AND id=?", account, device)) return; // removed while Google was asked
    this.run("INSERT INTO wake(account,device,address,at) VALUES(?,?,?,?) ON CONFLICT(account,device) DO UPDATE SET address=excluded.address, at=excluded.at", account, device, address, Date.now());
  }

  /** Forgets the address; with [only], only if it is still that one (a newer one may have come meanwhile). */
  dropWake(account: string, device: number, only = ""): void {
    if (only) this.run("DELETE FROM wake WHERE account=? AND device=? AND address=?", account, device, only);
    else this.run("DELETE FROM wake WHERE account=? AND device=?", account, device);
  }

  wakeCount(): number {
    return int(this.one("SELECT COUNT(*) AS n FROM wake")!.n);
  }

  authKey(account: string, device: number): Uint8Array | undefined {
    const r = this.one("SELECT auth_key FROM devices WHERE account=? AND id=?", account, device);
    return r ? bytes(r.auth_key) : undefined;
  }

  /** Replaces the device's access token. Only its hash is stored. */
  setToken(account: string, device: number, hash: Uint8Array, expires: number): void {
    this.run("UPDATE devices SET token_hash=?, token_expires=?, seen_day=?, here_day=? WHERE account=? AND id=?", ab(hash), expires, Math.floor(Date.now() / DAY_MS), this.countedDay(), account, device);
  }

  tokenRow(account: string, device: number): { hash: Uint8Array; expires: number; hereDay: number } | undefined {
    const r = this.one("SELECT token_hash, token_expires, here_day FROM devices WHERE account=? AND id=?", account, device);
    if (!r || !(r.token_hash instanceof ArrayBuffer)) return undefined;
    return { hash: new Uint8Array(r.token_hash), expires: int(r.token_expires), hereDay: int(r.here_day) };
  }

  // ---- the owner's numbers (numbers.ts)

  countedNow(): number {
    return Date.now() + this.clockShift;
  }

  /** The day in India that is being counted. It moves on only through turnDay. */
  countedDay(): number {
    if (this.openDay === 0) {
      const v = this.setting("count_day");
      if (v) this.openDay = Number(new TextDecoder().decode(v));
      else {
        const day = dayOf(this.countedNow()); // the first day ever
        this.setSetting("count_day", utf8(String(day)));
        this.openDay = day;
      }
    }
    return this.openDay;
  }

  /**
   * On a new day: keeps the sums of the days that have ended, and says that it did. This has to happen before anything of the new
   * day is written, because a phone's row holds only the last day it was in touch.
   */
  turnDay(): boolean {
    const now = dayOf(this.countedNow());
    const open = this.countedDay();
    if (now <= open) return false;
    this.tx(() => {
      this.setSetting("count_day", utf8(String(now))); // first: when nothing can be written today, nothing is read in vain either
      const all = this.all.bind(this);
      for (let day = Math.max(open, now - DAYS_AT_ONCE); day < now; day++) keepDay(all, day);
    });
    this.openDay = now;
    return true;
  }

  /** This phone is in touch today: written once a day. */
  here(account: string, device: number): void {
    const day = this.countedDay();
    this.run("UPDATE devices SET seen_day=?, here_day=? WHERE account=? AND id=? AND here_day<>?", Math.floor(Date.now() / DAY_MS), day, account, device, day);
  }

  /** What the app on this phone can do. Written down only when it is something else than before. */
  can(account: string, device: number, can: number): void {
    this.run("UPDATE devices SET can=? WHERE account=? AND id=? AND can<>?", can, account, device, can);
  }

  /**
   * Those of [accounts] with a phone whose app cannot do as much as [can]. A phone that was not in touch for thirty days does not count:
   * nothing is kept longer for it, so it has missed what came in between anyway, and it must not stand in everybody's way for ever.
   */
  older(accounts: string[], can: number): string[] {
    const since = this.countedDay() - MESSAGE_TTL_MS / DAY_MS;
    return accounts.filter((a) => this.one("SELECT id FROM devices WHERE account=? AND can<? AND here_day>=? LIMIT 1", a, can, since) !== undefined);
  }

  numbers(): { today: number; now: Sums; days: Day[]; left: number } {
    const all = this.all.bind(this);
    const today = this.countedDay();
    return { today, now: sumsOf(all, today), days: keptDays(all), left: testAccounts(all) };
  }

  // ---- one-time numbers: login nonces and sign-up addresses

  nonceUsed(n: string): boolean {
    return this.one("SELECT 1 AS x FROM used_nonces WHERE n=?", n) !== undefined;
  }

  /** True when n was fresh; it can then never be used again until it is purged. */
  useNonce(n: string, exp: number): boolean {
    if (this.nonceUsed(n)) return false;
    this.run("INSERT INTO used_nonces(n,exp) VALUES(?,?)", n, exp);
    return true;
  }

  signupsToday(addr: string): number {
    const r = this.one("SELECT day,n FROM signups WHERE addr=?", addr);
    return r && int(r.day) === Math.floor(Date.now() / DAY_MS) ? int(r.n) : 0;
  }

  countSignup(addr: string): void {
    const day = Math.floor(Date.now() / DAY_MS);
    this.run(
      "INSERT INTO signups(addr,day,n) VALUES(?,?,1) ON CONFLICT(addr) DO UPDATE SET n=CASE WHEN day=excluded.day THEN n+1 ELSE 1 END, day=excluded.day",
      addr, day,
    );
  }

  // ---- keys

  prekeyCounts(account: string, device: number): { preKeys: number; kyberPreKeys: number } {
    const out = { preKeys: 0, kyberPreKeys: 0 };
    for (const r of this.all("SELECT kind,data FROM prekeys WHERE account=? AND device=?", account, device)) {
      const n = (JSON.parse(str(r.data)) as unknown[]).length;
      if (str(r.kind) === "ec") out.preKeys = n;
      else out.kyberPreKeys = n;
    }
    return out;
  }

  addKeys(account: string, device: number, signed: Prekey | null, kyberLast: Prekey | null, ec: Prekey[], kem: Prekey[]): void {
    this.tx(() => {
      if (signed) this.run("UPDATE devices SET signed_prekey=? WHERE account=? AND id=?", prekeyJSON(signed), account, device);
      if (kyberLast) this.run("UPDATE devices SET kyber_prekey=? WHERE account=? AND id=?", prekeyJSON(kyberLast), account, device);
      this.mergePrekeys(account, device, "ec", ec);
      this.mergePrekeys(account, device, "kem", kem);
    });
  }

  private takePrekey(account: string, device: number, kind: "ec" | "kem"): Prekey | undefined {
    const r = this.one("SELECT data FROM prekeys WHERE account=? AND device=? AND kind=?", account, device, kind);
    if (!r) return undefined;
    const list = JSON.parse(str(r.data)) as Prekey[];
    const k = list.shift();
    if (list.length === 0) this.run("DELETE FROM prekeys WHERE account=? AND device=? AND kind=?", account, device, kind);
    else this.run("UPDATE prekeys SET data=? WHERE account=? AND device=? AND kind=?", JSON.stringify(list), account, device, kind);
    return k;
  }

  accountExists(id: string): boolean {
    return !!this.one("SELECT 1 AS x FROM accounts WHERE id=?", id);
  }

  /** One prekey bundle per device (except skip); the one-time keys are used up. */
  bundles(account: string, skip: number, only: number[]): { identityKey: string; devices: unknown[] } {
    return this.tx(() => {
      const a = this.one("SELECT identity_key FROM accounts WHERE id=?", account);
      if (!a) throw errNotFound();
      let rows = this.all("SELECT id,registration_id,signed_prekey,kyber_prekey FROM devices WHERE account=? AND id<>? ORDER BY id", account, skip);
      if (only.length > 0) rows = rows.filter((r) => only.includes(int(r.id)));
      const out: unknown[] = [];
      for (const r of rows) {
        const device = int(r.id);
        const b: Record<string, unknown> = {
          device, registrationId: int(r.registration_id),
          signedPreKey: JSON.parse(str(r.signed_prekey)), kyberPreKey: JSON.parse(str(r.kyber_prekey)),
        };
        const ec = this.takePrekey(account, device, "ec");
        const kem = this.takePrekey(account, device, "kem");
        if (ec) b.preKey = ec;
        if (kem) b.kyberPreKey = kem;
        out.push(b);
      }
      return { identityKey: b64(bytes(a.identity_key)), devices: out };
    });
  }

  // ---- mailbox

  private queueLen(account: string, device: number): number {
    const k = `${account}|${device}`;
    let n = this.queueLens.get(k);
    if (n === undefined) {
      n = int(this.one("SELECT COUNT(*) AS n FROM messages WHERE account=? AND device=?", account, device)!.n);
      this.queueLens.set(k, n);
    }
    return n;
  }

  /** How many of the messages that wait for this phone are from [sender]. Asked only when the box is well filled, and counted at most once in a while. */
  private share(account: string, device: number, sender: string): number {
    const k = `${account}|${device}|${sender}`;
    const now = Date.now();
    let s = this.shares.get(k);
    if (!s || now - s.at > SHARE_LIFE_MS) {
      if (this.shares.size > 5_000) this.shares.clear();
      s = { n: int(this.one("SELECT COUNT(*) AS n FROM messages WHERE account=? AND device=? AND sender=?", account, device, sender)!.n), at: now };
      this.shares.set(k, s);
    }
    return s.n;
  }

  /** The time of the last message: see enqueue. */
  private lastTs = 0;

  /** Ids grow with time, so no index is needed to keep a queue in order and ids are never reused. */
  private nextMessageId(account: string, device: number): number {
    const m = this.one("SELECT MAX(id) AS m FROM messages WHERE account=? AND device=?", account, device);
    const id = Math.max(Date.now() * 1000, this.lastMsgId + 1, int(m?.m) + 1);
    this.lastMsgId = id;
    return id;
  }

  /** What an account has had stored today. Kept in memory and written down now and then, so counting costs next to nothing. */
  private sentToday(account: string): Tally {
    const day = Math.floor(Date.now() / DAY_MS);
    let t = this.tallies.get(account);
    if (!t) {
      const [d = 0, n = 0] = new TextDecoder().decode(this.setting(`sent:${account}`) ?? new Uint8Array()).split("|").map(Number);
      t = { day: d, n, saved: n };
      this.tallies.set(account, t);
    }
    if (t.day !== day) {
      t.day = day;
      t.n = t.saved = 0;
    }
    return t;
  }

  private countSent(account: string, t: Tally, n: number): void {
    t.n += n;
    if (t.n - t.saved < TALLY_STEP * STORED) return;
    t.saved = t.n;
    this.setSetting(`sent:${account}`, utf8(`${t.day}|${t.n}`));
  }

  /** One change that this account causes besides messages (a move in a game, new keys, a file): it counts like a stored message. */
  spend(account: string, perDay: number): void {
    const t = this.sentToday(account);
    if (t.n + STORED > perDay * STORED) throw errFull();
    this.countSent(account, t, STORED);
  }

  mark(sender: string, senderDevice: number, e: Envelope): string {
    return `${sender}|${senderDevice}|${e.to}|${e.device}|${e.guid}`;
  }

  /**
   * Takes all envelopes or none; a non-empty mismatch means none. Those for phones that are
   * connected and up to date come back in passed and are not stored: the caller hands them over
   * and gives the ones that were not confirmed to keep().
   */
  enqueue(sender: string, senderDevice: number, envs: Envelope[], opt: SendOptions = {}): { mismatch: Mismatch[]; ts: number; passed: Passed[] } {
    const { perDay = Infinity, mailQuota = Infinity, mailbox = Infinity, share = Infinity, blobs = [], live = () => false } = opt;
    // Every message has a time of its own: by it the phones decide which of two changes of a group came first, and two in the same
    // millisecond had the same one. Each of the two phones then took its own for the first.
    const ts = (this.lastTs = Math.max(Date.now(), this.lastTs + 1));
    const added = new Map<string, number>();
    const passed: Passed[] = [];
    const taken: Envelope[] = [];
    const known: number[] = []; // when this very message came the first time
    const reached = new Set<string>(); // the accounts of which at least one phone gets it, or has it already
    let units = 0; // what the stored ones take of the sender's day
    const mis: Mismatch[] = [];
    for (const [k, at] of this.recent) {
      if (at > ts - DEDUPE_WINDOW_MS && this.recent.size <= RECENT_MAX) break; // oldest first
      this.recent.delete(k);
    }
    try {
      this.tx(() => {
        const order: string[] = [];
        const by = new Map<string, Map<number, number>>();
        for (const e of envs) {
          let m = by.get(e.to);
          if (!m) {
            m = new Map();
            by.set(e.to, m);
            order.push(e.to);
          }
          m.set(e.device, e.registrationId);
        }
        for (const acct of order) {
          const m = this.compareDevices(acct, by.get(acct)!, acct === sender, senderDevice);
          if (m) mis.push(m);
        }
        if (mis.length > 0) throw new Rollback();
        const today = envs.some((e) => !e.ephemeral) ? this.sentToday(sender).n : 0;
        for (const e of envs) {
          if (e.ephemeral) continue;
          const before = this.recent.get(this.mark(sender, senderDevice, e));
          if (before !== undefined) {
            known.push(before);
            reached.add(e.to);
            continue;
          }
          const waiting = this.queueLen(e.to, e.device) + (added.get(`${e.to}|${e.device}`) ?? 0);
          if (waiting === 0 && live(e.to, e.device)) {
            if (today + units + passed.length + 1 > perDay * STORED) throw errFull();
            passed.push({ id: this.nextMessageId(e.to, e.device), env: e });
            taken.push(e);
            reached.add(e.to);
            continue;
          }
          // A phone that has not come for weeks has its box full: it alone is left out. Everybody else still gets the message.
          if (waiting >= mailbox) continue;
          // Nor may one sender fill it, so that what others write to this phone finds no room: a share of it at most.
          if (waiting >= share && e.to !== sender && this.share(e.to, e.device, sender) + (added.get(`${e.to}|${e.device}`) ?? 0) >= share) continue;
          units += weight(e);
          if (today + units + passed.length > perDay * STORED || this.sql.databaseSize > mailQuota) throw errFull();
          // A repeated guid is a retry after a lost answer: keep the first copy (looked for in the last hour).
          const dup = this.one(
            "SELECT ts FROM messages WHERE account=? AND device=? AND id>? AND sender=? AND sender_device=? AND guid=? LIMIT 1",
            e.to, e.device, (ts - DEDUPE_WINDOW_MS) * 1000, sender, senderDevice, e.guid,
          );
          reached.add(e.to);
          if (dup) {
            known.push(Number(dup.ts));
            units -= weight(e);
            continue;
          }
          this.insertMessage(sender, senderDevice, this.nextMessageId(e.to, e.device), e, ts);
          taken.push(e);
          const k = `${e.to}|${e.device}`;
          added.set(k, (added.get(k) ?? 0) + 1);
        }
        // Nobody but perhaps a phone of the sender would get it: then it is not sent, and the sender hears so.
        const to = [...new Set(envs.filter((e) => !e.ephemeral).map((e) => e.to))];
        const others = to.filter((x) => x !== sender);
        if (to.length > 0 && !(others.length > 0 ? others : to).some((x) => reached.has(x))) throw errFull();
        if (taken.length > 0) for (const id of blobs) {
          const r = this.one("SELECT due FROM blobs WHERE id=? AND owner=?", id, sender);
          if (r) this.run("UPDATE blobs SET due=? WHERE id=?", [...new Set([...words(str(r.due)), ...taken.map((e) => phone(e.to, e.device))])].join(" "), id);
        }
      });
    } catch (e) {
      if (e instanceof Rollback) return { mismatch: mis, ts, passed: [] };
      throw e;
    }
    this.countKept(sender, added, units + passed.length);
    const straight = new Set(passed.map((p) => p.env));
    this.remember(sender, senderDevice, taken.filter((e) => !straight.has(e)), ts); // the others once they are safe
    // After a lost answer the sender hears the time the others were given: two phones that put changes in order by it agree.
    return { mismatch: [], ts: Math.min(ts, ...known), passed };
  }

  private insertMessage(sender: string, senderDevice: number, id: number, e: Envelope, ts: number): void {
    let ttl = MESSAGE_TTL_MS;
    if (e.ttl > 0 && e.ttl * 1000 < ttl) ttl = e.ttl * 1000;
    this.run(
      "INSERT INTO messages(account,device,id,sender,sender_device,guid,kind,body,ts,expires) VALUES(?,?,?,?,?,?,?,?,?,?)",
      e.to, e.device, id, sender, senderDevice, e.guid, e.kind, ab(e.body), ts, ts + ttl,
    );
  }

  /** [n]: what it takes of the sender's day. */
  private countKept(sender: string, added: Map<string, number>, n: number): void {
    if (n > 0) this.countSent(sender, this.sentToday(sender), n);
    for (const [k, x] of added) {
      const have = this.queueLens.get(k);
      if (have !== undefined) this.queueLens.set(k, have + x);
      const s = this.shares.get(`${k}|${sender}`);
      if (s) s.n += x;
    }
  }

  /** Remembers what was stored or has reached a connected phone, so that the same request sent again does nothing. */
  remember(sender: string, senderDevice: number, list: Envelope[], ts: number): void {
    for (const e of list) this.recent.set(this.mark(sender, senderDevice, e), ts);
  }

  /** Stores what a connected phone did not confirm in time. The id stays, so a late confirmation still removes it. */
  keep(sender: string, senderDevice: number, list: Passed[], ts: number): void {
    const added = new Map<string, number>();
    let units = 0;
    this.tx(() => {
      for (const { id, env } of list) {
        if (!this.one("SELECT 1 AS x FROM devices WHERE account=? AND id=?", env.to, env.device)) continue; // removed meanwhile
        this.insertMessage(sender, senderDevice, id, env, ts);
        units += weight(env);
        const k = `${env.to}|${env.device}`;
        added.set(k, (added.get(k) ?? 0) + 1);
      }
    });
    this.countKept(sender, added, units);
  }

  /** Takes away what ran out of time while it waited for this phone, and counts anew. */
  sweep(account: string, device: number): void {
    this.run("DELETE FROM messages WHERE account=? AND device=? AND expires<=?", account, device, Date.now());
    this.queueLens.delete(`${account}|${device}`);
  }

  /** How many messages wait for this phone. */
  waiting(account: string, device: number): number {
    return this.queueLen(account, device);
  }

  private compareDevices(acct: string, got: Map<number, number>, self: boolean, senderDevice: number): Mismatch | null {
    const have = new Map<number, number>();
    for (const r of this.all("SELECT id,registration_id FROM devices WHERE account=?", acct)) {
      const id = int(r.id);
      if (!(self && id === senderDevice)) have.set(id, int(r.registration_id));
    }
    const missing: number[] = [];
    const stale: number[] = [];
    const extra: number[] = [];
    for (const [id, reg] of have) {
      const g = got.get(id);
      if (g === undefined) missing.push(id);
      else if (g !== reg) stale.push(id);
    }
    for (const id of got.keys()) if (!have.has(id)) extra.push(id);
    const gone = have.size === 0 && !self;
    if (!gone && missing.length + stale.length + extra.length === 0) return null;
    const asc = (a: number[]): number[] => a.sort((x, y) => x - y);
    const m: Mismatch = { account: acct };
    if (missing.length) m.missing = asc(missing);
    if (extra.length) m.extra = asc(extra);
    if (stale.length) m.stale = asc(stale);
    if (gone) m.gone = true;
    return m;
  }

  pending(account: string, device: number, after: number, limit: number): { d: Delivery; size: number }[] {
    return this.all(
      "SELECT id,guid,sender,sender_device,kind,body,ts FROM messages WHERE account=? AND device=? AND id>? AND expires>? ORDER BY id LIMIT ?",
      account, device, after, Date.now(), limit,
    ).map((r) => {
      const body = bytes(r.body);
      return {
        size: body.length,
        d: { id: int(r.id), guid: str(r.guid), from: str(r.sender), fromDevice: int(r.sender_device), kind: str(r.kind), body: b64(body), ts: int(r.ts) },
      };
    });
  }

  /** Acknowledged messages are deleted: the server keeps nothing it no longer needs. */
  ack(account: string, device: number, ids: number[]): void {
    // At most 90 bound values per statement (the platform allows 100).
    for (let i = 0; i < ids.length; i += 90) {
      const part = ids.slice(i, i + 90);
      const rows = this.all(`DELETE FROM messages WHERE account=? AND device=? AND id IN (${part.map(() => "?").join(",")}) RETURNING id`, account, device, ...part);
      const k = `${account}|${device}`;
      const n = this.queueLens.get(k);
      if (n !== undefined) this.queueLens.set(k, Math.max(0, n - rows.length));
    }
  }

  // ---- blobs (the bytes live in the Files objects; this is the ledger)

  blobBytes(): number {
    const v = this.setting("blob_bytes");
    return v ? Number(new TextDecoder().decode(v)) : 0;
  }

  private addBlobBytes(d: number): void {
    this.setSetting("blob_bytes", utf8(String(Math.max(0, this.blobBytes() + d))));
  }

  /** Reserves space for a new file. quota_exceeded over the daily allowance or the total quota. */
  createBlob(owner: string, size: number, dailyLimit: number, totalQuota: number, due = ""): string {
    return this.tx(() => {
      // Nobody may fill the store alone: a quarter of it is the most one account can hold.
      if (int(this.one("SELECT COALESCE(SUM(size),0) AS n FROM blobs WHERE owner=?", owner)!.n) + size > Math.max(totalQuota / 4, size)) throw errFull();
      const day = Math.floor(Date.now() / DAY_MS);
      const r = this.one("SELECT day,bytes FROM blob_day WHERE owner=?", owner);
      const used = r && int(r.day) === day ? int(r.bytes) : 0;
      if (used + size > dailyLimit) throw errFull();
      if (this.blobBytes() + size > totalQuota) throw errFull();
      const id = randomId(24);
      this.run("INSERT INTO blobs(id,owner,size,created,due) VALUES(?,?,?,?,?)", id, owner, size, Date.now(), due);
      this.run("INSERT INTO blob_day(owner,day,bytes) VALUES(?,?,?) ON CONFLICT(owner) DO UPDATE SET day=excluded.day, bytes=excluded.bytes", owner, day, used + size);
      this.addBlobBytes(size);
      return id;
    });
  }

  blob(id: string): BlobRow | undefined {
    const r = this.one("SELECT id,owner,size,complete,created FROM blobs WHERE id=?", id);
    return r ? { id: str(r.id), owner: str(r.owner), size: int(r.size), complete: int(r.complete) === 1, created: int(r.created) } : undefined;
  }

  markBlobComplete(id: string): void {
    this.run("UPDATE blobs SET complete=1 WHERE id=? AND complete=0", id);
  }

  deleteBlob(id: string, size: number): void {
    const r = this.all("DELETE FROM blobs WHERE id=? RETURNING id", id);
    if (r.length) this.addBlobBytes(-size);
  }

  /** A phone needs these files no longer. Returns those that nobody else waits for: they are off the ledger and their bytes can go. */
  gotBlobs(account: string, device: number, ids: string[]): string[] {
    const me = phone(account, device);
    return this.tx(() => ids.filter((id) => {
      const r = this.one("SELECT size,due FROM blobs WHERE id=?", id);
      return r !== undefined && this.excuse(id, r, (p) => p !== me);
    }));
  }

  /** Phones that were removed will never fetch what waits for them. Returns the files that nobody else waits for. */
  phonesGone(account: string): string[] {
    const here = new Set(this.devices(account).map((d) => phone(account, d.id)));
    const mine = phone(account, "");
    return this.tx(() => this.all("SELECT id,size,due FROM blobs WHERE instr(due,?)>0", mine)
      .filter((r) => this.excuse(str(r.id), r, (p) => !p.startsWith(mine) || here.has(p))).map((r) => str(r.id)));
  }

  /** Leaves only some phones on the list of a file. True when that emptied it and the file is off the ledger. */
  private excuse(id: string, r: Record<string, SqlStorageValue>, stays: (phone: string) => boolean): boolean {
    const due = words(str(r.due));
    const left = due.filter(stays);
    if (left.length === due.length) return false;
    if (left.length === 0) this.deleteBlob(id, int(r.size));
    else this.run("UPDATE blobs SET due=? WHERE id=?", left.join(" "), id);
    return left.length === 0;
  }

  /** The owner takes files back, for example with a message deleted for everybody. */
  dropBlobs(owner: string, ids: string[]): string[] {
    return this.tx(() => ids.filter((id) => {
      const b = this.blob(id);
      if (!b || b.owner !== owner) return false;
      this.deleteBlob(id, b.size);
      return true;
    }));
  }

  // ---- invites

  createInvite(creator: string, uses: number, admin: boolean, lifeMs: number): string {
    const code = randomId(12);
    this.run("INSERT INTO invites(code,creator,uses_left,admin,expires) VALUES(?,NULLIF(?,''),?,?,?)", code, creator, uses, admin ? 1 : 0, Date.now() + lifeMs);
    return code;
  }

  // ---- rooms

  saveRoom(id: string, data: string): void {
    this.run("INSERT INTO rooms(id,data,updated) VALUES(?,?,?) ON CONFLICT(id) DO UPDATE SET data=excluded.data, updated=excluded.updated", id, data, Date.now());
  }

  deleteRoom(id: string): void {
    this.run("DELETE FROM rooms WHERE id=?", id);
  }

  /** Counts one finished game between two people. `how` is told from the first one's side. */
  addDuel(me: string, other: string, kind: string, how: "w" | "l" | "d"): void {
    const add = (a: string, b: string, h: string): void =>
      this.run(
        `INSERT INTO duels(me,other,kind,won,lost,drawn,past,at) VALUES(?,?,?,?,?,?,?,?)
         ON CONFLICT(me,other,kind) DO UPDATE SET won=won+excluded.won, lost=lost+excluded.lost, drawn=drawn+excluded.drawn, past=substr(past||excluded.past,-${duelPast}), at=excluded.at`,
        a, b, kind, h === "w" ? 1 : 0, h === "l" ? 1 : 0, h === "d" ? 1 : 0, h, Date.now(),
      );
    add(me, other, how);
    add(other, me, how === "w" ? "l" : how === "l" ? "w" : "d");
  }

  duel(me: string, other: string, kind: string): Duel | null {
    const r = this.one("SELECT other,kind,won,lost,drawn,past FROM duels WHERE me=? AND other=? AND kind=?", me, other, kind);
    return r ? duelOf(r) : null;
  }

  duels(me: string): Duel[] {
    return this.all("SELECT other,kind,won,lost,drawn,past FROM duels WHERE me=?", me).map(duelOf);
  }

  rooms(): string[] {
    return this.all("SELECT data FROM rooms").map((r) => str(r.data));
  }

  // ---- pairing boxes

  pairCreate(id: string): void {
    this.run("INSERT INTO pairs(id,made) VALUES(?,?)", id, Date.now());
  }

  pairGet(id: string, lifeMs: number): { new?: Uint8Array; old?: Uint8Array } | undefined {
    const r = this.one("SELECT made,new_note,old_note FROM pairs WHERE id=?", id);
    if (!r || Date.now() - int(r.made) > lifeMs) return undefined;
    const out: { new?: Uint8Array; old?: Uint8Array } = {};
    if (r.new_note instanceof ArrayBuffer) out.new = new Uint8Array(r.new_note);
    if (r.old_note instanceof ArrayBuffer) out.old = new Uint8Array(r.old_note);
    return out;
  }

  /** Only a box in which a new phone waits for its answer. False: there is none, or its time is over. */
  pairKeep(id: string, lifeMs: number): boolean {
    const now = Date.now();
    return this.all("UPDATE pairs SET made=? WHERE id=? AND made>=? AND new_note IS NOT NULL AND old_note IS NULL RETURNING id", now, id, now - lifeMs).length > 0;
  }

  pairPut(id: string, slot: "new" | "old", note: Uint8Array): void {
    this.run(`UPDATE pairs SET ${slot}_note=? WHERE id=?`, ab(note), id);
  }

  // ---- halves: what opens the copy a person keeps in their own cloud, together with their code

  /** The newest few of an account stay: a new code counts only once the phone has written it down beside the copy. */
  putHalf(id: string, account: string, proof: Uint8Array, half: Uint8Array): void {
    this.tx(() => {
      const now = Math.max(Date.now(), int(this.one("SELECT COALESCE(MAX(at),0) AS n FROM halves WHERE account=?", account)!.n) + 1);
      this.run("INSERT INTO halves(id,account,proof,half,at) VALUES(?,?,?,?,?)", id, account, ab(proof), ab(half), now);
      this.run("DELETE FROM halves WHERE account=? AND id NOT IN (SELECT id FROM halves WHERE account=? ORDER BY at DESC LIMIT ?)", account, account, HALVES);
    });
  }

  /** How many tries are left, for the phone that made it. Null: it is gone. */
  halfLeft(id: string, account: string): number | null {
    const r = this.one("SELECT wrong FROM halves WHERE id=? AND account=?", id, account);
    return r ? HALF_TRIES - int(r.wrong) : null;
  }

  /**
   * The half for the right proof. A wrong one is counted before anything is said about it, and the last wrong one takes the half away
   * for good: a code has six digits only, and nobody may try them all.
   */
  openHalf(id: string, proof: Uint8Array): { half: Uint8Array } | { left: number } | null {
    return this.tx(() => {
      const r = this.one("SELECT proof,half,wrong FROM halves WHERE id=?", id);
      if (!r) return null;
      if (equalBytes(bytes(r.proof), proof)) {
        if (int(r.wrong) > 0) this.run("UPDATE halves SET wrong=0 WHERE id=?", id);
        return { half: bytes(r.half) };
      }
      const left = HALF_TRIES - int(r.wrong) - 1;
      if (left <= 0) this.run("DELETE FROM halves WHERE id=?", id);
      else this.run("UPDATE halves SET wrong=wrong+1 WHERE id=?", id);
      return { left: Math.max(0, left) };
    });
  }

  /** [id] empty: all of the account, except [but]. */
  dropHalves(account: string, id = "", but = ""): void {
    if (id) this.run("DELETE FROM halves WHERE id=? AND account=?", id, account);
    else this.run("DELETE FROM halves WHERE account=? AND id<>?", account, but);
  }

  // ---- upkeep

  /** Removes what has expired. The file objects expire their bytes by the same rule on their own. */
  upkeep(blobLifeMs: number, pairLifeMs: number, now = Date.now()): void {
    this.tx(() => {
      this.run("DELETE FROM messages WHERE expires<?", now);
      this.run("DELETE FROM invites WHERE expires<? OR uses_left<1", now);
      this.run("DELETE FROM used_nonces WHERE exp<?", now);
      this.run("DELETE FROM signups WHERE day<?", Math.floor(now / DAY_MS) - 1);
      this.run("DELETE FROM blob_day WHERE day<?", Math.floor(now / DAY_MS) - 1);
      this.run("DELETE FROM settings WHERE k LIKE 'sent:%' AND CAST(CAST(v AS TEXT) AS INTEGER)<?", Math.floor(now / DAY_MS));
      this.tallies.clear();
      this.run("DELETE FROM pairs WHERE made<?", now - pairLifeMs - 60000);
      const gone = this.all("DELETE FROM blobs WHERE created<? OR (complete=0 AND created<?) RETURNING size", now - blobLifeMs, now - 2 * DAY_MS);
      let freed = 0;
      for (const b of gone) freed += int(b.size);
      if (freed) this.addBlobBytes(-freed);
    });
    this.queueLens.clear();
    this.shares.clear();
  }

  stats(): { accounts: number; devices: number; queued: number; blobs: number; blobBytes: number; rooms: number } {
    const r = this.one(
      `SELECT (SELECT COUNT(*) FROM accounts) AS a, (SELECT COUNT(*) FROM devices) AS d, (SELECT COUNT(*) FROM messages) AS m,
        (SELECT COUNT(*) FROM blobs) AS b, (SELECT COUNT(*) FROM rooms) AS r`,
    )!;
    return { accounts: int(r.a), devices: int(r.d), queued: int(r.m), blobs: int(r.b), blobBytes: this.blobBytes(), rooms: int(r.r) };
  }

  listAccounts(): { accountId: string; handle: string; admin: boolean; created: number; devices: number }[] {
    return this.all("SELECT a.id,a.handle,a.admin,a.created,(SELECT COUNT(*) FROM devices d WHERE d.account=a.id) AS n FROM accounts a ORDER BY a.created").map((r) => ({
      accountId: str(r.id), handle: str(r.handle), admin: int(r.admin) === 1, created: int(r.created), devices: int(r.n),
    }));
  }

  accountIdByHandle(handle: string): string | undefined {
    const r = this.one("SELECT id FROM accounts WHERE handle=?", handle);
    return r ? str(r.id) : undefined;
  }

  /** Test hook: forget caches, as a restart of the object would. */
  forgetMemory(): void {
    this.queueLens.clear();
    this.shares.clear();
    this.tallies.clear();
    this.accountCount = -1;
    this.openDay = 0;
    this.lastMsgId = 0;
    this.recent.clear();
  }
}
