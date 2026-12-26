// Relays for calls between phones that cannot reach each other directly. STUN is always offered. Every relay is optional: without its
// secrets it is not offered. The order: ExpressTURN (1,000 GB a month free; one fixed name and password), Cloudflare Realtime, and as a
// small reserve only for calls that speak, Metered (500 MB a month). Each is counted and stops at its own monthly ceiling.
import type { Config, Env } from "./config.ts";
import type { Store } from "./store.ts";
import { utf8 } from "./util.ts";
import { fault } from "./log.ts";
import { EXPRESS_URLS, TURN_ENDPOINT } from "./checks.ts";

/** One user name and one credential for the whole list: that is what the installed apps (1.1.0 and older) read. */
export interface TurnAnswer {
  urls: string[];
  username: string;
  credential: string;
  ttl: number;
}

interface Cached {
  at: number;
  answer: TurnAnswer;
}

/** A credential of the reserve, made ahead of the calls: a new one takes up to two minutes until it works. */
interface Ready {
  at: number;
  urls: string[];
  username: string;
  credential: string;
}

/** Metered ends a credential on the minute, also in the middle of a call: each lives two days, and on every new day there is a new one. */
const RESERVE_LIFE_MS = 2 * 86400000;
const RESERVE_FRESH_MS = 20 * 3600000;
/** The older one is given out until then, while a new one is being made. */
const RESERVE_LAST_MS = 1.5 * 86400000;
const RESERVE_TRY_MS = 10 * 60000;
const RESERVE_LOOK_MS = 30 * 60000;
/** No more once so much of the reserve's month is used up. */
const RESERVE_FULL = 0.9;

const month = (): string => new Date().toISOString().slice(0, 7);
const text = (v: Uint8Array | undefined): string => (v ? new TextDecoder().decode(v) : "");

/** How often a relay was handed out this month, kept in storage: "YYYY-MM:count". */
function grants(store: Store, key: string): { month: string; count: number } {
  const [m, n] = text(store.setting(key)).split(":");
  return m === month() ? { month: m, count: Number(n) || 0 } : { month: month(), count: 0 };
}

/** Counted before it is given out, so a crash can only make the ceiling stricter. */
function count(store: Store, key: string, by = 1): void {
  const g = grants(store, key);
  store.setSetting(key, utf8(`${g.month}:${Math.max(0, g.count + by)}`));
}

export const turnGrants = (store: Store) => grants(store, "turn_grants");
export const expressGrants = (store: Store) => grants(store, "express_grants");
export const reserveGrants = (store: Store) => grants(store, "reserve_grants");

const expressOpen = (env: Env, cfg: Config, store: Store): boolean =>
  Boolean(env.EXPRESSTURN_USERNAME && env.EXPRESSTURN_PASSWORD) && expressGrants(store).count < cfg.expressMonthlyGrants;
const cloudflareOpen = (env: Env, cfg: Config, store: Store): boolean =>
  Boolean(env.TURN_KEY_ID && env.TURN_KEY_TOKEN) && turnGrants(store).count < cfg.turnMonthlyGrants;

/** Whether a relay for every kind of call can be handed out now: its secrets are set and the month's ceiling is not reached. */
export function relayOpen(env: Env, cfg: Config, store: Store): boolean {
  return expressOpen(env, cfg, store) || cloudflareOpen(env, cfg, store);
}

export class TurnSource {
  private cache = new Map<string, Cached>();
  private reserves = new Map<string, number>();
  private making: Promise<Ready | null> | null = null;
  private triedAt = 0;
  private looked = { at: 0, full: false };

  constructor(
    private readonly env: Env,
    private readonly cfg: Config,
    private readonly store: Store,
    private readonly later: (p: Promise<unknown>) => void = () => undefined,
  ) {}

  forget(): void {
    this.cache.clear();
    this.reserves.clear();
  }

