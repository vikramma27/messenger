// The stock of words of Hushword (docs/WORDS.md): real chance and no pattern, measured over 20,000 games; no word again before a round is over;
// and how it grows by itself over two years, for few people and for many, without anything wrong getting in.
import { test } from "node:test";
import assert from "node:assert/strict";
import { CATCH_UP, GAMES, MOST_MET, Met, NEXT, SIZES, Stock, TABLES, WEEKLY, answersOf, apart, drawLengths, drawWords, follows, isWord } from "../src/games/wordstock.ts";
import type { Before, Letters } from "../src/games/wordstock.ts";
import { STOCK } from "../src/games/wordlist.ts";
import { Splitmix } from "./gamehelp.ts";

const DAY = 86_400_000;
const T0 = Date.UTC(2027, 0, 1);
const cut = (s: string, n: number): string[] => s.match(new RegExp(`.{${n}}`, "g")) ?? [];
const of = (n: Letters, state: string): string[] => cut(STOCK[n].words, n).filter((_, i) => STOCK[n].state[i] === state);
const wordsOf = (stock: Stock, n: Letters): string[] => { const all = cut(STOCK[n].words, n); return stock.open(n).map((i) => all[i]!); };
const deal = (r: Splitmix, b: Before): string[] => drawWords(r, drawLengths(r, 4, b), b);

test("the list: every word once, with a state, an ease and a rhyme; what is open or waiting can be guessed, what is not in it cannot", () => {
  for (const n of SIZES) {
    const words = cut(STOCK[n].words, n), more = cut(STOCK[n].more, n);
    assert.equal(STOCK[n].words.length % n + STOCK[n].more.length % n, 0);
    assert.deepEqual([STOCK[n].state.length, STOCK[n].ease.length, STOCK[n].rhyme.length], [words.length, words.length, words.length * 2]);
    assert.equal(new Set([...words, ...more]).size, words.length + more.filter((w) => !words.includes(w)).length, "no word twice");
    for (const w of [...words, ...more]) assert.ok(/^[a-z]+$/.test(w) && isWord(w), w);
    assert.ok(of(n, "o").length > 600 && of(n, "w").length > 200, `${n}: ${of(n, "o").length} open, ${of(n, "w").length} waiting`);
    assert.equal(answersOf(n).length, of(n, "o").length + of(n, "w").length);
    // Look-alikes: not more than six words that differ in the same one letter.
    const families = new Map<string, number>();
    for (const w of answersOf(n)) for (let i = 0; i < n; i++) { const k = `${w.slice(0, i)}.${w.slice(i + 1)}`; families.set(k, (families.get(k) ?? 0) + 1); }
    assert.ok(Math.max(...families.values()) <= 6);
  }
  for (const w of ["", "abc", "zzzz", "qqqqqq", "market1"]) assert.ok(!isWord(w), w);
});

