// The stock of words that Hushword hides, and how the words of a game are chosen from it: by chance alone, but never one that somebody at
// the table has met, as long as there is another. A word has its number for ever (its place in the list of its length): new ones are added at
// the end, one that is struck keeps its number and is not drawn any more. A word is OPEN (drawn), WAITING (passed the same tests, but is a
// step less common) or neither: then it can never be hidden, whatever happens here. The stock grows by itself: a waiting word opens when
// people at enough different tables have typed it themselves, when somebody has met most of the open ones, and a few every week whatever happens; an open one that hardly anybody
// finds goes back. Nothing is kept but a few counters for each word. How the list is made, and every threshold: docs/WORDS.md.
import { pick } from "./common.ts";
import type { RNG } from "./types.ts";
import { STOCK } from "./wordlist.ts";

export type Letters = 4 | 5 | 6;
export const SIZES: Letters[] = [4, 5, 6];
const cut = (s: string, n: number): string[] => s.match(new RegExp(`.{${n}}`, "g")) ?? [];

interface Shelf {
  words: string[]; // by number, the struck ones too
  state: string; // by number: o open, w waiting, - struck, as the list was made
  answers: string[]; // every word that can ever be hidden
  number: Map<string, number>; // of those
  ease: string; // by number: 0 is said every day, 9 seldom
  rhyme: string[]; // by number: words with the same sign rhyme; "--" for one without
}
const shelf = (n: Letters): Shelf => {
  const s = STOCK[n];
  const words = cut(s.words, n);
  const may = words.flatMap((_, i) => (s.state[i] === "o" || s.state[i] === "w" ? [i] : []));
  return { words, state: s.state, answers: may.map((i) => words[i]!), number: new Map(may.map((i) => [words[i]!, i])), ease: s.ease, rhyme: cut(s.rhyme, 2) };
};
const shelves: Record<Letters, Shelf> = { 4: shelf(4), 5: shelf(5), 6: shelf(6) };

/** The words of so many letters that can be hidden, now or later: with them the lamp counts and a computer player thinks. */
export const answersOf = (letters: number): readonly string[] => shelves[letters as Letters]?.answers ?? [];

let known: Set<string> | null = null;
/** Whether a word may be guessed at all. What was once hidden stays a word. */
export function isWord(w: string): boolean {
  known ??= new Set(SIZES.flatMap((n) => [...shelves[n].words, ...cut(STOCK[n].more, n)]));
  return known.has(w);
}

/**
 * g = right letter in the right place, y = in the word but elsewhere, - = not (or no longer) in the word.
 * The greens are given first; what is left of a letter then earns yellow from left to right, further copies stay grey.
 */
export function marksOf(guess: string, word: string): string {
  const m = new Array<string>(word.length).fill("-");
  const left = new Map<string, number>();
  for (let i = 0; i < word.length; i++) {
    if (guess[i] === word[i]) m[i] = "g";
    else left.set(word[i]!, (left.get(word[i]!) ?? 0) + 1);
  }
  for (let i = 0; i < word.length; i++) {
    const n = left.get(guess[i]!) ?? 0;
    if (m[i] !== "g" && n > 0) {
      m[i] = "y";
      left.set(guess[i]!, n - 1);
    }
  }
  return m.join("");
}

// ---- the stock that grows

/** At so many different tables a waiting word must have been typed by people before it opens; one that was sent back, at twice as many. */
export const TABLES = 8;
/** When somebody has met this share of the open words of a length, the next ones open, so many at a time. */
export const MOST_MET = 0.7;
export const NEXT = 20;
/** Every week so many waiting words of each length open, the easiest first, also when nobody plays: as the lists are, that lasts about four years. */
export const WEEKLY: Record<Letters, number> = { 4: 1, 5: 2, 6: 2 };
/** After a longer pause of the service so many weeks are made up for at most. */
export const CATCH_UP = 4;
/** The number of the week, from Monday to Monday. */
const weekOf = (now: number): number => Math.floor((now / 86_400_000 + 3) / 7);
/** An open word goes back when after so many games it was found less than this share as often as the others of its length. */
export const GAMES = 40;
export const SELDOM = 0.4;
/** So many go back in one day at most, and never so many that less than this share of the open words of the beginning is left. */
const BACK_A_DAY = 3;
const LEAST = 0.75;

const OPENED = 1;
const SENT_BACK = 2;
const TODAY = 4;
const BYTES = 6;

