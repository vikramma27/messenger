// Files: encrypted attachments in chunks of at most 1 MiB per row. Several instances share
// the load (the file id picks one), so no object comes near its 1 GB limit. The Worker has
// already checked the token, the owner and the size with Home; this object only holds bytes.
import { DurableObject } from "cloudflare:workers";
import { loadConfig, type Config, type Env } from "./config.ts";
import { drain } from "./body.ts";
import { ab } from "./util.ts";

export const CHUNK = 1 << 20;
const DAY = 86400000;
const SECURITY: Record<string, string> = {
  "X-Content-Type-Options": "nosniff",
  "Referrer-Policy": "no-referrer",
  "Cache-Control": "no-store",
  "Strict-Transport-Security": "max-age=31536000",
};

const fail = (status: number, code: string, extra?: Record<string, string>): Response =>
  new Response(JSON.stringify({ error: code }), { status, headers: { ...SECURITY, "Content-Type": "application/json", ...extra } });

/** A file that is coming in: [stop] ends it where it stands, [over] is there once what had come is kept; [gone]: it was deleted meanwhile. */
interface Coming {
  stop: () => void;
  over: Promise<void>;
  gone: boolean;
}

export class Files extends DurableObject<Env> {
  private readonly cfg: Config;
  /** The files coming in right now. */
  private readonly busy = new Map<string, Coming>();
  private rowsRead = 0;
  private rowsWritten = 0;

  constructor(ctx: DurableObjectState, env: Env) {
    super(ctx, env);
    this.cfg = loadConfig(env);
    ctx.storage.sql.exec(`CREATE TABLE IF NOT EXISTS blobs (id TEXT PRIMARY KEY, created INTEGER NOT NULL, size INTEGER NOT NULL, received INTEGER NOT NULL) WITHOUT ROWID;
      CREATE TABLE IF NOT EXISTS chunks (id TEXT NOT NULL, idx INTEGER NOT NULL, data BLOB NOT NULL, PRIMARY KEY (id, idx)) WITHOUT ROWID;`);
  }

  private q(sql: string, ...b: SqlStorageValue[]): Record<string, SqlStorageValue>[] {
    const c = this.ctx.storage.sql.exec(sql, ...b);
    const rows = c.toArray() as Record<string, SqlStorageValue>[];
    this.rowsRead += c.rowsRead;
    this.rowsWritten += c.rowsWritten;
    return rows;
  }

  private received(id: string): number {
    const r = this.q("SELECT received FROM blobs WHERE id=?", id)[0];
    return r ? Number(r.received) : 0;
  }

  private offsets(received: number, size: number): Record<string, string> {
    return { "Upload-Offset": String(received), "Upload-Length": String(size) };
  }

  override async fetch(req: Request): Promise<Response> {
    const id = new URL(req.url).pathname.slice(1);
    const size = Number(req.headers.get("x-blob-size") ?? "0");
    const created = Number(req.headers.get("x-blob-created") ?? "0");
    if (!id || !Number.isFinite(size)) return fail(404, "not_found");
    switch (req.method) {
      case "HEAD":
        await this.settle(id);
        return new Response(null, { headers: { ...SECURITY, ...this.offsets(this.received(id), size) } });
      case "PATCH":
        return this.append(req, id, size, created);
      case "GET":
        return this.read(req, id, size);
      case "DELETE":
        this.remove(id);
        return Response.json({}, { headers: SECURITY });
    }
    return fail(405, "method_not_allowed");
  }

  /** Rows touched since this object started, and what it holds (for the operator). */
  meter(): { rowsRead: number; rowsWritten: number; blobs: number; chunks: number } {
    const n = (sql: string): number => Number(this.ctx.storage.sql.exec(sql).toArray()[0]!.n);
    return { rowsRead: this.rowsRead, rowsWritten: this.rowsWritten, blobs: n("SELECT COUNT(*) AS n FROM blobs"), chunks: n("SELECT COUNT(*) AS n FROM chunks") };
  }