  private stun(): TurnAnswer {
    return { urls: [...this.cfg.stunUrls], username: "", credential: "", ttl: 0 };
  }

  async credentials(account: string): Promise<TurnAnswer> {
    this.prepare();
    const hit = this.cache.get(account);
    if (hit && Date.now() - hit.at < (this.cfg.turnTtlSeconds * 1000) / 2) return hit.answer; // the same credential serves several calls
    if (expressOpen(this.env, this.cfg, this.store)) {
      count(this.store, "express_grants");
      return this.keep(account, { urls: [...this.stun().urls, ...EXPRESS_URLS], username: this.env.EXPRESSTURN_USERNAME!, credential: this.env.EXPRESSTURN_PASSWORD!, ttl: this.cfg.turnTtlSeconds });
    }
    return this.cloudflare(account);
  }

  private keep(account: string, answer: TurnAnswer): TurnAnswer {
    this.cache.set(account, { at: Date.now(), answer });
    return answer;
  }

  private async cloudflare(account: string): Promise<TurnAnswer> {
    const stun = this.stun();
    if (!cloudflareOpen(this.env, this.cfg, this.store)) return stun;
    const ttl = this.cfg.turnTtlSeconds;
    const g = turnGrants(this.store);
    count(this.store, "turn_grants");
    try {
      const res = await fetch(TURN_ENDPOINT(this.env.TURN_KEY_ID!), {
        method: "POST",
        headers: { Authorization: `Bearer ${this.env.TURN_KEY_TOKEN}`, "Content-Type": "application/json" },
        body: JSON.stringify({ ttl }),
      });
      if (!res.ok) {
        // Refused: nothing was handed out, so it does not count. A wrong key would otherwise use up the month, also after it was repaired.
        if (res.status >= 400 && res.status < 500 && turnGrants(this.store).month === g.month) count(this.store, "turn_grants", -1);
        return this.refused(String(res.status), stun);
      }
      const j = (await res.json()) as { iceServers?: { urls?: string | string[]; username?: string; credential?: string }[] };
      const urls = [...stun.urls];
      let username = "";
      let credential = "";
      for (const s of j.iceServers ?? []) {
        for (const u of Array.isArray(s.urls) ? s.urls : s.urls ? [s.urls] : []) if (!urls.includes(u)) urls.push(u);
        if (s.username && s.credential) {
          username = s.username;
          credential = s.credential;
        }
      }
      if (!username) return this.refused("no credential", stun);
      this.store.setSetting("turn_fault", utf8(""));
      return this.keep(account, { urls, username, credential, ttl });
    } catch (e) {
      fault("relay", e);
      return this.refused("no answer", stun);
    }
  }

  // ---- the reserve, only for calls that speak

  /** Asked for by a phone whose voice call found no way, not even through the first relay. */
  async reserve(account: string): Promise<TurnAnswer> {
    const stun = this.stun();
    if (!this.reserveSet() || (await this.full())) return stun;
    const had = this.reserves.get(account) ?? 0;
    const again = Date.now() - had < (this.cfg.turnTtlSeconds * 1000) / 2;
    if (!again && reserveGrants(this.store).count >= this.cfg.reserveMonthlyGrants) return stun;
    const r = await this.ready();
    if (!r) return stun;
    if (!again) {
      count(this.store, "reserve_grants");
      this.reserves.set(account, Date.now());
    }
    return { urls: [...stun.urls, ...r.urls], username: r.username, credential: r.credential, ttl: Math.floor((r.at + RESERVE_LIFE_MS - Date.now()) / 1000) };
  }

  private reserveSet(): boolean {
    return Boolean(this.env.METERED_SECRET_KEY && this.cfg.meteredHost);
  }

  private stored(): Ready | null {
    try {
      const r = JSON.parse(text(this.store.setting("reserve_ready")) || "null") as Ready | null;
      return r && r.username && r.credential && r.urls?.length && Date.now() - r.at < RESERVE_LAST_MS ? r : null;
    } catch {
      return null;
    }
  }

