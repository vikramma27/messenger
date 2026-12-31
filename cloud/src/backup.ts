// What a backup of the service holds, and how it is put back into an empty service.
// Kept: the accounts, their phones and keys, open invitations, the game scores, the halves that open people's own
// copies, the owner's sums of each day, who wants to be found by number (hashed), and the key that hides addresses. Not kept: waiting messages and files (end-to-end locked, short-lived, and the
// phones send again what was not confirmed), game tables in play, counters and limits. Nor the one-time keys: some of
// them would have been used since the backup was made, and what a stranger locks with a used key can never be opened. The
// phones bring new ones by themselves; until then the lasting keys of each phone serve.
import { migrations } from "./schema.ts";

export const KEPT = ["accounts", "devices", "invites", "duels", "halves", "days", "phone"] as const;
const KEPT_SETTINGS = ["mac_key"];

type Value = SqlStorageValue | { b: string };
export interface Plain {
  schema: number;
  tables: Record<string, Record<string, Value>[]>;
  settings: Record<string, string>;
}

const b64 = (b: ArrayBuffer): string => {
  const u = new Uint8Array(b);
  let s = "";
  for (let i = 0; i < u.length; i += 0x8000) s += String.fromCharCode(...u.subarray(i, i + 0x8000));
  return btoa(s);
};
const unb64 = (s: string): ArrayBuffer => Uint8Array.from(atob(s), (c) => c.charCodeAt(0)).buffer;

export function exportKept(sql: SqlStorage): Plain {
  const tables: Plain["tables"] = {};
  for (const t of KEPT) {
    tables[t] = sql.exec(`SELECT * FROM ${t}`).toArray().map((r) => Object.fromEntries(Object.entries(r).map(([k, v]) => [k, v instanceof ArrayBuffer ? { b: b64(v) } : v])));
  }
  for (const d of tables.devices!) {
    d.token_hash = null; // sign-in tokens are not kept: the phones sign in again with their own keys
    d.token_expires = 0;
  }
  const settings: Record<string, string> = {};
  for (const k of KEPT_SETTINGS) {
    const r = sql.exec("SELECT v FROM settings WHERE k = ?", k).toArray()[0];
    if (r?.v instanceof ArrayBuffer) settings[k] = b64(r.v);
  }
  return { schema: migrations.length, tables, settings };
}

/** Puts a backup into this service. Only into one without accounts, so nothing present is overwritten. Returns the rows per table. */
export function importKept(sql: SqlStorage, p: Plain): Record<string, number> {
  if (typeof p?.schema !== "number" || typeof p.tables !== "object") throw new Error("not a backup");
  if (p.schema > migrations.length) throw new Error("newer than this service");
  if (Number(sql.exec("SELECT count(*) AS n FROM accounts").one().n) > 0) throw new Error("not empty");
  const counts: Record<string, number> = {};
  for (const t of KEPT) {
    const rows = p.tables[t] ?? [];
    const cols = new Set(sql.exec(`SELECT name FROM pragma_table_info('${t}')`).toArray().map((r) => String(r.name)));
    sql.exec(`DELETE FROM ${t}`);
    for (const r of rows) {
      const keys = Object.keys(r).filter((k) => cols.has(k));
      const vals = keys.map((k) => {
        const v = r[k];
        return v !== null && typeof v === "object" && "b" in v ? unb64(v.b) : (v as SqlStorageValue);
      });
      sql.exec(`INSERT INTO ${t} (${keys.join(",")}) VALUES (${keys.map(() => "?").join(",")})`, ...vals);
    }
    counts[t] = rows.length;
  }
  sql.exec("UPDATE devices SET here_day = seen_day WHERE here_day = 0"); // a backup from before the numbers knows only the other day
  for (const [k, v] of Object.entries(p.settings ?? {})) {
    if (KEPT_SETTINGS.includes(k)) sql.exec("INSERT INTO settings(k,v) VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v", k, unb64(v));
  }
  return counts;
}
