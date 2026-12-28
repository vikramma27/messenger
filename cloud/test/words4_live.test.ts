// Hushword for two at a real table: who gets four words and who the one, what each phone sees of the other's letters, both sending
// in the same moment, the computer player that types, the turn timer, leaving, a restart in the middle.
import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { Phone, Server, joined } from "./harness.ts";
import { DRAFTS, draftOf } from "../src/games/words4.ts";
import { STOCK } from "../src/games/wordlist.ts";

const pause = (ms: number) => new Promise((r) => setTimeout(r, ms));
/** Words that may be guessed but are never hidden: no test here finds a word by chance and then goes another way than usual. */
const plain = STOCK[5].more.match(/[a-z]{5}/g)!;
const [ONE, TWO, THREE] = plain as [string, string, string];
const SLOW = { BOT_DELAY_MS: "3000", COUNT_IN_MS: "0", LOOK_MS: "1" }; // computer players that do not come in between

interface Seated { all: Phone[]; rm: any; path: string; act: (i: number, action: object, key?: string) => Promise<any>; see: (i: number) => Promise<any>; op: (i: number, op: string, body?: object) => Promise<any>; guess: (i: number, cloth: number, word: string) => Promise<any> }

async function run(vars: Record<string, string>, f: (s: Server) => Promise<void>): Promise<void> {
  const s = await Server.start({ vars });
  try {
    await f(s);
  } finally {
    await s.stop(); // a service that is left running would keep the whole test from ending
  }
}

/** [knows]: which of the people have an app that knows four words; [alone]: those also know them for one person. */
async function seated(s: Server, knows: boolean[], o: { bots?: number; clock?: number; set?: object; start?: boolean; prefix?: string; alone?: boolean } = {}): Promise<Seated> {
  const all: Phone[] = [];
  for (let i = 0; i < knows.length; i++) all.push(await joined(s, `${o.prefix ?? "guest"}_${"abcdef"[i]}`));
  const four = (i: number): object => (knows[i] ? { four: true, ...(o.alone ? { alone: true } : {}) } : {});
  const rm = (await all[0]!.do("POST", "/v1/rooms", { kind: "words", ...(o.clock ? { clock: o.clock } : {}), ...four(0) })).json;
  const path = `/v1/rooms/${rm.id}`;
  for (let i = 1; i < all.length; i++) await all[i]!.want(200, all[i]!.do("POST", `${path}/join`, { secret: rm.secret, ...four(i) }));
  for (let i = 0; i < (o.bots ?? 0); i++) await all[0]!.want(200, all[0]!.do("POST", `${path}/addBot`, {}));
  if (o.set) await all[0]!.want(200, all[0]!.do("POST", `${path}/set`, o.set));
  const t: Seated = {
    all, rm, path,
    act: (i, action, key) => all[i]!.do("POST", `${path}/action`, { action, ...(key ? { key } : {}) }),
    see: async (i) => (await all[i]!.do("GET", path)).json,
    op: (i, op, body = {}) => all[i]!.do("POST", `${path}/${op}`, body),
    guess: (i, cloth, word) => t.act(i, { type: "guess", cloth, word }),
  };
  if (o.start !== false) await all[0]!.want(200, t.op(0, "start"));
  return t;
}

/** Both phones have the table open, and have heard so. */
async function there(t: Seated): Promise<void> {
  for (const p of t.all) { await p.connect(); await p.next("idle"); p.frame({ t: "at", room: t.rm.id }); }
  const end = Date.now() + 8000;
  while (JSON.stringify((await t.see(0)).here) !== JSON.stringify(t.all.map((_, i) => i))) { assert.ok(Date.now() < end); await pause(30); }
  await pause(100);
  for (const p of t.all) { p.take("live"); p.take("room"); }
}

async function until<T>(what: string, f: () => Promise<T | null | undefined | false>, ms = 15000): Promise<T> {
  const end = Date.now() + ms;
  for (;;) {
    const x = await f();
    if (x) return x;
    assert.ok(Date.now() < end, what);
    await pause(20);
  }
}