/** Which words are open, and the counters behind it: for each word how many tables typed it, in how many games it was hidden and in how many found. */
export class Stock {
  private readonly rows: Record<Letters, Uint8Array>; // for each word: its marks, the tables, the games (2), found (2)
  private month = 0; // the month [opened] belongs to, counted from January of the year 0
  private opened = 0;
  private week = 0; // the last week that has had its new words; 0: none yet

  constructor(kept?: Uint8Array) {
    const ok = !!kept && kept[0] === 1 && kept.length >= 6;
    if (ok) [this.month, this.opened] = [kept[1]! * 65536 + kept[2]! * 256 + kept[3]!, kept[4]! * 256 + kept[5]!];
    let at = 6;
    const row = (n: Letters): Uint8Array => {
      const out = new Uint8Array(shelves[n].words.length * BYTES); // the list may have grown since
      if (!ok || at + 2 > kept.length) return out;
      const long = (kept[at]! * 256 + kept[at + 1]!) * BYTES;
      out.set(kept.slice(at + 2, at + 2 + Math.min(long, out.length)));
      at += 2 + long;
      return out;
    };
    this.rows = { 4: row(4), 5: row(5), 6: row(6) };
    if (ok && at + 2 <= kept.length) this.week = kept[at]! * 256 + kept[at + 1]!; // at the end, where a service from before does not look
  }

  bytes(): Uint8Array {
    const two = (x: number): number[] => [x >> 8, x & 255];
    const parts = [[1, this.month >> 16, ...two(this.month & 65535), ...two(Math.min(65535, this.opened))], ...SIZES.flatMap((n) => [two(shelves[n].words.length), this.rows[n]]), two(this.week)];
    const out = new Uint8Array(parts.reduce((k, p) => k + p.length, 0));
    let at = 0;
    for (const p of parts) { out.set(p, at); at += p.length; }
    return out;
  }

  private two = (n: Letters, i: number, at: number): number => this.rows[n][i * BYTES + at]! * 256 + this.rows[n][i * BYTES + at + 1]!;
  private put(n: Letters, i: number, at: number, x: number): void {
    this.rows[n][i * BYTES + at] = x >> 8;
    this.rows[n][i * BYTES + at + 1] = x & 255;
  }
  private marks = (n: Letters, i: number): number => this.rows[n][i * BYTES]!;

  isOpen(n: Letters, i: number): boolean {
    const made = shelves[n].state[i];
    return made === "o" ? (this.marks(n, i) & SENT_BACK) === 0 : made === "w" && (this.marks(n, i) & OPENED) !== 0;
  }
  /** The numbers of the words that are drawn now. */
  open(n: Letters): number[] {
    return shelves[n].words.flatMap((_, i) => (this.isOpen(n, i) ? [i] : []));
  }
  private waiting(n: Letters): number[] {
    return shelves[n].words.flatMap((_, i) => (shelves[n].state[i] !== "-" && !this.isOpen(n, i) ? [i] : []));
  }

  private move(n: Letters, i: number, open: boolean): void {
    const row = this.rows[n];
    const made = shelves[n].state[i] === "o";
    const today = this.marks(n, i) & TODAY;
    // One that was made open is sent back by a mark and comes again without it; for one that was made waiting it is the other way round. A
    // mark that it was sent back before stays with a waiting one.
    row[i * BYTES] = today | (open ? (made ? 0 : OPENED | (this.marks(n, i) & SENT_BACK)) : SENT_BACK);
    row.fill(0, i * BYTES + 1, (i + 1) * BYTES);
    if (open) this.opened++;
  }

  /** People at one more table have typed this word. True: it was a waiting one, and is counted. At most once a day for each word, whoever types it. */
  typed(word: string): boolean {
    const n = word.length as Letters;
    const i = shelves[n]?.number.get(word);
    if (i === undefined || this.isOpen(n, i) || (this.marks(n, i) & TODAY) !== 0) return false;
    const at = i * BYTES;
    this.rows[n][at] = this.marks(n, i) | TODAY;
    this.rows[n][at + 1] = Math.min(255, this.rows[n][at + 1]! + 1);
    if (this.rows[n][at + 1]! >= TABLES * ((this.marks(n, i) & SENT_BACK) !== 0 ? 2 : 1)) this.move(n, i, true);
    return true;
  }