  /** Called by Home when an account goes away. */
  removeBlobs(ids: string[]): void {
    for (const id of ids) this.remove(id);
  }

  private remove(id: string): void {
    const b = this.busy.get(id); // what is still coming in is stopped and writes nothing any more
    if (b) {
      b.gone = true;
      b.stop();
    }
    this.q("DELETE FROM chunks WHERE id=?", id);
    this.q("DELETE FROM blobs WHERE id=?", id);
  }

  /**
   * Who asks about a file again, or sends more of it, has lost the connection it was coming over. This side may not hear of that
   * for minutes: what has come so far is kept and counted, and the file goes on from there.
   */
  private async settle(id: string): Promise<void> {
    for (let b = this.busy.get(id); b; b = this.busy.get(id)) {
      b.stop();
      await b.over;
    }
  }

  private async append(req: Request, id: string, size: number, created: number): Promise<Response> {
    await this.settle(id);
    const received = this.received(id);
    const off = Number(req.headers.get("Upload-Offset"));
    if (!Number.isSafeInteger(off) || off !== received) {
      await drain(req.body);
      return fail(409, "wrong_offset", this.offsets(received, size));
    }
    let stop = (): void => undefined;
    let over = (): void => undefined;
    const stopped = new Promise<{ done: true; value: undefined }>((r) => (stop = () => r({ done: true, value: undefined })));
    const me: Coming = { stop, over: new Promise<void>((r) => (over = r)), gone: false };
    this.busy.set(id, me);
    try {
      let idx = Math.floor(off / CHUNK);
      const buf = new Uint8Array(CHUNK);
      let have = off % CHUNK;
      if (have > 0) {
        const r = this.q("SELECT data FROM chunks WHERE id=? AND idx=?", id, idx)[0];
        const old = r ? new Uint8Array(r.data as ArrayBuffer) : new Uint8Array(0);
        if (old.length < have) {
          await drain(req.body);
          return fail(409, "wrong_offset", this.offsets(received, size));
        }
        buf.set(old.subarray(0, have)); // bytes written but never confirmed are dropped
      }
      let taken = 0;
      const limit = size - off;
      let interrupted = false;
      let begun = received > 0;
      const flush = (full: boolean): void => {
        if (have === 0 && !full) return;
        if (full && !begun) {
          // Before the first piece is stored, the file is written down and the daily tidying is ordered: if this side ends in the
          // middle and the phone never comes back, somebody still knows of these bytes and takes them away.
          begun = true;
          this.q("INSERT INTO blobs(id,created,size,received) VALUES(?,?,?,0) ON CONFLICT(id) DO NOTHING", id, created || Date.now(), size);
          this.ctx.waitUntil(this.tidyLater());
        }
        this.q("INSERT OR REPLACE INTO chunks(id,idx,data) VALUES(?,?,?)", id, idx, ab(buf.subarray(0, have)));
      };
      if (req.body && limit > 0) {
        const reader = req.body.getReader();
        try {
          while (taken < limit) {
            const { done, value } = await Promise.race([reader.read(), stopped]);
            if (done || !value || me.gone) {
              void reader.cancel().catch(() => undefined);
              break;
            }
            let part = value.subarray(0, Math.min(value.length, limit - taken));
            taken += part.length;
            while (part.length > 0) {
              const n = Math.min(part.length, CHUNK - have);
              buf.set(part.subarray(0, n), have);
              have += n;
              part = part.subarray(n);
              if (have === CHUNK) {
                flush(true);
                idx++;
                have = 0;
              }
            }
          }
          if (taken >= limit) await reader.cancel().catch(() => undefined);
        } catch {
          interrupted = true;
        }
      }
      if (me.gone) return fail(404, "not_found");
      flush(false);
      // Forget anything stored beyond what is now confirmed.
      this.q("DELETE FROM chunks WHERE id=? AND idx>?", id, have === 0 ? idx - 1 : idx);
      const now = off + taken;
      this.q(
        "INSERT INTO blobs(id,created,size,received) VALUES(?,?,?,?) ON CONFLICT(id) DO UPDATE SET received=excluded.received",
        id, created || Date.now(), size, now,
      );
      await this.tidyLater();
      const h = { ...SECURITY, ...this.offsets(now, size) };
      if (interrupted) return fail(400, "upload_interrupted", h); // what arrived is kept, the client continues from the offset
      const complete = now === size;
      return new Response(JSON.stringify({ received: now, complete }), { headers: { ...h, "Content-Type": "application/json", ...(complete ? { "X-Blob-Complete": "1" } : {}) } });
    } finally {
      this.busy.delete(id);
      over();
    }
  }

