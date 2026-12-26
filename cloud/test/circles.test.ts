// Groups as the service sees them: one copy for all, and each phone keeps its place. See docs/audits/EDGES-BIGGROUPS.md.
import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { Phone, Server, defaultVars, joined, randomData } from "./harness.ts";
import { standInGoogle } from "./standin.ts";

const ROUND = "circle-of-the-tests-0001";
const rest = (ms: number): Promise<void> => new Promise((r) => setTimeout(r, ms));

async function until(what: string, ok: () => boolean | Promise<boolean>, ms = 8000): Promise<void> {
  const end = Date.now() + ms;
  while (!(await ok())) { if (Date.now() > end) throw new Error(`timed out: ${what}`); await rest(20); }
}

async function person(s: Server, name: string, on = true): Promise<Phone> {
  const p = await joined(s, name);
  p.can = p.eager = true;
  await p.connect();
  await p.next("idle");
  if (!on) await gone(p);
  return p;
}

async function gone(p: Phone): Promise<void> { p.close(); await p.closed(); }
async function back(p: Phone): Promise<void> { await p.connect(); await p.next("idle"); }

async function people(s: Server, n: number, on = true): Promise<Phone[]> {
  const all: Phone[] = [];
  for (let i = 0; i < n; i += 20) await Promise.all([...Array(Math.min(20, n - i)).keys()].map(async (k) => { all[i + k] = await person(s, `person_${i + k}`, on); }));
  return all;
}

async function told(p: Phone, circle: string, n: number): Promise<string[]> {
  await until(`${n} messages`, () => p.casts(circle).length >= n);
  return p.casts(circle);
}

async function served(vars: Record<string, string>, run: (s: Server, g: ReturnType<typeof standInGoogle>) => Promise<void>): Promise<void> {
  const g = standInGoogle();
  const s = await Server.start({ vars, secrets: { FCM_KEY: g.key }, outbound: (r) => g.outbound(r) });
  try { await run(s, g); } finally { await s.stop(); }
}

