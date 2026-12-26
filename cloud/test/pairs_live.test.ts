// Twofold at a real table: the lock while two that differ lie open, who sees what when, and that no way through the service
// tells what lies under a folded cloth.
import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { Phone, Server, fastClock, joined } from "./harness.ts";

const none = {};
const pause = (ms: number) => new Promise((r) => setTimeout(r, ms));

interface Table { s: Server; all: Phone[]; path: string; act: (p: Phone, cell: number, key?: string) => Promise<any>; see: (p: Phone) => Promise<any> }

async function table(people: number, vars: Record<string, string>, set: Record<string, unknown> = {}, bots = 0): Promise<Table> {
  const s = await Server.start({ vars });
  try {
    return await seated(s, people, set, bots);
  } catch (e) {
    await s.stop(); // a service that is left running would keep the whole test from ending
    throw e;
  }
}

async function seated(s: Server, people: number, set: Record<string, unknown>, bots: number): Promise<Table> {
  const all: Phone[] = [];
  for (let i = 0; i < people; i++) all.push(await joined(s, `guest_${"abcdef"[i]}`));
  const rm = (await all[0]!.do("POST", "/v1/rooms", { kind: "pairs", clock: 0 })).json;
  const path = `/v1/rooms/${rm.id}`;
  if (Object.keys(set).length > 0) await all[0]!.want(200, all[0]!.do("POST", `${path}/set`, set));
  for (const p of all.slice(1)) await p.want(200, p.do("POST", `${path}/join`, { secret: rm.secret }));
  for (let i = 0; i < bots; i++) await all[0]!.want(200, all[0]!.do("POST", `${path}/addBot`, none));
  await all[0]!.want(200, all[0]!.do("POST", `${path}/start`, none));
  return {
    s, all, path,
    act: async (p, cell, key) => p.do("POST", `${path}/action`, { action: { type: "turn", cell }, ...(key ? { key } : {}) }),
    see: async (p) => (await p.do("GET", path)).json,
  };
}

/** Turns two that differ (nobody knows beforehand which do): the room as the person sees it then. Pairs found on the way are kept. */
async function missed(t: Table, p: Phone): Promise<any> {
  for (;;) {
    let v = (await t.see(p)).game;
    assert.equal(v.phase, "one", JSON.stringify(v));
    const [a, b] = v.legal.map((m: any) => m.cell);
    assert.equal((await t.act(p, a)).status, 200);
    const r = (await t.act(p, b)).json;
    if (r.game.phase === "look") return r;
    v = r.game;
    assert.equal(v.turn, r.you, "a pair gives another turn");
  }
}

/** Every pattern in an answer must lie open or be found in the very same answer. */
function clean(room: any): void {
  const g = room.game;
  if (!g) return;
  assert.deepEqual(Object.keys(g).sort(), ["cards", "found", "kind", "legal", "open", "phase", "players", "result", "seat", "seen", "size", "turn", ...("misses" in g ? ["misses"] : []), "twist"].sort());
  g.cards.forEach((p: number, i: number) => assert.equal(p >= 0, g.found[i] >= 0 || g.open.includes(i), `place ${i}`));
  for (const m of g.legal) assert.deepEqual(Object.keys(m).sort(), ["cell", "type"]);
  for (const e of room.events ?? []) {
    const d = e.data ?? {};
    if (e.type === "turn") assert.equal(d.card, g.cards[d.cell], "a turned one is open or found in the same answer");
    else if (e.type === "pair") assert.ok(d.cells.every((i: number) => g.cards[i] === d.card));
    else assert.ok(!("card" in d) && !("cards" in d), `${e.type}: ${JSON.stringify(d)}`);
  }
}

