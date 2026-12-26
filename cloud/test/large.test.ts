// Groups of up to a hundred people. Each phone gets its own encrypted copy, as in every group; what is new is only the number, and that the
// service can say whose app is too old for it.
import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { Phone, Server, joined } from "./harness.ts";

const DAY = 86400000;
const pause = (ms: number) => new Promise((r) => setTimeout(r, ms));
/** What a text of a line or two takes up: the packet is filled up to 320 bytes, then encrypted. */
const LINE = 390;
/** The news of a group with a hundred people: names, keys and rights of all of them. */
const NEWS = 17_000;
const line = (what: string, size = LINE): string => `${what} `.padEnd(size, "x");
const said = (m: any): string => Buffer.from(m.body, "base64").toString().split(" ")[0]!;

async function each<T>(all: T[], run: (x: T, i: number) => Promise<void>, width = 20): Promise<void> {
  for (let i = 0; i < all.length; i += width) await Promise.all(all.slice(i, i + width).map((x, k) => run(x, i + k)));
}

async function people(s: Server, n: number): Promise<Phone[]> {
  const all: Phone[] = [];
  await each([...Array(n).keys()], async (i) => { all[i] = await joined(s, `member_${i}`); });
  return all;
}

async function online(p: Phone): Promise<void> {
  p.eager = true;
  await p.connect();
  await p.next("idle");
}

async function gone(p: Phone): Promise<void> {
  p.close();
  await p.closed();
}

/** Comes, takes what waits, and goes. */
async function visit(p: Phone): Promise<string[]> {
  p.eager = true;
  await p.connect();
  const end = Date.now() + 8000;
  while (p.take("idle").length === 0) { // not next("idle"): that throws away what came before it
    assert.ok(Date.now() < end && p.closeCode === null, "the service never said that this was all");
    await pause(10);
  }
  const got = p.take("msgs").flatMap((f) => f.msgs).map(said);
  await gone(p);
  return got;
}

describe("a group of a hundred people", () => {
  it("everybody gets everything once and in order, also who was away and who comes back late; who was removed gets nothing after that, who is new nothing from before", async () => {
    const s = await Server.start({ vars: { HAND_MS: "6000" } });
    try {
      const [a, ...all] = (await people(s, 101)) as [Phone, ...Phone[]];
      const extra = all.pop()!;
      const here = all.slice(0, 40), away = all.slice(40);
      const removed = away[0]!, late = away[1]!;
      await each([a, ...here], online);
      const first = all.map((p) => a.env("guid-of-the-first", p, line("one")));
      assert.equal((await a.live(first)).t, "sent");
      assert.equal((await a.live(first)).t, "sent"); // sent again, as after a lost answer
      assert.equal((await s.stats()).queued, away.length);
      const now = [...all.filter((p) => p !== removed), extra];
      assert.equal((await a.live(now.map((p) => a.env("guid-of-the-second", p, line("two"))))).t, "sent");
      for (const p of here) assert.deepEqual(p.texts().map((x) => x.split(" ")[0]), ["one", "two"]);
      await each(away.filter((p) => p !== late), async (p) => assert.deepEqual(await visit(p), p === removed ? ["one"] : ["one", "two"]));
      assert.deepEqual(await visit(extra), ["two"]);
      await s.restart();
      await s.admin("POST", "/admin/test/later", { days: 14 });
      assert.deepEqual(await visit(late), ["one", "two"], "two weeks later all of it is still there");
      assert.equal((await s.stats()).queued, 0);
    } finally {
      await s.stop();
    }
  });

  it("many write at the same moment, and nothing is lost or doubled", async () => {
    const s = await Server.start({ vars: { HAND_MS: "6000" } });
    try {
      const all = await people(s, 100);
      const here = all.slice(0, 40), away = all.slice(40);
      await each(here, online);
      const sent: string[] = [];
      await Promise.all(here.slice(0, 10).map(async (p, i) => {
        for (let n = 0; n < 6; n++) {
          sent.push(`w${i}-${n}`);
          assert.equal((await p.live(all.filter((x) => x !== p).map((x) => p.env(`guid-${i}-${n}-of-many`, x, line(`w${i}-${n}`))))).t, "sent");
        }
      }));
      const own = (p: Phone, w: string) => here.indexOf(p) >= 0 && w.startsWith(`w${here.indexOf(p)}-`);
      const right = (p: Phone, got: string[]) => {
        assert.deepEqual([...got].sort(), sent.filter((w) => !own(p, w)).sort());
        for (let i = 0; i < 10; i++) assert.deepEqual(got.filter((w) => w.startsWith(`w${i}-`)), [...Array(6).keys()].map((n) => `w${i}-${n}`).filter((w) => !own(p, w)), "each writer's in the order they were written");
      };
      await pause(300);
      for (const p of here) right(p, p.texts().map((x) => x.split(" ")[0]!));
      await each(away, async (p) => right(p, await visit(p)));
      assert.equal((await s.stats()).queued, 0);
    } finally {
      await s.stop();
    }
  });

  it("what one message costs the service, when 60 of 100 phones are away", async () => {
    const s = await Server.start();
    try {
      const [a, ...all] = (await people(s, 100)) as [Phone, ...Phone[]];
      const here = all.slice(0, 40), away = all.slice(40);
      const sum = { rowsWritten: 0, billed: 0 };
      const cost = async (name: string, run: () => Promise<void>, counts = true) => {
        await pause(300);
        await s.resetMeter();
        const calls = Phone.calls;
        await run();
        await pause(400); // what goes on after the answer
        const m = await s.meter();
        const c = { worker: Phone.calls - calls, requests: m.requests - 1, wsIncoming: m.wsMessages, rowsRead: m.rowsRead, rowsWritten: m.rowsWritten, billed: +(m.requests - 1 + m.wsMessages / 20).toFixed(1) };
        console.log("GROUPMETER", JSON.stringify({ name, ...c }));
        if (counts) { sum.rowsWritten += c.rowsWritten; sum.billed += c.billed; }
        return c;
      };
      await each([a, ...here], online);
      await each(away, async (p) => { await visit(p); });
      await cost("100 people: the keys of all, once for each writer", async () => { await each(all, async (p) => { await a.want(200, a.do("GET", `/v1/keys/${p.account}`)); }); }, false);
      await cost("100 people: the news of the group", async () => { await a.want(200, a.do("POST", "/v1/messages", { envelopes: all.map((p) => a.env("guid-of-the-news", p, line("news", NEWS))) })); }, false);
      await each(away, async (p) => { await visit(p); });
      const one = await cost("100 people: one message", async () => { assert.equal((await a.live(all.map((p) => a.env("guid-of-the-message", p, line("one"))))).t, "sent"); });
      await cost("100 people: the phones that were away come and fetch it", () => each(away, async (p) => { await visit(p); }));
      await gone(a);
      await cost("100 people: all say that it was read, the writer is away", () => each(all, async (p) => { await p.want(200, p.do("POST", "/v1/messages", { envelopes: [p.env(`guid-read-${p.account}`, a, line("read", 230))] })); }));
      await cost("100 people: the writer comes and fetches that", async () => { await visit(a); });
      console.log("GROUPMETER", JSON.stringify({ name: "100 people: all of it", ...sum }));
      assert.ok(one.rowsWritten <= 62, `one row for each phone that is away: ${one.rowsWritten}`);
      assert.ok(sum.rowsWritten <= 330, `${sum.rowsWritten} rows for one message that all have read`);
      assert.ok(sum.billed <= 240, `${sum.billed} requests for one message that all have read`);
    } finally {
      await s.stop();
    }
  });
});

