import { ErrBadAction, type RNG } from "./types.ts";

/** Used only when a caller passes no RNG (never in production). */
export const fallbackRNG: RNG = { intn: (n) => Math.floor(Math.random() * n) };

export function rngOrDefault(r: RNG | null | undefined): RNG {
  return r ?? fallbackRNG;
}

/** A number in [0,n) from rng, clamping a misbehaving source. */
export function pick(r: RNG, n: number): number {
  if (n <= 1) return 0;
  let v = r.intn(n);
  if (!Number.isInteger(v) || v < 0 || v >= n) {
    v = Number.isInteger(v) ? ((v % n) + n) % n : 0;
  }
  return v;
}

/** Fisher-Yates shuffle driven by rng. */
export function shuffle(a: number[], r: RNG): void {
  for (let i = a.length - 1; i > 0; i--) {
    const j = pick(r, i + 1);
    const t = a[i]!;
    a[i] = a[j]!;
    a[j] = t;
  }
}

export function copyInts(a: readonly number[] | null | undefined): number[] {
  return a ? a.slice() : [];
}

export function containsInt(a: readonly number[], v: number): boolean {
  return a.includes(v);
}

/** A copy of a without the first v. */
export function removeInt(a: readonly number[], v: number): number[] {
  const i = a.indexOf(v);
  return i < 0 ? a.slice() : [...a.slice(0, i), ...a.slice(i + 1)];
}

/** One `legal` list item: {"type":t, k:v, ...}. */
export function entry(t: string, ...kv: unknown[]): Record<string, unknown> {
  const m: Record<string, unknown> = { type: t };
  for (let i = 0; i + 1 < kv.length; i += 2) m[kv[i] as string] = kv[i + 1];
  return m;
}

// ---- decoding of client actions. The rules follow Go's encoding/json for a struct:
// the text must be JSON; the top level must be an object (or null); keys match
// without regard to case; a value of the wrong type is an error; null means "absent".

export type Obj = Map<string, unknown>;

export function parseObject(raw: string | null | undefined): Obj {
  if (raw === null || raw === undefined || raw.length === 0 || raw.length > 1 << 16) throw ErrBadAction;
  let v: unknown;
  try {
    v = JSON.parse(raw);
  } catch {
    throw ErrBadAction;
  }
  const m: Obj = new Map();
  if (v === null) return m;
  if (typeof v !== "object" || Array.isArray(v)) throw ErrBadAction;
  for (const [k, x] of Object.entries(v as Record<string, unknown>)) m.set(k.toLowerCase(), x);
  return m;
}

const isInt = (x: unknown): x is number => typeof x === "number" && Number.isInteger(x);

/** string field; absent or null gives "". */
export function getString(o: Obj, key: string): string {
  const x = o.get(key.toLowerCase());
  if (x === undefined || x === null) return "";
  if (typeof x !== "string") throw ErrBadAction;
  return x;
}

/** bool field; absent or null gives false. */
export function getBool(o: Obj, key: string): boolean {
  const x = o.get(key.toLowerCase());
  if (x === undefined || x === null) return false;
  if (typeof x !== "boolean") throw ErrBadAction;
  return x;
}

/** int field that Go reads into `int`; absent or null gives 0. */
export function getInt(o: Obj, key: string): number {
  const x = o.get(key.toLowerCase());
  if (x === undefined || x === null) return 0;
  if (!isInt(x)) throw ErrBadAction;
  return x;
}

/** int field that Go reads into `*int`; absent or null gives undefined. */
export function getOptInt(o: Obj, key: string): number | undefined {
  const x = o.get(key.toLowerCase());
  if (x === undefined || x === null) return undefined;
  if (!isInt(x)) throw ErrBadAction;
  return x;
}

/** []int field; absent or null gives []. */
export function getIntArray(o: Obj, key: string): number[] {
  const x = o.get(key.toLowerCase());
  if (x === undefined || x === null) return [];
  if (!Array.isArray(x) || !x.every(isInt)) throw ErrBadAction;
  return x.slice();
}

/** Snapshot helpers: every check throws, so a hostile snapshot can never crash the caller. */
export function isIntArray(x: unknown): x is number[] {
  return Array.isArray(x) && x.every(isInt);
}
export function isBoolArray(x: unknown): x is boolean[] {
  return Array.isArray(x) && x.every((b) => typeof b === "boolean");
}
export { isInt };