  /** A game with this word is over: was it found? */
  played(word: string, found: boolean): void {
    const n = word.length as Letters;
    const i = shelves[n]?.number.get(word);
    if (i === undefined || !this.isOpen(n, i)) return;
    if (this.two(n, i, 2) >= 60000) for (const at of [2, 4]) this.put(n, i, at, this.two(n, i, at) >> 1);
    this.put(n, i, 2, this.two(n, i, 2) + 1);
    if (found) this.put(n, i, 4, this.two(n, i, 4) + 1);
  }

  /** Somebody has met so many words: when that is nearly all, the next best of the waiting ones open. */
  met(who: Met): void {
    for (const n of SIZES) {
      const open = this.open(n).length;
      if (who.count(n, this) < open * MOST_MET) continue;
      const back = (i: number): number => ((this.marks(n, i) & SENT_BACK) !== 0 ? 10 : 0) + Number(shelves[n].ease[i]);
      for (const i of this.waiting(n).sort((a, b) => back(a) - back(b) || a - b).slice(0, NEXT)) this.move(n, i, true);
    }
  }

  /** The new words of the week. One that was sent back is none of them: it has to be typed by people, or be needed. */
  private weekly(now: number): void {
    const week = weekOf(now);
    const weeks = this.week === 0 ? 0 : Math.min(CATCH_UP, week - this.week); // the first time, and when the clock was set back, it only begins to count
    this.week = week;
    if (weeks <= 0) return;
    for (const n of SIZES) {
      const next = this.waiting(n).filter((i) => (this.marks(n, i) & SENT_BACK) === 0).sort((a, b) => Number(shelves[n].ease[a]) - Number(shelves[n].ease[b]) || a - b);
      for (const i of next.slice(0, weeks * WEEKLY[n])) this.move(n, i, true);
    }
  }

  /** Once a day: the new words of the week open, what hardly anybody finds goes back, and every waiting word may be counted again. */
  day(now: number): void {
    const d = new Date(now);
    const month = d.getUTCFullYear() * 12 + d.getUTCMonth();
    if (month !== this.month) [this.month, this.opened] = [month, 0];
    this.weekly(now);
    for (const n of SIZES) {
      const row = this.rows[n];
      for (let i = 0; i < row.length; i += BYTES) row[i] = row[i]! & ~TODAY;
      const open = this.open(n);
      const tried = open.filter((i) => this.two(n, i, 2) >= GAMES);
      const rate = (i: number): number => this.two(n, i, 4) / this.two(n, i, 2);
      const all = open.reduce((k, i) => [k[0]! + this.two(n, i, 4), k[1]! + this.two(n, i, 2)], [0, 0]);
      const usual = all[1]! > 0 ? all[0]! / all[1]! : 0;
      const spare = open.length - Math.ceil([...shelves[n].state].filter((c) => c === "o").length * LEAST);
      for (const i of tried.filter((x) => rate(x) < usual * SELDOM).sort((a, b) => rate(a) - rate(b)).slice(0, Math.max(0, Math.min(BACK_A_DAY, spare)))) this.move(n, i, false);
    }
  }

  /** For the owner's numbers: how many words are open, how many wait, how many opened this month. */
  sums(now: number): { open: number; waiting: number; opened: number } {
    const d = new Date(now);
    const sum = (f: (n: Letters) => number): number => SIZES.reduce((k, n) => k + f(n), 0);
    return { open: sum((n) => this.open(n).length), waiting: sum((n) => this.waiting(n).length), opened: this.month === d.getUTCFullYear() * 12 + d.getUTCMonth() ? this.opened : 0 };
  }
}

/** The stock as the list was made. */
const AS_MADE = new Stock();

// ---- which words somebody has met

/** So few words left in a round are too few to choose from: the next round begins, and they are among its first. */
const FEW = 4;

/**
 * Which words one person has met, for each length one bit for each word and round. A round goes on until nearly all words were met; then the
 * next one begins. The words of the last third of a round are kept apart, and stay out of the first third of the next one.
 */
export class Met {
  private readonly bits: Record<Letters, [Uint8Array, Uint8Array]>; // met in this round; of those (at first: of the round before) the ones met last

