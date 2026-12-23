// Small helpers: base64, random ids, hashes, constant-time compare, P-256 signatures.

const enc = new TextEncoder();
export const utf8 = (s: string): Uint8Array => enc.encode(s);

export function b64(b: Uint8Array): string {
  let s = "";
  for (let i = 0; i < b.length; i += 0x8000) s += String.fromCharCode(...b.subarray(i, i + 0x8000));
  return btoa(s);
}

/** Strict standard base64 as Go reads a []byte: padded; line breaks are ignored. null when invalid. */
export function unb64(s: string): Uint8Array | null {
  const t = s.replace(/[\r\n]/g, "");
  if (t.length % 4 !== 0 || !/^[A-Za-z0-9+/]*={0,2}$/.test(t)) return null;
  try {
    const bin = atob(t);
    const out = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out;
  } catch {
    return null;
  }
}

export function b64url(b: Uint8Array): string {
  return b64(b).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

export function unb64url(s: string): Uint8Array | null {
  if (!/^[A-Za-z0-9_-]*$/.test(s)) return null;
  const t = s.replace(/-/g, "+").replace(/_/g, "/");
  return unb64(t + "=".repeat((4 - (t.length % 4)) % 4));
}

/** n random bytes as unpadded base64url. */
export function randomId(n: number): string {
  return b64url(crypto.getRandomValues(new Uint8Array(n)));
}

/** A copy that owns its buffer, as SQL binds and Responses want. */
export function ab(u: Uint8Array): ArrayBuffer {
  return u.buffer.slice(u.byteOffset, u.byteOffset + u.byteLength) as ArrayBuffer;
}

export async function sha256(data: Uint8Array | string): Promise<Uint8Array> {
  const d = typeof data === "string" ? utf8(data) : data;
  return new Uint8Array(await crypto.subtle.digest("SHA-256", ab(d)));
}

export function equalBytes(a: Uint8Array, b: Uint8Array): boolean {
  let x = a.length ^ b.length;
  const n = Math.max(a.length, b.length);
  for (let i = 0; i < n; i++) x |= (a[i] ?? 0) ^ (b[i] ?? 0);
  return x === 0;
}

/** Compares two strings without leaking where they differ (both are hashed first). */
export async function secretEquals(a: string, b: string): Promise<boolean> {
  const [x, y] = await Promise.all([sha256(a), sha256(b)]);
  return equalBytes(x, y);
}

export async function hmacKey(raw: Uint8Array): Promise<CryptoKey> {
  return crypto.subtle.importKey("raw", ab(raw), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
}

export async function hmac(key: CryptoKey, data: Uint8Array | string): Promise<Uint8Array> {
  const d = typeof data === "string" ? utf8(data) : data;
  return new Uint8Array(await crypto.subtle.sign("HMAC", key, ab(d)));
}

// ---- P-256 public keys (SPKI) and ASN.1 DER signatures

export async function importP256(spki: Uint8Array): Promise<CryptoKey | null> {
  try {
    return await crypto.subtle.importKey("spki", ab(spki), { name: "ECDSA", namedCurve: "P-256" }, false, ["verify"]);
  } catch {
    return null;
  }
}

/** DER SEQUENCE{INTEGER r, INTEGER s} to the fixed 64 bytes WebCrypto expects. */
function derToRaw(der: Uint8Array): Uint8Array | null {
  let i = 0;
  const len = (): number => {
    const b = der[i++];
    if (b === undefined) return -1;
    if (b < 0x80) return b;
    const n = b & 0x7f;
    if (n < 1 || n > 2) return -1;
    let v = 0;
    for (let k = 0; k < n; k++) {
      const c = der[i++];
      if (c === undefined) return -1;
      v = (v << 8) | c;
    }
    return v < 0x80 ? -1 : v;
  };
  if (der[i++] !== 0x30) return null;
  const total = len();
  if (total < 0 || i + total !== der.length) return null;
  const out = new Uint8Array(64);
  for (let part = 0; part < 2; part++) {
    if (der[i++] !== 0x02) return null;
    let n = len();
    if (n < 1 || i + n > der.length) return null;
    if (der[i]! & 0x80) return null; // negative
    if (n > 1 && der[i] === 0 && !(der[i + 1]! & 0x80)) return null; // not minimal
    let v = der.subarray(i, i + n);
    i += n;
    if (v[0] === 0) v = v.subarray(1);
    n = v.length;
    if (n === 0 || n > 32) return null;
    out.set(v, part * 32 + (32 - n));
  }
  return i === der.length ? out : null;
}

export async function verifyP256(spki: Uint8Array, text: string, sigDer: Uint8Array): Promise<boolean> {
  const key = await importP256(spki);
  const raw = derToRaw(sigDer);
  if (!key || !raw) return false;
  return crypto.subtle.verify({ name: "ECDSA", hash: "SHA-256" }, key, ab(raw), ab(utf8(text)));
}

// ---- addresses

/** One IPv6 customer is a /64: the first four groups stand for the whole network. */
export function addressKey(ip: string): string {
  if (!ip.includes(":")) return ip;
  let s = ip.toLowerCase();
  const pct = s.indexOf("%");
  if (pct >= 0) s = s.slice(0, pct);
  const v4 = /^(.*:)(\d+\.\d+\.\d+\.\d+)$/.exec(s); // ::ffff:1.2.3.4
  if (v4) {
    const p = v4[2]!.split(".").map(Number);
    if (p.length === 4 && p.every((n) => n >= 0 && n < 256)) return p.join(".");
    return ip;
  }
  const [head = "", tail] = s.split("::");
  const a = head === "" ? [] : head.split(":");
  const z = tail === undefined ? [] : tail === "" ? [] : tail.split(":");
  const fill = tail === undefined ? 0 : 8 - a.length - z.length;
  const groups = [...a, ...Array<string>(Math.max(0, fill)).fill("0"), ...z];
  if (groups.length !== 8) return ip;
  return groups.slice(0, 4).map((g) => parseInt(g || "0", 16).toString(16)).join(":") + "::/64";
}
