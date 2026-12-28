// Hushword as it is played today, at a table of the service: whose time runs and for how long, when the table rests, which words a table gets,
// what is remembered of them and what is not. (The rules themselves: turns.test.ts. The stock of words: wordstock.test.ts.)
import { test } from "node:test";
import assert from "node:assert/strict";
import { Host, Rooms, Table, plain, time, type App } from "./roomhelp.ts";
import { Met, Stock } from "../src/games/wordstock.ts";

const A = "first-account";
const B = "second-account";
const two = (app: App | App[] = "turns", clock = 15, host?: Host, rooms?: any): Table => { const t = new Table([A, B], app, 0, clock, true, host, rooms); t.start(); t.pass(t.room.begins > time.now ? t.room.begins - time.now : 0); return t; };
const left = (t: Table): number | undefined => t.rooms.get(A, t.id).timeLeft;
const on = (t: Table): string => t.room.seats[t.room.game.turn()].account;
const other = (who: string): string => (who === A ? B : A);
const right = (t: Table): string => t.room.game.s.words[t.room.game.s.at];

test("a word ends the turn at once, and the next one's time begins in that moment, whole", () => {
  const t = two();
  assert.equal(on(t), A);
  assert.equal(left(t), 15_000);
  t.pass(4_000);
  assert.ok(t.guess(A, 1));
  assert.deepEqual([on(t), left(t)], [B, 15_000]);
  t.pass(14_000);
  assert.deepEqual([on(t), left(t)], [B, 1_000]);
});

test("what does not end the turn leaves its time running: the lamp, a word that is not in the list, one that was tried, somebody else's call", () => {
  const t = two();
  t.guess(A, 1);
  t.pass(5_000);
  assert.ok(!t.guess(B, "qqqqq") && !t.guess(B, 1) && !t.guess(A, 2));
  assert.equal(left(t), 10_000);
  t.op(B, "action", { action: { type: "lamp", cloth: 0 } });
  assert.deepEqual([on(t), left(t)], [B, 10_000]);
  t.may(A, "back");
  assert.equal(left(t), 10_000, "somebody whose turn it is not cannot give the other one time");
});

test("time up: the turn passes after the grace, no row is used; a guess of the last moment still counts, and never both", () => {
  const t = two();
  const grace = t.h.cfg.clockGraceMs;
  assert.ok(grace > 0);
  t.pass(15_000 + grace - 1);
  assert.equal(on(t), A);
  assert.ok(t.guess(A, 3), "it was on its way when the time was up");
  assert.deepEqual([on(t), left(t), t.words().length], [B, 15_000, 1]);
  t.pass(15_000 + grace);
  assert.equal(on(t), A, "now the time was up");
  assert.ok(!t.guess(B, 4), "too late: the turn is the other one's");
  assert.deepEqual([on(t), t.words().length], [A, 1], "one turn, not two");
});

test("nobody plays: after two missed turns of each the table rests, and nothing passes to and fro; a touch brings it back with a whole time", () => {
  const t = two();
  t.pass(70_000);
  const v = t.rooms.get(A, t.id);
  assert.equal(v.resting, true);
  const rev = v.rev;
  t.pass(3 * 86_400_000);
  assert.deepEqual([t.rooms.get(A, t.id).rev, t.rooms.nextDue() === 0 || t.rooms.get(A, t.id).resting], [rev, true]);
  assert.deepEqual(t.words(), []);
  const who = on(t);
  t.op(who, "back");
  assert.deepEqual([t.rooms.get(A, t.id).resting, on(t), left(t)], [undefined, who, 15_000]);
});

test("only one is away: their turns pass at once, and the other one plays on", () => {
  const t = two();
  let turns = 0;
  for (let i = 0; i < 8; i++) {
    while (on(t) !== A) t.pass(500);
    const at = time.now;
    if (!t.guess(A, 10 + i)) break;
    turns++;
    if (t.room.game.settling()) t.pass(8_000);
    while (on(t) !== A) t.pass(500);
    if (i > 3) assert.ok(time.now - at < 12_000, `the turn of the one who is away took ${time.now - at} ms`);
  }
  assert.ok(turns >= 8);
  assert.ok(t.h.woken.filter((x) => x === B).length <= 4, `the phone of the one who is away was woken ${t.h.woken.filter((x) => x === B).length} times`);
  assert.equal(t.rooms.get(B, t.id).turnAt, undefined);
  assert.ok(t.words().every(([seat]) => seat === 0));
});

test("the last one left goes on alone; without a time limit nobody is hurried", () => {
  const t = two();
  t.op(B, "action", { action: { type: "stop" } });
  for (let i = 0; i < 3; i++) assert.ok(t.guess(A, 20 + i));
  assert.equal(on(t), A);
  const u = two("turns", 0);
  u.pass(3_600_000);
  assert.deepEqual([on(u), left(u), u.words()], [A, undefined, []]);
  assert.ok(u.guess(A, 1));
  assert.equal(on(u), B);
});