test("20,000 games of the same people: no word again before a round is over, every word equally often, no order that comes again, no pattern within a game", () => {
  const r = new Splitmix(20261228);
  const met = new Met();
  const size = Object.fromEntries(SIZES.map((n) => [n, answersOf(n).length && of(n, "o").length])) as Record<Letters, number>;
  const times = new Map<string, number>(), lastAt = new Map<string, number>(), drawn: Record<number, number> = { 4: 0, 5: 0, 6: 0 };
  const rows = new Map<string, number>(), games = new Set<string>(), pairs = new Map<string, number>(), letters = new Map<string, number>();
  let last = "", loose = 0;
  for (let g = 0; g < 20_000; g++) {
    const words = deal(r, { met: [met], last });
    const lengths = words.map((w) => w.length).join("");
    assert.ok(lengths !== last && new Set(lengths).size > 1, `${last} then ${lengths}`);
    rows.set(lengths, (rows.get(lengths) ?? 0) + 1);
    last = lengths;
    assert.ok(!games.has(words.join())); games.add(words.join());
    assert.ok(words.filter((w) => w.endsWith("ing")).length <= 1, `two with the same ending: ${words}`);
    for (let i = 0; i < 4; i++) for (let j = 0; j < i; j++) if (!apart(words[j]!, words[i]!)) loose++;
    for (let i = 1; i < 4; i++) {
      if (!follows(words[i - 1], words[i]!)) loose++;
      const two = `${words[i - 1]} ${words[i]}`; pairs.set(two, (pairs.get(two) ?? 0) + 1);
    }
    letters.set(words[0]![0]!, (letters.get(words[0]![0]!) ?? 0) + 1);
    for (const w of words) {
      const n = w.length as Letters;
      const at = drawn[n]!++;
      // the last third of a round stays out of the first third of the next one: at least so many others lie between
      if (lastAt.has(w)) assert.ok(at - lastAt.get(w)! >= Math.floor(size[n] / 3) - 12, `${w} came again after ${at - lastAt.get(w)!} words of ${size[n]}`);
      lastAt.set(w, at);
      times.set(w, (times.get(w) ?? 0) + 1);
      met.add(w);
    }
  }
  const rounds = SIZES.map((n) => {
    const all = of(n, "o").map((w) => times.get(w) ?? 0);
    const [low, high] = [Math.min(...all), Math.max(...all)];
    assert.ok(high - low <= Math.ceil(high * 0.15), `${n} letters: between ${low} and ${high} times`);
    return drawn[n]! / size[n];
  });
  console.log(`rounds ${rounds.map((x) => x.toFixed(1)).join(" ")}, loose ${loose}, rows of lengths ${rows.size}`);
  assert.ok(Math.max(...rounds) / Math.min(...rounds) < 1.08, "the three lists last equally long");
  assert.equal(rows.size, 78, "every row of lengths but those with one length only");
  assert.ok(Math.max(...rows.values()) < 20_000 / 78 * 3);
  assert.equal(loose, 0, "no two words that share the first letter, rhyme, or have three letters in the same places, nor the same doubled letters twice in a row");
  assert.ok(Math.max(...pairs.values()) <= 4, `the same two words follow each other ${Math.max(...pairs.values())} times`);
  assert.ok(letters.size > 18);
});

test("the first round: nobody at a table meets a word that anybody there has met, as long as there is another", () => {
  const r = new Splitmix(5);
  const people = [new Met(), new Met(), new Met()];
  const seen = people.map(() => new Set<string>());
  for (let g = 0; g < 380; g++) {
    const at = [0, 1, 2].filter((i) => i === g % 3 || r.intn(2) === 0);
    const words = deal(r, { met: at.map((i) => people[i]!) });
    for (const i of at) for (const w of words) { assert.ok(!seen[i]!.has(w), `game ${g}: ${w}`); seen[i]!.add(w); people[i]!.add(w); }
  }
  // Kept and read again it is the same.
  const again = new Met(people[0]!.bytes());
  for (const n of SIZES) assert.deepEqual([again.count(n), again.ages(n, new Stock().open(n))], [people[0]!.count(n), people[0]!.ages(n, new Stock().open(n))]);
  assert.ok(people[0]!.bytes().length < 1200);
});

test("when everything was met: the words that the fewest have met, and among them those that lie back the longest", () => {
  const stock = new Stock();
  const all = wordsOf(stock, 4);
  const [a, b] = [new Met(), new Met()];
  for (const w of all.slice(0, all.length - 20)) a.add(w);
  for (const w of all.slice(40)) b.add(w);
  const r = new Splitmix(3);
  for (let i = 0; i < 200; i++) {
    const [w] = drawWords(r, [4], { met: [a, b] });
    assert.ok(all.indexOf(w!) < 40 || all.indexOf(w!) >= all.length - 20, "one that only one of the two has met");
  }
});

test("only five letters, and mixed: how many games until a word comes again; then the ones met longest ago, in a new order, never the same four together", () => {
  for (const only of [5, undefined] as const) {
    const r = new Splitmix(55);
    const met = new Met(), stock = new Stock();
    const lastAt = new Map<string, number>(), fours = new Set<string>(), pairs = new Map<string, number>(), drawn: Record<number, number> = { 4: 0, 5: 0, 6: 0 };
    let first = -1, last = "";
    for (let g = 0; g < 6000; g++) {
      const b = { met: [met], stock, last, ...(only ? { only } : {}) };
      const words = deal(r, b);
      last = words.map((w) => w.length).join("");
      if (only) assert.equal(last, "5555");
      assert.ok(words.filter((w) => w.endsWith("ing")).length <= 1);
      const four = [...words].sort();
      assert.ok(!fours.has(four.join()), `game ${g}: the same four again: ${four}`); fours.add(four.join());
      for (let i = 0; i < 4; i++) for (let j = 0; j < i; j++) { const two = `${four[j]} ${four[i]}`; pairs.set(two, (pairs.get(two) ?? 0) + 1); }
      for (const w of words) {
        const n = w.length as Letters, at = drawn[n]!++, size = answersOf(n).length;
        if (lastAt.has(w)) {
          if (first < 0) first = g;
          assert.ok(at - lastAt.get(w)! >= Math.floor(size / 3) - 12, `${w} came again after ${at - lastAt.get(w)!} words of ${size}`);
        }
        lastAt.set(w, at);
        met.add(w, stock); stock.met(met);
      }
    }
    const all = (only ? [only] : SIZES).reduce((k, n) => k + answersOf(n).length, 0);
    console.log(`${only ? "only five letters" : "mixed"}: ${first} games without a word again, of ${all} words; the same two together at most ${Math.max(...pairs.values())} times in 6000 games`);
    assert.equal([...lastAt.keys()].length, all, "every word has come, the waiting ones too");
    assert.ok(first >= (all / 4) * 0.95, `a word came again in game ${first}, though ${all} words are enough for ${Math.floor(all / 4)}`);
    assert.ok(Math.max(...pairs.values()) <= 4);
  }
});

