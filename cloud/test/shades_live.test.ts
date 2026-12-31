// Shades at a real table: turns that run by themselves, decided and timed by the service, and older apps at the same table.
import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { Phone, Server, joined } from "./harness.ts";

let table = 0; // every table has people of its own
const none = {};
const pause = (ms: number) => new Promise((r) => setTimeout(r, ms));
/** Everything the table does by itself, ten times as fast: a card comes after 110 ms, an offered one lies for 500 ms. */
const FAST = { LOOK_MS: "190", CLOCK_SECOND_MS: "60", CLOCK_ALLOWANCE_MS: "20", CLOCK_GRACE_MS: "100", BOT_DELAY_MS: "10", COUNT_IN_MS: "0", OPENING_MS: "0", OPENING_AGAIN_MS: "0", ABSENT_MS: "300", NUDGE_AFTER_MS: "600000" };

interface Table { all: Phone[]; path: string; id: string; see: (i: number) => Promise<any>; act: (i: number, action: object) => Promise<any>; op: (i: number, name: string, body?: object) => Promise<any> }

/** [there]: they have the table open, as the app says it. */
async function sit(s: Server, people: number, o: { clock?: number; there?: boolean; bots?: number; twist?: boolean } = {}): Promise<Table> {
  const all: Phone[] = [];
  table++;
  for (let i = 0; i < people; i++) {
    const p = await joined(s, `shades_${table}${"abcdef"[i]}`);
    await p.connect();
    await p.next("idle");
    all.push(p);
  }
  const rm = (await all[0]!.do("POST", "/v1/rooms", { kind: "vannam", clock: o.clock ?? 0 })).json;
  const path = `/v1/rooms/${rm.id}`;
  for (const p of all.slice(1)) await p.want(200, p.do("POST", `${path}/join`, { secret: rm.secret }));
  for (let i = 0; i < (o.bots ?? 0); i++) await all[0]!.want(200, all[0]!.do("POST", `${path}/addBot`, none));
  if (o.twist) await all[0]!.want(200, all[0]!.do("POST", `${path}/set`, { twist: true }));
  const t: Table = {
    all, path, id: rm.id,
    see: async (i) => (await all[i]!.do("GET", path)).json,
    act: (i, action) => all[i]!.do("POST", `${path}/action`, { action }),
    op: (i, name, body = none) => all[i]!.do("POST", `${path}/${name}`, body),
  };
  if (o.there !== false) {
    for (const p of all) p.frame({ t: "at", room: rm.id });
    const end = Date.now() + 5000;
    while ((await t.see(0)).here.length < people) { assert.ok(Date.now() < end, "not at the table"); await pause(10); }
  }
  await all[0]!.want(200, t.op(0, "start"));
  return t;
}

async function run(vars: Record<string, string>, f: (s: Server) => Promise<void>): Promise<void> {
  const s = await Server.start({ vars: { ...FAST, ...vars } });
  try { await f(s); } finally { await s.stop(); }
}

/** What a phone sends for a card that fits: the first one, with a colour where one has to be named. */
function touch(v: any): object | null {
  const m = (v.game.legal ?? []).find((x: any) => x.type === "play");
  if (!m) return null;
  return { type: "play", card: m.card, ...(m.suits ? { suit: m.suits[0] } : {}), ...(m.targets?.length ? { target: m.targets[0] } : {}), ...(m.gives?.length ? { give: m.gives[0] } : {}), ...(m.leavesOne ? { last: true } : {}) };
}
const autos = (v: any): string[] => (v.events ?? []).filter((e: any) => e.data?.auto).map((e: any) => `${e.type}:${e.data.auto}`);
/** Whose phone sits at this seat (a new match moves everybody one seat on); -1: a computer player. */
const phoneAt = (t: Table, v: any, seat: number): number => t.all.findIndex((p) => p.account === v.seats[seat]?.account);
const count = (v: any, seat: number): number => v.game.players[seat].count;

