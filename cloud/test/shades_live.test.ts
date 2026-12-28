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

describe("Shades stands still", { concurrency: 5 }, () => {
  for (let n = 0; n < 60; n++) {
  it(`${n} whoever is there has no card played for them, however often the time runs out; with everybody idle the table rests`, async () => {
    await run({ CLOCK_SECOND_MS: "10" }, async (s) => {
      const t = await sit(s, 2, { clock: 10 });
      const idle = 0; // this one looks on and touches nothing; the other one plays
      let missed = 0, last = -1, was = "", rev = -1, since = Date.now(), lastAct = "";
      const end = Date.now() + 90_000;
      while (missed < 8) {
        const v = await t.see(1);
        if (v.status !== was || v.rev !== rev) { was = v.status; rev = v.rev; since = Date.now(); }
        if (Date.now() - since > 12_000 || Date.now() > end) assert.fail(JSON.stringify({ missed, still: Date.now() - since, last: lastAct, v, zero: await t.see(0) }));
        if (v.status === "done") { const x = [(await t.op(1, "rematch")).status, (await t.see(1)).status, (await t.op(0, "start")).status, (await t.op(1, "start")).status]; lastAct = JSON.stringify(x); continue; }
        if (v.status !== "playing") { await pause(5); continue; }
        assert.ok(!v.resting, "a table at which one plays does not rest");
        const lazy = v.seats.findIndex((x: any) => x.account === t.all[idle]!.account);
        if (v.rev !== last) {
          last = v.rev;
          assert.ok(!(v.events ?? []).some((e: any) => e.type === "play" && e.seat === lazy), `a card was played for them: ${JSON.stringify(v.events)}`);
          if ((v.events ?? []).some((e: any) => e.type === "played_for" && e.seat === lazy)) { missed++; assert.ok(autos(v).length > 0, JSON.stringify(v.events)); }
        }
        const a = v.game.turn === v.you && v.game.soon !== "draw" ? touch(v) : null;
        if (a) { const r = await t.act(1, a); lastAct = `${r.status} ${JSON.stringify(a)} ${r.status === 200 ? "" : JSON.stringify(r.json)}`; } else await pause(4);
      }
      const until = Date.now() + 20_000; // now nobody touches anything any more
      for (;;) { const v = await t.see(1); if (v.status === "done" || v.resting) break; assert.ok(Date.now() < until, "it rests"); await pause(10); }
    });
  });

  }
});
