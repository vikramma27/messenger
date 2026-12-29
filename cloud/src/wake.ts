// Wake-up signals through Google's Firebase Cloud Messaging (HTTP v1). A phone without its own line open is told only
// "wake up": no sender, no text, no kind. All wake-ups look the same to Google (same priority and lifetime), except the quiet question
// whether its person is in another call: it may wait and is soon worthless, so Google is told that it is not pressing. None replaces
// another: signals that do are held back by Google after 20 in a row, and then a call would ring minutes late.
// The phone then opens its own line and fetches. Used only when the secret FCM_KEY (a service account key file) is set.
import { fault } from "./log.ts";
import type { Store } from "./store.ts";
import { utf8 } from "./util.ts";

export interface ServiceKey {
  project: string;
  email: string;
  pem: string;
  tokenUri: string;
}

/** The key file as Google gives it; null when it is missing or not such a file. */
export function readKey(raw: string | undefined): ServiceKey | null {
  if (!raw) return null;
  try {
    const j = JSON.parse(raw) as Record<string, unknown>;
    const project = j.project_id, email = j.client_email, pem = j.private_key;
    if (typeof project !== "string" || typeof email !== "string" || typeof pem !== "string" || !project || !email || !pem.includes("PRIVATE KEY")) return null;
    const tokenUri = typeof j.token_uri === "string" && j.token_uri.startsWith("https://") ? j.token_uri : "https://oauth2.googleapis.com/token";
    return { project, email, pem, tokenUri };
  } catch {
    return null;
  }
}

/** Another wake-up for the same phone only after this long without the phone coming, */
export const REWAKE_MS = 10 * 60_000;
/** and each time twice as long, up to this: Google keeps the signals for a phone that is off, and hands it all of them at once. */
export const LONGEST_REWAKE_MS = 60 * 60_000;
/** For a call (the sender says "urgent"), sooner. */
export const URGENT_REWAKE_MS = 30_000;
/**
 * What one sender can do to one phone, whoever they are (the service is never told who is blocked): so many wake-ups in a row, then
 * one a minute. An active chat hardly notices; somebody who only wants to empty the battery gets no further.
 */
export const SENDER_WAKES = 60;
export const SENDER_WAKE_EVERY_MS = 60_000;
/** The same for "urgent"; beyond that a call wakes like a message. */
export const SENDER_URGENT = 10;
export const SENDER_URGENT_EVERY_MS = 3 * 60_000;
/** Google was not reached or was busy: tried again after these pauses, */
const RETRY_MS = [2_000, 8_000];
/** and when that was in vain, the next message may try again this long after. */
const AFTER_FAILURE_MS = 30_000;
const FCM = "https://fcm.googleapis.com";
const SCOPE = "https://www.googleapis.com/auth/firebase.messaging";

/** The quiet question whether somebody is in another call: a phone is asked again only after this long, sooner while its person is in one. */
export const LOOK_MS = 120_000;
export const LOOK_BUSY_MS = 50_000;

/** How long the next wake-up waits when the phone did not come after [n] of them. */
export const pause = (n: number, level: number): number =>
  level >= 2 ? URGENT_REWAKE_MS : Math.min(REWAKE_MS * 2 ** Math.max(0, n - 1), LONGEST_REWAKE_MS);

export type Outcome = "sent" | "dead" | "refused" | "later";

const b64url = (b: Uint8Array | string): string => {
  const bytes = typeof b === "string" ? new TextEncoder().encode(b) : b;
  let s = "";
  for (const x of bytes) s += String.fromCharCode(x);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
};

export class Waker {
  /** When each phone ("account|device") was last woken, and how often in vain; forgotten when it comes. In memory only: no writes. */
  private readonly woken = new Map<string, { at: number; n: number }>();
  /** What each sender has left for each phone. In memory only. */
  private readonly senders = new Map<string, { at: number; all: number; urgent: number }>();
  /** When each phone was last asked quietly. In memory only. */
  private readonly looks = new Map<string, number>();
  private access: { token: string; until: number } | null = null;
  private signer: CryptoKey | null = null;
  /** Counted for the meter test: requests to Google. */
  sends = 0;
  /** What happened last: for the operator's stats, never with an address. */
  last: Outcome | "" = "";