describe("one message for many", () => {
  it("lies there once; each phone gets it with its own part, and it goes when all have it", () => served({}, async (s) => {
    const [a, b, c] = (await people(s, 3)) as [Phone, Phone, Phone];
    await a.want(200, a.circle(ROUND, { add: [b, c], leads: [a] }));
    await gone(c);
    const parts = { [`${b.account}.1`]: "key for b", [`${c.account}.1`]: "key for c" };
    assert.equal((await a.cast(ROUND, "guid-of-cast-1", "one", { parts })).t, "sent");
    assert.deepEqual(await told(b, ROUND, 1), ["one+key for b"]);
    assert.equal((await s.stats() as any).casts, 1, "one row for two people");
    assert.equal((await s.stats()).queued, 0);
    assert.deepEqual(a.casts(ROUND), [], "not back to who wrote it");
    await back(c);
    assert.deepEqual(c.casts(ROUND), ["one+key for c"]);
    await until("all have it", async () => (await s.stats() as any).casts === 0);
  }));

  it("a phone that was off for two weeks gets everything in order, page by page, and only then hears that nothing waits", () => served({}, async (s) => {
    const [a, b, c] = (await people(s, 3)) as [Phone, Phone, Phone];
    await a.circle(ROUND, { add: [b, c] });
    await gone(c);
    for (let i = 0; i < 130; i++) assert.equal((await a.cast(ROUND, `guid-of-cast-${i}`, `line ${i}`)).t, "sent");
    await s.admin("POST", "/admin/test/later", { days: 14 }); // the upkeep of these two weeks takes nothing away
    await s.restart();
    await back(a); await back(b);
    await c.connect();
    assert.deepEqual(await told(c, ROUND, 130), [...Array(130).keys()].map((i) => `line ${i}`));
    await c.next("idle");
    await until("all have it", async () => (await s.stats() as any).casts === 0);
    await gone(c);
    await a.cast(ROUND, "guid-of-the-last", "nobody comes for it");
    await rest(300);
    assert.equal((await s.stats() as any).casts, 1);
    await s.admin("POST", "/admin/test/later", { days: 31 });
    assert.equal((await s.stats() as any).casts, 0, "after thirty days it goes, whoever has not come");
  }));

  it("pages: nothing is left out and nothing comes twice", () => served({}, async (s) => {
    const [a, b] = (await people(s, 2)) as [Phone, Phone];
    await a.circle(ROUND, { add: [b] });
    await gone(b);
    for (let i = 0; i < 120; i++) await a.cast(ROUND, `guid-of-cast-${i}`, `line ${i}`);
    const got: string[] = [];
    b.eager = false;
    await b.connect();
    for (let more = true; more; ) {
      const f = (await b.next("casts")).raw;
      got.push(...f.list.map((m: any) => Buffer.from(m.body, "base64").toString()));
      more = f.more === true;
      assert.deepEqual(b.take("idle"), [], "more is waiting");
      b.placed(ROUND, f.to);
    }
    await b.next("idle");
    assert.deepEqual(got, [...Array(120).keys()].map((i) => `line ${i}`));
    assert.equal((await a.cast(ROUND, "guid-of-the-last", "live")).t, "sent");
    assert.deepEqual((await told(b, ROUND, 121)).slice(120), ["live"], "from here on it comes at once");
  }));

  it("a copy for one phone waits until the pages for all are through: being removed does not overtake what was written before", () => served({}, async (s) => {
    const [a, b] = (await people(s, 2)) as [Phone, Phone];
    await a.circle(ROUND, { add: [b] });
    await gone(b);
    for (let i = 0; i < 110; i++) await a.cast(ROUND, `guid-of-cast-${i}`, `line ${i}`);
    assert.equal((await a.live([a.env("guid-of-the-news", b, "you were removed")])).t, "sent");
    b.eager = false;
    await b.connect();
    for (let page = 0; page < 3; page++) {
      const f = (await b.next("casts")).raw;
      await rest(60);
      assert.deepEqual(b.texts(), [], "still on its way");
      if (page === 1) assert.equal((await a.live([a.env("guid-of-more", b, "and more")])).t, "sent");
      b.placed(ROUND, f.to);
    }
    const m = await b.next("msgs");
    assert.deepEqual(m.msgs.map((x: any) => Buffer.from(x.body, "base64").toString()), ["you were removed", "and more"]);
    b.ack(m.msgs);
    await b.next("idle");
  }));

  it("sent again after a lost answer it does nothing, also after the service was restarted", () => served({}, async (s) => {
    const [a, b, c] = (await people(s, 3)) as [Phone, Phone, Phone];
    await a.circle(ROUND, { add: [b, c] });
    await gone(c); // so that it stays
    const ts = (await a.cast(ROUND, "guid-of-cast-1", "one")).ts;
    assert.equal((await a.cast(ROUND, "guid-of-cast-1", "one")).ts, ts);
    await s.admin("POST", "/admin/test/forget");
    assert.equal((await a.cast(ROUND, "guid-of-cast-1", "one", { again: true })).ts, ts);
    assert.equal((await s.stats() as any).casts, 1);
    assert.deepEqual(await told(b, ROUND, 1), ["one"]);
  }));

  it("whoever joins later gets nothing from before, and a new phone of somebody neither", () => served({}, async (s) => {
    const [a, b, c, d] = (await people(s, 4)) as [Phone, Phone, Phone, Phone];
    await a.circle(ROUND, { add: [b, c] });
    await gone(c);
    await a.cast(ROUND, "guid-of-cast-1", "before");
    await a.circle(ROUND, { add: [d] });
    const b2 = new Phone(s);
    b2.can = b2.eager = true;
    await b2.want(200, b2.addTo(b.account, false, b.recovery));
    await back(b2);
    assert.equal((await a.cast(ROUND, "guid-of-cast-2", "too early")).error, "circle_changed", "the sender did not know of the new phone");
    assert.equal((await a.cast(ROUND, "guid-of-cast-2", "after")).t, "sent");
    assert.deepEqual([await told(d, ROUND, 1), await told(b2, ROUND, 1)], [["after"], ["after"]]);
    await back(c);
    assert.deepEqual(c.casts(ROUND), ["before", "after"]);
  }));

  it("who is not in the group for the sender gets nothing, and holds nothing back", () => served({}, async (s) => {
    const [a, b, c] = (await people(s, 3)) as [Phone, Phone, Phone];
    await a.circle(ROUND, { add: [b, c] });
    await a.cast(ROUND, "guid-of-cast-1", "not for c", { skip: [c] });
    assert.deepEqual(await told(b, ROUND, 1), ["not for c"]);
    await until("all who shall have it have it", async () => (await s.stats() as any).casts === 0);
    await gone(c); await back(c);
    assert.deepEqual(c.casts(ROUND), []);
  }));

  it("an older app gets its own copy in the same request, and an account with one older phone gets only such", () => served({}, async (s) => {
    const [a, b, c] = (await people(s, 3)) as [Phone, Phone, Phone];
    c.can = false; await gone(c); await back(c); // an older app says nothing about circles
    const r = await a.circle(ROUND, { add: [b, c] });
    assert.deepEqual(r.json.seats[c.account], [[1, c.regID, 0]]);
    assert.equal((await a.cast(ROUND, "guid-of-cast-1", "all", { envelopes: [a.env("guid-of-cast-1", c, "for the older one")] })).t, "sent");
    assert.deepEqual(await told(b, ROUND, 1), ["all"]);
    await until("the copy", () => c.texts().length === 1);
    assert.deepEqual([c.texts(), c.casts(ROUND)], [["for the older one"], []]);
    c.can = true; await gone(c); await back(c); // now it is updated: what it had already does not come once more
    assert.deepEqual(c.casts(ROUND), []);
    assert.equal((await a.cast(ROUND, "guid-of-cast-2", "all")).error, "circle_changed");
    assert.equal((await a.cast(ROUND, "guid-of-cast-2", "all again")).t, "sent");
    assert.deepEqual(await told(c, ROUND, 1), ["all again"]);
  }));

  it("both arrive or neither: a wrong list of phones for the older app sends nothing to the others", () => served({}, async (s) => {
    const [a, b] = (await people(s, 2)) as [Phone, Phone];
    const old = await joined(s, "older_app");
    await a.circle(ROUND, { add: [b, old] });
    const wrong = { ...a.env("guid-of-cast-1", old, "x"), registrationId: 1 };
    assert.equal((await a.cast(ROUND, "guid-of-cast-1", "one", { envelopes: [wrong] })).error, "device_mismatch");
    await rest(100);
    assert.deepEqual(b.casts(ROUND), []);
  }));
});

