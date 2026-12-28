// Hushword as it is played today: one guesses at a time, on two more rows, and the words have four, five or six letters. (Without it, as
// older apps know the game: words4.test.ts. That nobody but a computer player ever writes a word for somebody: ghost.test.ts.)
import { test } from "node:test";
import assert from "node:assert/strict";
import { CLOTHS, DRAFTS, WIDE, Words4Game, draftOf, newWords4, restoreWords4, rowsFor } from "../src/games/words4.ts";
import { answersOf } from "../src/games/wordstock.ts";
import { STOCK } from "../src/games/wordlist.ts";
import { ErrBadAction, ErrIllegal, ErrNotYourTurn, ErrTried, ErrUnknownWord } from "../src/games/types.ts";
import type { GameEvent } from "../src/games/types.ts";
import { Splitmix, apply, evTypes, hostile, reject, snap, tryApply } from "./gamehelp.ts";

const WORDS = ["lamp", "crane", "bunch", "market"];
/** Words that can be guessed and are never hidden, by their length. */
const plain = (n: 4 | 5 | 6): string[] => STOCK[n].more.match(new RegExp(`.{${n}}`, "g"))!;
function table(seats = 2, words = WORDS, twist = true): Words4Game {
  const g = newWords4(seats, new Splitmix(seats), twist, true) as Words4Game;
  g.s.words = words.slice();
  return g;
}
const view = (g: Words4Game, seat: number): any => g.view(seat);
const guess = (g: Words4Game, seat: number, word: string): GameEvent[] => apply(g, seat, JSON.stringify({ type: "guess", cloth: g.s.at, word }));
const miss = (g: Words4Game, i: number): string => plain(g.s.words[g.s.at]!.length as 4 | 5 | 6)[i * 7]!;

test("one at a time: a word that counts hands the turn on at once, one that does not count changes nothing", () => {
  const g = table();
  assert.equal(g.waiting, undefined);
  assert.deepEqual([g.turn(), g.nth(), view(g, 0).turn, view(g, 1).turn, view(g, 1).first], [0, 0, 0, 0, 0]);
  assert.deepEqual([view(g, 0).legal.length > 0, view(g, 1).legal], [true, [{ type: "stop" }]]);
  reject(g, 1, '{"type":"guess","cloth":0,"word":"lamp"}', ErrNotYourTurn);
  reject(g, 1, '{"type":"lamp","cloth":0}', ErrNotYourTurn);
  reject(g, 0, '{"type":"guess","cloth":0,"word":"qqqq"}', ErrUnknownWord);
  reject(g, 0, '{"type":"guess","cloth":0,"word":"crane"}', ErrBadAction); // five letters where the word has four
  assert.deepEqual([g.turn(), g.nth()], [0, 0], "the same turn, so the same time");
  assert.equal(evTypes(guess(g, 0, "limp")), "guess");
  assert.deepEqual([g.turn(), g.nth()], [1, 1]);
  reject(g, 0, '{"type":"guess","cloth":0,"word":"damp"}', ErrNotYourTurn);
  reject(g, 1, '{"type":"guess","cloth":0,"word":"limp"}', ErrTried);
  assert.deepEqual([g.turn(), g.nth()], [1, 1]);
});

test("the lamp is lit only in one's own turn, and does not end it", () => {
  const g = table();
  assert.deepEqual([view(g, 0).cloths[0].lamp, view(g, 1).cloths[0].lamp], [true, false]);
  assert.equal(evTypes(apply(g, 0, '{"type":"lamp","cloth":0}')), "lamp");
  assert.deepEqual([g.turn(), g.nth()], [0, 0]);
});

test("time up: nothing is written and no row is used, the turn passes", () => {
  const g = table();
  assert.deepEqual(g.late(0), [{ type: "passed", seat: 0, data: { to: 1 } }]);
  assert.deepEqual([g.turn(), g.nth(), g.s.rows[0]!.length], [1, 1, 0]);
  assert.throws(() => g.late(0), "a second time for the same turn: it is not theirs any more");
  assert.equal(g.auto(1, true), null);
});

test("somebody else begins each word; the word after a found one is not begun by whoever found it because they found it", () => {
  const g = table(3);
  const first: number[] = [];
  for (let k = 0; k < CLOTHS; k++) {
    first.push(g.turn());
    for (let i = 0; i < k; i++) guess(g, g.turn(), miss(g, i + 1));
    guess(g, g.turn(), g.s.words[k]!);
    if (k < 3) { assert.ok(g.settling()); assert.deepEqual(g.settle().map((e) => e.type), ["next"]); }
  }
  assert.deepEqual(first, [0, 1, 2, 0]);
  assert.ok(g.result());
});

test("whoever stops or leaves is passed over, and the last one left goes on alone", () => {
  const g = table(3);
  apply(g, 1, '{"type":"stop"}'); // not their turn: it goes on where it was
  assert.deepEqual([g.turn(), g.nth()], [0, 0]);
  guess(g, 0, miss(g, 1));
  assert.equal(g.turn(), 2);
  apply(g, 2, '{"type":"stop"}');
  assert.equal(g.turn(), 0);
  guess(g, 0, miss(g, 2));
  assert.deepEqual([g.turn(), g.nth()], [0, 3], "their own turn again, with a new time");
  const h = table(3);
  assert.equal(evTypes(h.forfeit(0)), "forfeit");
  assert.equal(h.turn(), 1);
});

