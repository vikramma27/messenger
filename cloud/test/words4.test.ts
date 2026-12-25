// Hushword for two: four words at once on common rows. The count, the secret, what is refused, how it ends, and the computer player.
import { test } from "node:test";
import assert from "node:assert/strict";
import { BY_LAMP, CLOTHS, DRAFTS, SHARED, Words4Game, draftOf, newWords4, restoreWords4, tally, weave } from "../src/games/words4.ts";
import type { Row4 } from "../src/games/words4.ts";
import { answers, isWord, marksOf } from "../src/games/words.ts";
import { FOUR, Kinds, newGame, restoreGame } from "../src/games/index.ts";
import { ErrBadAction, ErrClosed, ErrIllegal, ErrNotYourTurn, ErrOver, ErrTried, ErrUnknownWord } from "../src/games/types.ts";
import type { GameEvent } from "../src/games/types.ts";
import { Splitmix, apply, evTypes, hasEvent, hostile, reject, snap, tryApply } from "./gamehelp.ts";

const WORDS = ["crane", "paper", "bunch", "tooth"];
function table(words = WORDS, twist = true, seed = 1): Words4Game {
  const g = newWords4(2, new Splitmix(seed), twist) as Words4Game;
  g.s.words = words.slice();
  return g;
}
const guess = (g: Words4Game, seat: number, cloth: number, word: string): GameEvent[] => apply(g, seat, JSON.stringify({ type: "guess", cloth, word }));
const view = (g: Words4Game, seat: number): any => g.view(seat);
const by = (b: number, ...words: string[]): Row4[] => words.map((word) => ({ by: b, word }));
const WRONG = ["fizzy", "vivid", "mummy", "jiffy", "kudzu", "dizzy", "giddy"]; // none of them has a letter of crane

test("a letter, a place and a word count once, for whoever is first", () => {
  const rows = [...by(0, "react"), ...by(1, "carol"), ...by(0, "crate"), ...by(1, "crane")];
  const w = weave("crane", rows);
  // react: r, e and c are in the word, a stands in its place. carol: c in its place, a and r are known. crate: r and e placed. crane: n placed, and the word.
  assert.deepEqual(w.marks, ["yygy-", "gyy--", "ggg-g", "ggggg"]);
  assert.deepEqual(w.finds, ["nnpn-", "p----", "-p--p", "---p-"]);
  assert.deepEqual(w.points, [5, 2, 4, 7]);
  assert.deepEqual(w.placed, [1, 0, 0, 1, 0]);
  assert.deepEqual([w.by, w.closed, w.open, w.near.map((n) => n.letter + n.by)], [1, true, [], ["r0", "e0", "c0"]]);
});

test("letters that the word has twice count twice, and never more", () => {
  const p = (word: string, ...rows: Row4[]) => { const w = weave(word, rows); return [w.finds.join(" "), w.points.join(" "), w.open.map((n) => n.letter + n.by).join(" ")]; };
  // paper has two p: apple shows one in its place and one elsewhere, both new
  assert.deepEqual(p("paper", ...by(0, "apple")), ["nnp-n", "5", "a0 p0 e0"]);
  // one p shown first, then two: the second copy is new; the green one is a place as well
  assert.deepEqual(p("paper", ...by(0, "opera"), ...by(1, "apple")), ["-nnnn -np--", "4 3", "e0 r0 a0 p1"]);
  // a p known by its place comes again in yellow: it is the same one
  assert.deepEqual(p("paper", ...by(0, "point"), ...by(1, "spill")), ["p---- -----", "2 0", ""]);
  // both places of p known one after the other, then two yellow ones: nothing new
  assert.deepEqual(p("paper", ...by(0, "point"), ...by(1, "super"), ...by(0, "apple")), ["p---- --ppp n----", "2 6 1", "a0"]);
  // a word with a letter once, guessed with it twice: one point
  assert.deepEqual(p("crane", ...by(0, "geese")), ["----p", "2", ""]);
  assert.deepEqual(p("elbow", ...by(0, "geese")), ["-n---", "1", "e0"]);
  // three times the same letter
  assert.deepEqual(p("mummy", ...by(0, "comma"), ...by(1, "mamma")), ["--pp- p----", "4 2", ""]);
  // tooth has two o: one stands, one is only shown; then it is placed too, and only the t is left open
  assert.deepEqual(p("tooth", ...by(0, "motor")), ["-pnn-", "4", "t0 o0"]);
  assert.deepEqual(p("tooth", ...by(0, "motor"), ...by(1, "zooms")), ["-pnn- --p--", "4 2", "t0"]);
});