describe("who sits in a circle", () => {
  it("everybody with a seat may give one, only admins take one away, and everybody can go", () => served({}, async (s) => {
    const [a, b, c, d] = (await people(s, 4)) as [Phone, Phone, Phone, Phone];
    await a.want(200, a.circle(ROUND, { add: [b], leads: [a] }));
    await b.want(200, b.circle(ROUND, { add: [c] }));
    assert.equal((await b.circle(ROUND, { drop: [c] })).json.error, "not_lead");
    assert.equal((await b.circle(ROUND, { leads: [b] })).json.error, "not_lead");
    assert.equal((await d.circle(ROUND, { add: [d] })).json.error, "no_seat", "nobody lets themselves in");
    assert.equal((await d.do("GET", `/v1/circles/${ROUND}`)).json.error, "no_seat");
    assert.equal((await d.cast(ROUND, "guid-from-outside", "x")).error, "no_seat");
    d.frame({ t: "marks", c: ROUND });
    assert.deepEqual((await d.next("marks")).raw.got, {});
    await a.want(200, a.circle(ROUND, { drop: [c] }));
    assert.equal((await c.cast(ROUND, "guid-from-removed", "x")).error, "no_seat");
    await a.want(200, a.circle(ROUND, { drop: [a] }));
    const r = await b.do("GET", `/v1/circles/${ROUND}`);
    assert.deepEqual([Object.keys(r.json.seats), r.json.leads], [[b.account], [b.account]], "a circle is never without somebody who can change it");
    await b.circle(ROUND, { drop: [b] });
    assert.equal((await s.stats() as any).circles, 0);
  }));

  it("two change it at the same moment: both changes count", () => served({}, async (s) => {
    const [a, b, c, d, e] = (await people(s, 5)) as [Phone, Phone, Phone, Phone, Phone];
    await a.circle(ROUND, { add: [b, c], leads: [a, b] });
    await Promise.all([a.circle(ROUND, { add: [d] }), b.circle(ROUND, { add: [e], drop: [c] })]);
    const r = await a.do("GET", `/v1/circles/${ROUND}`);
    assert.deepEqual(Object.keys(r.json.seats).sort(), [a, b, d, e].map((p) => p.account).sort());
  }));

  it("a refused change leaves nothing half done", () => served({ CIRCLE_MAX: "3" }, async (s) => {
    const [a, b, c, d] = (await people(s, 4)) as [Phone, Phone, Phone, Phone];
    await a.circle(ROUND, { add: [b] });
    assert.equal((await a.circle(ROUND, { add: [c, d] })).json.error, "circle_full");
    assert.deepEqual(Object.keys((await a.do("GET", `/v1/circles/${ROUND}`)).json.seats).sort(), [a.account, b.account].sort());
    assert.equal((await a.cast(ROUND, "guid-of-cast-1", "still two")).t, "sent");
  }));

  it("a removed phone and a deleted account are out of every circle", () => served({}, async (s) => {
    const [a, b, c] = (await people(s, 3)) as [Phone, Phone, Phone];
    const b2 = new Phone(s);
    b2.can = true;
    await b2.want(200, b2.addTo(b.account, false, b.recovery));
    await a.circle(ROUND, { add: [b, c] });
    await b.want(200, b.do("DELETE", `/v1/devices/${b2.device}`));
    await c.want(200, c.do("DELETE", "/v1/accounts/me"));
    const r = await a.do("GET", `/v1/circles/${ROUND}`);
    assert.deepEqual(Object.keys(r.json.seats).sort(), [a.account, b.account].sort());
    assert.equal(r.json.seats[b.account].length, 1);
    assert.equal((await a.circle(ROUND, { add: [c] })).json.gone[0], c.account);
  }));

  it("damaged questions are refused and change nothing", () => served({}, async (s) => {
    const [a, b] = (await people(s, 2)) as [Phone, Phone];
    await a.circle(ROUND, { add: [b] });
    await a.fails(400, "circle", "POST", "/v1/circles/short", { add: [] });
    await a.fails(400, "accounts", "POST", `/v1/circles/${ROUND}`, { add: [7] });
    await a.fails(400, "envelopes", "POST", "/v1/messages", { envelopes: [] });
    await a.fails(400, "cast", "POST", "/v1/messages", { guid: "guid-of-cast-1", cast: { c: ROUND, v: 1 } });
    await a.fails(400, "parts", "POST", "/v1/messages", { guid: "guid-of-cast-1", cast: { c: ROUND, v: 1, body: "eHh4", parts: { x: "y" } } });
    for (const p of [null, 7, { [ROUND]: "x" }, { [ROUND]: [Number.MAX_SAFE_INTEGER] }, { nowhere: [1] }]) a.frame({ t: "place", p });
    for (const c of [null, 7, "x".repeat(100)]) a.frame({ t: "marks", c });
    assert.equal((await a.cast(ROUND, "guid-of-cast-1", "all is well")).t, "sent");
    assert.deepEqual(await told(b, ROUND, 1), ["all is well"], "a place far ahead does not hide what comes");
  }));
});

