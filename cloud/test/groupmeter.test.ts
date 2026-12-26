// What a message in a large group costs the service: rows, requests and time. The numbers go to docs/audits/EDGES-BIGGROUPS.md.
// 60 % of the phones are away when it is written, and come later one after the other.
import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { Phone, Server, joined } from "./harness.ts";
import { standInGoogle } from "./standin.ts";

interface Cost { requests: number; wsIncoming: number; rowsRead: number; rowsWritten: number; ms: number }

/** What a text of a line or two takes up: the packet is filled up to 320 bytes, then encrypted. */
const LINE = 390;
const text = (n: number, size = LINE): string => `${n} `.padEnd(size, "x");

async function cost(s: Server, name: string, run: () => Promise<void>): Promise<Cost> {
  await new Promise((r) => setTimeout(r, 300));
  await s.resetMeter();
  const calls = Phone.calls;
  const t0 = performance.now();
  await run();
  const ms = performance.now() - t0;
  await new Promise((r) => setTimeout(r, 400)); // what goes on after the answer
  const m = await s.meter();
  const c: Cost = { requests: m.requests - 1, wsIncoming: m.wsMessages, rowsRead: m.rowsRead, rowsWritten: m.rowsWritten, ms: Math.round(ms) };
  console.log("GROUPMETER", JSON.stringify({ name, worker: Phone.calls - calls, ...c, billed: +(c.requests + c.wsIncoming / 20).toFixed(1) }));
  return c;
}

/** Many at once, but not all in the same moment. */
async function each<T>(all: T[], run: (x: T) => Promise<void>, width = 25): Promise<void> {
  for (let i = 0; i < all.length; i += width) await Promise.all(all.slice(i, i + width).map(run));
}

async function crowd(s: Server, n: number, can = false): Promise<{ sender: Phone; here: Phone[]; away: Phone[] }> {
  const all: Phone[] = [];
  await each([...Array(n).keys()], async (i) => { const p = (all[i] = await joined(s, `person_${n}_${i}`)); p.can = can; });
  if (can) await each(all, async (p) => { await p.want(200, p.do("PUT", "/v1/wake", { address: `address-${p.account}` })); await visit(p); });
  const [sender, ...rest] = all as [Phone, ...Phone[]];
  const cut = Math.round(rest.length * 0.4);
  const here = rest.slice(0, cut), away = rest.slice(cut);
  for (const p of [sender, ...here, ...away]) p.eager = true;
  await each([sender, ...here], async (p) => { await p.connect(); await p.next("idle"); });
  return { sender, here, away };
}

async function visit(p: Phone): Promise<void> {
  await p.connect();
  await p.next("idle");
  p.close();
  await p.closed();
}

describe("a message in a large group, one copy for each phone", () => {
  for (const n of [50, 500]) {
    it(`measures ${n} people`, async () => {
      const s = await Server.start();
      try {
        const { sender, here, away } = await crowd(s, n);
        await cost(s, `${n} people: nothing new, the phones that were away look in`, () => each(away, visit));
        const all = [...here, ...away];
        await cost(s, `${n} people: one message`, async () => {
          assert.equal((await sender.live(all.map((p) => sender.env("guid-of-a-message-0001", p, text(1))))).t, "sent");
        });
        await cost(s, `${n} people: the phones that were away look in and fetch it`, () => each(away, visit));
        await cost(s, `${n} people: who is there says that it came, the writer is there`, () => each(here, async (p) => { assert.equal((await p.live([p.env(`guid-came-${p.account}`, sender, text(2, 230))])).t, "sent"); }));
        sender.close();
        await sender.closed();
        await cost(s, `${n} people: all say that it was read, the writer is away`, () => each(all, async (p) => { await p.want(200, p.do("POST", "/v1/messages", { envelopes: [p.env(`guid-read-${p.account}`, sender, text(3, 230))] })); }));
        await cost(s, `${n} people: the writer looks in and fetches that`, () => visit(sender));
      } finally {
        await s.stop();
      }
    });
  }
});