test("the count holds for any rows: every place once, no more copies than the word has, the sum is the sum of the rows", () => {
  const r = new Splitmix(5);
  for (let n = 0; n < 1200; n++) {
    const word = answers[r.intn(answers.length)]!;
    const rows: Row4[] = [];
    const len = r.intn(SHARED + 1);
    while (rows.length < len) {
      const q = r.intn(12);
      if (q === 0 && rows.length < SHARED - 1) rows.push({ by: r.intn(2), pos: r.intn(5) });
      else {
        const x = q < 5 ? answers.filter((a) => rows.every((y) => y.word === undefined || marksOf(y.word, a) === marksOf(y.word, word)))[0]! : answers[r.intn(answers.length)]!;
        if (rows.some((y) => y.word === x)) continue;
        rows.push({ by: r.intn(2), word: x });
        if (x === word) break;
      }
    }
    const w = weave(word, rows);
    const why = `${word}: ${JSON.stringify(rows)} ${JSON.stringify(w)}`;
    const total = w.points.reduce((a, b) => a + b, 0);
    assert.equal(total, w.near.length + 2 * w.placed.filter((x) => x >= 0).length + (w.by >= 0 ? 5 : 0), why);
    for (const c of new Set(word)) {
      const has = [...word].filter((x) => x === c).length;
      const placed = w.placed.filter((x, i) => x !== -1 && word[i] === c).length;
      const seen = Math.max(0, ...rows.map((x, i) => [...(x.word ?? "")].filter((y, j) => y === c && w.marks[i]![j] !== "-").length));
      assert.ok(w.near.filter((x) => x.letter === c).length <= has, why);
      assert.equal(w.open.filter((x) => x.letter === c).length, Math.max(seen, placed) - placed, why); // exactly the copies shown and not placed
    }
    w.placed.forEach((x, i) => assert.equal(x !== -1, rows.some((y, j) => (y.pos === i) || w.marks[j]![i] === "g"), why));
    assert.equal(w.placed.every((x) => x !== -1) || w.by === -1, true, why);
  }
});

test("both play at once on all four words, and see the same rows and who made them", () => {
  const g = table();
  assert.deepEqual(g.waiting(), [0, 1]);
  assert.deepEqual([view(g, 0).turn, view(g, 1).turn, view(g, -1).turn], [0, 1, 0]);
  const ev = guess(g, 1, 0, "REACT");
  assert.deepEqual(ev, [{ type: "guess", seat: 1, data: { cloth: 0, row: 0, marks: "yygy-", finds: "nnpn-", points: 5 } }]);
  guess(g, 1, 0, "carol"); // the same person again, nobody waits
  guess(g, 0, 3, "motor");
  const same = (seat: number): string => JSON.stringify(view(g, seat).cloths.map(({ fit: _, lamp: __, ...c }: any) => c));
  assert.equal(same(0), same(1));
  assert.equal(same(0), same(-1));
  const c = view(g, 0).cloths[0];
  assert.deepEqual([c.state, c.by, c.rows[1]], ["open", -1, { by: 1, word: "carol", marks: "gyy--", finds: "p----", points: 2 }]);
  assert.deepEqual(c.places.map((p: any) => p.letter || "."), ["c", ".", "a", ".", "."]);
  assert.deepEqual(c.near, [{ letter: "r", by: 1 }, { letter: "e", by: 1 }]);
  assert.deepEqual(view(g, 0).players[1], { seat: 1, out: false, done: false, words: 0, placed: 2, letters: 3, points: 7 });
  assert.equal(g.result(), null);
});

