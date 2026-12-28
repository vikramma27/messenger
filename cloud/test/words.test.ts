import { test } from "node:test";
import assert from "node:assert/strict";
import { PAR, TRIES, WordsGame, answers, isWord, marksOf, newWords, restoreWords } from "../src/games/words.ts";
import { ErrBadAction, ErrIllegal, ErrNotYourTurn, ErrOver, ErrUnknownWord } from "../src/games/types.ts";
import type { GameEvent } from "../src/games/types.ts";
import { Splitmix, apply, evTypes, hasEvent, reject, simulate, snap } from "./gamehelp.ts";

function table(seats: number, word: string, twist = true): WordsGame {
  const g = newWords(seats, new Splitmix(1), twist) as WordsGame;
  g.s.word = word;
  return g;
}
const guess = (g: WordsGame, seat: number, word: string): GameEvent[] => apply(g, seat, JSON.stringify({ type: "guess", word }));
const WRONG = ["about", "above", "actor", "adapt", "admit", "adobe", "adopt", "adult"];

test("the word lists are clean", () => {
  assert.ok(answers.length > 1000, String(answers.length));
  assert.equal(new Set(answers).size, answers.length, "an answer twice");
  for (const w of answers) assert.ok(/^[a-z]{5}$/.test(w) && isWord(w), w);
  for (const w of ["crane", "house", "spicy", "zebra", "aahed"]) assert.ok(isWord(w), w);
  for (const w of ["abcde", "zzzzz", "", "cranesx", "cr ane"]) assert.ok(!isWord(w), w);
});

test("green first, then yellow only while a copy is left", () => {
  for (const [g, w, m] of [
    ["crane", "crane", "ggggg"], ["slate", "crane", "--g-g"], ["enact", "crane", "yygy-"],
    ["geese", "elbow", "-y---"], ["eerie", "geese", "yg--g"], ["allay", "loyal", "-yygy"], ["llama", "alley", "ygy--"],
    ["speed", "erase", "y-yy-"], ["added", "dread", "yy-yg"], ["melee", "elder", "-yyg-"], ["sissy", "basis", "yyg--"], ["civic", "cynic", "g--gg"],
  ] as const) assert.equal(marksOf(g, w), m, `${g} for ${w}`);
  // the same by another way: count per letter how many are coloured
  const r = new Splitmix(3);
  for (let n = 0; n < 20000; n++) {
    const a = answers[r.intn(answers.length)]!;
    const b = answers[r.intn(answers.length)]!;
    const m = marksOf(a, b);
    for (let i = 0; i < 5; i++) assert.equal(m[i] === "g", a[i] === b[i]);
    for (const c of new Set(a)) {
      const at = [...a].flatMap((x, i) => (x === c ? [i] : []));
      const coloured = at.filter((i) => m[i] !== "-");
      assert.equal(coloured.length, Math.min(at.length, [...b].filter((x) => x === c).length), `${a} for ${b}: ${m}`);
      const spare = at.filter((i) => m[i] !== "g"); // yellow goes to the first ones, grey to the rest
      assert.ok(!/-y/.test(spare.map((i) => m[i]).join("")), `${a} for ${b}: ${m}`);
    }
  }
});

test("found within six is a win, on seven or eight it is not, and after eight it is over", () => {
  for (let used = 1; used <= TRIES + 1; used++) {
    const g = table(1, "crane");
    let ev: GameEvent[] = [];
    for (const w of [...WRONG.slice(0, used - 1), ...(used <= TRIES ? ["crane"] : [])]) ev = guess(g, 0, w);
    const r = g.result();
    assert.ok(r, `${used}`);
    assert.equal(r.winner, used <= PAR ? 0 : -1, `${used} guesses`);
    assert.deepEqual(r.winners, used <= PAR ? [0] : []);
    assert.ok(hasEvent(ev, used <= TRIES ? "found" : "missed") && hasEvent(ev, "gameOver"), evTypes(ev));
    assert.equal(g.view(0).answer, "crane");
    reject(g, 0, '{"type":"guess","word":"about"}', ErrOver);
  }
});

test("a refused word costs nothing", () => {
  const g = table(2, "crane");
  reject(g, 0, '{"type":"guess","word":"zzzzz"}', ErrUnknownWord);
  reject(g, 0, '{"type":"guess","word":"cran"}', ErrBadAction);
  reject(g, 0, '{"type":"guess","word":"cr ne"}', ErrBadAction);
  reject(g, 0, '{"type":"guess"}', ErrBadAction);
  reject(g, 0, '{"type":"guess","word":5}', ErrBadAction);
  reject(g, 0, '{"type":"roll"}', ErrBadAction);
  reject(g, 2, '{"type":"guess","word":"about"}', ErrNotYourTurn);
  reject(g, -1, '{"type":"guess","word":"about"}', ErrNotYourTurn);
  guess(g, 0, "ABOUT");
  reject(g, 0, '{"type":"guess","word":"about"}', ErrIllegal);
});

