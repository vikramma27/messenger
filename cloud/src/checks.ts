// Checks of the optional parts, each with a plain answer. Used by the service (/admin/integrations),
// by deploy.mjs before it deploys and by `npm run integrations`. No imports: it runs in the Worker and in Node.

export type State = "off" | "ok" | "weak" | "bad"; // weak: works, but should be put right; it does not stop a deploy
export interface Answer {
  name: string;
  state: State;
  say: string;
}

type Fetch = (url: string, init: { method: string; headers: Record<string, string>; body?: string }) => Promise<{ ok: boolean; status: number; json(): Promise<unknown> }>;

export const TURN_ENDPOINT = (id: string): string => `https://rtc.live.cloudflare.com/v1/turn/keys/${encodeURIComponent(id)}/credentials/generate-ice-servers`;

/** The relay for calls: both secrets or none, and Cloudflare must hand out a credential for them. */
export async function checkTurn(id: string | undefined, token: string | undefined, get: Fetch): Promise<Answer> {
  const name = "relay for calls (TURN_KEY_ID, TURN_KEY_TOKEN)";
  if (!id && !token) return { name, state: "off", say: "Not set. Calls go directly only; behind strict networks some calls cannot connect." };
  if (!id || !token) return { name, state: "bad", say: `Only ${id ? "TURN_KEY_ID" : "TURN_KEY_TOKEN"} is set. Set both, or remove the other one.` };
  let res;
  try {
    res = await get(TURN_ENDPOINT(id), { method: "POST", headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" }, body: JSON.stringify({ ttl: 60 }) });
  } catch {
    return { name, state: "bad", say: "Cloudflare's relay could not be reached. Try again in some minutes." };
  }
  if (res.status === 401 || res.status === 403) return { name, state: "bad", say: `Cloudflare refused the key (${res.status}): the token does not belong to this key id, or it was revoked. Make a new TURN key in the Cloudflare dashboard (Realtime, TURN) and set both secrets again.` };
  if (res.status === 404) return { name, state: "bad", say: "Cloudflare does not know this TURN_KEY_ID. Copy it again from the Cloudflare dashboard (Realtime, TURN)." };
  if (!res.ok) return { name, state: "bad", say: `Cloudflare answered ${res.status}. Try again in some minutes.` };
  const j = (await res.json().catch(() => ({}))) as { iceServers?: { username?: string; credential?: string }[] };
  const good = (j.iceServers ?? []).some((s) => s.username && s.credential);
  return good ? { name, state: "ok", say: "Works: Cloudflare hands out relay credentials." } : { name, state: "bad", say: "Cloudflare answered, but without a relay credential. Make a new TURN key." };
}

/** Where the first relay listens, as the phones are given it: its dashboard names both ports. */
export const EXPRESS_PORTS = [3478, 3480];
export const EXPRESS_URLS = EXPRESS_PORTS.flatMap((port) => ["udp", "tcp"].map((by) => `turn:free.expressturn.com:${port}?transport=${by}`));

/** The first relay: a fixed name and password. [tried]: what the relay itself said to them, where that could be asked (relaytry.mjs). Never "bad": a relay is no reason to hold a deployment back. */
export function checkExpress(user: string | undefined, password: string | undefined, tried?: "ok" | "refused" | "silent"): Answer {
  const name = "first relay (EXPRESSTURN_USERNAME, EXPRESSTURN_PASSWORD)";
  if (!user && !password) return { name, state: "off", say: "Not set. This relay is not offered." };
  if (!user || !password) return { name, state: "weak", say: `Only ${user ? "EXPRESSTURN_USERNAME" : "EXPRESSTURN_PASSWORD"} is set, so this relay is not offered. Set both.` };
  if (tried === "refused") return { name, state: "weak", say: "ExpressTURN refuses this name and password. Copy both again from its dashboard; the password of the website is another one." };
  if (tried === "silent") return { name, state: "weak", say: "Set, but free.expressturn.com did not answer just now. Try again later." };
  return { name, state: "ok", say: tried === "ok" ? "Works: the relay takes the name and the password." : "Set. Whether the relay takes them is tried at every deployment, not here." };
}

/** The small reserve for voice calls: does Metered take the key, and how much of the month is used? */
export async function checkMetered(host: string | undefined, key: string | undefined, get: Fetch): Promise<Answer> {
  const name = "reserve for voice calls (METERED_SECRET_KEY)";
  if (!key) return { name, state: "off", say: "Not set. This relay is not offered." };
  if (!host) return { name, state: "weak", say: "The key is set, but the address of the app at Metered is missing (metered= in brand.properties)." };
  let res;
  try {
    res = await get(`https://${host}/api/v1/turn/current_usage?secretKey=${encodeURIComponent(key)}`, { method: "GET", headers: {} });
  } catch {
    return { name, state: "weak", say: "Metered could not be reached. Try again in some minutes." };
  }
  if (!res.ok) return { name, state: "weak", say: `Metered refused the key (${res.status}). Copy the secret key again from its dashboard (Developers).` };
  const j = (await res.json().catch(() => ({}))) as { quotaInGB?: number; usageInGB?: number };
  const mb = (x: number | undefined): string => (x === undefined ? "?" : String(Math.round(x * 1000)));
  return { name, state: "ok", say: `Works: ${mb(j.usageInGB)} of ${mb(j.quotaInGB)} MB used this month.` };
}

/** The operator's token: long enough that it cannot be guessed. */
export function checkAdmin(token: string | undefined): Answer {
  const name = "operator token (ADMIN_TOKEN)";
  if (!token) return { name, state: "off", say: "Not set. Invitations, the account list and backups cannot be reached." };
  if (token.length < 24 || /^(.)\1*$/.test(token)) return { name, state: "weak", say: "Too short or too simple: anyone who guesses it is the operator. Use at least 24 random characters (node recovery.mjs token makes one)." };
  return { name, state: "ok", say: "Set and long enough." };
}

/** The owner's public key for backups: a JSON Web Key of an RSA-OAEP key of 3072 bits or more. */
export function checkBackupKey(key: string | undefined): Answer {
  const name = "backup key (BACKUP_KEY)";
  if (!key) return { name, state: "off", say: "Not set. The service makes no backup." };
  try {
    const k = JSON.parse(key) as { kty?: string; n?: string; e?: string; d?: string };
    if (k.d) return { name, state: "bad", say: "This is the private key. Set only the public one (backup-public.jwk); keep the private one with you." };
    if (k.kty !== "RSA" || !k.n || !k.e) return { name, state: "bad", say: "Not an RSA public key. Make one with: node recovery.mjs key" };
    if ((k.n.length * 6) / 8 < 380) return { name, state: "bad", say: "The key is too short. Make one with: node recovery.mjs key" };
    return { name, state: "ok", say: "Set: backups are locked to the owner's key." };
  } catch {
    return { name, state: "bad", say: "Not readable as a key. Copy the whole content of backup-public.jwk." };
  }
}

/** A new secret takes a moment until every machine of Cloudflare knows it, and until then the service refuses the token. Asks until its answer holds the checks; null: it never did. */
export async function settled(ask: () => Promise<any>, tries = 24, pause = 5000): Promise<any> {
  for (let i = 0; i < tries; i++) {
    if (i > 0) await new Promise((r) => setTimeout(r, pause));
    const r = await ask().catch(() => null);
    if (r?.integrations) return r;
  }
  return null;
}

export const anyBad = (all: Answer[]): boolean => all.some((a) => a.state === "bad");
export const words = (all: Answer[]): string => all.map((a) => `${{ ok: "ok  ", off: "off ", weak: "WEAK", bad: "BAD " }[a.state]}  ${a.name}: ${a.say}`).join("\n");
