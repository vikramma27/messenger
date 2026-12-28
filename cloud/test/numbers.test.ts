// The owner's numbers: who counts, on which day, what is kept, and who may see it. Time is moved with the test hook /admin/test/clock.
import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { existsSync, mkdtempSync, readdirSync, readFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { ADMIN, Phone, Server, joined } from "./harness.ts";
import { newOwnerKeys, unlock, type Locked } from "../src/lock.ts";
import { TEST_ROLES, beginOf, dateOf, dayOf, numbersKey } from "../src/numbers.ts";
import { checkWords, MASKS, qr } from "../src/qr.ts";

const here = dirname(fileURLToPath(import.meta.url));
const HOUR = 3600000;
const KEY = await numbersKey(ADMIN);

/** A day of its own for each test, tomorrow in India: wherever the real clock stands, nothing falls over a midnight. */
const FIRST = dayOf(Date.now()) + 1;
const at = async (s: Server, day: number, hour: number, alarm = false): Promise<void> => {
  const r = await s.admin("POST", "/admin/test/clock", { ms: Math.round(beginOf(FIRST + day) + hour * HOUR - Date.now()), alarm });
  assert.equal(r.status, 200);
};
const ask = (s: Server, key: string, path = "/v1/numbers", method = "GET"): Promise<Response> => fetch(s.url + path, { method, headers: key ? { Authorization: `Bearer ${key}` } : {} });
const numbers = async (s: Server): Promise<any> => {
  const r = await ask(s, KEY);
  assert.equal(r.status, 200);
  return r.json();
};
/** The kept sums of a day in one line: accounts, new, today, 7 days, 30 days, phones. */
const line = (n: any, day: number): string => {
  const d = n.days.find((x: { date: string }) => x.date === dateOf(FIRST + day));
  return d ? [d.accounts, d.fresh, d.today, d.week, d.month, d.phones].join(" ") : "none";
};
const now = (n: any): string => [n.now.accounts, n.now.fresh, n.now.today, n.now.week, n.now.month, n.now.phones].join(" ");
const look = (p: Phone): Promise<void> => p.want(200, p.do("GET", "/v1/devices"));

describe("the owner's numbers: who counts, and when", () => {
  it("sums of several days are right, and accounts of our own tests are left out", async () => {
    const s = await Server.start();
    try {
      await at(s, 0, 12);
      const [a, b, c] = [await joined(s, "host_a"), await joined(s, "guest_b"), await joined(s, "player_c")];
      for (const h of ["local_user_abcde", "contact_one_zzzzz", "contact_two_qwert", "contact_one"]) await joined(s, h);
      assert.equal(now(await numbers(s)), "3 3 3 3 3 3");
      await at(s, 1, 9);
      await joined(s, "guest_d");
      await look(a!);
      await at(s, 2, 20);
      await look(b!);
      await at(s, 9, 8);
      await look(c!);
      let n = await numbers(s);
      assert.equal(n.left, 4);
      assert.equal(n.today, dateOf(FIRST + 9));
      assert.equal(line(n, 0), "3 3 3 3 3 3");
      assert.equal(line(n, 1), "4 1 2 4 4 4", "a phone that came again the next day still counts on the day before");
      assert.equal(line(n, 2), "4 0 1 4 4 4");
      assert.equal(line(n, 6), "4 0 0 4 4 4", "days without anybody are kept too");
      assert.equal(line(n, 7), "4 0 0 3 4 4");
      assert.equal(line(n, 8), "4 0 0 1 4 4");
      assert.equal(line(n, 9), "none", "the day that is not over stands only in now");
      assert.equal(now(n), "4 0 1 1 4 4");
      await at(s, 31, 1);
      n = await numbers(s);
      assert.equal(line(n, 30), "4 0 0 0 4 4", "on day 30 the 30 days begin with day 1");
      assert.equal(now(n), "4 0 0 0 2 4", "and a day later with day 2");
    } finally {
      await s.stop();
    }
  });

  it("only what our scripts make is taken for a test account", async () => {
    const scripts = join(here, "../../scripts/device");
    const made = new Set(readdirSync(scripts).filter((f) => f.endsWith(".py")).flatMap((f) => [...readFileSync(join(scripts, f), "utf8").matchAll(/'(\w+)' \+ (?:e2e\.)?TAG\b/g)].map((m) => m[1]!)));
    assert.deepEqual([...made].sort(), [...TEST_ROLES].sort(), "a script signs up with another word: add it to TEST_ROLES in src/numbers.ts");
    assert.match(readFileSync(join(here, "../../.github/workflows/build.yml"), "utf8"), /TAG="_\$\(tr -dc a-z < \/dev\/urandom \| head -c 5\)"/);
    const s = await Server.start();
    try {
      for (const h of ["local_user_abcd", "local_user_abcdef", "local_user_ab1de", "local_userabcde", "a_local_user", "contact_three"]) await joined(s, h);
      const n = await numbers(s);
      assert.deepEqual([n.now.accounts, n.left], [6, 0]);
    } finally {
      await s.stop();
    }
  });

  it("a day is India's day: it ends at 18:30 UTC, and midnight in UTC changes nothing", async () => {
    assert.equal(dateOf(dayOf(Date.UTC(2026, 11, 26, 18, 29, 59, 999))), "2026-12-26");
    assert.equal(dateOf(dayOf(Date.UTC(2026, 11, 26, 18, 30))), "2026-12-27");
    assert.equal(beginOf(dayOf(Date.UTC(2026, 11, 26, 18, 30))), Date.UTC(2026, 11, 26, 18, 30));
    const s = await Server.start();
    try {
      await at(s, 0, 23.9);
      const a = await joined(s, "host_late");
      await at(s, 1, 0.1);
      await joined(s, "guest_early");
      await at(s, 1, 5.6); // after midnight in UTC
      await look(a);
      const n = await numbers(s);
      assert.equal(line(n, 0), "1 1 1 1 1 1");
      assert.equal(now(n), "2 1 2 2 2 2");
      assert.ok(n.days.every((d: { date: string }) => d.date < n.today));
    } finally {
      await s.stop();
    }
  });

  it("a phone is written down once a day, whatever it does", async () => {
    const s = await Server.start();
    const wrote = async (run: () => Promise<unknown>): Promise<number> => {
      await s.resetMeter();
      await run();
      return (await s.meter()).rowsWritten;
    };
    try {
      await at(s, 0, 10);
      const a = await joined(s, "host_once");
      const b = await joined(s, "guest_once");
      assert.equal(await wrote(() => look(a)), 0, "signing up was its contact of the day");
      await at(s, 1, 10);
      const first = await wrote(() => look(a));
      const second = await wrote(() => look(b));
      console.log("ROWS", JSON.stringify({ firstPhoneOfTheDay: first, eachOther: second }));
      assert.ok(first <= 4, `the ended day and the first phone: ${first} rows`);
      assert.equal(second, 1);
      assert.equal(await wrote(async () => { await look(a); await look(b); await a.want(200, a.do("GET", "/v1/keys")); }), 0);
      const line_ = await wrote(async () => { await b.connect(); await b.next("idle"); b.frame({ t: "clock", n: 1 }); await b.next("clock"); });
      assert.equal(line_, 0, "nor does a line, or what is said over it");
      b.close();
    } finally {
      await s.stop();
    }
  });

  it("a line that stays open over midnight counts on the new day, without a word from the phone; a closed one does not", async () => {
    const s = await Server.start();
    try {
      await at(s, 0, 22);
      const [a, b] = [await joined(s, "host_awake"), await joined(s, "guest_gone")];
      await a!.connect();
      await a!.next("idle");
      await b!.connect();
      await b!.next("idle");
      b!.close();
      await b!.closed();
      await at(s, 1, 0.01, true); // midnight: the service's own clock goes off, nobody calls
      await new Promise((r) => setTimeout(r, 600));
      await s.resetMeter();
      const n = await numbers(s);
      assert.equal((await s.meter()).rowsWritten, 0, "the service has turned the day by itself");
      assert.equal(line(n, 0), "2 2 2 2 2 2");
      assert.equal(now(n), "2 0 1 2 2 2");
      a!.close();
    } finally {
      await s.stop();
    }
  });

  it("a deleted account is gone from the numbers of now, and the sums of days that are over stay", async () => {
    const s = await Server.start();
    try {
      await at(s, 0, 10);
      const a = await joined(s, "host_leaves");
      await joined(s, "guest_stays");
      await at(s, 1, 10);
      await a.want(200, a.do("DELETE", "/v1/accounts/me"));
      const n = await numbers(s);
      assert.equal(line(n, 0), "2 2 2 2 2 2");
      assert.equal(now(n), "1 0 0 1 1 1");
    } finally {
      await s.stop();
    }
  });

  it("the sums are kept for two years and survive a restart", async () => {
    const s = await Server.start();
    try {
      await at(s, 0, 10);
      await joined(s, "host_long");
      await at(s, 1, 10);
      await numbers(s);
      await s.restart();
      assert.equal(line(await numbers(s), 0), "1 1 1 1 1 1");
      await at(s, 729, 10);
      await numbers(s);
      assert.equal(line(await numbers(s), 0), "1 1 1 1 1 1");
      await at(s, 731, 10);
      assert.equal(line(await numbers(s), 0), "none");
      assert.equal(line(await numbers(s), 730), "1 0 0 0 0 1");
    } finally {
      await s.stop();
    }
  });
});

describe("the owner's numbers: older apps and older backups", () => {
  it("older apps get what they got: the day of a phone stays a UTC day", async () => {
    const s = await Server.start();
    try {
      const a = await joined(s, "host_old_app");
      const before = Math.floor(Date.now() / 86400000);
      const d = (await a.do("GET", "/v1/devices")).json.devices[0];
      assert.deepEqual(Object.keys(d).sort(), ["created", "id", "name", "seenDay"]);
      assert.ok(d.seenDay === before || d.seenDay === before + 1 && Math.floor(Date.now() / 86400000) === before + 1);
    } finally {
      await s.stop();
    }
  });

  it("a backup brings the kept days back, and one from before the numbers can still be restored", async () => {
    const keys = await newOwnerKeys();
    const old = await Server.start({ secrets: { BACKUP_KEY: JSON.stringify(keys.publicJwk) } });
    let plain: any;
    try {
      await at(old, 0, 10);
      await joined(old, "host_kept");
      await at(old, 1, 10);
      await numbers(old);
      plain = await unlock((await old.admin("GET", "/admin/backup")).json as Locked, keys.privateJwk);
    } finally {
      await old.stop();
    }
    const back = async (p: unknown): Promise<any> => {
      const s = await Server.start();
      try {
        const r = await s.admin("POST", "/admin/restore", p);
        assert.equal(r.status, 200, JSON.stringify(r.json));
        await at(s, 2, 10);
        return await numbers(s);
      } finally {
        await s.stop();
      }
    };
    assert.equal(line(await back(plain), 0), "1 1 1 1 1 1");
    // as it was made before: no table of days, no day of India
    delete plain.tables.days;
    for (const d of plain.tables.devices) delete d.here_day;
    plain.schema = 6;
    const n = await back(plain);
    assert.equal(line(n, 0), "none", "nothing is made up for the days before");
    assert.equal(n.now.accounts, 1);
    assert.equal(n.now.week, 1, "the day it was last there is taken from the old column");
  });
});

describe("the owner's numbers: who may see them", () => {
  it("the key from the link opens them; nothing else does, and the key opens nothing else", async () => {
    const s = await Server.start();
    try {
      const a = await joined(s, "host_private");
      const wrong = (KEY[0] === "A" ? "B" : "A") + KEY.slice(1);
      for (const k of ["", "x", ADMIN, wrong, KEY.slice(1), KEY + "A", a.tok]) assert.equal((await ask(s, k)).status, 401, k);
      const r = await ask(s, KEY);
      assert.equal(r.status, 200);
      assert.equal(r.headers.get("Cache-Control"), "no-store");
      const text = await r.text();
      assert.deepEqual(Object.keys(JSON.parse(text)).sort(), ["at", "days", "left", "now", "today", "words"]);
      for (const secret of ["host_private", a.account, KEY, ADMIN]) assert.ok(!text.includes(secret));
      for (const [m, p] of [["GET", "/admin/stats"], ["GET", "/admin/accounts"], ["GET", "/admin/backup"], ["POST", "/admin/invite"], ["GET", "/v1/accounts/me"], ["GET", "/v1/devices"], ["GET", "/v1/ws"]] as const) assert.equal((await ask(s, KEY, p, m)).status, 401, p);
      assert.equal((await ask(s, KEY, "/v1/numbers", "POST")).status, 405);
      assert.equal((await fetch(`${s.url}/v1/numbers?key=${KEY}`)).status, 401, "never in the address");
    } finally {
      await s.stop();
    }
  });

  it("guessing is slowed down, and the right key still works meanwhile", async () => {
    const s = await Server.start({ vars: { NO_LIMITS: "false" } });
    try {
      const got: number[] = [];
      for (let i = 0; i < 14; i++) got.push((await ask(s, `guess-${i}`)).status);
      assert.deepEqual([...new Set(got)], [401, 429]);
      assert.equal(got.filter((x) => x === 401).length, 10);
      assert.equal((await ask(s, KEY)).status, 200);
    } finally {
      await s.stop();
    }
  });

  it("without an operator's token, or with one that can be guessed, there is no such door", async () => {
    for (const token of ["", "short"]) {
      const s = await Server.start({ vars: { ADMIN_TOKEN: token } });
      try {
        assert.equal((await ask(s, token ? await numbersKey(token) : "x")).status, 404);
        assert.equal((await fetch(`${s.url}/numbers`)).status, 200, "the page is there and says so");
      } finally {
        await s.stop();
      }
    }
  });

  it("the page itself holds no number and no key", async () => {
    const s = await Server.start({ vars: { DOWNLOAD: "https://github.com/example/app/releases/latest/download/app.apk" } });
    try {
      const get = async (): Promise<{ html: string; r: Response }> => {
        const r = await fetch(`${s.url}/numbers`);
        const nonce = /nonce-([\w-]+)/.exec(r.headers.get("Content-Security-Policy")!)![1]!;
        return { r, html: (await r.text()).replaceAll(nonce, "NONCE") };
      };
      const empty = await get();
      for (let i = 0; i < 3; i++) await joined(s, `guest_${i}`);
      const { r, html } = await get();
      assert.equal(html, empty.html, "the same page, whatever there is to count");
      assert.ok(!html.includes(KEY) && !html.includes(ADMIN));
      assert.equal(r.headers.get("X-Robots-Tag"), "noindex, nofollow");
      assert.match(html, /<meta name="robots" content="noindex,nofollow">/);
      const csp = r.headers.get("Content-Security-Policy")!;
      assert.match(csp, /^default-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'; connect-src 'self' https:\/\/api\.github\.com; font-src data:; img-src data:; style-src 'nonce-[\w-]+'; script-src 'nonce-[\w-]+'$/);
      assert.ok(!/<(script|link|img|iframe)[^>]+(src|href)="(?!data:)/.test(html), "nothing is loaded from elsewhere");
    } finally {
      await s.stop();
    }
  });
});

/** Reads a code back the way a camera's program does, from the squares alone. */
function read(m: boolean[][]): string {
  const n = m.length, version = (n - 17) / 4;
  const bit = (x: number, y: number): number => (m[y]![x] ? 1 : 0);
  // The format word beside the first corner, and its copy: error correction M with mask 0 to 7, as the standard lists them.
  const FORMATS = ["101010000010010", "101000100100101", "101111001111100", "101101101001011", "100010111111001", "100000011001110", "100111110010111", "100101010100000"];
  const one = [0, 1, 2, 3, 4, 5, 7].map((x) => bit(x, 8)).join("") + [8, 7, 5, 4, 3, 2, 1, 0].map((y) => bit(8, y)).join("");
  const two = [1, 2, 3, 4, 5, 6, 7].map((k) => bit(8, n - k)).join("") + [8, 7, 6, 5, 4, 3, 2, 1].map((k) => bit(n - k, 8)).join("");
  const mask = FORMATS.indexOf(one);
  assert.ok(mask >= 0, `no format of this kind: ${one}`);
  assert.equal(two, one);
  const lines = [[], [18], [22], [26], [30], [34], [22, 38], [24, 42], [26, 46]][version - 1]!;
  const fixed = (x: number, y: number): boolean => {
    if (x === 6 || y === 6 || (x < 9 && y < 9) || (x < 9 && y > n - 9) || (x > n - 9 && y < 9)) return true;
    if (version >= 7 && ((x < 6 && y > n - 12) || (y < 6 && x > n - 12))) return true;
    const all = [6, ...lines], last = lines.at(-1) ?? 0;
    return lines.length > 0 && all.some((cx) => all.some((cy) => !(cx === 6 && (cy === 6 || cy === last)) && !(cy === 6 && cx === last) && Math.abs(x - cx) < 3 && Math.abs(y - cy) < 3));
  };
  const bits: number[] = [];
  let up = true;
  for (let right = n - 1; right > 0; right -= right === 8 ? 3 : 2, up = !up) {
    for (let k = 0; k < n; k++) for (const x of [right, right - 1]) { const y = up ? n - 1 - k : k; if (!fixed(x, y)) bits.push(bit(x, y) ^ (MASKS[mask]!(x, y) ? 1 : 0)); }
  }
  const words = Array.from({ length: bits.length >> 3 }, (_, i) => parseInt(bits.slice(i * 8, i * 8 + 8).join(""), 2));
  const [checks, sizes] = ([[10, [16]], [16, [28]], [26, [44]], [18, [32, 32]], [24, [43, 43]], [16, [27, 27, 27, 27]], [18, [31, 31, 31, 31]], [22, [38, 38, 39, 39]], [22, [36, 36, 36, 37, 37]]] as [number, number[]][])[version - 1]!;
  assert.equal(words.length, sizes.reduce((a, x) => a + x + checks, 0), "as many words as this size holds");
  const data = sizes.map((): number[] => []), extra = sizes.map((): number[] => []);
  let at_ = 0;
  for (let i = 0; i < Math.max(...sizes); i++) sizes.forEach((s, b) => { if (i < s) data[b]!.push(words[at_++]!); });
  for (let i = 0; i < checks; i++) sizes.forEach((_, b) => extra[b]!.push(words[at_++]!));
  data.forEach((d, b) => assert.deepEqual(checkWords(d, checks), extra[b]));
  const all = data.flat().map((w) => w.toString(2).padStart(8, "0")).join("");
  assert.equal(all.slice(0, 4), "0100", "bytes");
  const long = parseInt(all.slice(4, 12), 2);
  return Buffer.from(Array.from({ length: long }, (_, i) => parseInt(all.slice(12 + i * 8, 20 + i * 8), 2))).toString("utf8");
}

describe("the owner's link", () => {
  it("the square code says what was put into it, in every size", () => {
    assert.deepEqual(checkWords([16, 32, 12, 86, 97, 128, 236, 17, 236, 17, 236, 17, 236, 17, 236, 17], 10), [165, 36, 212, 193, 237, 54, 199, 135, 44, 85], "the example in the standard");
    for (const long of [1, 14, 15, 26, 42, 43, 62, 84, 99, 106, 122, 152, 180]) {
      const text = Array.from({ length: long }, (_, i) => "https://example.test/numbers#Az09_-"[(i * 7 + long) % 35]).join("");
      assert.equal(read(qr(text)), text, `${long} characters`);
    }
    assert.throws(() => qr("x".repeat(181)));
  });

  it("recovery.mjs numbers writes the page with the link and its code, and never prints the key", async () => {
    const file = join(mkdtempSync(join(tmpdir(), "relay-numbers-")), "link.html");
    const tool = (token: string, ...a: string[]): { code: number | null; out: string } => {
      const r = spawnSync(process.execPath, [join(here, "..", "recovery.mjs"), "numbers", ...a], { env: { ...process.env, ADMIN_TOKEN: token }, encoding: "utf8" });
      return { code: r.status, out: `${r.stdout}${r.stderr}` };
    };
    const s = await Server.start();
    try {
      const other = tool("another-admin-token-0123456789", s.url, file);
      assert.notEqual(other.code, 0);
      assert.match(other.out, /another ADMIN_TOKEN/);
      assert.notEqual(tool("short", s.url, file).code, 0);
      assert.ok(!existsSync(file), "no page with a link that opens nothing");
      const r = tool(ADMIN, s.url, file);
      assert.equal(r.code, 0, r.out);
      assert.ok(!r.out.includes(KEY) && !r.out.includes(ADMIN));
      const html = readFileSync(file, "utf8");
      assert.ok(!html.includes(ADMIN));
      const link = /<a href="([^"]+)"/.exec(html)![1]!;
      assert.equal(link, `${s.url}/numbers#${KEY}`);
      const size = Number(/viewBox="0 0 (\d+)/.exec(html)![1]) - 8;
      const m = Array.from({ length: size }, () => new Array<boolean>(size).fill(false));
      for (const [, x, y] of html.matchAll(/M(\d+) (\d+)h1v1h-1z/g)) m[Number(y) - 4]![Number(x) - 4] = true;
      assert.equal(read(m), link);
    } finally {
      await s.stop();
    }
  });
});