test("no hidden word is told before it is found, closed, or the game is over", () => {
  const r = new Splitmix(77);
  for (let n = 0; n < 60; n++) {
    const g = newWords4(2, r) as Words4Game;
    for (let i = 0; i < 40 && g.result() === null; i++) {
      const seat = r.intn(2);
      const ev = r.intn(9) === 0 && view(g, seat).cloths.some((c: any) => c.lamp) ? apply(g, seat, JSON.stringify(view(g, seat).legal.find((l: any) => l.type === "lamp"))) : apply(g, seat, g.auto(seat, r.intn(3) === 0)!);
      g.prepare(seat); // a word that a computer player is typing is no news to the view
      assert.ok(!/"(word|letter|answer)":"/.test(JSON.stringify(ev)), "events name no letters");
      for (const s of [-1, 0, 1]) {
        const v = view(g, s);
        v.cloths.forEach((c: any, k: number) => {
          const word = g.s.words[k]!;
          const shut = c.rows.length === SHARED || c.rows.some((x: any) => x.word === word);
          assert.equal("answer" in c, shut || v.phase === "over");
          if ("answer" in c) return assert.equal(c.answer, word);
          assert.ok(!JSON.stringify(c).includes(`:"${word}"`), `${word} is told: ${JSON.stringify(v)}`);
          c.places.forEach((p: any, i: number) => {
            const known = c.rows.some((x: any) => x.marks?.[i] === "g" || x.pos === i);
            assert.equal(p.letter, known ? word[i] : "", "a letter only where a row has shown it");
          });
        });
        assert.ok(!("plans" in v) && !("words" in v));
      }
    }
  }
});

test("what is refused, and that it changes nothing", () => {
  const g = table();
  const no = (seat: number, a: unknown, e: any) => reject(g, seat, typeof a === "string" ? a : JSON.stringify(a), e);
  guess(g, 0, 0, "about");
  no(1, { type: "guess", cloth: 0, word: "about" }, ErrTried); // the other's guess
  no(0, { type: "guess", cloth: 0, word: "ABOUT" }, ErrTried);
  no(0, { type: "guess", cloth: 1, word: "zzzzz" }, ErrUnknownWord);
  for (const a of [{ type: "guess", word: "crane" }, { type: "guess", cloth: 4, word: "crane" }, { type: "guess", cloth: -1, word: "crane" }, { type: "guess", cloth: 1.5, word: "crane" },
    { type: "guess", cloth: "0", word: "crane" }, { type: "guess", cloth: 0 }, { type: "guess", cloth: 0, word: "cran" }, { type: "guess", cloth: 0, word: "cr ne" }, { type: "guess", cloth: 0, word: 7 },
    { type: "roll" }, {}, { type: "lamp" }, "nothing", "[]"]) no(0, a, ErrBadAction);
  no(2, { type: "guess", cloth: 0, word: "crane" }, ErrNotYourTurn);
  no(-1, { type: "stop" }, ErrNotYourTurn);
  guess(g, 1, 0, "crane");
  no(0, { type: "guess", cloth: 0, word: "house" }, ErrClosed);
  no(0, { type: "lamp", cloth: 0 }, ErrClosed);
  apply(g, 0, '{"type":"stop"}');
  no(0, { type: "guess", cloth: 1, word: "house" }, ErrNotYourTurn);
  apply(g, 1, '{"type":"stop"}');
  no(1, { type: "stop" }, ErrOver);
});

test("seven common rows: the word can still be found on the last one, and is closed and shown when they are full", () => {
  const g = table();
  WRONG.slice(0, 6).forEach((w, i) => guess(g, i % 2, 0, w));
  assert.equal(view(g, 0).cloths[0].lamp, false, "the lamp never takes the last row");
  reject(g, 0, '{"type":"lamp","cloth":0}', ErrIllegal);
  const other = JSON.parse(snap(g));
  assert.deepEqual(guess(g, 0, 0, "crane").map((e) => e.type), ["guess", "word"]);
  assert.equal(view(g, 1).cloths[0].state, "found");
  const h = restoreWords4(JSON.stringify(other), new Splitmix(2)) as Words4Game;
  const ev = guess(h, 1, 0, WRONG[6]!);
  assert.deepEqual(ev.map((e) => e.type), ["guess", "closed"]);
  const c = view(h, 0).cloths[0];
  assert.deepEqual([c.state, c.answer, c.by, c.places], ["closed", "crane", -1, [..."crane"].map((letter) => ({ letter, by: -1 }))]);
  assert.deepEqual(view(h, 0).legal.filter((l: any) => l.type === "guess").map((l: any) => l.cloth), [1, 2, 3]);
});

test("the lamp shows one letter to both, for nobody's points, once for each person", () => {
  const g = table();
  guess(g, 0, 0, "crate"); // only the fourth place is dark
  assert.ok(view(g, 0).cloths[0].lamp && view(g, 1).cloths[0].lamp);
  assert.deepEqual(apply(g, 1, '{"type":"lamp","cloth":0}'), [{ type: "lamp", seat: 1, data: { cloth: 0, row: 1, pos: 3 } }]);
  const c = view(g, 0).cloths[0];
  assert.deepEqual([c.rows[1], c.places[3]], [{ by: 1, pos: 3, letter: "n" }, { letter: "n", by: BY_LAMP }]);
  assert.equal(tally(g.s)[1]!.points, 0);
  reject(g, 1, '{"type":"lamp","cloth":2}', ErrIllegal);
  assert.ok(view(g, 0).cloths[2].lamp, "the other one still has theirs");
  guess(g, 1, 0, "crane");
  assert.deepEqual(tally(g.s).map((t) => t.points), [8, 5], "the whole word counts, its letters were there already");
  const p = table(WORDS, false);
  assert.ok(!("fit" in view(p, 0).cloths[0]) && !("lamp" in view(p, 0).cloths[0]));
  reject(p, 0, '{"type":"lamp","cloth":0}', ErrIllegal);
});

test("it ends when all four are found or closed: more points win, then more words, then both", () => {
  const g = table();
  guess(g, 0, 0, "crane"); // 15
  guess(g, 1, 1, "paper"); // 15
  guess(g, 0, 2, "bunch");
  const ev = guess(g, 1, 3, "tooth");
  assert.equal(evTypes(ev), "guess,word,gameOver");
  assert.deepEqual(g.result(), { winner: 0, ranks: [0, 1], scores: [30, 30], places: [1, 1], winners: [0, 1] });
  assert.deepEqual([view(g, 0).phase, view(g, 0).turn, view(g, 0).legal], ["over", -1, []]);

  const h = table();
  guess(h, 0, 0, "crane");
  guess(h, 1, 1, "paper");
  guess(h, 1, 2, "bunch");
  guess(h, 1, 3, "tooth");
  assert.deepEqual([h.result()!.winner, h.result()!.scores, h.result()!.places], [1, [15, 45], [2, 1]]);

  // the same points with more words: 15 for one word against 1 + 14 in letters and places is decided by the word
  const s = table(["crane", "paper", "bunch", "tooth"]);
  const even = JSON.parse(snap(s));
  even.rows = [by(0, "crane"), by(1, "caper", "about"), [], []];
  const e = restoreWords4(JSON.stringify(even), new Splitmix(1)) as Words4Game;
  const [a, b] = tally(e.s);
  assert.ok(a!.points === 15 && b!.points < 15 && b!.words === 0);
});

test("both stop: it ends there; one stops: the other goes on, and what was found stays", () => {
  const g = table();
  guess(g, 0, 0, "crane");
  assert.equal(evTypes(apply(g, 0, '{"type":"stop"}')), "stopped");
  assert.deepEqual([g.waiting(), view(g, 0).legal, view(g, 0).players[0].done, "answer" in view(g, 0).cloths[1]], [[1], [], true, false], "who has stopped is not told the words either: the other still looks for them");
  guess(g, 1, 1, "paper");
  assert.equal(evTypes(apply(g, 1, '{"type":"stop"}')), "stopped,gameOver");
  assert.deepEqual(g.result()!.winners, [0, 1]);
  assert.deepEqual(view(g, 0).cloths.map((c: any) => [c.state, c.answer]), [["found", "crane"], ["found", "paper"], ["left", "bunch"], ["left", "tooth"]]);
  const n = table();
  apply(n, 1, '{"type":"stop"}');
  apply(n, 0, '{"type":"stop"}');
  assert.deepEqual([n.result()!.winner, n.result()!.winners], [-1, []], "nobody has found anything: nobody has won");
});

test("whoever leaves while playing has lost; whoever leaves after stopping has nothing left to give up", () => {
  const g = table();
  guess(g, 0, 0, "crane");
  assert.equal(evTypes(g.forfeit(0)), "forfeit,gameOver");
  assert.deepEqual([g.result()!.winner, g.result()!.winners, g.result()!.places], [1, [1], [2, 1]]);
  assert.deepEqual([g.forfeit(1), g.forfeit(0), g.forfeit(9)], [[], [], []]);
  const h = table();
  guess(h, 0, 0, "crane");
  apply(h, 0, '{"type":"stop"}');
  assert.deepEqual([h.forfeit(0), h.result()], [[], null]);
  apply(h, 1, '{"type":"stop"}');
  assert.equal(h.result()!.winner, 0);
});

test("the count of everyday words that still fit is true for each word", () => {
  const g = newWords4(2, new Splitmix(8)) as Words4Game;
  for (let i = 0; i < 9 && !g.result(); i++) {
    apply(g, i % 2, g.auto(i % 2)!);
    view(g, 0).cloths.forEach((c: any, k: number) => {
      if (c.state === "open") assert.equal(c.fit, answers.filter((a) => g.s.rows[k]!.every((x) => marksOf(x.word!, a) === marksOf(x.word!, g.s.words[k]!))).length);
    });
  }
});

test("a computer player types what it then sends, and thinks again when that has become useless", () => {
  const g = newWords4(2, new Splitmix(3)) as Words4Game;
  const n = g.prepare(1)!;
  assert.ok(n >= 0 && n <= DRAFTS && g.prepare(1) === null && g.typing(1) === n && g.typing(0) === null);
  const plan = g.s.plans[1]!;
  assert.equal(draftOf(plan.cloth, plan.word), n);
  assert.deepEqual(JSON.parse(g.auto(1)!), { type: "guess", ...plan });
  const again = restoreWords4(snap(g), new Splitmix(9)) as Words4Game;
  assert.deepEqual(JSON.parse(again.auto(1)!), { type: "guess", ...plan }, "also after a restart of the service");
  guess(g, 0, plan.cloth, plan.word); // the person was faster with the same word
  assert.notEqual(g.prepare(1), null);
  assert.ok(g.s.plans[1]!.cloth !== plan.cloth || g.s.plans[1]!.word !== plan.word);
  apply(g, 1, g.auto(1)!);
  assert.equal(g.s.plans[1], null);
  assert.ok(g.pace() >= 16 && g.pace() <= 28);
});

test("the number of a draft: the cloth and five letters, and nothing above the largest", () => {
  assert.equal(draftOf(0, ""), 0);
  assert.equal(draftOf(3, "zzzzz"), DRAFTS);
  const seen = new Set<number>();
  for (const k of [0, 1, 2, 3]) for (const w of ["", "a", "ab", "abc", "crane", "zebra"]) seen.add(draftOf(k, w));
  assert.equal(seen.size, 24);
  assert.ok(DRAFTS < 2 ** 31, "it fits the number that the phones read");
});

test("for a person whose time is up any word is guessed where most rows are free, never one that uses what is known", () => {
  const g = table();
  guess(g, 0, 0, "react");
  guess(g, 0, 1, "caper");
  guess(g, 0, 3, "motor");
  const a = JSON.parse(g.auto(1, true)!);
  assert.ok(a.cloth === 2 && isWord(a.word));
  g.s.words = ["crane", "caper", "bunch", "tooth"]; // another word behind the same rows changes nothing of what is guessed
  const p = (words: string[]): string => { const x = table(words, true, 4); return x.auto(1, true)!; };
  assert.equal(p(["crane", "paper", "bunch", "tooth"]), p(["house", "light", "money", "plant"]));
});

test("whole games: they always end, what is counted adds up, and a snapshot goes on exactly there", () => {
  const hr = new Splitmix(99);
  for (let m = 0; m < 40; m++) {
    let g = newWords4(2, new Splitmix(m), m % 3 > 0) as Words4Game;
    let steps = 0;
    while (g.result() === null) {
      assert.ok(++steps <= CLOTHS * SHARED + 2);
      const seat = g.waiting()[hr.intn(g.waiting().length)]!;
      if (steps === 9 && m % 10 === 0) { apply(g, seat, '{"type":"stop"}'); continue; }
      const a = g.auto(seat)!;
      assert.ok(view(g, seat).legal.some((l: any) => l.type === "guess" && l.cloth === JSON.parse(a).cloth));
      for (let i = 0; i < 3; i++) {
        const before = snap(g);
        const h = tryApply(g, hr.intn(5) - 2, hostile(hr));
        if (h.err) assert.equal(before, snap(g));
      }
      if (g.result() !== null) break;
      const now = g.auto(seat);
      if (now !== null) apply(g, seat, now);
      const s = snap(g);
      g = restoreWords4(s, new Splitmix(m * 31 + steps)) as Words4Game;
      assert.equal(snap(g), s);
    }
    const r = g.result()!;
    const v = view(g, 0);
    assert.deepEqual(r.scores, v.players.map((p: any) => p.points));
    assert.equal(r.scores![0]! + r.scores![1]!, v.cloths.flatMap((c: any) => c.rows.map((x: any) => x.points ?? 0)).reduce((a: number, b: number) => a + b, 0));
    assert.ok(v.cloths.every((c: any) => c.answer));
    assert.equal(tryApply(g, 0, '{"type":"stop"}').err, ErrOver);
  }
});

test("a snapshot that does not fit together is refused, and none can crash the service", () => {
  const g = newWords4(2, new Splitmix(12)) as Words4Game;
  for (let i = 0; i < 12; i++) apply(g, i % 2, g.auto(i % 2)!);
  const good = snap(g);
  assert.doesNotThrow(() => restoreWords4(good, null));
  const broken: [string, (s: any) => void][] = [
    ["seats", (s) => { s.seats = 3; }], ["three words", (s) => { s.words.pop(); }], ["a word twice", (s) => { s.words[1] = s.words[0]; }], ["no word", (s) => { s.words[0] = "zzzzz"; }],
    ["row of nobody", (s) => { s.rows.find((r: any) => r.length)[0].by = 2; }], ["row without anything", (s) => { delete s.rows.find((r: any) => r.length)[0].word; }],
    ["the same guess twice", (s) => { const r = s.rows.find((x: any) => x.length); r.push({ ...r[0] }); }], ["over without an end", (s) => { s.over = true; }],
    ["a result too early", (s) => { s.result = { winner: 0, ranks: [0, 1] }; }], ["too many rows", (s) => { s.rows[0] = WRONG.concat("about").map((word) => ({ by: 0, word })); }],
    ["a guess after the word", (s) => { s.rows[0] = [{ by: 0, word: s.words[0] }, { by: 0, word: "about" }]; }], ["a plan for nothing", (s) => { s.plans[0] = { cloth: 9, word: "about" }; }],
    ["fit", (s) => { s.fit = [1]; }], ["last", (s) => { s.last = [7, 0]; }], ["stopped", (s) => { s.stopped = [0, 1]; }], ["both stopped and still on", (s) => { s.stopped = [true, true]; }],
  ];
  for (const [what, harm] of broken) {
    const s = JSON.parse(good);
    harm(s);
    assert.throws(() => restoreWords4(JSON.stringify(s), null), /invalid state/, what);
  }
  const r = new Splitmix(4);
  let taken = 0;
  for (let i = 0; i < 500; i++) {
    const s = JSON.parse(good);
    const keys = Object.keys(s);
    s[keys[r.intn(keys.length)]!] = [null, -1, 0, 1, true, "crane", [], {}, [0, 1], [null, null], [[], [], [], []]][r.intn(11)];
    try {
      const x = restoreWords4(JSON.stringify(s), new Splitmix(i)) as Words4Game;
      taken++;
      for (const seat of [-1, 0, 1]) x.view(seat);
      for (let k = 0; k < 30 && !x.result(); k++) { x.prepare(x.turn()); apply(x, x.turn(), x.auto(x.turn())!); }
    } catch (e) {
      assert.match(String(e), /invalid state/);
    }
  }
  assert.ok(taken > 0);
});

test("a broken source of chance does no harm", () => {
  for (const bad of [() => 0, () => -5, () => Number.NaN, () => 1e9, () => 1919]) {
    const g = newWords4(2, { intn: bad }) as Words4Game;
    assert.equal(new Set(g.s.words).size, 4);
    for (let i = 0; i < 40 && !g.result(); i++) apply(g, g.turn(), g.auto(g.turn())!);
    assert.ok(g.result());
  }
});

test("it is a way to play Hushword, not a game of its own that a table can be opened for", () => {
  assert.ok(!Kinds.some((k) => k.id === FOUR));
  assert.equal(newGame(FOUR, 2, new Splitmix(1)).view(0).kind, FOUR);
  for (const n of [1, 3, 6]) assert.throws(() => newGame(FOUR, n, null));
  const g = newGame(FOUR, 2, new Splitmix(1));
  assert.equal(restoreGame(FOUR, g.snapshot(), null).snapshot(), g.snapshot());
  assert.throws(() => restoreGame("words", g.snapshot(), null), "one game is never read as the other");
});

test("the computer player can be beaten: whoever uses all that is known, at the same pace, wins most games", () => {
  const r = new Splitmix(2026);
  let won = 0, lost = 0;
  for (let m = 0; m < 60; m++) {
    const g = newWords4(2, r) as Words4Game;
    for (let i = m % 2; g.result() === null; i++) {
      if (i % 2 === 1) { apply(g, 1, g.auto(1)!); continue; }
      // a careful person: the word about which most is known, and a guess that fits
      const v = view(g, 0);
      const k = v.cloths.map((c: any, x: number) => [c.state === "open" ? c.fit : 1e9, x]).sort((a: number[], b: number[]) => a[0]! - b[0]!)[0][1];
      const rows = g.s.rows[k]!;
      const fits = answers.filter((a) => rows.every((x) => marksOf(x.word!, a) === marksOf(x.word!, g.s.words[k]!)));
      guess(g, 0, k, fits[r.intn(fits.length)]!);
    }
    const w = g.result()!.winners!;
    if (w.length === 1) w[0] === 0 ? won++ : lost++;
  }
  assert.ok(won > lost * 1.5, `${won} won, ${lost} lost`);
  assert.ok(lost > 3, `it is no gift either: ${won} won, ${lost} lost`);
  assert.ok(hasEvent([{ type: "word", seat: 0 }], "word"));
});