describe("Hushword for two: who plays four words", () => {
  it("one to six seats whose apps know it; with an older app, or when the host wants it, it is the one word", async () => {
    await run(SLOW, async (s) => {
      const kinds: [string, boolean[], { bots?: number; set?: object; alone?: boolean }, string][] = [
        ["two people", [true, true], {}, "words4"], ["one person and the computer", [true], { bots: 1 }, "words4"], ["alone", [true], { alone: true }, "words4alone"],
        ["alone, with an app that knows them only for two", [true], {}, "words"], ["alone, with an older app", [false], {}, "words"], ["alone, and one word was chosen", [true], { alone: true, set: { four: false } }, "words"],
        ["three people", [true, true, true], {}, "words4"], ["one and five computers", [true], { bots: 5 }, "words4"], ["three, one with an older app", [true, true, false], {}, "words"],
        ["the guest has an older app", [true, false], {}, "words"], ["the host has an older app", [false, true], {}, "words"], ["an older app and the computer", [false], { bots: 1 }, "words"],
        ["the host chose the one word", [true, true], { set: { four: false } }, "words"],
      ];
      for (const [n, [what, knows, o, want]] of kinds.entries()) {
        const t = await seated(s, knows, { ...o, start: false, prefix: `p${n}` });
        assert.equal((await t.see(0)).kind, "words", `${what}: before the start it is Hushword for everybody`);
        await t.all[0]!.want(200, t.op(0, "start"));
        for (let i = 0; i < knows.length; i++) {
          const v = await t.see(i);
          assert.deepEqual([v.kind, v.game.kind], [want, want === "words" ? "words" : "words4"], what); // for one alone the table has a name that the first apps with four words do not know
          assert.equal("cloths" in v.game, want !== "words", what);
        }
      }
    });
  });

  it("one alone: four words one after the other, the next by itself; an app that was updated meanwhile is known for this too; a game of one word that is running stays one word", async () => {
    await run({ ...SLOW, LOOK_MS: "300" }, async (s) => {
      const old = await seated(s, [true], { prefix: "old" });
      assert.equal((await old.see(0)).kind, "words");
      const again = (await old.op(0, "join", { secret: old.rm.secret, four: true, alone: true })).json;
      assert.deepEqual([again.kind, again.game.kind], ["words", "words"], "it is played to its end as it began");
      await old.op(0, "action", { action: { type: "stop" } });
      await old.all[0]!.want(200, old.op(0, "rematch"));
      const back = (await old.op(0, "join", { secret: old.rm.secret, four: true, alone: true })).json;
      assert.deepEqual([back.seats[0].four, back.seats[0].alone], [true, true]);
      await old.all[0]!.want(200, old.op(0, "start"));
      let v = await old.see(0);
      assert.deepEqual([v.kind, v.game.tries, v.game.par, v.game.at], ["words4alone", 8, 6, 0]);
      // all rows are used: the word is shown, and the next one begins without a touch
      for (const w of plain.slice(0, 8)) assert.equal((await old.guess(0, 0, w)).status, 200, w);
      v = await old.see(0);
      assert.deepEqual([v.game.phase, v.game.cloths[0].state], ["between", "closed"]);
      assert.ok(v.game.cloths[0].answer && v.settlesIn > 0);
      await until("the second word", async () => (await old.see(0)).game.at === 1);
      assert.equal((await old.guess(0, 1, ONE)).status, 200);
      const end = (await old.act(0, { type: "stop" })).json;
      assert.deepEqual([end.status, end.game.cloths.filter((c: any) => c.answer).length], ["done", 4], "one end for all four");
      assert.equal((await old.op(0, "rematch")).json.kind, "words", "and before the next round it is Hushword again");
    });
  });

  it("the host may choose while the table waits, the guest may not; an app that was updated meanwhile is known when it comes back", async () => {
    await run(SLOW, async (s) => {
      const t = await seated(s, [true, false], { start: false });
      assert.equal(t.rm.four, true, "four words are the default");
      const [, b] = t.all;
      await b!.fails(403, "host_only", "POST", `${t.path}/set`, { four: false });
      assert.equal((await t.op(0, "set", { four: false })).json.four, false);
      assert.equal((await t.op(0, "set", { four: true })).json.four, true);
      assert.deepEqual((await t.see(0)).seats.map((x: any) => x.four ?? false), [true, false]);
      const back = (await t.op(1, "join", { secret: t.rm.secret, four: true })).json;
      assert.deepEqual(back.seats.map((x: any) => x.four), [true, true]);
      const rev = back.rev;
      assert.equal((await t.op(1, "join", { secret: t.rm.secret, four: true })).json.rev, rev, "said again, nothing changes");
      await t.op(0, "start");
      assert.equal((await t.see(1)).kind, "words4");
      assert.equal((await t.op(0, "set", { four: false })).json.error, "game_started");
      assert.equal((await t.all[0]!.do("POST", "/v1/rooms", { kind: "words4" })).json.error, "game_unknown", "nobody opens a table for it by itself");
    });
  });

  it("an older phone of the same person is told a game it does not know, never one it would draw wrongly; the next round is Hushword again", async () => {
    await run(SLOW, async (s) => {
      const t = await seated(s, [true, true]);
      for (const r of (await t.all[1]!.do("GET", "/v1/rooms")).json.rooms) assert.equal(r.kind, "words4");
      await t.act(0, { type: "stop" });
      const end = (await t.act(1, { type: "stop" })).json;
      assert.deepEqual([end.status, end.kind], ["done", "words4"]);
      assert.deepEqual(end.duels.map((d: any) => [d.kind, d.past]), [["words", "d"]], "the score between two people stays one, of Hushword");
      const next = (await t.op(0, "rematch")).json;
      assert.deepEqual([next.kind, next.status, next.four, "game" in next], ["words", "lobby", true, false]);
      assert.equal((await t.op(0, "start")).json.kind, "words4");
    });
  });
});