  private readonly key: ServiceKey | null;
  private readonly store: Store;
  private readonly later: (p: Promise<unknown>) => void;
  private refusing: boolean | undefined;

  constructor(key: ServiceKey | null, store: Store, later: (p: Promise<unknown>) => void) {
    this.key = key;
    this.store = store;
    this.later = later;
  }

  get on(): boolean {
    return this.key !== null;
  }

  /** The phone connected: the next wake-up may go when it is away again. */
  came(account: string, device: number): void {
    this.woken.delete(`${account}|${device}`);
  }

  forgetMemory(): void {
    this.woken.clear();
    this.senders.clear();
    this.looks.clear();
    this.access = null;
    this.refusing = undefined;
  }

  /**
   * Something waits for this phone and its line is not open. [level]: 0 never wakes (signals that show nothing),
   * 1 a message, 2 urgent (a call). At most one wake-up until the phone has come. [sender]: whose message it is.
   */
  want(account: string, device: number, level: number, sender = ""): void {
    if (!this.key || level <= 0) return;
    const k = `${account}|${device}`;
    const now = Date.now();
    const left = sender && sender !== account ? this.left(`${k}|${sender}`, now) : null;
    if (left && left.all < 1) return;
    if (left && left.urgent < 1) level = 1;
    const last = this.woken.get(k);
    if (last && now - last.at < pause(last.n, level)) return;
    const address = this.store.wakeAddress(account, device);
    if (!address) return;
    if (this.woken.size > 10_000) for (const [x, t] of this.woken) if (now - t.at > LONGEST_REWAKE_MS) this.woken.delete(x);
    if (left) {
      left.all--;
      if (level >= 2) left.urgent--;
    }
    this.woken.set(k, { at: now, n: (last?.n ?? 0) + 1 });
    this.later(this.wake(k, account, device, address).catch((e: unknown) => fault("wake", e)));
  }

  /** Somebody looks at the chat with the person of this phone, who lets it be known when they are in a call: it is asked once, without haste. */
  look(account: string, device: number, busy: boolean): void {
    if (!this.key) return;
    const k = `${account}|${device}`;
    const now = Date.now();
    if (now - (this.looks.get(k) ?? 0) < (busy ? LOOK_BUSY_MS : LOOK_MS)) return;
    const address = this.store.wakeAddress(account, device);
    if (!address) return;
    if (this.looks.size > 10_000) for (const [x, t] of this.looks) if (now - t > LOOK_MS) this.looks.delete(x);
    this.looks.set(k, now);
    this.later(this.send(address, false, true).then((o) => { this.note(o); }).catch((e: unknown) => fault("look", e)));
  }

  /** What this sender has left for this phone now; it fills up again with time. */
  private left(k: string, now: number): { at: number; all: number; urgent: number } {
    const s = this.senders.get(k) ?? { at: now, all: SENDER_WAKES, urgent: SENDER_URGENT };
    s.all = Math.min(SENDER_WAKES, s.all + (now - s.at) / SENDER_WAKE_EVERY_MS);
    s.urgent = Math.min(SENDER_URGENT, s.urgent + (now - s.at) / SENDER_URGENT_EVERY_MS);
    s.at = now;
    if (this.senders.size > 10_000) for (const [x, t] of this.senders) if (now - t.at > 3600_000) this.senders.delete(x);
    this.senders.set(k, s);
    return s;
  }

  private async wake(k: string, account: string, device: number, address: string): Promise<void> {
    let o = await this.send(address);
    this.note(o);
    for (const rest of RETRY_MS) {
      if (o !== "later") break;
      await new Promise((r) => setTimeout(r, rest));
      if (!this.woken.has(k)) return; // the phone came by itself meanwhile
      o = await this.send(address);
      this.note(o);
    }
    // Nothing left for Google: it must not hold back the next message as if the phone had been woken.
    const w = this.woken.get(k);
    if (o === "later" && w) this.woken.set(k, { at: Date.now() - pause(w.n, 1) + AFTER_FAILURE_MS, n: w.n });
    // A wrong or dead address is forgotten (only if it is still the one stored); the message waits for the periodic check.
    if (o === "dead") this.store.dropWake(account, device, address);
  }