  private async tidyLater(): Promise<void> {
    if ((await this.ctx.storage.getAlarm()) !== null) return;
    this.rowsWritten++; // setting an alarm is billed as one row written
    await this.ctx.storage.setAlarm(Date.now() + DAY);
  }

  private read(req: Request, id: string, size: number): Response {
    const got = this.received(id);
    if (got < size || size === 0) return fail(404, "incomplete");
    let start = 0;
    let end = size - 1;
    let status = 200;
    const range = req.headers.get("Range");
    if (range) {
      const m = /^bytes=(\d*)-(\d*)$/.exec(range.trim());
      if (m && (m[1] !== "" || m[2] !== "")) {
        if (m[1] === "") {
          const n = Number(m[2]);
          if (n === 0) return new Response("invalid range: failed to overlap\n", { status: 416, headers: { ...SECURITY, "Content-Range": `bytes */${size}`, "Content-Type": "text/plain; charset=utf-8" } });
          start = Math.max(0, size - n);
        } else {
          start = Number(m[1]);
          if (m[2] !== "") end = Math.min(size - 1, Number(m[2]));
        }
        if (start >= size || start > end) return new Response("invalid range: failed to overlap\n", { status: 416, headers: { ...SECURITY, "Content-Range": `bytes */${size}`, "Content-Type": "text/plain; charset=utf-8" } });
        status = 206;
      }
    }
    const length = end - start + 1;
    let pos = start;
    const stream = new ReadableStream<Uint8Array>({
      pull: (c): void => {
        if (pos > end) {
          c.close();
          return;
        }
        const idx = Math.floor(pos / CHUNK);
        const r = this.q("SELECT data FROM chunks WHERE id=? AND idx=?", id, idx)[0];
        if (!r) {
          c.error(new Error("missing chunk"));
          return;
        }
        const data = new Uint8Array(r.data as ArrayBuffer);
        const from = pos - idx * CHUNK;
        const to = Math.min(data.length, from + (end - pos + 1));
        c.enqueue(data.slice(from, to));
        pos += to - from;
        if (to - from <= 0) c.error(new Error("short chunk"));
      },
    });
    const h: Record<string, string> = { ...SECURITY, "Content-Type": "application/octet-stream", "Accept-Ranges": "bytes", "Content-Length": String(length) };
    if (status === 206) h["Content-Range"] = `bytes ${start}-${end}/${size}`;
    return new Response(stream, { status, headers: h });
  }

  /** Daily: forget files past their life, and uploads nobody finished within two days. */
  override async alarm(): Promise<void> {
    this.tidy();
    const left = this.q("SELECT 1 AS x FROM blobs LIMIT 1");
    if (left.length > 0) await this.ctx.storage.setAlarm(Date.now() + DAY);
  }

  /** Public for the tests, which cannot wait for days. */
  tidy(now = Date.now()): void {
    const old = this.q("SELECT id FROM blobs WHERE created<? OR (received<size AND created<?)", now - this.cfg.blobLifeMs, now - 2 * DAY);
    for (const r of old) this.remove(String(r.id));
  }
}