describe("who has it and who has read it", () => {
  it("places and sealed marks are given on demand, and outlast a restart", () => served({}, async (s) => {
    const [a, b, c] = (await people(s, 3)) as [Phone, Phone, Phone];
    await a.circle(ROUND, { add: [b, c] });
    await gone(c);
    const { ts } = await a.cast(ROUND, "guid-of-cast-1", "one");
    await told(b, ROUND, 1);
    b.placed(ROUND, ts, "c2VhbGVk");
    await rest(300);
    await s.admin("POST", "/admin/test/forget");
    a.frame({ t: "marks", c: ROUND });
    const m = (await a.next("marks")).raw;
    assert.deepEqual([m.got[b.account], m.got[c.account], m.read], [ts, 0, { [b.account]: "c2VhbGVk" }]);
  }));
});

describe("keys for many at once", () => {
  it("nothing is used up and nothing written", () => served({}, async (s) => {
    const all = await people(s, 12);
    const [a, ...others] = all as [Phone, ...Phone[]];
    const before = (await others[0]!.do("GET", "/v1/keys")).json;
    await s.resetMeter();
    const r = await a.do("POST", "/v1/keys", { accounts: [...others.map((p) => p.account), "nobody"] });
    assert.equal((await s.meter()).rowsWritten, 0);
    assert.equal(Object.keys(r.json.accounts).length, 11);
    assert.equal(r.json.accounts[others[0]!.account].devices[0].kyberPreKey.key, "last");
    assert.deepEqual((await others[0]!.do("GET", "/v1/keys")).json, before);
  }));
});