  /** On every new day, and whenever a call begins: so the reserve can be used some minutes later. */
  prepare(): void {
    if (!this.reserveSet()) return;
    const r = this.stored();
    if (!r || Date.now() - r.at > RESERVE_FRESH_MS) this.later(this.make());
  }

  private async ready(): Promise<Ready | null> {
    const r = this.stored();
    if (r && Date.now() - r.at <= RESERVE_FRESH_MS) return r;
    if (r) {
      this.later(this.make()); // still good for half a day: nobody waits for the new one
      return r;
    }
    return this.make();
  }

  private make(): Promise<Ready | null> {
    if (this.making) return this.making;
    if (Date.now() - this.triedAt < RESERVE_TRY_MS) return Promise.resolve(this.stored());
    this.triedAt = Date.now();
    this.making = this.made().finally(() => (this.making = null));
    return this.making;
  }

  private async made(): Promise<Ready | null> {
    try {
      const res = await fetch(this.metered("credential"), {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ expiryInSeconds: RESERVE_LIFE_MS / 1000, label: "calls" }),
      });
      const j = (res.ok ? await res.json() : {}) as { apiKey?: string };
      // Its list says where its relays stand and with which name and password. A call went through with these (tried on 27 December 2026); those of the first answer are not proven.
      const list = j.apiKey ? await fetch(this.metered("credentials", "apiKey", j.apiKey)) : res;
      const all = (j.apiKey && list.ok ? await list.json() : []) as { urls?: string | string[]; username?: string; credential?: string }[];
      const open = (Array.isArray(all) ? all : []).filter((x) => x.username && x.credential);
      const { username, credential } = open[0] ?? {};
      const urls = open.filter((x) => x.username === username && x.credential === credential).flatMap((x) => x.urls ?? []).filter((u) => /^turns?:[a-z0-9.-]+:\d+(\?transport=(udp|tcp))?$/.test(u)).slice(0, 4);
      if (!username || !credential || !urls.length) {
        this.refused(`reserve ${list.status}`, this.stun());
        return null;
      }
      const r: Ready = { at: Date.now(), urls, username, credential };
      this.store.setSetting("reserve_ready", utf8(JSON.stringify(r)));
      if (turnFault(this.store).includes("reserve")) this.store.setSetting("turn_fault", utf8(""));
      return r;
    } catch {
      this.refused("reserve no answer", this.stun()); // the error itself could name the address, and that holds the key
      return null;
    }
  }

  /** Metered itself says how much of the month is used; when it does not answer, only our own count stands. */
  private async full(): Promise<boolean> {
    if (Date.now() - this.looked.at < RESERVE_LOOK_MS) return this.looked.full;
    this.looked = { at: Date.now(), full: false };
    try {
      const res = await fetch(this.metered("current_usage"));
      const j = (res.ok ? await res.json() : {}) as { quotaInGB?: number; usageInGB?: number };
      if (j.quotaInGB && j.usageInGB !== undefined) this.looked.full = j.usageInGB >= j.quotaInGB * RESERVE_FULL;
    } catch {
      fault("relay", undefined, "reserve usage unknown");
    }
    return this.looked.full;
  }

  private metered(what: string, by = "secretKey", key = this.env.METERED_SECRET_KEY!): string {
    return `https://${this.cfg.meteredHost}/api/v1/turn/${what}?${by}=${encodeURIComponent(key)}`;
  }

  /** A refused key is said in the log and kept for /admin/integrations; the call still gets the direct ways. */
  private refused(why: string, stun: TurnAnswer): TurnAnswer {
    fault("relay refused", undefined, why);
    this.store.setSetting("turn_fault", utf8(`${new Date().toISOString().slice(0, 16)} ${why}`));
    return stun;
  }
}

/** The last time a relay refused us, and why; empty when the last try worked. */
export function turnFault(store: Store): string {
  return text(store.setting("turn_fault"));
}