  constructor(kept?: Uint8Array) {
    // The bytes as they are kept: a 1, then for each length how many bytes a row of bits has, and the two rows.
    let at = 1;
    const row = (n: number): Uint8Array => { const x = kept!.slice(at, at + n); at += n; return x; };
    const each = (): [Uint8Array, Uint8Array] => {
      if (!kept || kept[0] !== 1 || at + 2 > kept.length) return [new Uint8Array(0), new Uint8Array(0)];
      const n = kept[at]! * 256 + kept[at + 1]!;
      at += 2;
      return [row(n), row(n)];
    };
    this.bits = { 4: each(), 5: each(), 6: each() };
  }

  bytes(): Uint8Array {
    return Uint8Array.from([1, ...SIZES.flatMap((n) => { const [a, b] = this.bits[n]; return [a.length >> 8, a.length & 255, ...a, ...b]; })]);
  }

  private static has = (row: Uint8Array, i: number): boolean => (((row[i >> 3] ?? 0) >> (i & 7)) & 1) === 1;
  /** How many of the open words were met in this round. */
  count(n: Letters, stock: Stock = AS_MADE): number {
    return stock.open(n).reduce((k, i) => k + (Met.has(this.bits[n][0], i) ? 1 : 0), 0);
  }

  /** For each of these words (the open ones): 0 not met, 1 met long ago, 2 met of late. */
  ages(n: Letters, open: readonly number[]): number[] {
    const [met, late] = this.bits[n];
    const early = open.reduce((k, i) => k + (Met.has(met, i) ? 1 : 0), 0) < Math.floor(open.length / 3);
    return open.map((i) => (Met.has(met, i) || (early && Met.has(late, i)) ? (Met.has(late, i) ? 2 : 1) : 0));
  }

  /** This word was shown to them. False: it is not in the list (any more), and nothing is kept. */
  add(word: string, stock: Stock = AS_MADE): boolean {
    const n = word.length as Letters;
    const i = shelves[n]?.number.get(word);
    if (i === undefined) return false;
    const size = stock.open(n).length;
    const long = Math.ceil(shelves[n].words.length / 8);
    const wide = (row: Uint8Array): Uint8Array => { const x = new Uint8Array(Math.max(long, row.length)); x.set(row); return x; }; // the list may have grown
    let [met, late] = this.bits[n].map(wide) as [Uint8Array, Uint8Array];
    const set = (row: Uint8Array): void => { row[i >> 3] = row[i >> 3]! | (1 << (i & 7)); };
    const before = this.count(n, stock);
    set(met);
    this.bits[n] = [met, late];
    const now = this.count(n, stock);
    const third = Math.floor(size / 3);
    if (before < third && now >= third) late = new Uint8Array(long); // from here on the words of the round before may come
    if (now > size - third) set(late);
    if (size - now < FEW) met = new Uint8Array(long);
    this.bits[n] = [met, late];
    return true;
  }
}

// ---- the words of a game

/** What a new game goes by: what each person at the table has met, the words of games they are still playing, the stock, and what the host chose. */
export interface Before {
  met: readonly Met[];
  open?: ReadonlySet<string>;
  stock?: Stock;
  /** Every word has so many letters; without it the lengths are mixed. */
  only?: Letters;
  /** The lengths of the last game at this table, "4556": they do not come twice in a row. */
  last?: string;
}

/** For each open word of a length how much speaks against it: 0 nobody at the table has met it; the fewer have, and the longer ago, the less. */
const against = (n: Letters, open: readonly number[], before: Before): number[] => {
  const ages = before.met.map((m) => m.ages(n, open));
  return open.map((_, k) => ages.reduce((sum, a) => sum + (a[k]! > 0 ? 100 + a[k]! : 0), 0));
};

/**
 * How many letters each word of a game has: any row of lengths with at least two different ones, except the one this table had last. A length
 * of which more words are left that nobody at the table has met comes a little more often, so that all three last equally long.
 */
export function drawLengths(r: RNG, words: number, before: Before): Letters[] {
  if (before.only) return new Array<Letters>(words).fill(before.only);
  const stock = before.stock ?? AS_MADE;
  const left = SIZES.map((n) => { const open = stock.open(n); return Math.max(open.length / 8, against(n, open, before).filter((x) => x === 0).length); });
  const most = Math.max(...left);
  const weight = new Map(SIZES.map((n, i) => [n, Math.max(1, Math.round((left[i]! / most) * 60))]));
  let rows: Letters[][] = [[]];
  for (let i = 0; i < words; i++) rows = rows.flatMap((x) => SIZES.map((n) => [...x, n]));
  rows = rows.filter((x) => new Set(x).size > 1 && x.join("") !== before.last);
  const each = rows.map((x) => x.reduce((k, n) => k * weight.get(n)!, 1));
  let at = pick(r, each.reduce((a, b) => a + b, 0));
  return rows[each.findIndex((w) => (at -= w) < 0)]!;
}