describe("waking the phones of a large group", () => {
  it("what shows nothing wakes nobody, and is there when the phone comes", () => served({}, async (s, g) => {
    const [a, b] = (await people(s, 2)) as [Phone, Phone];
    await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b" }));
    await gone(b);
    g.wakes.length = 0;
    await a.circle(ROUND, { add: [b] });
    await a.cast(ROUND, "guid-of-cast-1", "a step on the map", { wake: 0 });
    await rest(700);
    assert.equal(g.wakes.length, 0);
    await back(b);
    assert.deepEqual(b.casts(ROUND), ["a step on the map"]);
  }));

  it("a line that says nothing within the time is taken for dead: the phone is woken, and gets it when it comes", () => served({}, async (s, g) => {
    const [a, b] = (await people(s, 2)) as [Phone, Phone];
    await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b" }));
    g.wakes.length = 0;
    await a.circle(ROUND, { add: [b] });
    b.eager = false; // hears it and says nothing, as a phone that sleeps
    await a.cast(ROUND, "guid-of-cast-1", "are you there");
    await rest(100);
    assert.equal(g.wakes.length, 0, "it still has time");
    await until("woken", () => g.wakes.length === 1);
    b.eager = true;
    await back(b);
    assert.deepEqual(b.casts(ROUND), ["are you there"]);
  }));

  it("in waves, each phone once", () => served({}, async (s, g) => {
    const all = await people(s, 46);
    const [a, ...others] = all as [Phone, ...Phone[]];
    for (const p of others) { await p.do("PUT", "/v1/wake", { address: `address-${p.account}` }); }
    await Promise.all(others.map(gone));
    g.wakes.length = 0;
    await a.circle(ROUND, { add: others });
    assert.equal((await a.cast(ROUND, "guid-of-cast-1", "all of you")).t, "sent");
    await until("everybody was woken", () => g.wakes.length >= 45, 20_000);
    await rest(500);
    assert.equal(new Set(g.wakes.map((w) => w.address)).size, 45);
    assert.equal(g.wakes.length, 45, "nobody twice");
    await a.cast(ROUND, "guid-of-cast-2", "once more");
    await rest(1000);
    assert.equal(g.wakes.length, 45, "a phone that has not come yet is not woken again");
  }));

  it("the allowance: a talkative group does not use up the day of everybody", () => served({ CIRCLE_WAKES: "50" }, async (s, g) => {
    const all = await people(s, 46);
    const [a, ...others] = all as [Phone, ...Phone[]];
    for (const p of others) await p.do("PUT", "/v1/wake", { address: `address-${p.account}` });
    await Promise.all(others.map(gone));
    g.wakes.length = 0;
    await a.circle(ROUND, { add: others });
    await a.cast(ROUND, "guid-of-cast-1", "first");
    await until("the first wave", () => g.wakes.length >= 45, 15_000);
    for (const p of others) { await back(p); await gone(p); }
    await a.cast(ROUND, "guid-of-cast-2", "second");
    await rest(1500);
    assert.ok(g.wakes.length < 60, `the second wave waits: ${g.wakes.length}`);
  }));
});