const ROUND = "circle-of-the-meter-001";
/** The sealed key of a sender for a phone: to somebody new (with the beginning of a session), and to somebody known. */
const NEW_KEY = "k".repeat(1900), KEY = "k".repeat(260);
const MARK = Buffer.from("m".repeat(36)).toString("base64");

describe("a message in a large group, one copy for all", () => {
  for (const n of [50, 500]) {
    it(`measures ${n} people`, async () => {
      const g = standInGoogle();
      const s = await Server.start({ secrets: { FCM_KEY: g.key }, outbound: (r) => g.outbound(r), vars: { CIRCLE_WAIT_MS: "1000", CIRCLE_FLUSH_MS: "1000" } });
      try {
        const { sender, here, away } = await crowd(s, n, true);
        const all = [...here, ...away];
        const parts = (k: string) => Object.fromEntries(all.map((p) => [`${p.account}.1`, k]));
        /** All sleeping phones are woken: how long that takes. */
        const woken = async (): Promise<void> => { for (const end = Date.now() + 20_000; g.wakes.length < away.length && Date.now() < end; ) await new Promise((r) => setTimeout(r, 10)); assert.equal(g.wakes.length, away.length); };
        const read = (p: Phone, ts: number): void => p.placed(ROUND, ts, MARK);
        await cost(s, `circle of ${n}: opened, everybody seated`, async () => { await sender.want(200, sender.circle(ROUND, { add: all })); });
        await cost(s, `circle of ${n}: the keys of all`, async () => { await sender.want(200, sender.do("POST", "/v1/keys", { accounts: all.map((p) => p.account) })); });
        g.wakes.length = 0;
        await cost(s, `circle of ${n}: the first message, with the key for each`, async () => { assert.equal((await sender.cast(ROUND, "guid-of-the-first", text(1), { parts: parts(NEW_KEY) })).t, "sent"); await woken(); });
        await each(away, visit);
        await new Promise((r) => setTimeout(r, 2500));
        g.wakes.length = 0;
        let ts = 0;
        const sum = { rowsWritten: 0, billed: 0 };
        const add = (c: Cost): void => { sum.rowsWritten += c.rowsWritten; sum.billed += c.requests + c.wsIncoming / 20; };
        add(await cost(s, `circle of ${n}: one message, those who are away are woken`, async () => { const a = await sender.cast(ROUND, "guid-of-the-second", text(2)); assert.equal(a.t, "sent"); ts = a.ts; await woken(); await new Promise((r) => setTimeout(r, 2500)); }));
        add(await cost(s, `circle of ${n}: they come and fetch it`, async () => { await each(away, visit); await new Promise((r) => setTimeout(r, 2500)); }));
        add(await cost(s, `circle of ${n}: all read it, the writer looks at who has`, async () => {
          for (const p of here) read(p, ts);
          await each(away, async (p) => { await p.connect(); await p.next("idle"); read(p, ts); p.close(); await p.closed(); });
          sender.frame({ t: "marks", c: ROUND });
          assert.equal(Object.keys((await sender.next("marks")).raw.read).length, n - 1);
          // Counted to the end: also that its place is written down and the one copy deleted.
          for (const end = Date.now() + 40_000; (await s.stats() as unknown as { casts: number }).casts > 0; ) { assert.ok(Date.now() < end, "it was not deleted"); await new Promise((r) => setTimeout(r, 200)); }
        }));
        console.log("GROUPMETER", JSON.stringify({ name: `circle of ${n}: all of it`, ...sum }));
        assert.ok(sum.rowsWritten <= 40, `${sum.rowsWritten} rows written`);
        g.wakes.length = 0;
        await cost(s, `circle of ${n}: a new key for everybody, after somebody left`, async () => { await sender.circle(ROUND, { drop: [here[0]!] }); assert.equal((await sender.cast(ROUND, "guid-of-the-third", text(3), { parts: parts(KEY) })).t, "sent"); });
      } finally {
        await s.stop();
      }
    });
  }
});
