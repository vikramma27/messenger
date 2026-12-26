// What a message in a large group costs the service: rows, requests and time. The numbers go to docs/audits/EDGES-BIGGROUPS.md.
// 60 % of the phones are away when it is written, and come later one after the other.
import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { Phone, Server, joined } from "./harness.ts";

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

async function crowd(s: Server, n: number): Promise<{ sender: Phone; here: Phone[]; away: Phone[] }> {
  const all: Phone[] = [];
  await each([...Array(n).keys()], async (i) => { all[i] = await joined(s, `person_${n}_${i}`); });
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