/** How the letters of a word repeat: "" not at all, "2" two side by side, "1" two apart. */
export const doubles = (w: string): string => (/(.)\1/.test(w) ? "2" : new Set(w).size < w.length ? "1" : "");
export const rhymes = (a: string, b: string): boolean => {
  const sign = (w: string): string => { const s = shelves[w.length as Letters]; const i = s.number.get(w); return i === undefined ? "--" : s.rhyme[i] ?? "--"; };
  return a.slice(-3) === b.slice(-3) || (sign(a) !== "--" && sign(a) === sign(b));
};
/** Whether two words may stand in the same game: not the same first letter, no rhyme, not three letters in the same places. */
export const apart = (a: string, b: string): boolean => a[0] !== b[0] && !rhymes(a, b) && [...a].filter((c, i) => b[i] === c).length < 3;
/** Whether [b] may follow [a]: not twice in a row the same kind of doubled letters. */
export const follows = (a: string | undefined, b: string): boolean => a === undefined || doubles(a) === "" || doubles(a) !== doubles(b);

/**
 * The words of one game, by the length of each. Every one is drawn by itself, each of those that may be drawn with the same chance: of the
 * words that nobody at the table has met, or if there are none, of those that the fewest have met and that lie back the longest. When few are
 * left of a round, the first draw often finds none that goes with the others: then the whole game is drawn anew, so that words which are hard to
 * fit in (many of them have double letters) are not left over round after round.
 */
export function drawWords(r: RNG, letters: readonly number[], before: Before = { met: [] }): string[] {
  const stock = before.stock ?? AS_MADE;
  const sets = new Map([...new Set(letters as Letters[])].map((n) => {
    const open = stock.open(n);
    return [n, { words: open.map((i) => shelves[n].words[i]!), score: against(n, open, before) }];
  }));
  // The least that can speak against a game of these lengths.
  const floor = [...sets].reduce((sum, [n, { words, score }]) => sum + score.filter((_, k) => !before.open?.has(words[k]!)).sort((a, b) => a - b).slice(0, letters.filter((x) => x === n).length).reduce((a, b) => a + b, 0), 0);
  let best: { out: string[]; cost: number } | undefined;
  for (let turn = 0; turn < REDRAWS && !(best && best.cost <= floor); turn++) {
    const x = once(r, letters, before, sets);
    if (!best || x.cost < best.cost) best = x;
  }
  return eased(best!.out);
}
const REDRAWS = 40;

function once(r: RNG, letters: readonly number[], before: Before, sets: ReadonlyMap<Letters, { words: string[]; score: number[] }>): { out: string[]; cost: number } {
  const out: string[] = [];
  let cost = 0;
  for (const n of letters as Letters[]) {
    const { words, score } = sets.get(n)!;
    const fresh = words.map((w) => !out.includes(w));
    const free = words.map((w, k) => fresh[k]! && !before.open?.has(w));
    const good = words.map((w, k) => free[k]! && out.every((x) => apart(x, w)) && follows(out.at(-1), w));
    const may = [good, free, fresh].find((x) => x.includes(true)) ?? fresh;
    const least = may.reduce((m, ok, k) => (ok ? Math.min(m, score[k]!) : m), Infinity);
    const from = words.filter((_, k) => may[k] && score[k] === least);
    out.push(from[pick(r, from.length)]!);
    cost += least + (may === good ? 0 : 1000);
  }
  return { out, cost };
}

/** Of words with the same length that follow each other, the easier ones come first, where nothing else speaks against it. */
function eased(words: string[]): string[] {
  const ease = (w: string): number => { const s = shelves[w.length as Letters]; return Number(s.ease[s.number.get(w)!] ?? 0); };
  for (let turn = 0; turn < words.length; turn++) for (let i = 0; i + 1 < words.length; i++) {
    const [a, b] = [words[i]!, words[i + 1]!];
    if (a.length === b.length && ease(b) < ease(a) && follows(words[i - 1], b) && follows(b, a) && (i + 2 >= words.length || follows(a, words[i + 2]!))) [words[i], words[i + 1]] = [b, a];
  }
  return words;
}