test("two more rows: nine for two, ten for three and four, eleven for five and six; alone it stays as it was", () => {
  assert.deepEqual([1, 2, 3, 4, 5, 6].map((n) => rowsFor(n, n > 1)), [8, 9, 10, 10, 11, 11]);
  for (const n of [1, 2, 3, 4, 5, 6]) {
    const g = table(n);
    const tries = view(g, 0).tries;
    assert.equal(tries, rowsFor(n, n > 1));
    for (let i = 0; i < tries; i++) { assert.equal(g.settling(), false, `row ${i} of ${tries}`); guess(g, g.turn(), miss(g, i)); }
    assert.ok(g.settling(), "the rows are full");
    assert.equal(view(g, 0).cloths[0].state, "closed");
  }
});

test("a game that runs goes on with the rows it began with, one after the other or all at once", () => {
  // a snapshot as the service of 28 December wrote it: no turns, no number of rows
  const old = '{"seats":2,"twist":true,"words":["yield","ultra","smart","rugby"],"rows":[[{"by":0,"word":"stone"},{"by":1,"word":"field"}],[],[],[]],"fit":[3,1920,1920,1920],"at":0,"stopped":[false,false],"out":[false,false],"plans":[null,null],"over":false}';
  const g = restoreWords4(old, new Splitmix(1)) as Words4Game;
  assert.deepEqual([view(g, 0).tries, g.waiting!(), g.nth(), g.drafts()], [7, [0, 1], -1, DRAFTS]);
  assert.equal(view(g, 0).nth, undefined);
  assert.equal(snap(g), old, "nothing is added to it");
  assert.equal(evTypes(guess(g, 1, "yield")), "guess,word");
  const h = restoreWords4(snap(table()), new Splitmix(1)) as Words4Game;
  assert.deepEqual([view(h, 0).tries, h.waiting, h.nth()], [9, undefined, 0]);
});

test("words of four, five and six letters: a letter, a place and a word are worth the same in each; the views tell the lengths and nothing else", () => {
  const g = table();
  assert.deepEqual(view(g, 1).letters, [4, 5, 5, 6]);
  assert.deepEqual(view(g, 1).cloths.map((c: any) => c.places.length), [4, 5, 5, 6]);
  assert.ok(!/lamp"[^:]|crane|bunch|market/.test(JSON.stringify({ ...view(g, 1), cloths: view(g, 1).cloths.map((c: any) => ({ ...c, lamp: 0 })) })));
  const points: number[] = [];
  for (let k = 0; k < CLOTHS; k++) { points.push((guess(g, g.turn(), g.s.words[k]!)[0]!.data as any).points); if (g.settling()) g.settle(); }
  assert.deepEqual(points, [4 * 2 + 5, 5 * 2 + 5, 5 * 2 + 5, 6 * 2 + 5]);
});

test("letters on their way: six places where a word may have six, five as before where all have five", () => {
  const g = table();
  assert.equal(g.drafts(), WIDE);
  assert.ok(WIDE < 2 ** 31 && Number.isSafeInteger(WIDE));
  assert.equal(draftOf(3, "zzzzzz", 6), WIDE);
  assert.equal(draftOf(0, "a", 6), 27 ** 5);
  assert.equal(table(2, ["crane", "paper", "bunch", "tooth"]).drafts(), DRAFTS);
  const bot = table();
  const n = bot.prepare(0)!;
  assert.ok(n > 0 && n <= WIDE);
  const word = JSON.parse(bot.auto(0)!).word as string;
  assert.deepEqual([word.length, draftOf(0, word, 6)], [4, n]);
  assert.equal(bot.prepare(1), null, "not in somebody else's turn");
});

test("whole games of people and computers: each word belongs to whoever had the turn, they always end, a snapshot goes on exactly there", () => {
  const hr = new Splitmix(77);
  for (let m = 0; m < 60; m++) {
    const n = 1 + (m % 6);
    let g = newWords4(n, new Splitmix(m), m % 3 > 0, true) as Words4Game;
    assert.ok(new Set(g.s.words.map((w) => w.length)).size > 1);
    let nth = g.nth();
    for (let steps = 0; g.result() === null; steps++) {
      assert.ok(steps < 400);
      if (g.settling()) { g.settle(); continue; }
      const seat = g.turn();
      if (g.nth() >= 0) { assert.ok(g.nth() >= nth); nth = g.nth(); }
      if (n > 1 && hr.intn(9) === 0) { g.late(seat); continue; }
      if (n > 1 && hr.intn(60) === 0) { tryApply(g, hr.intn(n), '{"type":"stop"}'); continue; }
      tryApply(g, hr.intn(n), hostile(hr));
      if (g.turn() !== seat || g.result() !== null || g.settling()) continue;
      const rows = g.s.rows[g.s.at]!.length;
      const at = g.s.at;
      apply(g, seat, g.auto(seat)!);
      assert.deepEqual([g.s.rows[at]!.length, g.s.rows[at]!.at(-1)!.by], [rows + 1, seat]);
      if (hr.intn(4) === 0) { const s = snap(g); g = restoreWords4(s, new Splitmix(m + steps)) as Words4Game; assert.equal(snap(g), s); }
    }
  }
  assert.throws(() => restoreWords4(JSON.stringify({ ...table().s, turns: { seat: 5, first: 0, nth: 0 } }), null));
  assert.throws(() => restoreWords4(JSON.stringify({ ...table().s, tries: 99 }), null));
});

test("everything that can be hidden can be guessed, and is spelt with its own number of letters", () => {
  for (const n of [4, 5, 6]) for (const w of answersOf(n)) assert.ok(new RegExp(`^[a-z]{${n}}$`).test(w), w);
  assert.throws(() => apply(table(), 0, '{"type":"guess","cloth":1,"word":"crane"}'), ErrIllegal);
});