  /** One wake-up. Never throws for what Google answers. */
  async send(address: string, validateOnly = false, quiet = false): Promise<Outcome> {
    const key = this.key;
    if (!key) return "refused";
    for (let attempt = 0; attempt < 2; attempt++) {
      const token = await this.token();
      if (token === "refused" || token === "later") return token;
      this.sends++;
      let r: Response;
      try {
        r = await fetch(`${FCM}/v1/projects/${encodeURIComponent(key.project)}/messages:send`, {
          method: "POST",
          headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
          body: JSON.stringify({
            ...(validateOnly ? { validate_only: true } : {}),
            message: { token: address, data: { w: "1" }, android: quiet ? { priority: "NORMAL", ttl: "20s" } : { priority: "HIGH", ttl: "86400s" } },
          }),
        });
      } catch {
        return "later";
      }
      const text = await r.text().catch(() => "");
      if (r.ok) return "sent";
      if (r.status === 401 && attempt === 0) { this.access = null; continue; }
      if (r.status === 404) return "dead"; // UNREGISTERED
      // The body is always the same and valid, so INVALID_ARGUMENT is about the address; SENDER_ID_MISMATCH: it belongs to another project.
      if (r.status === 400) return "dead";
      if (r.status === 403) return text.includes("SENDER_ID_MISMATCH") ? "dead" : "refused";
      if (r.status === 401) return "refused";
      return "later"; // 429, 5xx: the message waits and the phone's own check gets it
    }
    return "later";
  }

  /** Remembers whether Google takes our key, also over an eviction; written down only when that changes. */
  note(o: Outcome): void {
    this.last = o;
    if (o === "later") return; // says nothing about the key
    const off = o === "refused";
    if (off === !this.works) return;
    this.refusing = off;
    this.store.setSetting("wake_refused", utf8(off ? "1" : ""));
  }

  /** There is a key, and Google took it the last time: only then a phone may close its own line. */
  get works(): boolean {
    if (!this.key) return false;
    this.refusing ??= new TextDecoder().decode(this.store.setting("wake_refused") ?? new Uint8Array()) === "1";
    return !this.refusing;
  }

  /** An access token for an hour, made from the service account key (RS256 JWT, WebCrypto); "refused": Google does not take the key, "later": it did not answer. */
  async token(): Promise<string> {
    const key = this.key;
    if (!key) return "refused";
    if (this.access && this.access.until > Date.now() + 60_000) return this.access.token;
    try {
      this.signer ??= await crypto.subtle.importKey("pkcs8", pemBytes(key.pem), { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
    } catch {
      return "refused";
    }
    const iat = Math.floor(Date.now() / 1000);
    const head = b64url(JSON.stringify({ alg: "RS256", typ: "JWT" }));
    const claims = b64url(JSON.stringify({ iss: key.email, scope: SCOPE, aud: key.tokenUri, iat, exp: iat + 3600 }));
    const sig = new Uint8Array(await crypto.subtle.sign("RSASSA-PKCS1-v1_5", this.signer, new TextEncoder().encode(`${head}.${claims}`)));
    let r: Response;
    try {
      r = await fetch(key.tokenUri, {
        method: "POST",
        headers: { "Content-Type": "application/x-www-form-urlencoded" },
        body: `grant_type=${encodeURIComponent("urn:ietf:params:oauth:grant-type:jwt-bearer")}&assertion=${head}.${claims}.${b64url(sig)}`,
      });
    } catch {
      return "later";
    }
    if (!r.ok) return r.status >= 500 || r.status === 429 ? "later" : "refused";
    const j = (await r.json().catch(() => ({}))) as { access_token?: unknown; expires_in?: unknown };
    if (typeof j.access_token !== "string") return "later";
    const life = typeof j.expires_in === "number" ? j.expires_in : 3600;
    this.access = { token: j.access_token, until: Date.now() + life * 1000 };
    return j.access_token;
  }
}

function pemBytes(pem: string): ArrayBuffer {
  const body = pem.replace(/-----[A-Z ]+-----/g, "").replace(/\\n/g, "").replace(/\s+/g, "");
  const s = atob(body);
  const out = new Uint8Array(s.length);
  for (let i = 0; i < s.length; i++) out[i] = s.charCodeAt(i);
  return out.buffer;
}
