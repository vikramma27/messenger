// The owner's numbers: how many accounts there are and how many were in touch. Sums only: no account, no handle and no
// address ever leaves this file. The page that shows them is numberspage.ts.
//
// A day is India's day (UTC+5:30, no summer time), everywhere here. It is counted in whole days since 1 January 1970, as
// the UTC days elsewhere in the service are; `devices.seen_day` stays such a UTC day, because the apps show it.
import { hmac, hmacKey, utf8, b64url } from "./util.ts";

const DAY_MS = 86400000;
const INDIA_MS = 5.5 * 3600000;
/** So many days are kept: two years. */
export const DAYS_KEPT = 730;

/** India's day at this moment. */
export const dayOf = (ms: number): number => Math.floor((ms + INDIA_MS) / DAY_MS);
/** The moment at which this day begins in India. */
export const beginOf = (day: number): number => day * DAY_MS - INDIA_MS;
/** 2026-12-26 */
export const dateOf = (day: number): string => new Date(day * DAY_MS).toISOString().slice(0, 10);

/** The handles our own scripts sign up with (scripts/device): one of these, alone or with _ and five random letters. */
export const TEST_ROLES = ["local_user", "contact_one", "contact_two"] as const;
const FIVE = "[a-z]".repeat(5);
/** The condition that picks our test accounts out of `accounts`. Nothing in it comes from outside. */
const IS_TEST = `(${TEST_ROLES.map((r) => `handle='${r}' OR handle GLOB '${r}_${FIVE}'`).join(" OR ")})`;

export interface Sums {
  /** Accounts there are. */
  accounts: number;
  /** Accounts made on this day. */
  fresh: number;
  /** Accounts with a phone that was in touch on this day, and in the 7 and 30 days that end with it. */
  today: number;
  week: number;
  month: number;
  /** Phones signed in to these accounts. */
  phones: number;
}
export interface Day extends Sums {
  date: string;
}
export const COLUMNS = ["accounts", "fresh", "today", "week", "month", "phones"] as const satisfies readonly (keyof Sums)[];

/** Runs a statement and gives its rows (the store's own way, so that the rows are metered). */
type All = (q: string, ...b: SqlStorageValue[]) => Record<string, SqlStorageValue>[];

/**
 * The sums of one day. True for a day only as long as nothing of a later day has been written: a phone's row holds the last
 * day it was in touch, not every day. So the store counts a day before it writes the first thing of the next one.
 */
export function sumsOf(all: All, day: number): Sums {
  const r = all(
    `SELECT COUNT(*) AS accounts, COALESCE(SUM(a.created>=?),0) AS fresh, COALESCE(SUM(d.last=?),0) AS today,
      COALESCE(SUM(d.last BETWEEN ? AND ?),0) AS week, COALESCE(SUM(d.last BETWEEN ? AND ?),0) AS month, COALESCE(SUM(d.n),0) AS phones
      FROM accounts a LEFT JOIN (SELECT account, MAX(here_day) AS last, COUNT(*) AS n FROM devices GROUP BY account) d ON d.account=a.id
      WHERE a.created<? AND NOT ${IS_TEST}`,
    beginOf(day), day, day - 6, day, day - 29, day, beginOf(day + 1),
  )[0]!;
  return Object.fromEntries(COLUMNS.map((c) => [c, Number(r[c])])) as unknown as Sums;
}

/** Keeps the sums of a day that has ended (one that a backup brought back stays as it was counted then), and forgets those older than two years. */
export function keepDay(all: All, day: number): void {
  const s = sumsOf(all, day);
  all(
    `INSERT INTO days(day,${COLUMNS.join(",")}) VALUES(?,?,?,?,?,?,?) ON CONFLICT(day) DO NOTHING`,
    day, ...COLUMNS.map((c) => s[c]),
  );
  all("DELETE FROM days WHERE day<=?", day - DAYS_KEPT);
}

/** Every day that is kept, the oldest first. A day that was never counted (the service was being put back) is missing. */
export const keptDays = (all: All): Day[] =>
  all("SELECT * FROM days ORDER BY day").map((r) => ({ date: dateOf(Number(r.day)), ...(Object.fromEntries(COLUMNS.map((c) => [c, Number(r[c])])) as unknown as Sums) }));

/** How many accounts of our own tests are left out. */
export const testAccounts = (all: All): number => Number(all(`SELECT COUNT(*) AS n FROM accounts WHERE ${IS_TEST}`)[0]!.n);

/**
 * The key that opens the numbers and nothing else. It is worked out from the operator's token, here and on the owner's computer
 * (recovery.mjs), so nobody has to keep one more secret. The token cannot be worked out from it.
 */
export async function numbersKey(adminToken: string): Promise<string> {
  return b64url(await hmac(await hmacKey(utf8(adminToken)), "numbers"));
}