describe("five hundred people", () => {
  it("join, write, come back after a while, leave and are removed; not one more gets in", () => served({}, async (s) => {
    const all = await people(s, 501, false);
    const [a, ...others] = all as [Phone, ...Phone[]];
    const extra = others.pop()!;
    const here = others.slice(0, 60), away = others.slice(60);
    for (let i = 0; i < here.length; i += 20) await Promise.all(here.slice(i, i + 20).map(back));
    await back(a);
    // They come in by a link, some at a time, let in by two who may.
    await a.want(200, a.circle(ROUND, { add: others.slice(0, 100), leads: [a, here[0]!] }));
    for (let i = 100; i < others.length; i += 100) await (i % 200 ? a : here[0]!).want(200, (i % 200 ? a : here[0]!).circle(ROUND, { add: others.slice(i, i + 100) }));
    const r = await a.do("GET", `/v1/circles/${ROUND}`);
    a.versions[ROUND] = r.json.version;
    assert.equal(Object.keys(r.json.seats).length, 500);
    assert.equal((await a.circle(ROUND, { add: [extra] })).json.error, "circle_full");
    const parts = Object.fromEntries(others.map((p, i) => [`${p.account}.1`, `key ${i}`]));
    assert.equal((await a.cast(ROUND, "guid-of-the-first", "one", { parts })).t, "sent");
    assert.equal((await s.stats() as any).casts, 1);
    for (const [i, p] of here.entries()) assert.deepEqual(await told(p, ROUND, 1), [`one+key ${i}`]);
    // One leaves, one is removed while away: the sender leaves both out, and what was written before still waits for the second.
    const left = here[1]!, removed = away[0]!;
    await left.want(200, left.circle(ROUND, { drop: [left] }));
    assert.equal((await a.cast(ROUND, "guid-of-the-second", "two", { skip: [removed] })).error, "circle_changed", "the sender hears of it");
    assert.equal((await a.cast(ROUND, "guid-of-the-second", "two", { skip: [removed] })).t, "sent");
    await a.circle(ROUND, { add: [extra] });
    assert.equal((await a.cast(ROUND, "guid-of-the-third", "three", { skip: [removed] })).t, "sent");
    const got = new Map<Phone, string[]>();
    for (let i = 0; i < away.length; i += 20) await Promise.all(away.slice(i, i + 20).map(async (p) => { await back(p); got.set(p, p.casts(ROUND)); await gone(p); }));
    away.forEach((p, i) => assert.deepEqual(got.get(p), p === removed ? [`one+key ${i + 60}`] : [`one+key ${i + 60}`, "two", "three"]));
    assert.deepEqual(left.casts(ROUND), ["one+key 1"]);
    await back(extra);
    assert.deepEqual(extra.casts(ROUND), ["three"], "nothing from before");
    await until("all have it", async () => (await s.stats() as any).casts === 0, 60_000);
  }));
});