describe("whose app is too old for a group of more than fifty people", () => {
  const older = async (p: Phone, all: Phone[]): Promise<string[]> => {
    const r = await p.do("POST", "/v1/older", { accounts: all.map((x) => x.account) });
    assert.equal(r.status, 200, r.bytes.toString());
    return r.json.older;
  };

  it("everybody until their app has said that it can, on each of their phones", async () => {
    const s = await Server.start();
    try {
      const [a, b, c] = (await people(s, 3)) as [Phone, Phone, Phone];
      a.can = b.can = true;
      assert.deepEqual(await older(a, [a, b, c]), [a.account, b.account, c.account], "nobody has connected yet");
      await each([a, b, c], async (p) => { await visit(p); });
      assert.deepEqual(await older(a, [a, b, c]), [c.account]);
      // Somebody's second phone has an app from before.
      const b2 = new Phone(s);
      await b2.want(200, b2.addTo(b.account, false, b.recovery));
      await visit(b2);
      assert.deepEqual(await older(a, [b, c]), [b.account, c.account]);
      b2.can = true;
      await visit(b2);
      await s.restart();
      assert.deepEqual(await older(a, [b, c]), [c.account], "it is kept");
      await b.want(200, b.do("DELETE", `/v1/devices/${b2.device}`));
      assert.deepEqual(await older(a, [b, b, a]), []);
      // An app from before was put on the phone again.
      b.can = false;
      await visit(b);
      assert.deepEqual(await older(a, [b]), [b.account]);
    } finally {
      await s.stop();
    }
  });

  it("a phone that was not in touch for thirty days stands in nobody's way, and counts again when it comes back", async () => {
    const s = await Server.start();
    try {
      const [a, b] = (await people(s, 2)) as [Phone, Phone];
      a.can = true;
      await each([a, b], async (p) => { await visit(p); });
      const on = async (days: number) => { await s.admin("POST", "/admin/test/clock", { ms: days * DAY, alarm: true }); await pause(300); await visit(a); };
      await on(29);
      assert.deepEqual(await older(a, [b]), [b.account]);
      await on(32);
      assert.deepEqual(await older(a, [b]), []);
      await visit(b);
      assert.deepEqual(await older(a, [b]), [b.account]);
    } finally {
      await s.stop();
    }
  });

  it("is written down once, not each time a phone connects, and is asked only by who has an account, for a group's worth of people", async () => {
    const s = await Server.start();
    try {
      const [a] = (await people(s, 1)) as [Phone];
      a.can = true;
      await visit(a);
      await s.resetMeter();
      await visit(a);
      await pause(200);
      assert.equal((await s.meter()).rowsWritten, 0);
      assert.deepEqual(await older(a, []), []);
      assert.deepEqual((await a.do("POST", "/v1/older", { accounts: ["nobody-has-this-one"] })).json.older, []);
      assert.equal((await a.do("POST", "/v1/older", { accounts: Array(201).fill("x") })).status, 400);
      assert.equal((await a.do("POST", "/v1/older", { accounts: [""] })).status, 400);
      assert.equal((await new Phone(s).do("POST", "/v1/older", { accounts: [a.account] })).status, 401);
    } finally {
      await s.stop();
    }
  });
});
