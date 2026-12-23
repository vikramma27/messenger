// Stateless one-time numbers (nonces) and the small proof of work that guards open sign-up.
//
// A nonce is 32 bytes, base64url: time (6 bytes, ms) | difficulty (1) | random (9) | mac (16).
// The mac is HMAC-SHA256 over purpose, time, difficulty, random and (for sign-up) the address,
// so issuing a nonce writes nothing. Only redeeming one writes a row (see Store.useNonce).
import { b64url, hmac, sha256, unb64url, utf8, equalBytes } from "./util.ts";

export const LOGIN_NONCE_LIFE_MS = 2 * 60000;
export const SIGNUP_NONCE_LIFE_MS = 10 * 60000;

export type Purpose = "login" | "signup";

function macInput(purpose: Purpose, body: Uint8Array, ip: string): Uint8Array {
  const p = utf8(`relay-nonce-v1|${purpose}|${ip}|`);
  const o = new Uint8Array(p.length + body.length);
  o.set(p);
  o.set(body, p.length);
  return o;
}

export async function issueNonce(key: CryptoKey, purpose: Purpose, ip: string, difficulty: number): Promise<{ nonce: string; expires: number }> {
  const body = new Uint8Array(16);
  const ts = Date.now();
  let t = ts;
  for (let i = 5; i >= 0; i--) {
    body[i] = t % 256;
    t = Math.floor(t / 256);
  }
  body[6] = difficulty;
  crypto.getRandomValues(body.subarray(7));
  const mac = (await hmac(key, macInput(purpose, body, purpose === "signup" ? ip : ""))).subarray(0, 16);
  const all = new Uint8Array(32);
  all.set(body);
  all.set(mac, 16);
  const life = purpose === "login" ? LOGIN_NONCE_LIFE_MS : SIGNUP_NONCE_LIFE_MS;
  return { nonce: b64url(all), expires: ts + life };
}

/** Checks the mac and the age. Whether it was used before is the caller's question. */
export async function readNonce(key: CryptoKey, nonce: string, purpose: Purpose, ip: string): Promise<{ difficulty: number; expires: number } | null> {
  const all = unb64url(nonce);
  if (!all || all.length !== 32) return null;
  const body = all.subarray(0, 16);
  const mac = (await hmac(key, macInput(purpose, body, purpose === "signup" ? ip : ""))).subarray(0, 16);
  if (!equalBytes(mac, all.subarray(16))) return null;
  let ts = 0;
  for (let i = 0; i < 6; i++) ts = ts * 256 + body[i]!;
  const life = purpose === "login" ? LOGIN_NONCE_LIFE_MS : SIGNUP_NONCE_LIFE_MS;
  if (Date.now() - ts > life || ts - Date.now() > 60000) return null;
  return { difficulty: body[6]!, expires: ts + life };
}

export function leadingZeroBits(h: Uint8Array): number {
  let n = 0;
  for (const b of h) {
    if (b === 0) {
      n += 8;
      continue;
    }
    n += Math.clz32(b) - 24;
    break;
  }
  return n;
}

/** The text that is hashed: SHA-256 of "relay-signup-v1|<nonce>|<handle>|<solution>". */
export async function powOk(nonce: string, handle: string, solution: string, difficulty: number): Promise<boolean> {
  if (!/^[A-Za-z0-9_-]{1,32}$/.test(solution)) return false;
  return leadingZeroBits(await sha256(`relay-signup-v1|${nonce}|${handle}|${solution}`)) >= difficulty;
}