describe("Hushword for two: one word after the other", () => {
  it("what one types is seen by the other at once, letter by letter; it is never kept", async () => {
    await run(SLOW, async (s) => {
      const t = await seated(s, [true, true], { start: false });
      const [a, b] = t.all as [Phone, Phone];
      await there(t);
      const tell = (p: Phone, value: unknown): void => p.frame({ t: "tell", room: t.rm.id, what: "draft", value });
      tell(b, draftOf(2, "cr"));
      await pause(150);
      assert.equal(a.take("live").length, 0, "nothing before the game has begun");
      await t.op(0, "start");
      await pause(1000);
      a.take("live");
      tell(b, draftOf(2, "cra"));
      assert.deepEqual((await a.next("live")).raw, { t: "live", id: t.rm.id, seat: 1, what: "draft", value: draftOf(2, "cra") });
      assert.equal(b.take("live").length, 0, "not back to the one who types");
      tell(b, -1);
      assert.deepEqual((await a.next("live")).raw.value, -1, "whoever comes back asks the other for the letters");
      tell(b, 0);
      assert.equal((await a.next("live")).raw.value, 0, "all letters taken away again");
      await pause(1000);
      for (const x of [DRAFTS + 1, -2, 1.5, "crane"]) tell(b, x);
      await pause(200);
      assert.equal(a.take("live").length, 0, "only letters at one of the four words");
      const v = await t.see(0);
      assert.ok(!JSON.stringify(v).includes("draft") && !JSON.stringify(v).includes("\"cra\""));
    });
  });

  it("three at the table: each hears the letters of both others, all race for the same rows, and when one leaves the others go on", async () => {
    await run(SLOW, async (s) => {
      const t = await seated(s, [true, true, true], { start: false });
      await there(t);
      await t.op(0, "start");
      await pause(1000);
      for (const p of t.all) p.take("live");
      t.all[1]!.frame({ t: "tell", room: t.rm.id, what: "draft", value: draftOf(0, "cr") });
      t.all[2]!.frame({ t: "tell", room: t.rm.id, what: "draft", value: draftOf(0, "st") });
      await pause(300);
      const told = (i: number): string[] => t.all[i]!.take("live").filter((x) => x.what === "draft" && x.value > 0).map((x) => `${x.seat}:${x.value}`).sort();
      const [cr, st] = [`1:${draftOf(0, "cr")}`, `2:${draftOf(0, "st")}`];
      assert.deepEqual([told(0), told(1), told(2)], [[cr, st], [st], [cr]]);
      const same = await Promise.all([0, 1, 2].map((i) => t.guess(i, 0, plain[i]!)));
      assert.deepEqual(same.map((x) => x.status), [200, 200, 200]);
      for (const i of [0, 1, 2]) { const v = await t.see(i); assert.equal(v.game.tries, 8); assert.deepEqual(v.game.cloths[0].rows.map((r: any) => r.by).sort(), [0, 1, 2]); }
      await t.op(2, "leave");
      const v = await t.see(0);
      assert.deepEqual([v.status, v.game.players.map((p: any) => p.out)], ["playing", [false, false, true]]);
      assert.equal((await t.guess(1, 0, plain[3]!)).status, 200);
    });
  });

  it("no drafts at a table that plays the one word: there the letters are everybody's own", async () => {
    await run(SLOW, async (s) => {
      const t = await seated(s, [true, true], { set: { four: false } });
      await there(t);
      t.all[1]!.frame({ t: "tell", room: t.rm.id, what: "draft", value: 700 });
      t.all[1]!.frame({ t: "tell", room: t.rm.id, what: "typing", value: 3 });
      assert.equal((await t.all[0]!.next("live")).raw.what, "typing");
      assert.equal(t.all[0]!.take("live").length, 0);
    });
  });

  it("both send in the same moment: both guesses stand, one below the other; the same guess counts for the first only", async () => {
    await run(SLOW, async (s) => {
      const t = await seated(s, [true, true]);
      const two = await Promise.all([t.guess(0, 0, ONE), t.guess(1, 0, TWO)]);
      assert.deepEqual(two.map((r) => r.status), [200, 200]);
      const v = await t.see(0);
      assert.deepEqual(v.game.cloths[0].rows.map((r: any) => `${r.word} ${r.by}`).sort(), [`${ONE} 0`, `${TWO} 1`].sort());
      const same = await Promise.all([t.guess(0, 0, THREE), t.guess(1, 0, THREE)]);
      const [ok, no] = same[0]!.status === 200 ? same : [same[1], same[0]];
      assert.equal(ok!.status, 200);
      assert.equal(no!.json.error, "already_tried");
      const w = await t.see(1);
      assert.equal(w.game.cloths[0].rows.length, 3);
      assert.equal(w.game.cloths[0].rows[2].by, same[0]!.status === 200 ? 0 : 1);
    });
  });

  it("a race for the last row: one takes it, the other is told that the word is closed; the next word begins for both at once", async () => {
    await run({ ...SLOW, LOOK_MS: "300" }, async (s) => {
      const t = await seated(s, [true, true]);
      await there(t);
      for (const word of plain.slice(0, 6)) assert.equal((await t.guess(0, 0, word)).status, 200);
      const left = plain.slice(6, 8);
      const [x, y] = await Promise.all([t.guess(0, 0, left[0]!), t.guess(1, 0, left[1]!)]);
      assert.deepEqual([x, y].map((r) => r!.status).sort(), [200, 409]);
      assert.equal([x, y].find((r) => r!.status === 409)!.json.error, "word_closed");
      const v = [x, y].find((r) => r!.status === 200)!.json;
      const c = v.game.cloths[0];
      assert.ok(c.rows.length === 7 && c.answer.length === 5 && c.state === "closed");
      assert.ok(v.game.phase === "between" && v.settlesIn > 300 && v.settlesIn <= 660, `everybody sees it for a moment: ${v.settlesIn}`);
      assert.equal((await t.guess(1, 1, left[1]!)).json.error, "illegal_action", "nobody begins before the others");
      const began = t.all.map(async (p) => { for (;;) { const f = await p.next("room"); if (f.room.events?.[0]?.type === "next") return f.room; } });
      for (const room of await Promise.all(began)) assert.deepEqual([room.game.phase, room.game.at, room.game.cloths.map((k: any) => k.state), room.settlesIn], ["play", 1, ["closed", "open", "coming", "coming"], undefined]);
      assert.equal((await t.guess(1, 0, left[1]!)).json.error, "word_closed", "it was on its way for the word before");
      assert.equal((await t.guess(1, 1, left[1]!)).status, 200, "the letters can go on the next word");
    });
  });

  it("the next word begins by itself, also when the service was started anew in that moment", async () => {
    await run({ ...SLOW, LOOK_MS: "700" }, async (s) => {
      const t = await seated(s, [true, true]);
      for (const word of plain.slice(0, 7)) assert.equal((await t.guess(0, 0, word)).status, 200);
      assert.equal((await t.see(1)).game.phase, "between");
      await s.restart();
      const v = await until("the second word", async () => { const x = await t.see(1); return x.game.at === 1 && x; });
      assert.deepEqual([v.game.phase, v.game.cloths[1].rows], ["play", []]);
      assert.equal((await t.guess(1, 1, ONE)).status, 200);
    });
  });

  it("the same guess sent again after a lost answer counts once", async () => {
    await run(SLOW, async (s) => {
      const t = await seated(s, [true, true]);
      for (let i = 0; i < 2; i++) assert.equal((await t.act(0, { type: "guess", cloth: 0, word: ONE }, "key-1")).status, 200);
      assert.equal((await t.see(1)).game.cloths[0].rows.length, 1);
    });
  });

  it("one leaves: the other has won; one stops: the other plays on and hears of it; an account deleted in the middle leaves no table stuck", async () => {
    await run(SLOW, async (s) => {
      const t = await seated(s, [true, true]);
      await t.guess(1, 0, ONE);
      await t.all[1]!.want(200, t.op(1, "leave"));
      const v = await t.see(0);
      assert.deepEqual([v.status, v.game.result.winners, v.duels.map((d: any) => d.past)], ["done", [0], ["w"]]);
      assert.ok(v.game.cloths.every((c: any) => c.answer.length === 5), "at the end all words are shown");

      const u = await seated(s, [true, true], { prefix: "second" });
      await there(u);
      await u.act(0, { type: "stop" });
      const f = await u.all[1]!.next("room");
      assert.deepEqual([f.room.events[0].type, f.room.status, f.room.game.players[0].done], ["stopped", "playing", true]);
      assert.equal((await u.guess(0, 0, ONE)).json.error, "not_your_turn");
      assert.equal((await u.guess(1, 0, ONE)).status, 200);

      const w = await seated(s, [true, true], { prefix: "third" });
      await w.all[1]!.want(200, w.all[1]!.do("DELETE", "/v1/accounts/me"));
      const e = await w.see(0);
      assert.deepEqual([e.status, e.game.result.winners], ["done", [0]]);
    });
  });

  it("the service starts anew in the middle: the same rows, the same finders, and it goes on", async () => {
    await run(SLOW, async (s) => {
      const t = await seated(s, [true, true]);
      await t.guess(0, 0, ONE);
      await t.guess(1, 0, TWO);
      const before = (await t.see(0)).game;
      await s.restart();
      const after = await t.see(0);
      assert.deepEqual([after.kind, after.game], ["words4", before]);
      assert.equal((await t.guess(1, 0, THREE)).status, 200);
      await there(t);
      t.all[0]!.frame({ t: "tell", room: t.rm.id, what: "draft", value: draftOf(0, "h") });
      assert.equal((await t.all[1]!.next("live")).raw.value, draftOf(0, "h"), "typing is seen again after the restart");
    });
  });

  it("with both at the table it begins for both in the same second, also without a timer; nobody can guess before", async () => {
    await run({ BOT_DELAY_MS: "3000", COUNT_IN_MS: "700", LOOK_MS: "1" }, async (s) => {
      const t = await seated(s, [true, true], { start: false });
      await there(t);
      const v = (await t.op(0, "start")).json;
      assert.ok(v.startsIn > 300 && v.startsIn <= 700 && v.clock === 0, `${v.startsIn}`);
      assert.equal((await t.guess(1, 0, ONE)).json.error, "not_yet");
      await pause(750);
      assert.equal((await t.guess(1, 0, ONE)).status, 200);
      const u = await seated(s, [true, true], { prefix: "away" });
      assert.equal((await u.see(0)).startsIn, undefined, "nobody waits for somebody who is not there");
    });
  });
});