/** Plays on, a card wherever one fits, until the table is as [want] says; a new match begins when one ends. */
async function reach(t: Table, want: (v: any) => boolean): Promise<any> {
  const end = Date.now() + 60_000;
  for (;;) {
    assert.ok(Date.now() < end, "never came to it");
    let v = await t.see(0);
    if (v.status === "done") { assert.equal((await t.op(0, "rematch")).status, 200); if ((await t.see(0)).status !== "playing") await t.op(0, "start"); continue; }
    if (want(v)) return v;
    const who = v.game.turn < 0 ? -1 : phoneAt(t, v, v.game.turn);
    if (v.game.soon === "" && who >= 0) {
      v = await t.see(who);
      const a = v.game.turn === v.you && v.game.soon === "" ? touch(v) : null;
      if (a) await t.act(who, a);
    } else await pause(8);
  }
}

describe("Shades at the table", () => {
  for (const [people, bots] of [[2, 0], [3, 0], [3, 3]] as const) {
    it(`${people} people and ${bots} computers play whole matches without a draw or a pass, and all see the same`, async () => {
      await run({}, async (s) => {
        const t = await sit(s, people, { bots });
        const seen = new Map<string, number>();
        const revs = new Set<number>();
        const end = Date.now() + 100_000;
        let done = 0, offers = 0;
        while (done < 2) {
          assert.ok(Date.now() < end, `the match stands still: ${JSON.stringify([...seen])}`);
          const views = await Promise.all(t.all.map((_, i) => t.see(i)));
          for (const v of views) for (const w of views) if (v.rev === w.rev) assert.deepEqual([v.game.turn, v.game.soon, v.game.phase, v.game.top], [w.game.turn, w.game.soon, w.game.phase, w.game.top], "two phones never disagree");
          const v = views[0];
          if (v.status === "done") { done++; if (done < 2) { await t.op(0, "rematch"); if ((await t.see(0)).status !== "playing") await t.op(0, "start"); } continue; }
          if (!revs.has(v.rev)) { revs.add(v.rev); for (const a of autos(v)) seen.set(a, (seen.get(a) ?? 0) + 1); }
          const who = v.game.turn < 0 ? -1 : phoneAt(t, v, v.game.turn);
          const mine = views[who];
          if (!mine || mine.game.turn !== mine.you || mine.game.soon === "draw") { await pause(5); continue; }
          if (mine.game.soon === "keep" && offers++ % 2 === 0) { // every second offered card is left lying
            const kept = mine.game.drawn ?? null;
            const until = Date.now() + 3000;
            for (;;) { const w = await t.see(who); if (w.rev !== mine.rev) break; assert.ok(Date.now() < until, `it is kept by itself: ${JSON.stringify(kept)}`); await pause(10); }
            continue;
          }
          const r = await t.act(who, touch(mine)!);
          if (r.status !== 200) assert.ok(mine.game.soon === "keep" && r.status === 409, `${r.status} ${JSON.stringify(r.json)}`); // the five seconds may have ended on the way
        }
        assert.ok((seen.get("draw:none") ?? 0) > 0, `the table drew by itself: ${JSON.stringify([...seen])}`);
      });
    });
  }

  it("nothing fits: the card comes after the moment, not before it, and the next one's time starts then", async () => {
    await run({ LOOK_MS: "1900", CLOCK_SECOND_MS: "1000", CLOCK_ALLOWANCE_MS: "0" }, async (s) => {
      const t = await sit(s, 2, { clock: 30 });
      const v = await reach(t, (x) => x.game.soon === "draw" && x.settlesIn > 300);
      assert.equal(v.timeLeft, undefined, "no clock runs for somebody who can do nothing");
      const left = v.settlesIn as number, since = Date.now(), seat = v.game.turn, had = count(v, seat);
      let w = v;
      while (w.rev === v.rev) { await pause(15); w = await t.see(0); }
      assert.ok(Date.now() - since >= left - 60, `not before the moment is over: ${Date.now() - since} of ${left}`);
      assert.equal(count(w, seat), had + 1);
      if (w.game.turn !== seat) {
        assert.deepEqual(autos(w), ["draw:none", "pass:none"]);
        if (w.game.soon === "") assert.ok(w.timeLeft > 28_000 && w.timeLeft <= 30_000, `the next one has the whole time from now: ${w.timeLeft}`);
      } else assert.ok(w.game.soon === "keep" && w.settlesIn > 4000 && w.settlesIn <= 5000, `five seconds: ${w.settlesIn}`);
    });
  });

  it("an older app at the table: its draw and its pass still work when they come in time", async () => {
    await run({ LOOK_MS: "3000" }, async (s) => {
      const t = await sit(s, 2);
      let drew = false, passed = false;
      const end = Date.now() + 90_000;
      while (!drew || !passed) {
        assert.ok(Date.now() < end, `${drew} ${passed}`);
        const v = await reach(t, (x) => x.game.soon !== "" && x.settlesIn > 500);
        const seat = v.game.turn, who = phoneAt(t, v, seat);
        const mine = await t.see(who);
        const word = mine.game.soon === "draw" ? "draw" : "pass";
        assert.ok(mine.game.legal.some((m: any) => m.type === word), "the button of the older app is offered as before");
        const r = await t.act(who, { type: word });
        assert.equal(r.status, 200, JSON.stringify(r.json));
        assert.equal(count(r.json, seat), count(v, seat) + (word === "draw" ? 1 : 0));
        if (word === "draw") drew = true; else { passed = true; assert.notEqual(r.json.game.turn, seat); }
      }
    });
  });

  it("the person and the table act in the same instant: one card, never two", async () => {
    await run({ LOOK_MS: "300" }, async (s) => {
      const t = await sit(s, 2);
      let both = 0;
      for (let n = 0; n < 12; n++) {
        const v = await reach(t, (x) => x.game.soon === "draw" && x.settlesIn > 30);
        const seat = v.game.turn, had = count(v, seat), who = phoneAt(t, v, seat);
        // Every fourth time at once: on a slow machine none of the others would come in time.
        if (n % 4) await pause(Math.max(0, v.settlesIn - 6 + (n % 5) * 3));
        const r = await t.act(who, { type: "draw" });
        assert.ok(r.status === 200 || r.status === 409, `${r.status}`);
        if (r.status === 409) both++;
        const w = await t.see(who);
        if (w.rev <= v.rev + 1) assert.equal(count(w, seat), had + 1, "exactly one card");
      }
      assert.ok(both < 12, "some came in time");
    });
  });

  it("whoever is there has no card played for them, however often the time runs out; with everybody idle the table rests", async () => {
    await run({ CLOCK_SECOND_MS: "10" }, async (s) => {
      const t = await sit(s, 2, { clock: 10 });
      const idle = 0; // this one looks on and touches nothing; the other one plays
      let missed = 0, last = -1;
      const end = Date.now() + 90_000;
      while (missed < 8) {
        assert.ok(Date.now() < end, `${missed}`);
        const v = await t.see(1);
        if (v.status === "done") { assert.equal((await t.op(0, "rematch")).status, 200); if ((await t.see(0)).status !== "playing") await t.op(0, "start"); continue; }
        if (v.status !== "playing") { await pause(5); continue; }
        assert.ok(!v.resting, "a table at which one plays does not rest");
        const lazy = v.seats.findIndex((x: any) => x.account === t.all[idle]!.account);
        if (v.rev !== last) {
          last = v.rev;
          assert.ok(!(v.events ?? []).some((e: any) => e.type === "play" && e.seat === lazy), `a card was played for them: ${JSON.stringify(v.events)}`);
          if ((v.events ?? []).some((e: any) => e.type === "played_for" && e.seat === lazy)) { missed++; assert.ok(autos(v).length > 0, JSON.stringify(v.events)); }
        }
        const a = v.game.turn === v.you && v.game.soon !== "draw" ? touch(v) : null;
        if (a) await t.act(1, a); else await pause(4);
      }
      const until = Date.now() + 20_000; // now nobody touches anything any more
      for (;;) { const v = await t.see(1); if (v.status === "done" || v.resting) break; assert.ok(Date.now() < until, "it rests"); await pause(10); }
    });
  });

  it("whoever chooses a colour for the offered card is not hurried; who goes back, or somebody else, changes nothing", async () => {
    await run({}, async (s) => {
      const t = await sit(s, 2);
      // the offer lies for 500 ms here, and 700 ms more for a choice
      const kept = async (say: (mine: Phone, other: Phone) => Promise<void> | void): Promise<number> => {
        const v = await reach(t, (x) => x.game.soon === "keep" && x.settlesIn > 350);
        const since = Date.now() + v.settlesIn - 500, mine = phoneAt(t, v, v.game.turn);
        await say(t.all[mine]!, t.all[1 - mine]!);
        let w = v;
        while (w.rev === v.rev) { assert.ok(Date.now() - since < 5000, "it ends all the same"); await pause(10); w = await t.see(0); }
        assert.deepEqual(autos(w), ["pass:kept"]);
        return Date.now() - since;
      };
      const pick = (p: Phone, value: number): void => p.frame({ t: "tell", room: t.id, what: "pick", value });
      const twice = await kept((mine) => { pick(mine, 1); pick(mine, 1); });
      assert.ok(twice >= 1150 && twice < 1850, `seven seconds more, and only once: ${twice}`);
      const other = await kept((_, p) => pick(p, 1));
      assert.ok(other < 1100, `only the person whose card it is: ${other}`);
      const back = await kept(async (mine) => { pick(mine, 1); await pause(40); pick(mine, 0); });
      assert.ok(back < 1100, `after going back it is as before: ${back}`);
      // a colour named after the first five seconds still counts
      const v = await reach(t, (x) => x.game.soon === "keep" && x.settlesIn > 350);
      const who = phoneAt(t, v, v.game.turn);
      pick(t.all[who]!, 1);
      await pause(v.settlesIn + 250);
      assert.equal((await t.act(who, touch(await t.see(who))!)).status, 200);
    });
  });

  it("without a timer a drawn card waits for whoever is not looking, and its moment begins when they come", async () => {
    await run({}, async (s) => {
      const t = await sit(s, 2);
      for (const p of t.all) p.frame({ t: "at", room: "" });
      while ((await t.see(0)).here.length > 0) await pause(10);
      const v = await reach(t, (x) => x.game.soon === "keep");
      assert.equal(v.settlesIn, undefined, "nobody is hurried who is not there");
      await pause(1200);
      assert.equal((await t.see(0)).rev, v.rev);
      t.all[phoneAt(t, v, v.game.turn)]!.frame({ t: "at", room: t.id });
      const end = Date.now() + 5000;
      let w = v;
      while (w.rev === v.rev) { assert.ok(Date.now() < end, "it is kept once they have looked"); await pause(10); w = await t.see(0); }
      assert.deepEqual(autos(w), ["pass:kept"]);
    });
  });

  it("the service starts anew while a table is about to act: it goes on", async () => {
    await run({ LOOK_MS: "2500" }, async (s) => {
      const t = await sit(s, 2);
      const v = await reach(t, (x) => x.game.soon === "draw" && x.settlesIn > 700);
      for (const p of t.all) p.close();
      await s.restart();
      const end = Date.now() + 15_000;
      let w = await t.see(0);
      while (w.rev === v.rev) { assert.ok(Date.now() < end, "the table stands still"); await pause(50); w = await t.see(0); }
      assert.equal(count(w, v.game.turn), count(v, v.game.turn) + 1);
    });
  });

  it("the deck everybody knows, unless the host adds the new cards", async () => {
    await run({}, async (s) => {
      const a = await sit(s, 2);
      assert.deepEqual([(await a.see(1)).twist, (await a.see(1)).game.twist], [false, false]);
      const b = await sit(s, 2, { twist: true });
      assert.deepEqual([(await b.see(1)).twist, (await b.see(1)).game.twist], [true, true]);
    });
  });
});