test("what was struck is never hidden, and may still be guessed", () => {
  for (const w of ["leaves", "mental", "dating", "bikini", "affair", "county", "advert"]) assert.ok(!answersOf(w.length).includes(w) && isWord(w), w);
});

test("two tables never get the same: other words, in another order, though both begin with nothing", () => {
  const [a, b] = [1, 2].map((seed) => { const r = new Splitmix(seed); return Array.from({ length: 50 }, () => deal(r, { met: [] }).join()); }) as [string[], string[]];
  assert.equal(new Set([...a, ...b]).size, 100);
  assert.deepEqual(drawLengths(new Splitmix(1), 4, { met: [], only: 5 }), [5, 5, 5, 5]);
});

test("a broken source of chance still gives four different words", () => {
  for (const n of [0, 1, 7e8]) assert.equal(new Set(deal({ intn: () => n } as unknown as Splitmix, { met: [] })).size, 4);
});

// ---- it grows

test("a waiting word opens when people at enough tables typed it: a table and a day count once, so nobody can push one in", () => {
  const stock = new Stock();
  const [word, back] = of(5, "w") as [string, string];
  assert.equal(stock.typed(word), true);
  for (let i = 0; i < 100; i++) assert.equal(stock.typed(word), false, "typed a hundred times on one day it counts once");
  let days = 1;
  for (; !wordsOf(stock, 5).includes(word); days++) { stock.day(T0 + days * DAY); stock.typed(word); assert.ok(days < 50); }
  assert.equal(days, TABLES);
  assert.ok(back);
  assert.equal(stock.sums(T0 + days * DAY).opened, 1 + 5, "that one, and the five of the one new week");
  // what is shut, struck, unknown or no word at all: never, whatever people type
  const shut = [...cut(STOCK[5].more, 5).slice(0, 50), "zzzzz", "", "hello world", "<b>", "ÄÖÜßé"];
  const bytes = stock.bytes().length;
  for (let d = 0; d < 400; d++) { stock.day(T0 + (100 + d) * DAY); for (const w of shut) assert.equal(stock.typed(w), false); }
  for (const n of SIZES) assert.ok(wordsOf(stock, n).every((w) => answersOf(n).includes(w) && !shut.includes(w)));
  assert.equal(stock.bytes().length, bytes, "nothing is kept of them");
});

test("somebody who has met most of the open words of a length: the next best ones open, the easiest first", () => {
  const stock = new Stock();
  const who = new Met();
  const open = wordsOf(stock, 6);
  const most = Math.ceil(open.length * MOST_MET);
  for (const w of open.slice(0, most - 1)) who.add(w, stock);
  stock.met(who);
  assert.equal(stock.open(6).length, open.length);
  who.add(open[most]!, stock);
  stock.met(who);
  const fresh = wordsOf(stock, 6).filter((w) => !open.includes(w));
  assert.equal(fresh.length, NEXT);
  const ease = (w: string): number => Number(STOCK[6].ease[cut(STOCK[6].words, 6).indexOf(w)]);
  const left = of(6, "w").filter((w) => !fresh.includes(w));
  assert.ok(Math.max(...fresh.map(ease)) <= Math.min(...left.map(ease)));
});