describe("Twofold at the table", () => {
  it("while two that differ lie open nobody can turn a third; then they fold back and the next person has the turn", async () => {
    const t = await table(2, { LOOK_MS: "1500" });
    try {
      const [a, b] = t.all as [Phone, Phone];
      for (const p of t.all) { await p.connect(); await p.next("idle"); }
      const r = await missed(t, a);
      assert.ok(r.settlesIn > 800 && r.settlesIn <= 1500, `${r.settlesIn}`);
      assert.deepEqual([r.game.turn, r.game.legal, r.game.open.length], [r.you, [], 2]);
      const free = r.game.cards.flatMap((p: number, i: number) => (p < 0 ? [i] : []));
      for (const cell of [free[0], r.game.open[0], r.game.open[1]]) {
        assert.deepEqual([(await t.act(a, cell)).status, (await t.act(a, cell)).json.error], [409, "illegal_action"]);
        assert.deepEqual([(await t.act(b, cell)).status, (await t.act(b, cell)).json.error], [409, "not_your_turn"]);
      }
      await a.fails(409, "bad_action", "POST", `${t.path}/action`, { action: { type: "fold" } });
      const other = await t.see(b); // opened only now: both are there until they fold back
      assert.deepEqual([other.game.open, other.game.cards], [r.game.open, r.game.cards]);
      assert.ok(other.settlesIn > 0 && other.settlesIn <= r.settlesIn);
      a.take("room"); b.take("room");
      const [fa, fb] = [await a.next("room"), await b.next("room")]; // nobody asks: the table does it by itself
      for (const f of [fa, fb]) {
        assert.deepEqual([f.room.game.phase, f.room.game.open, f.room.events.map((e: any) => e.type), "settlesIn" in f.room], ["one", [], ["fold"], false]);
        clean(f.room);
      }
      assert.deepEqual([fb.room.game.turn, fb.room.you, fb.room.game.legal.length], [1, 1, free.length + 2]);
      assert.deepEqual([(await t.act(a, free[0])).json.error, (await t.act(b, free[0])).status], ["not_your_turn", 200], "what was touched during the lock is not remembered");
    } finally {
      await t.s.stop();
    }
  });

  it("the patterns of the two that folded back are in no answer afterwards: page opened, list, action, connection", async () => {
    const t = await table(3, { LOOK_MS: "1" });
    try {
      const frames: any[] = [];
      for (const p of t.all) { await p.connect(); await p.next("idle"); }
      let turns = 0;
      for (let n = 0; n < 400; n++) {
        const views = await Promise.all(t.all.map((p) => t.see(p)));
        views.forEach(clean);
        for (const p of t.all) {
          for (const f of p.take("room")) frames.push(f.room);
          for (const r of (await p.do("GET", "/v1/rooms")).json.rooms) clean(r);
        }
        const g = views[0]!.game;
        if (g.phase === "over") break;
        if (g.phase === "look") { await pause(5); continue; }
        const cell = g.legal[0]?.cell ?? views[g.turn]!.game.legal[(n * 7) % views[g.turn]!.game.legal.length].cell;
        const r = await t.act(t.all[g.turn]!, cell);
        assert.equal(r.status, 200, r.bytes?.toString());
        clean(r.json);
        turns++;
        if (turns > 60 && n % 10 === 9 && r.json.game.phase !== "over") await t.all[0]!.fails(409, "bad_action", "POST", `${t.path}/action`, { action: { type: "peek" } });
      }
      assert.ok(turns > 60 && frames.length > 60, `${turns} ${frames.length}`);
      frames.forEach(clean);
    } finally {
      await t.s.stop();
    }
  });

  it("a person who is not at the table sees nothing, and whoever left neither", async () => {
    const t = await table(3, { LOOK_MS: "60000" });
    try {
      const [a, b] = t.all as [Phone, Phone];
      const x = await joined(t.s, "guest_x");
      await missed(t, a);
      await x.fails(404, "not_found", "GET", t.path);
      await x.fails(404, "not_found", "POST", `${t.path}/action`, { action: { type: "turn", cell: 0 } });
      await b.want(200, b.do("POST", `${t.path}/leave`, none));
      await b.fails(404, "not_found", "GET", t.path);
    } finally {
      await t.s.stop();
    }
  });

  it("the service is restarted while two lie open: they are still open, and fold back at their time", async () => {
    const t = await table(2, { LOOK_MS: "4000" });
    try {
      const [a, b] = t.all as [Phone, Phone];
      const r = await missed(t, a);
      const at = Date.now() + r.settlesIn;
      await t.s.restart();
      const v = await t.see(b);
      if (Date.now() < at - 100) assert.deepEqual([v.game.open, v.game.phase], [r.game.open, "look"]);
      await pause(Math.max(0, at - Date.now()) + 300);
      const w = await t.see(b);
      assert.deepEqual([w.game.open, w.game.phase, w.game.turn], [[], "one", 1]);
    } finally {
      await t.s.stop();
    }
  });

  it("the person who missed leaves while two lie open: they fold at once and the next one goes on; another one leaving changes nothing about the moment", async () => {
    const t = await table(4, { LOOK_MS: "3000" });
    try {
      const [a, b, c, d] = t.all as [Phone, Phone, Phone, Phone];
      const r = await missed(t, a);
      await c.want(200, c.do("POST", `${t.path}/leave`, none));
      const still = await t.see(b);
      assert.ok(still.game.phase === "look" && still.settlesIn <= r.settlesIn, "the moment does not begin anew");
      await a.want(200, a.do("POST", `${t.path}/leave`, none));
      const v = await t.see(b);
      assert.deepEqual([v.game.phase, v.game.turn, v.game.open, "settlesIn" in v], ["one", 1, [], false]);
      assert.equal(v.game.players[0].pairs, r.game.players[0].pairs, "who leaves keeps the pairs");
      await missed(t, b);
      await pause(3300);
      assert.equal((await t.see(d)).game.turn, 3, "both who left are passed over");
    } finally {
      await t.s.stop();
    }
  });

  it("the same touch sent twice turns one cloth", async () => {
    const t = await table(2, { LOOK_MS: "60000" });
    try {
      const a = t.all[0]!;
      const one = (await t.act(a, 3, "k1")).json;
      const two = (await t.act(a, 3, "k1")).json;
      assert.deepEqual([one.game.open, two.game.open, two.rev], [[3], [3], one.rev]);
      assert.equal((await t.act(a, 3, "k2")).json.error, "illegal_action", "the same cloth again is no second one");
      const at = await Promise.all([5, 6, 7, 8].map((c, i) => t.act(a, c, `m${i}`))); // four fingers at once: one of them counts, or a pair and more
      assert.ok(at.filter((r) => r.status === 200).length >= 1);
      const g = (await t.see(a)).game;
      assert.ok(g.open.length <= 2);
    } finally {
      await t.s.stop();
    }
  });

  it("people whose time runs out: the app turns any cloth for them, and the whole game comes to its end", async () => {
    const t = await table(2, { ...fastClock, LOOK_MS: "1", BOT_DELAY_MS: "1" }, { clock: 10 }, 1); // the computer keeps the table from resting for good
    try {
      const a = t.all[0]!;
      const end = Date.now() + 60000;
      let v: any;
      do {
        await pause(50);
        v = await t.see(a);
        clean(v);
        if (v.resting) await a.want(200, a.do("POST", `${t.path}/back`, none));
      } while (v.status === "playing" && Date.now() < end);
      assert.equal(v.status, "done", JSON.stringify(v.game));
      assert.equal(v.game.players.reduce((n: number, p: any) => n + p.pairs, 0), 12);
    } finally {
      await t.s.stop();
    }
  });

  it("computer players finish a table by themselves, and alone two that differ lie open without a clock, then the time runs", async () => {
    const t = await table(1, { LOOK_MS: "1", BOT_DELAY_MS: "1" }, {}, 3);
    try {
      const a = t.all[0]!;
      const end = Date.now() + 60000;
      let v = await t.see(a);
      while (v.status === "playing" && Date.now() < end) {
        if (v.game.phase === "one" || v.game.phase === "two") { if (v.game.turn === 0) await t.act(a, v.game.legal[v.game.legal.length >> 1].cell); }
        await pause(2);
        v = await t.see(a);
      }
      assert.deepEqual([v.status, v.game.result.scores.reduce((x: number, y: number) => x + y, 0)], ["done", 12]);
    } finally {
      await t.s.stop();
    }
    const u = await table(1, { LOOK_MS: "40" }, { clock: 10 });
    try {
      const a = u.all[0]!;
      const r = await missed(u, a);
      assert.ok(r.settlesIn > 0 && !r.timeLeft && r.game.turn === 0);
      await pause(400);
      const v = await u.see(a);
      assert.deepEqual([v.game.phase, v.game.turn, v.away, v.timeLeft], ["one", 0, true, undefined], "the same person goes on; while that phone is away nobody waits, so no time runs");
      await a.connect();
      await a.next("idle");
      const w = await u.see(a);
      assert.deepEqual([w.game.phase, w.game.turn, w.away, w.timeLeft > 9000], ["one", 0, undefined, true], "the phone is back: the full time for a turn, " + w.timeLeft);
      for (let n = 0; n < 4000; n++) { // to the end, by what an attentive person remembers
        const g = (await u.see(a)).game;
        if (g.phase === "over") { assert.deepEqual([g.result.winner, g.players[0].pairs], [0, 10]); return; }
        if (g.phase === "look") { await pause(15); continue; }
        await u.act(a, g.legal[(n * 5) % g.legal.length].cell);
      }
      assert.fail("not over after 4000 touches");
    } finally {
      await u.s.stop();
    }
  });

  it("the twist belongs to the table, and an older table without the new things still loads", async () => {
    const t = await table(2, { LOOK_MS: "1" }, { twist: false });
    try {
      const a = t.all[0]!;
      const v = await t.see(a);
      assert.deepEqual([v.game.twist, "misses" in v.game, v.game.size], [false, false, 20]);
      await t.s.restart();
      assert.deepEqual((await t.see(a)).game, v.game);
      const kinds = (await a.do("GET", "/v1/rooms")).json.kinds;
      assert.deepEqual(kinds.find((k: any) => k.id === "pairs"), { id: "pairs", minSeats: 1, maxSeats: 6, twist: true });
    } finally {
      await t.s.stop();
    }
  });
});