describe("limits", () => {
  it("a flood from one person is stopped, and the others go on", () => served({ NO_LIMITS: "false" }, async (s) => {
    assert.equal(defaultVars.NO_LIMITS, "true");
    const all: Phone[] = [];
    for (let i = 0; i < 3; i++) all.push(await person(s, `person_${i}`));
    const [a, b, c] = all as [Phone, Phone, Phone];
    await a.circle(ROUND, { add: [b, c] });
    b.versions[ROUND] = a.versions[ROUND]!;
    const answers: string[] = [];
    for (let i = 0; i < 100; i++) answers.push((await a.cast(ROUND, `guid-of-cast-${i}`, `flood ${i}`)).error ?? "sent");
    assert.equal(answers[0], "sent");
    assert.equal(answers.at(-1), "rate_limited");
    assert.ok(answers.filter((x) => x === "sent").length <= 95);
    assert.equal((await b.cast(ROUND, "guid-of-b-0001", "calm")).t, "sent");
  }));

  it("a message for many takes more of the sender's day", () => served({ NO_LIMITS: "false", SENDER_PER_DAY: "20" }, async (s) => {
    const a = await person(s, "person_a"), b = await person(s, "person_b");
    await a.circle(ROUND, { add: [b] });
    let n = 0;
    while (n < 40 && (await a.cast(ROUND, `guid-of-cast-${n}`, "x")).t === "sent") n++;
    assert.ok(n >= 15 && n <= 20, `${n} went`);
  }));

  it("a file for a few is counted off by their phones; for many it stays its time", () => served({}, async (s) => {
    const [a, b, c] = (await people(s, 3)) as [Phone, Phone, Phone];
    await a.circle(ROUND, { add: [b, c] });
    const photo = randomData(1000);
    const id = (await a.do("POST", "/v1/blobs", { size: photo.length })).json.id as string;
    await a.want(200, a.raw("PATCH", `/v1/blobs/${id}`, photo, { "Upload-Offset": "0" }));
    assert.equal((await a.cast(ROUND, "guid-of-photo-1", "look", { blobs: [id] })).t, "sent");
    b.frame({ t: "got", ids: [id], drop: [] });
    await b.next("got");
    assert.equal((await s.stats()).blobs, 1, "one of two has it");
    c.frame({ t: "got", ids: [id], drop: [] });
    await c.next("got");
    assert.equal((await s.stats()).blobs, 0);
  }));
});

describe("an app or a service that does not know circles", () => {
  it("hears nothing of them", () => served({}, async (s) => {
    const p = await joined(s, "older_app");
    await p.connect();
    assert.equal((await p.next("wake")).raw.circles, undefined);
    const q = await joined(s, "newer_app");
    q.can = true;
    await q.connect();
    assert.equal((await q.next("wake")).raw.circles, 500);
  }));

  it("cannot be switched on for more people than these tests cover", () => served({ CIRCLE_MAX: "5000" }, async (s) => {
    const q = await joined(s, "newer_app");
    q.can = true;
    await q.connect();
    assert.equal((await q.next("wake")).raw.circles, 500);
  }));

  it("as delivered they are switched off: nothing is announced, nothing taken, nothing written, and a group goes the old way", () => served({ CIRCLE_MAX: "" }, async (s) => {
    const [a, b] = (await people(s, 2)) as [Phone, Phone];
    a.close(); await a.closed();
    await a.connect();
    assert.equal((await a.next("wake")).raw.circles, undefined);
    assert.equal((await a.circle(ROUND, { add: [b] })).status, 404);
    assert.equal((await a.do("GET", `/v1/circles/${ROUND}`)).status, 404);
    assert.notEqual((await a.do("POST", "/v1/keys", { accounts: [b.account] })).status, 200);
    assert.equal((await a.cast(ROUND, "guid-of-cast-1", "x")).error, "envelopes");
    a.placed(ROUND, 1);
    a.frame({ t: "marks", c: ROUND });
    assert.deepEqual((await a.next("marks")).raw.got, {});
    assert.equal((await a.live([a.env("guid-the-old-way", b, "as ever")])).t, "sent");
    await until("the copy", () => b.texts().length === 1);
    const n = (await s.stats()) as unknown as { circles: number; casts: number };
    assert.deepEqual([n.circles, n.casts], [0, 0]);
  }));
});