test("an open word that hardly anybody finds goes back; it needs twice as many tables to come again; never so many that few are left", () => {
  const stock = new Stock();
  const open = wordsOf(stock, 4);
  const hard = open[10]!;
  for (let i = 0; i < GAMES; i++) { for (const w of open.slice(0, 30)) stock.played(w, w !== hard && i % 10 > 0); }
  stock.day(T0);
  assert.deepEqual(open.filter((w) => !wordsOf(stock, 4).includes(w)), [hard]);
  let tables = 0;
  for (let d = 1; !wordsOf(stock, 4).includes(hard); d++) { stock.typed(hard); stock.day(T0 + d * DAY); tables++; assert.ok(d < 100); }
  assert.equal(tables, TABLES * 2);
  // Most of them are never found, a few always: they go a few a day, and it stops while enough are left.
  const s = new Stock();
  for (let d = 0; d < 700; d++) {
    for (const [i, w] of wordsOf(s, 4).entries()) for (let k = 0; k < (d === 0 ? GAMES : 0); k++) s.played(w, i % 5 === 0);
    s.day(T0 + d * DAY);
  }
  assert.ok(s.open(4).length >= open.length * 0.75 - 1 && open.some((w) => !wordsOf(s, 4).includes(w)), String(s.open(4).length));
});

test("every week five new words open by themselves, the easiest first, though nobody plays, until all were released; a second upkeep on a day adds none", () => {
  let stock = new Stock();
  const count = (): number[] => SIZES.map((n) => stock.open(n).length);
  const begin = count();
  const monday = Date.UTC(2027, 0, 4) + 7 * 3_600_000;
  stock.day(monday);
  assert.deepEqual(count(), begin, "the first day only begins to count");
  for (let d = 1; d < 7; d++) stock.day(monday + d * DAY);
  assert.deepEqual(count(), begin);
  stock.day(monday + 7 * DAY); stock.day(monday + 7 * DAY + 1000);
  assert.deepEqual(count(), begin.map((x, i) => x + WEEKLY[SIZES[i]!]));
  assert.equal(stock.sums(monday + 7 * DAY).opened, 5);
  const ease = (w: string): number => Number(STOCK[5].ease[cut(STOCK[5].words, 5).indexOf(w)]);
  const fresh = wordsOf(stock, 5).filter((w) => !of(5, "o").includes(w));
  assert.ok(Math.max(...fresh.map(ease)) <= Math.min(...of(5, "w").filter((w) => !fresh.includes(w)).map(ease)));
  let weeks = 1;
  while (stock.sums(0).waiting > 0) { weeks++; stock.day(monday + weeks * 7 * DAY); stock = new Stock(stock.bytes()); assert.ok(weeks < 400); }
  console.log(`new words for ${weeks} weeks`);
  assert.ok(weeks > 200, String(weeks));
  assert.deepEqual(count(), SIZES.map((n) => answersOf(n).length));
  stock.day(monday + (weeks + 1) * 7 * DAY);
  assert.deepEqual(count(), SIZES.map((n) => answersOf(n).length), "after the last one it simply goes on");
});

test("the weekly words: a long pause is made up for in part, a clock set back does no harm, a stock from before begins to count, a word sent back is not among them", () => {
  const sum = (s: Stock): number => SIZES.reduce((k, n) => k + s.open(n).length, 0);
  const stock = new Stock();
  stock.day(T0); const begin = sum(stock);
  stock.day(T0 + 300 * DAY); assert.equal(sum(stock), begin + 5 * CATCH_UP);
  stock.day(T0); assert.equal(sum(stock), begin + 5 * CATCH_UP);
  stock.day(T0 + 7 * DAY); assert.equal(sum(stock), begin + 5 * CATCH_UP + 5);
  const old = new Stock(stock.bytes().slice(0, -2)); // as a service from before this rule kept it
  assert.deepEqual(SIZES.map((n) => old.open(n)), SIZES.map((n) => stock.open(n)));
  old.day(T0 + 14 * DAY); assert.equal(sum(old), sum(stock));
  old.day(T0 + 21 * DAY); assert.equal(sum(old), sum(stock) + 5);
  const s = new Stock(), open = wordsOf(s, 4), hard = open[10]!;
  for (let i = 0; i < GAMES; i++) for (const w of open.slice(0, 30)) s.played(w, w !== hard);
  s.day(T0); assert.ok(!wordsOf(s, 4).includes(hard));
  for (let w = 1; w < 300; w++) s.day(T0 + w * 7 * DAY);
  assert.deepEqual(answersOf(4).filter((w) => !wordsOf(s, 4).includes(w)), [hard]);
});

