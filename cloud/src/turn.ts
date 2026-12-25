// Call relay credentials. STUN is always offered. TURN comes from Cloudflare Realtime when
// the secrets TURN_KEY_ID and TURN_KEY_TOKEN are set, and never more often than the monthly
// ceiling allows, so the free 1,000 GB of relay traffic cannot be passed.
import type { Config, Env } from "./config.ts";
import type { Store } from "./store.ts";
import { utf8 } from "./util.ts";
import { fault } from "./log.ts";
import { TURN_ENDPOINT } from "./checks.ts";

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

const month = (): string => new Date().toISOString().slice(0, 7);

/** How many grants this month, kept in storage: "YYYY-MM:count". */
export function turnGrants(store: Store): { month: string; count: number } {
  const v = store.setting("turn_grants");
  const [m, n] = v ? new TextDecoder().decode(v).split(":") : ["", "0"];
  return m === month() ? { month: m, count: Number(n) || 0 } : { month: month(), count: 0 };
}

/** Whether a relay can be handed out now: the two secrets are set and the month's ceiling is not reached. */
export function relayOpen(env: Env, cfg: Config, store: Store): boolean {
  return Boolean(env.TURN_KEY_ID && env.TURN_KEY_TOKEN) && turnGrants(store).count < cfg.turnMonthlyGrants;
}

export class TurnSource {
  private cache = new Map<string, Cached>();

  constructor(
    private readonly env: Env,
    private readonly cfg: Config,
    private readonly store: Store,
  ) {}

  forget(): void {
    this.cache.clear();
  }

  async credentials(account: string): Promise<TurnAnswer> {
    const stun: TurnAnswer = { urls: [...this.cfg.stunUrls], username: "", credential: "", ttl: 0 };
    if (!this.env.TURN_KEY_ID || !this.env.TURN_KEY_TOKEN) return stun;
    const ttl = this.cfg.turnTtlSeconds;
    const hit = this.cache.get(account);
    if (hit && Date.now() - hit.at < (ttl * 1000) / 2) return hit.answer; // the same credential serves several calls
    const g = turnGrants(this.store);
    if (g.count >= this.cfg.turnMonthlyGrants) return stun;
    // Counted before the call, so a failing call or a crash can only make the ceiling stricter.
    this.store.setSetting("turn_grants", utf8(`${g.month}:${g.count + 1}`));
    try {
      const res = await fetch(TURN_ENDPOINT(this.env.TURN_KEY_ID), {
        method: "POST",
        headers: { Authorization: `Bearer ${this.env.TURN_KEY_TOKEN}`, "Content-Type": "application/json" },
        body: JSON.stringify({ ttl }),
      });
      if (!res.ok) {
        // Refused: nothing was handed out, so it does not count. A wrong key would otherwise use up the month, also after it was repaired.
        if (res.status >= 400 && res.status < 500) {
          const n = turnGrants(this.store);
          if (n.month === g.month) this.store.setSetting("turn_grants", utf8(`${n.month}:${Math.max(0, n.count - 1)}`));
        }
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
      const answer: TurnAnswer = { urls, username, credential, ttl };
      this.cache.set(account, { at: Date.now(), answer });
      return answer;
    } catch (e) {
      fault("relay", e);
      return this.refused("no answer", stun);
    }
  }

  /** A refused key is said in the log and kept for /admin/integrations; the call still gets the direct ways. */
  private refused(why: string, stun: TurnAnswer): TurnAnswer {
    fault("relay refused", undefined, why);
    this.store.setSetting("turn_fault", utf8(`${new Date().toISOString().slice(0, 16)} ${why}`));
    return stun;
  }
}

/** The last time Cloudflare refused the relay, and why; empty when the last try worked. */
export function turnFault(store: Store): string {
  const v = store.setting("turn_fault");
  return v ? new TextDecoder().decode(v) : "";
}
