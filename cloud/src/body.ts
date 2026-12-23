// Reading JSON requests the way Go's encoding/json does for a struct: unknown keys are
// ignored, key case does not matter, null means "not given", a value of the wrong type is bad_json.
import { bad, errTooLarge, Fail } from "./errors.ts";
import { unb64 } from "./util.ts";

export class Obj {
  private readonly m: Map<string, unknown>;
  constructor(m?: Map<string, unknown>) {
    this.m = m ?? new Map();
  }

  static from(v: unknown): Obj {
    const m = new Map<string, unknown>();
    if (v === null) return new Obj(m);
    if (typeof v !== "object" || Array.isArray(v)) throw bad("bad_json");
    for (const [k, x] of Object.entries(v as Record<string, unknown>)) m.set(k.toLowerCase(), x);
    return new Obj(m);
  }

  private raw(k: string): unknown {
    const x = this.m.get(k.toLowerCase());
    return x === null ? undefined : x;
  }

  has(k: string): boolean {
    return this.raw(k) !== undefined;
  }

  str(k: string): string {
    const x = this.raw(k);
    if (x === undefined) return "";
    if (typeof x !== "string") throw bad("bad_json");
    return x;
  }

  int(k: string): number {
    const x = this.raw(k);
    if (x === undefined) return 0;
    if (typeof x !== "number" || !Number.isSafeInteger(x)) throw bad("bad_json");
    return x;
  }

  bool(k: string): boolean {
    const x = this.raw(k);
    if (x === undefined) return false;
    if (typeof x !== "boolean") throw bad("bad_json");
    return x;
  }

  /** Go's []byte: standard base64 text. */
  bytes(k: string): Uint8Array {
    const x = this.raw(k);
    if (x === undefined) return new Uint8Array(0);
    if (typeof x !== "string") throw bad("bad_json");
    const b = unb64(x);
    if (!b) throw bad("bad_json");
    return b;
  }

  obj(k: string): Obj {
    const x = this.raw(k);
    if (x === undefined) return new Obj();
    return Obj.from(x);
  }

  /** A JSON array; each element is returned as parsed. */
  arr(k: string): unknown[] {
    const x = this.raw(k);
    if (x === undefined) return [];
    if (!Array.isArray(x)) throw bad("bad_json");
    return x;
  }

  intArr(k: string): number[] {
    const a = this.arr(k);
    if (!a.every((v) => typeof v === "number" && Number.isSafeInteger(v))) throw bad("bad_json");
    return a as number[];
  }

  /** The raw value, for fields that are kept as JSON (a game action). */
  value(k: string): unknown {
    return this.raw(k);
  }
}

/** Reads and throws away what is left of a body, so the sender gets our answer instead of a reset connection. */
export async function drain(body: ReadableStream<Uint8Array> | null, limit = 64 << 20): Promise<void> {
  if (!body || body.locked) return;
  const reader = body.getReader();
  let n = 0;
  try {
    for (;;) {
      const { done, value } = await reader.read();
      if (done) return;
      n += value.byteLength;
      if (n > limit) {
        await reader.cancel().catch(() => undefined);
        return;
      }
    }
  } catch {
    // the sender went away
  }
}

/** The whole body, at most max bytes; more is 413 too_large. */
export async function readBytes(req: Request, max: number): Promise<Uint8Array> {
  const declared = Number(req.headers.get("content-length") ?? "0");
  if (declared > max) {
    await drain(req.body);
    throw errTooLarge();
  }
  if (!req.body) return new Uint8Array(0);
  const reader = req.body.getReader();
  const parts: Uint8Array[] = [];
  let n = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    n += value.byteLength;
    if (n > max) {
      reader.releaseLock();
      await drain(req.body);
      throw errTooLarge();
    }
    parts.push(value);
  }
  const out = new Uint8Array(n);
  let o = 0;
  for (const p of parts) {
    out.set(p, o);
    o += p.byteLength;
  }
  return out;
}

export async function readJson(req: Request, max: number): Promise<Obj> {
  const b = await readBytes(req, max);
  let v: unknown;
  try {
    v = JSON.parse(new TextDecoder("utf-8", { fatal: true }).decode(b));
  } catch {
    throw bad("bad_json");
  }
  if (v === null || typeof v !== "object" || Array.isArray(v)) {
    if (v === null) return new Obj();
    throw bad("bad_json");
  }
  return Obj.from(v);
}

export { Fail };