test("one person, a game a day while new words arrive every week: no word comes twice before nearly all of them were met", () => {
  const r = new Splitmix(8), met = new Met(), stock = new Stock(), seen = new Set<string>();
  const all = SIZES.reduce((k, n) => k + answersOf(n).length, 0);
  let last = "";
  for (let d = 0; ; d++) {
    stock.day(T0 + d * DAY);
    const words = deal(r, { met: [met], stock, last });
    last = words.map((w) => w.length).join("");
    if (words.some((w) => seen.has(w))) break;
    for (const w of words) { seen.add(w); met.add(w, stock); stock.met(met); }
  }
  assert.ok(seen.size >= all * 0.95, `${seen.size} of ${all}`);
});

/** Two years of games. Each day [a day] games; people type what comes to mind: words of the list, waiting ones, shut ones, and none at all. */
function years(people: number, gamesADay: number, seed: number): { stock: Stock; again: number; games: number; opened: number[] } {
  const r = new Splitmix(seed);
  let stock = new Stock();
  const met = Array.from({ length: people }, () => new Met());
  const seen = met.map(() => new Set<string>());
  const pool = { 4: [] as string[], 5: [] as string[], 6: [] as string[] };
  for (const n of SIZES) pool[n] = [...answersOf(n), ...cut(STOCK[n].more, n).slice(0, 2000)];
  let again = 0, games = 0, last = "";
  const opened: number[] = [];
  for (let d = 0; d < 730; d++) {
    for (let g = 0; g < gamesADay; g++) {
      const a = r.intn(people), b = (a + 1 + r.intn(Math.max(1, people - 1))) % people;
      const at = [...new Set([a, b])];
      const words = deal(r, { met: at.map((i) => met[i]!), stock, last });
      last = words.map((w) => w.length).join("");
      games++;
      for (const w of words) {
        assert.ok(wordsOf(stock, w.length as Letters).includes(w));
        for (let k = 0; k < 3; k++) { const p = pool[w.length as Letters]; stock.typed(r.intn(10) ? p[r.intn(p.length)]! : "xqzkv"); }
        stock.played(w, r.intn(10) > 1);
        for (const i of at) { if (seen[i]!.has(w)) again++; seen[i]!.add(w); met[i]!.add(w, stock); }
      }
      for (const i of at) stock.met(met[i]!);
    }
    stock.day(T0 + d * DAY);
    if (d % 60 === 0) { stock = new Stock(stock.bytes()); opened.push(SIZES.reduce((k, n) => k + stock.open(n).length, 0)); }
  }
  return { stock, again, games, opened };
}

test("two years of two people who play two games a day: the stock grows, and nearly every word of it is met before one comes again", () => {
  const { stock, again, games, opened } = years(2, 2, 11);
  console.log(`two people: ${games} games, open ${opened.join(" ")}, again ${again}`);
  assert.ok(opened.at(-1)! > opened[0]! && opened.every((x, i) => i === 0 || x >= opened[i - 1]! - 10));
  const all = SIZES.reduce((k, n) => k + answersOf(n).length, 0);
  assert.ok(again <= 2 * Math.max(0, games * 4 - all * 0.9), `${again} words came again to one of them, of ${games * 8}`);
  for (const n of SIZES) for (const w of wordsOf(stock, n)) assert.ok(answersOf(n).includes(w), w);
});

test("two years of many people: words open because people type them, nothing wrong gets in, and there is always a game", () => {
  const { stock, games, opened } = years(60, 6, 12);
  console.log(`many people: ${games} games, open ${opened.join(" ")}`);
  assert.ok(opened.at(-1)! > opened[0]! * 1.05);
  for (const n of SIZES) { for (const w of wordsOf(stock, n)) assert.ok(answersOf(n).includes(w), w); assert.ok(stock.open(n).length >= of(n, "o").length * 0.75); }
});

test("a stock that was kept is read again exactly; a damaged one is a new one, and the service goes on", () => {
  const stock = new Stock();
  for (const w of of(4, "w").slice(0, 9)) stock.typed(w);
  stock.met((() => { const m = new Met(); for (const w of wordsOf(stock, 5)) m.add(w); return m; })());
  stock.day(T0);
  assert.deepEqual(new Stock(stock.bytes()).bytes(), stock.bytes());
  for (const bad of [new Uint8Array(0), new Uint8Array([9, 9, 9]), stock.bytes().slice(0, 700)]) for (const n of SIZES) assert.ok(new Stock(bad).open(n).length > 500);
  assert.ok(stock.bytes().length < 40_000);
});