describe("Hushword for two: the computer player and the timer", () => {
  it("the computer types, then sends exactly that; whoever comes to the table meanwhile is told its letters too", async () => {
    await run({ BOT_DELAY_MS: "40", COUNT_IN_MS: "0", LOOK_MS: "20" }, async (s) => {
      const t = await seated(s, [true], { bots: 1, start: false });
      await there(t);
      const [a] = t.all as [Phone];
      await t.op(0, "start");
      let seen = 0;
      for (let n = 0; n < 4; n++) {
        const f = (await a.next("live")).raw;
        assert.deepEqual([f.seat, f.what], [1, "draft"]);
        a.frame({ t: "tell", room: t.rm.id, what: "draft", value: -1 });
        assert.equal((await a.next("live")).raw.value, f.value, "asked for again, it is the same");
        const rows = await until("its guess follows", async () => {
          const g = (await t.see(0)).game;
          const all = g.cloths.flatMap((c: any, k: number) => c.rows.map((r: any) => [draftOf(k, r.word), r.by]));
          return all.some(([v, by]: number[]) => v === f.value && by === 1) && all;
        });
        assert.equal(rows.length, ++seen);
        if ((await t.see(0)).status === "done") break;
      }
    });
  });

  it("the person has stopped: the computer goes on quickly and the game comes to its end; nobody looks: it types for nobody", async () => {
    await run({ BOT_DELAY_MS: "5", COUNT_IN_MS: "0", LOOK_MS: "20" }, async (s) => {
      const t = await seated(s, [true], { bots: 1 });
      const v = await until("the computer plays without anybody looking", async () => { const x = await t.see(0); return x.game.cloths.some((c: any) => c.rows.length) && x; });
      assert.ok(v.game.players[1].points >= 0);
      if (v.status === "playing") await t.act(0, { type: "stop" });
      const end = await until("it ends by itself", async () => { const x = await t.see(0); return x.status === "done" && x; });
      assert.ok(end.game.cloths.every((c: any) => c.state !== "left"));
    });
  });

  it("a restart while the computer types: it sends what it had begun", async () => {
    await run({ BOT_DELAY_MS: "300", COUNT_IN_MS: "0", LOOK_MS: "1" }, async (s) => {
      const t = await seated(s, [true], { bots: 1, start: false });
      await there(t);
      await t.op(0, "start");
      const value = (await t.all[0]!.next("live", 12000)).raw.value;
      await s.restart();
      await until("its guess after the restart", async () => (await t.see(0)).game.cloths.some((c: any, k: number) => c.rows.some((r: any) => r.by === 1 && draftOf(k, r.word) === value)));
    });
  });

  it("the timer: whoever lets it run out has nothing written for them, and is counted away after the third time", async () => {
    await run({ BOT_DELAY_MS: "1", COUNT_IN_MS: "0", LOOK_MS: "1", CLOCK_SECOND_MS: "30", CLOCK_ALLOWANCE_MS: "0", CLOCK_GRACE_MS: "0" }, async (s) => {
      const t = await seated(s, [true, true], { clock: 10, start: false });
      await there(t);
      await t.op(0, "start");
      // The first one plays on, the second does nothing.
      let n = 0;
      const others = (g: any): number => g.cloths.reduce((k: number, c: any) => k + c.rows.filter((r: any) => r.by === 1).length, 0);
      const away = await until("the second one is counted away", async () => {
        const v = await t.see(0);
        const k = v.game.cloths.findIndex((c: any) => c.state === "open");
        if (n < 9 && k >= 0) await t.guess(0, k, plain[n++]!);
        await pause(60);
        return v.seats[1].auto && v;
      });
      assert.equal(others(away.game), 0, "nothing was guessed for the one who is away");
      assert.ok(!away.seats.some((x: any) => "played" in x), "and an app from before is not told that the app had guessed");
      for (let i = 0; i < 6; i++) { // the first one goes on; a long time passes for the other
        const v = await t.see(0);
        if (v.status !== "playing") break;
        const k = v.game.cloths.findIndex((c: any) => c.state === "open");
        await t.guess(0, k, plain[500 + i]!);
        await pause(100);
      }
      const later = await t.see(0);
      assert.equal(others(later.game), 0, "nor later, while the other plays");
      if (later.status !== "playing") return;
      assert.equal((await t.op(1, "back")).json.seats[1].auto, undefined);
      const k = later.game.cloths.findIndex((c: any) => c.state === "open");
      assert.equal((await t.guess(1, k, plain[900]!)).status, 200, "back at the table they simply go on");
    });
  });

  it("between two words no timer runs, and with the next one everybody's time begins anew", async () => {
    await run({ ...SLOW, LOOK_MS: "300", CLOCK_ALLOWANCE_MS: "0" }, async (s) => {
      const t = await seated(s, [true, true], { clock: 30, start: false });
      await there(t);
      await t.op(0, "start");
      await pause(1500);
      const before = (await t.see(1)).timeLeft;
      assert.ok(before > 20000 && before < 28700, `the second one has thought for a while: ${before}`);
      for (const word of plain.slice(0, 7)) assert.equal((await t.guess(0, 0, word)).status, 200);
      for (const i of [0, 1]) { const v = await t.see(i); assert.deepEqual([v.game.phase, v.timeLeft], ["between", undefined]); }
      await until("the next word", async () => (await t.see(1)).game.at === 1);
      for (const i of [0, 1]) { const left = (await t.see(i)).timeLeft; assert.ok(left > 29000 && left <= 30000, `a whole new time for ${i}: ${left}`); }
    });
  });

  it("both are away: the table rests; one has stopped and the other is away: it ends, for nobody is guessed for", async () => {
    await run({ BOT_DELAY_MS: "1", COUNT_IN_MS: "0", LOOK_MS: "1", CLOCK_SECOND_MS: "8", CLOCK_ALLOWANCE_MS: "0", CLOCK_GRACE_MS: "0" }, async (s) => {
      const t = await seated(s, [true, true], { clock: 10, start: false });
      await there(t);
      await t.op(0, "start");
      const v = await until("it rests", async () => { const x = await t.see(0); return x.resting && x; });
      await pause(300);
      assert.equal((await t.see(0)).rev, v.rev, "no moves, no cost");
      await t.op(0, "back");
      await t.act(0, { type: "stop" });
      const end = await until("it ends", async () => { const x = await t.see(0); return x.status === "done" && x; });
      assert.ok(end.game.cloths.every((c: any) => c.rows.length === 0 && c.state === "left"), "without a single row");
    });
  });

  it("without a timer nobody is hurried and nobody is woken by a guess; who has stopped may nudge after a day", async () => {
    await run({ ...SLOW, NUDGE_AFTER_MS: "300" }, async (s) => {
      const t = await seated(s, [true, true]);
      await pause(400);
      await t.guess(0, 0, ONE);
      let v = await t.see(0);
      assert.ok(!v.canNudge && !v.canPlayFor, "both still play: nobody waits for anybody");
      await t.act(0, { type: "stop" });
      v = await until("the wait is over", async () => { const x = await t.see(0); return x.canNudge && x; });
      assert.ok(v.canPlayFor);
      assert.equal((await t.op(0, "nudge")).json.nudged, 1);
      const end = await until("the host lets the app end it", async () => { const x = await t.op(0, "playFor"); return x.status === 200 && x.json; });
      assert.deepEqual([end.status, end.game.players[1].done], ["done", true]);
    });
  });
});