test("turns, two more rows and words of other lengths only where every app knows them; one older app, and the table is as it was", () => {
  const now = two().rooms, t = two(), old = two(["turns", "atOnce"]), one = two(["turns", "one"]);
  assert.ok(now);
  const v = t.rooms.get(A, t.id).game;
  assert.deepEqual([v.kind, v.tries, v.nth], ["words4", 9, 0]);
  assert.ok(new Set(v.letters).size > 1);
  const w = old.rooms.get(A, old.id).game;
  assert.deepEqual([w.kind, w.tries, w.nth, w.letters], ["words4", 7, undefined, [5, 5, 5, 5]]);
  assert.equal(one.rooms.get(A, one.id).game.kind, "words");
  old.pass(40_000);
  assert.ok(!/played/.test(JSON.stringify(old.rooms.get(B, old.id).seats)), "an app that would say the app had guessed is told nothing");
  const alone = new Table([A], "turns", 0, 30);
  alone.start();
  const x = alone.rooms.get(A, alone.id);
  assert.deepEqual([x.game.tries, x.game.nth, x.timeLeft, x.clock], [8, undefined, undefined, 0]);
  assert.ok(new Set(x.game.letters).size > 1, "alone the same words");
});

test("the host chooses mixed or five letters, at the beginning and in the lobby; it is kept for the next round, and mixed ones never have the same row of lengths twice", () => {
  const t = new Table([A, B], "turns", 0, 0);
  assert.equal(t.rooms.get(A, t.id).letters, 0);
  assert.ok(!t.may(B, "set", { letters: 5 }) && !t.may(A, "set", { letters: 4 }) && !t.may(A, "set", { letters: "5" }));
  const lengths = (): number[] => t.rooms.get(A, t.id).game.letters;
  const round = (): void => { t.start(); t.pass(10_000); t.op(B, "action", { action: { type: "stop" } }); t.op(A, "action", { action: { type: "stop" } }); };
  let last = "";
  for (let i = 0; i < 40; i++) {
    round();
    const now = lengths().join("");
    assert.ok(now !== last && new Set(now).size > 1, now);
    last = now;
    t.op(A, "rematch");
  }
  t.op(A, "set", { letters: 5 });
  for (let i = 0; i < 3; i++) { round(); assert.deepEqual(lengths(), [5, 5, 5, 5]); t.op(A, "rematch"); assert.equal(t.rooms.get(A, t.id).letters, 5); }
  const made = t.rooms.create(A, "words", 0, true, true, true, 5);
  assert.equal(made.letters, 5);
  assert.throws(() => t.rooms.create(A, "words", 0, true, true, true, 6));
});

test("no word comes twice for anybody, at whatever tables they meet; a game that was broken off uses up only what was shown", () => {
  const h = new Host();
  const rooms = new Rooms(h);
  const met = new Map<string, Set<string>>([A, B, "third-account"].map((x) => [x, new Set()]));
  for (let i = 0; i < 60; i++) {
    const people = [[A, B], [B, "third-account"], ["third-account"], [A, "third-account", B]][i % 4]!;
    const t = new Table(people, "turns", 0, 0, true, h, rooms);
    t.start();
    t.pass(10_000);
    const words = t.room.game.s.words as string[];
    for (const p of people) for (const w of words) assert.ok(!met.get(p)!.has(w), `${w} came again`);
    if (i % 5 === 0) { // only the first word is found, then one after the other leaves: whoever is left at the end is shown all four, the others only the first
      t.guess(t.room.seats[t.room.game.turn()].account, right(t));
      people.forEach((p, k) => { t.may(p, "leave"); for (const w of k > 0 && k === people.length - 1 ? words : words.slice(0, 1)) met.get(p)!.add(w); });
      continue;
    }
    for (const p of people) t.op(p, "action", { action: { type: "stop" } });
    for (const p of people) for (const w of words) met.get(p)!.add(w);
    for (const p of people) t.may(p, "leave");
  }
  for (const p of [A, B]) {
    const m = new Met(h.kept.get(`words:${p}`));
    const n = ([4, 5, 6] as const).reduce((k, x) => k + m.count(x), 0);
    assert.equal(n, met.get(p)!.size);
    assert.ok(h.kept.get(`words:${p}`)!.length < 1500, "a few hundred bytes");
  }
});

test("what people type is counted for the word and for nobody: once at a table, never a word that is not in the list", () => {
  const h = new Host();
  const rooms = new Rooms(h);
  const t = new Table([A, B], "turns", 0, 0, true, h, rooms);
  t.start();
  t.pass(10_000);
  const before = h.kept.get("words");
  assert.equal(before, undefined, "nothing is written before a game is over");
  for (let i = 0; i < 4; i++) t.guess(on(t), 30 + i);
  for (const p of [A, B]) t.op(p, "action", { action: { type: "stop" } });
  const kept = h.kept.get("words")!;
  assert.ok(kept.length < 40_000);
  const text = Buffer.from(kept).toString("latin1");
  assert.ok(!text.includes("account") && !text.includes(t.id) && !text.includes(plain[4]![30]!));
  assert.deepEqual(new Stock(kept).bytes(), kept);
  assert.deepEqual(Object.keys(rooms.wordSums(time.now)).sort(), ["open", "opened", "waiting"]);
  const saved = JSON.parse(h.saved.get(t.id)!);
  assert.deepEqual(saved.typed, [], "a word that is not waiting is not noted");
});

test("the snapshot of a running table goes on after a restart: whose turn, how much time, what was chosen", () => {
  const t = two();
  t.guess(A, 1);
  t.pass(6_000);
  t.restart();
  assert.deepEqual([on(t), left(t), t.room.nth, t.room.letters], [B, 9_000, 1, 0]);
  assert.equal(other(on(t)), A);
});