test("everybody plays at once, and nobody sees the others' letters before the end of their own", () => {
  const g = table(3, "crane");
  assert.deepEqual(g.waiting(), [0, 1, 2]);
  guess(g, 2, "stone");
  guess(g, 0, "about");
  const ev = guess(g, 2, "crane");
  assert.ok(evTypes(ev) === "guess,found" && !JSON.stringify(ev).includes("crane"), JSON.stringify(ev));
  assert.deepEqual(g.waiting(), [0, 1]);
  for (const seat of [0, 1, -1]) {
    const v = JSON.stringify(g.view(seat));
    assert.ok(!v.includes("crane") && !v.includes("stone") && v.includes("ggggg"), `seat ${seat}: ${v}`);
  }
  assert.ok(JSON.stringify(g.view(0)).includes("about") && !JSON.stringify(g.view(1)).includes("about"));
  assert.ok(g.view(2).answer === "crane" && JSON.stringify(g.view(2)).includes("about"));
  assert.ok(g.view(0).turn === 0 && g.view(1).turn === 1 && g.view(2).turn !== 2, "the turn is everybody's who can still guess");
  reject(g, 2, '{"type":"stop"}', ErrNotYourTurn);
  // the one who leaves does not take the word along
  g.forfeit(1);
  assert.ok(!JSON.stringify(g.view(1)).includes("crane"));
  assert.equal(g.result(), null);
  for (const w of WRONG.slice(1, 5)) guess(g, 0, w);
  guess(g, 0, "crane");
  assert.deepEqual(g.result(), { winner: 2, ranks: [2, 0, 1], places: [2, 3, 1], winners: [2] });
});

test("the same number of guesses shares the place, giving up shows the word", () => {
  const g = table(4, "crane");
  for (const seat of [3, 1]) { guess(g, seat, "about"); guess(g, seat, "crane"); }
  assert.equal(evTypes(apply(g, 0, '{"type":"stop"}')), "stopped");
  assert.equal(g.view(0).answer, "crane");
  for (const w of WRONG) guess(g, 2, w);
  assert.deepEqual(g.result(), { winner: 1, ranks: [1, 3, 0, 2], places: [3, 1, 3, 1], winners: [1, 3] });
});

test("who has found the word and then leaves keeps the place", () => {
  const g = table(3, "crane");
  guess(g, 0, "crane");
  for (const w of WRONG) guess(g, 1, w); // out of rows
  assert.deepEqual([g.forfeit(0), g.forfeit(1)], [[], []]);
  g.forfeit(2);
  assert.deepEqual(g.result(), { winner: 0, ranks: [0, 1, 2], places: [1, 2, 3], winners: [0] });
});

test("the lamp shows one unknown letter for one row, once, and not on the last row", () => {
  const g = table(2, "crane");
  guess(g, 0, "crate"); // only the fourth place is dark
  assert.equal(g.view(0).lamp, true);
  const ev = apply(g, 0, '{"type":"lamp"}');
  assert.ok(evTypes(ev) === "lamp" && !JSON.stringify(ev).includes('"n"'), "the event goes to everybody and names no letter");
  assert.deepEqual(g.s.rows[0]![1], { pos: 3, letter: "n" });
  assert.deepEqual((g.view(1).players as { rows: unknown[] }[])[0]!.rows, [{ marks: "ggg-g" }, { pos: 3 }]);
  reject(g, 0, '{"type":"lamp"}', ErrIllegal);
  for (const w of WRONG.slice(0, 7)) guess(g, 1, w);
  assert.equal(g.view(1).lamp, false);
  reject(g, 1, '{"type":"lamp"}', ErrIllegal);
  const p = table(1, "crane", false);
  reject(p, 0, '{"type":"lamp"}', ErrIllegal);
  assert.ok(!("fit" in p.view(0)) && p.view(0).lamp === false, "the plain rules have no helpers");
});

test("the count of words that still fit is true", () => {
  const r = new Splitmix(8);
  for (let n = 0; n < 40; n++) {
    const word = answers[r.intn(answers.length)]!;
    const g = table(1, word);
    for (let i = 0; i < 5 && g.result() === null; i++) {
      if (i === 2 && g.view(0).lamp) apply(g, 0, '{"type":"lamp"}');
      else apply(g, 0, g.auto(0)!);
      if (g.result()) break;
      const rows = g.s.rows[0]!;
      const left = answers.filter((w) => rows.every((x) => (x.word ? marksOf(x.word, w) === marksOf(x.word, word) : w[x.pos!] === x.letter)));
      assert.ok(left.includes(word) && g.view(0).fit === left.length, `${word}: ${g.view(0).fit} and ${left.length}`);
    }
  }
});

test("computer players are fair company: they find most words, in about as many guesses as people", () => {
  const used: number[] = [];
  let missed = 0;
  for (let n = 0; n < 500; n++) {
    const g = newWords(1, new Splitmix(n)) as WordsGame;
    while (g.result() === null) apply(g, 0, g.auto(0)!);
    if (g.s.found[0]) used.push(g.s.rows[0]!.length);
    else missed++;
    restoreWords(snap(g), null);
  }
  const mean = used.reduce((a, b) => a + b, 0) / used.length;
  console.log(`words: computer needs ${mean.toFixed(2)} guesses, misses ${missed} of 500`);
  assert.ok(mean > 3.8 && mean < 5.6 && missed < 40, `${mean} ${missed}`);
});

test("whole tables with hostile input", () => {
  for (const seats of [1, 2, 6]) simulate("words", seats, 25, 60, (g) => assert.ok((g as WordsGame).s.rows.every((r) => r.length <= TRIES)), null);
});
