// A backup is locked to the owner's own key before it leaves the service: a fresh AES-256-GCM key
// locks the packed data, and RSA-OAEP (SHA-256) with the owner's public key locks that AES key.
// Only the private key, which never comes near the service or GitHub, opens it. No imports:
// the same code runs in the Worker, in the tests and in recovery.mjs on the owner's computer.

export interface Locked {
  kind: "relay-backup";
  v: 1;
  made: string;
  key: string; // the AES key, locked with RSA-OAEP
  iv: string;
  data: string; // gzip of the JSON, locked with AES-GCM
}

const b64 = (b: ArrayBuffer | Uint8Array): string => {
  const u = b instanceof Uint8Array ? b : new Uint8Array(b);
  let s = "";
  for (let i = 0; i < u.length; i += 0x8000) s += String.fromCharCode(...u.subarray(i, i + 0x8000));
  return btoa(s);
};
const unb64 = (s: string): Uint8Array<ArrayBuffer> => Uint8Array.from(atob(s), (c) => c.charCodeAt(0));

async function through(bytes: Uint8Array<ArrayBuffer>, t: CompressionStream | DecompressionStream): Promise<Uint8Array<ArrayBuffer>> {
  const out = new Response(new Blob([bytes]).stream().pipeThrough(t));
  return new Uint8Array(await out.arrayBuffer());
}

const RSA = { name: "RSA-OAEP", hash: "SHA-256" } as const;

export async function lock(plain: unknown, publicJwk: JsonWebKey, made = new Date().toISOString()): Promise<Locked> {
  const pub = await crypto.subtle.importKey("jwk", { ...publicJwk, alg: "RSA-OAEP-256", key_ops: ["encrypt"] }, RSA, false, ["encrypt"]);
  const aes = (await crypto.subtle.generateKey({ name: "AES-GCM", length: 256 }, true, ["encrypt"])) as CryptoKey;
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const packed = await through(new TextEncoder().encode(JSON.stringify(plain)), new CompressionStream("gzip"));
  const data = await crypto.subtle.encrypt({ name: "AES-GCM", iv, additionalData: new TextEncoder().encode(made) }, aes, packed);
  const key = await crypto.subtle.encrypt(RSA, pub, (await crypto.subtle.exportKey("raw", aes)) as ArrayBuffer);
  return { kind: "relay-backup", v: 1, made, key: b64(key), iv: b64(iv), data: b64(data) };
}

export async function unlock(box: Locked, privateJwk: JsonWebKey): Promise<unknown> {
  if (box.kind !== "relay-backup" || box.v !== 1) throw new Error("not a backup of this service");
  const priv = await crypto.subtle.importKey("jwk", { ...privateJwk, alg: "RSA-OAEP-256", key_ops: ["decrypt"] }, RSA, false, ["decrypt"]);
  const raw = await crypto.subtle.decrypt(RSA, priv, unb64(box.key));
  const aes = await crypto.subtle.importKey("raw", raw, "AES-GCM", false, ["decrypt"]);
  const packed = await crypto.subtle.decrypt({ name: "AES-GCM", iv: unb64(box.iv), additionalData: new TextEncoder().encode(box.made) }, aes, unb64(box.data));
  return JSON.parse(new TextDecoder().decode(await through(new Uint8Array(packed), new DecompressionStream("gzip"))));
}

/** A new pair of keys for the owner: the public one goes to the service, the private one stays with the owner. */
export async function newOwnerKeys(): Promise<{ publicJwk: JsonWebKey; privateJwk: JsonWebKey }> {
  const pair = (await crypto.subtle.generateKey({ ...RSA, modulusLength: 3072, publicExponent: new Uint8Array([1, 0, 1]) }, true, ["encrypt", "decrypt"])) as CryptoKeyPair;
  const jwk = async (k: CryptoKey): Promise<JsonWebKey> => (await crypto.subtle.exportKey("jwk", k)) as JsonWebKey;
  const pick = ({ kty, n, e, d, p, q, dp, dq, qi }: JsonWebKey): JsonWebKey => JSON.parse(JSON.stringify({ kty, n, e, d, p, q, dp, dq, qi }));
  return { publicJwk: pick(await jwk(pair.publicKey)), privateJwk: pick(await jwk(pair.privateKey)) };
}
