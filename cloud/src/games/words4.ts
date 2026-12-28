// Hushword together: one game is four hidden words, one after the other: each of four, five or six letters, drawn anew for each game. Everybody at the table looks for the same word, on rows they
// share, and one of them guesses at a time: a guess that counts, or the end of the time, hands the turn to the next one, and who begins
// changes with every word. (Where somebody's app does not know that yet, it is as it was before: all guess at the same time, on fewer
// rows, and every word has five letters.)
// A letter, a place and a word count for whoever finds them first; everything that is counted follows from the rows alone. When a word
// is found or its rows are used up, all see it for a moment; then the next one begins.
// Nobody but a computer player is ever guessed for: a person's turn that nobody uses passes, and nothing is written.
// One person alone plays the same game with the rows of the one word: six, and two of extra time, and the lamp once for each word.
// A hidden word is told to nobody (no view, no event, no refusal) before it is found, closed, or the game is over.
import { entry, getOptInt, getString, isBoolArray, isInt, isIntArray, parseObject, pick, rngOrDefault } from "./common.ts";
import { ErrBadAction, ErrClosed, ErrIllegal, ErrNotYourTurn, ErrOver, ErrTried, ErrUnknownWord } from "./types.ts";
import type { Game, GameEvent, Result, RNG } from "./types.ts";
import { PAR, TRIES } from "./words.ts";
import { answersOf, drawLengths, drawWords, isWord, marksOf, type Before } from "./wordstock.ts";

export const CLOTHS = 4;
/** The rows of one word, for two together; with more people there are more, so that everybody gets to guess. Two more where they take turns. */
export const SHARED = 7;
export const rowsFor = (seats: number, turns = false): number => (seats === 1 ? TRIES : SHARED + (seats > 2 ? 1 : 0) + (seats > 4 ? 1 : 0) + (turns ? 2 : 0));
/** The rows of a game that runs: they stand in it. One from before that has as many as there were then. */
const triesOf = (s: Words4State): number => s.tries ?? rowsFor(s.seats);
/** Alone, a word that is found after this row brings its letters and places, but not the 5 points for the word: extra time. */
const parOf = (s: Words4State): number => (s.seats === 1 ? PAR : triesOf(s));
export const MOST_SEATS = 6;
/** First to show that a letter is in the word; first to put one in its place; the whole word on top. */
export const WORTH = { near: 1, place: 2, word: 5 } as const;
/** Instead of a seat: the lamp showed this place, and nobody has points for it. */
export const BY_LAMP = -2;
/** The letters of the four words as they were before, which older apps know. Today each game has its own. */
export const FIVES = [5, 5, 5, 5];
/** Letters on their way travel as one number: the cloth, then a digit of base 27 for each place, 0 for one without a letter. Five places, or six where a word has six. */
export const DRAFTS = CLOTHS * 27 ** 5 - 1;
export const WIDE = CLOTHS * 27 ** 6 - 1;
export const draftOf = (cloth: number, word: string, places = 5): number =>
  cloth * 27 ** places + [...word.padEnd(places, "`").slice(0, places)].reduce((n, c) => n * 27 + (c.charCodeAt(0) - 96), 0);

/** A guess, or a letter that the lamp showed. [by]: whose it is. */
export interface Row4 {
  by: number;
  word?: string;
  pos?: number;
}

/** Whose turn it is, who began this word, and how many turns there were before this one. */
export interface Turns {
  seat: number;
  first: number;
  nth: number;
}

export interface Words4State {
  seats: number;
  tries?: number; // the rows of each word; missing in a game from before it was written down
  turns?: Turns; // one guesses at a time; missing: all at once, as older apps know it, or somebody alone
  twist: boolean;
  words: string[];
  rows: Row4[][]; // by cloth
  fit: number[]; // by cloth: how many everyday words still agree with everything its rows tell
  at: number; // the word they are looking for; once it is found or closed, the next one follows after a moment
  stopped: boolean[];
  out: boolean[];
  plans: (string | null)[]; // what a computer player is typing now
  over: boolean;
  result?: Result;
}

/** What the rows of one word have brought to light so far. */
export interface Woven {
  marks: string[]; // by row, "" for the lamp
  finds: string[]; // by row and letter: p = first in its place, n = first shown to be in the word, - = known before or not in it
  points: number[]; // by row
  placed: number[]; // by place: who put the letter there first, -1 nobody yet, BY_LAMP the lamp
  near: { letter: string; by: number }[]; // every letter that somebody was first to show without its place, in this order
  open: { letter: string; by: number }[]; // those of them whose place is still unknown
  by: number; // who found the whole word, -1 nobody
  closed: boolean; // nothing can be guessed any more: found, or its rows are used up
}

/**
 * The count, in one sentence: whoever is first to show that a letter is in the word gets 1 point, whoever is first to put it in its
 * place 2, and whoever finds the word 5 more. A letter that the word has twice counts twice: a guess shows as many copies as it has
 * coloured ones (green or yellow), and only copies beyond those known before are new. Of the new ones, the yellow count 1 each, from
 * the left; the green ones count 2 as places. A copy known by its place earns nothing when it comes again in yellow.
 */
export function weave(word: string, rows: readonly Row4[], tries = SHARED, par = tries): Woven {
  const w: Woven = { marks: [], finds: [], points: [], placed: new Array<number>(word.length).fill(-1), near: [], open: [], by: -1, closed: false };
  const known = new Map<string, number>();
  const standing = (c: string): number => w.placed.filter((x, i) => x !== -1 && word[i] === c).length;
  for (const r of rows) {
    if (r.pos !== undefined) {
      if (w.placed[r.pos] === -1) w.placed[r.pos] = BY_LAMP;
      const c = word[r.pos]!;
      known.set(c, Math.max(known.get(c) ?? 0, standing(c)));
      w.marks.push("");
      w.finds.push("");
      w.points.push(0);
      continue;
    }
    const guess = r.word!;
    const marks = marksOf(guess, word);
    const finds = new Array<string>(word.length).fill("-");
    let points = 0;
    for (const c of new Set(guess)) {
      const at = [...guess].flatMap((x, i) => (x === c ? [i] : []));
      const shown = at.filter((i) => marks[i] !== "-").length;
      let fresh = Math.max(0, shown - (known.get(c) ?? 0));
      for (const i of at) {
        if (marks[i] === "y" && fresh > 0) {
          fresh--;
          finds[i] = "n";
          points += WORTH.near;
        } else if (marks[i] === "g" && w.placed[i] === -1) {
          w.placed[i] = r.by;
          finds[i] = "p";
          points += WORTH.place;
        }
      }
      known.set(c, Math.max(known.get(c) ?? 0, shown, standing(c)));
    }
    finds.forEach((x, i) => { if (x === "n") w.near.push({ letter: guess[i]!, by: r.by }); });
    if (guess === word) {
      w.by = r.by;
      if (w.points.length < par) points += WORTH.word;
    }
    w.marks.push(marks);
    w.finds.push(finds.join(""));
    w.points.push(points);
  }
  // Which of the letters found without a place still wait for one: the ones found first are the first to be placed.
  for (const [c, n] of known) {
    const left = n - standing(c);
    if (left > 0) w.open.push(...w.near.filter((x) => x.letter === c).slice(-left));
  }
  w.open.sort((a, b) => w.near.indexOf(a) - w.near.indexOf(b));
  w.closed = w.by >= 0 || rows.length >= tries;
  return w;
}

/** The everyday words that agree with everything these rows tell of the hidden word. */
function fitting(word: string, rows: readonly Row4[]): string[] {
  const told = rows.map((r) => (r.word !== undefined ? marksOf(r.word, word) : ""));
  const fits = answersOf(word.length).filter((a) => rows.every((r, i) => (r.word !== undefined ? marksOf(r.word, a) === told[i] : a[r.pos!] === word[r.pos!])));
  return fits.includes(word) ? fits : [...fits, word]; // a game from before the list was made anew may look for a word that is not in it any more
}

/** [turns]: everybody's app knows the game as it is today: words of four to six letters, and with several people one guesses at a time. [before]: what must not come again. */
export function newWords4(seats: number, rng: RNG | null | undefined, twist = true, turns = false, before?: Before): Game {
  const r = rngOrDefault(rng);
  const words = drawWords(r, turns ? drawLengths(r, CLOTHS, before ?? { met: [] }) : FIVES, before);
  const each = <T>(v: () => T): T[] => Array.from({ length: seats }, v);
  const inTurn = turns && seats > 1;
  return new Words4Game(
    {
      seats, tries: rowsFor(seats, inTurn), ...(inTurn ? { turns: { seat: 0, first: 0, nth: 0 } } : {}), twist, words, rows: Array.from({ length: CLOTHS }, () => []), fit: words.map((w) => answersOf(w.length).length),
      at: 0, stopped: each(() => false), out: each(() => false), plans: each(() => null), over: false,
    },
    r,
  );
}

/** Four to six letters. A game that runs may hold words that the list of today does not have any more. */
const spelt = (w: unknown): w is string => typeof w === "string" && /^[a-z]{4,6}$/.test(w);

/** Whether everything in a snapshot fits together, so that a damaged one can neither crash nor stop a table. */
function sound(s: Words4State): boolean {
  if (typeof s !== "object" || s === null || !isInt(s.seats) || s.seats < 1 || s.seats > MOST_SEATS || typeof s.twist !== "boolean" || typeof s.over !== "boolean") return false;
  if (!Array.isArray(s.words) || s.words.length !== CLOTHS || new Set(s.words).size !== CLOTHS || !s.words.every(spelt)) return false;
  if (!isBoolArray(s.stopped) || !isBoolArray(s.out) || s.stopped.length !== s.seats || s.out.length !== s.seats) return false;
  if (!isIntArray(s.fit) || s.fit.length !== CLOTHS || !isInt(s.at) || s.at < 0 || s.at >= CLOTHS) return false;
  if (s.tries !== undefined && (!isInt(s.tries) || s.tries < 5 || s.tries > 20)) return false;
  const t = s.turns;
  if (t !== undefined && (typeof t !== "object" || t === null || s.seats < 2 || ![t.seat, t.first].every((x) => isInt(x) && x >= 0 && x < s.seats) || !isInt(t.nth) || t.nth < 0 || (!s.over && s.stopped[t.seat]!))) return false;
  const tries = triesOf(s);
  const cloth = (rows: unknown, k: number): boolean =>
    Array.isArray(rows) && rows.length <= tries && rows.every((r: Row4, i) =>
      typeof r === "object" && r !== null && isInt(r.by) && r.by >= 0 && r.by < s.seats &&
      (r.word !== undefined
        ? spelt(r.word) && r.word.length === s.words[k]!.length && r.pos === undefined && (r.word !== s.words[k] || i === rows.length - 1) && !rows.slice(0, i).some((x: Row4) => x.word === r.word)
        : isInt(r.pos) && r.pos >= 0 && r.pos < s.words[k]!.length && i < tries - 1));
  if (!Array.isArray(s.rows) || s.rows.length !== CLOTHS || !s.rows.every(cloth)) return false;
  // One after the other: every word before this one is done, and nothing was guessed at a later one.
  if (!s.rows.every((rows, k) => (k < s.at ? weave(s.words[k]!, rows, tries).closed : k === s.at || rows.length === 0))) return false;
  if (!Array.isArray(s.plans) || s.plans.length !== s.seats || !s.plans.every((p) => p === null || spelt(p))) return false;
  if (s.over !== finished(s)) return false;
  return s.over ? JSON.stringify(s.result) === JSON.stringify(resultOf(s)) : s.result === undefined;
}

export function restoreWords4(snapshot: string, rng: RNG | null | undefined): Game {
  const s = JSON.parse(snapshot) as Words4State;
  if (!sound(s)) throw new Error("words4 snapshot: invalid state");
  return new Words4Game(s, rngOrDefault(rng));
}

/** The last word is found or closed, everybody has stopped, or nobody is left to play against (who came alone plays against nobody). */
function finished(s: Words4State): boolean {
  return (s.seats > 1 && s.out.filter((x) => !x).length < 2) || !s.stopped.includes(false) || (s.at === CLOTHS - 1 && weave(s.words[s.at]!, s.rows[s.at]!, triesOf(s)).closed);
}

export interface Tally { words: number; placed: number; letters: number; points: number }

/** What each person has found, over all four words. */
export function tally(s: Words4State): Tally[] {
  const t = s.stopped.map(() => ({ words: 0, placed: 0, letters: 0, points: 0 }));
  s.words.forEach((word, k) => {
    const w = weave(word, s.rows[k]!, triesOf(s), parOf(s));
    t.forEach((x, i) => {
      x.words += w.by === i ? 1 : 0;
      x.placed += w.placed.filter((p) => p === i).length;
      x.letters += w.near.filter((n) => n.by === i).length;
      x.points += s.rows[k]!.reduce((n, r, at) => n + (r.by === i ? w.points[at]! : 0), 0);
    });
  });
  return t;
}

/**
 * More points win; with the same, more whole words; still the same, all of those. Who left has lost. Nothing found by anybody is a draw.
 * Alone it is won with all four words, each within its six rows, as the one word is.
 */
function resultOf(s: Words4State): Result {
  const t = tally(s);
  if (s.seats === 1) {
    const all = !s.out[0] && s.words.every((word, k) => weave(word, s.rows[k]!).by === 0 && s.rows[k]!.length <= PAR);
    return { winner: all ? 0 : -1, ranks: [0], scores: [t[0]!.points], places: [1], winners: all ? [0] : [] };
  }
  const worth = (i: number): number => (s.out[i] ? -1 : t[i]!.points * 10 + t[i]!.words);
  const ranks = t.map((_, i) => i).sort((a, b) => worth(b) - worth(a) || a - b);
  const places = t.map((_, i) => 1 + ranks.filter((x) => worth(x) > worth(i)).length);
  const top = ranks.filter((i) => places[i] === 1 && !s.out[i]);
  const winners = top.length > 1 && t[top[0]!]!.points === 0 ? [] : top;
  return { winner: winners[0] ?? -1, ranks, scores: t.map((x) => x.points), places, winners };
}

export class Words4Game implements Game {
  readonly s: Words4State;
  /** A guess is somebody's own: nobody's turn is ever played by the app. */
  readonly own = true;
  /** All who may guess now, where they guess at the same time; not there where one follows the other. */
  readonly waiting?: () => number[];
  private readonly rng: RNG;
  private readonly tries: number;

  constructor(s: Words4State, rng: RNG) {
    this.s = s;
    this.tries = triesOf(s);
    this.rng = rng;
    if (!s.turns) this.waiting = () => this.still();
  }

  still(): number[] {
    return this.s.over ? [] : this.s.stopped.flatMap((d, i) => (d ? [] : [i]));
  }
  turn(): number {
    return this.s.over ? -1 : this.s.turns?.seat ?? this.still()[0] ?? -1;
  }
  nth(): number {
    return this.s.over ? -1 : this.s.turns?.nth ?? -1;
  }
  /** Who comes after [seat], round the table: whoever has stopped or left is passed over. The last one left comes after themselves. */
  private after(seat: number): number {
    for (let i = 1; i <= this.s.seats; i++) if (!this.s.stopped[(seat + i) % this.s.seats]) return (seat + i) % this.s.seats;
    return seat;
  }
  private hand(to: number): void {
    const t = this.s.turns!;
    t.seat = to;
    t.nth++;
  }
  result(): Result | null {
    return this.s.result ? structuredClone(this.s.result) : null;
  }
  snapshot(): string {
    return JSON.stringify(this.s);
  }

  private woven(k: number): Woven {
    return weave(this.s.words[k]!, this.s.rows[k]!, this.tries, parOf(this.s));
  }
  /** This seat has not stopped, and the word on the table is still open. */
  private looks(seat: number): boolean {
    return !this.s.over && this.s.stopped[seat] === false && !this.settling();
  }
  /** This seat may guess now. */
  private plays(seat: number): boolean {
    return this.looks(seat) && (!this.s.turns || this.s.turns.seat === seat);
  }
  /** The lamp shows one letter on the common rows, once for each person (alone: once for each word), and never takes a last row. */
  private lamp(seat: number, w = this.woven(this.s.at)): boolean {
    const s = this.s;
    return s.twist && this.plays(seat) && !w.closed && s.rows[s.at]!.length < this.tries - 1 && w.placed.includes(-1) && !s.rows.some((a, k) => (s.seats > 1 || k === s.at) && a.some((r) => r.pos !== undefined && r.by === seat));
  }

  // ---- the moment between two words

  /** The word on the table is done and the next one has not begun: nobody guesses until all have seen it. */
  settling(): boolean {
    return !this.s.over && this.woven(this.s.at).closed;
  }
  /** How long that moment is, in units of the usual one (1.9 s): the phones show how a found word is made whole and what it brought (about 5 s), and for one that nobody found the word itself. */
  moments(): number {
    return this.woven(this.s.at).by >= 0 ? 2.7 : 2.2;
  }
  /** The next word begins. Where one follows the other, somebody else begins it. */
  settle(): GameEvent[] {
    if (!this.settling()) return [];
    this.s.at++;
    if (this.s.turns) this.hand((this.s.turns.first = this.after(this.s.turns.first)));
    this.s.plans = this.s.plans.map(() => null);
    return [{ type: "next", seat: -1, data: { cloth: this.s.at } }];
  }

  apply(seat: number, raw: string | null | undefined): GameEvent[] {
    const s = this.s;
    if (s.over) throw ErrOver;
    const o = parseObject(raw);
    const type = getString(o, "type");
    if (type !== "guess" && type !== "lamp" && type !== "stop") throw ErrBadAction;
    const k = getOptInt(o, "cloth");
    const word = getString(o, "word").toLowerCase();
    if (seat < 0 || seat >= s.seats || s.stopped[seat] !== false) throw ErrNotYourTurn;
    if (type !== "stop" && s.turns && s.turns.seat !== seat) throw ErrNotYourTurn; // also a guess that came after its time, or a second one
    const ev: GameEvent[] = [];
    if (type === "stop") {
      s.stopped[seat] = true;
      s.plans[seat] = null;
      ev.push({ type: "stopped", seat });
      this.close(ev);
      this.passOver(seat);
      return ev;
    }
    if (k === undefined || k < 0 || k >= CLOTHS) throw ErrBadAction;
    if (type === "guess" && (!spelt(word) || word.length !== s.words[k]!.length)) throw ErrBadAction;
    if (k > s.at) throw ErrIllegal; // its turn has not come
    const before = this.woven(k);
    if (before.closed) throw ErrClosed; // a guess that was on its way when somebody else found the word
    const rows = s.rows[k]!;
    if (type === "lamp") {
      if (!this.lamp(seat, before)) throw ErrIllegal;
      const dark = before.placed.flatMap((x, i) => (x === -1 ? [i] : []));
      const pos = dark[pick(this.rng, dark.length)]!;
      rows.push({ by: seat, pos });
      ev.push({ type: "lamp", seat, data: { cloth: k, row: rows.length - 1, pos } });
    } else {
      if (!isWord(word)) throw ErrUnknownWord;
      if (rows.some((r) => r.word === word)) throw ErrTried;
      rows.push({ by: seat, word });
      s.plans[seat] = null;
      const w = this.woven(k);
      const i = rows.length - 1;
      ev.push({ type: "guess", seat, data: { cloth: k, row: i, marks: w.marks[i], finds: w.finds[i], points: w.points[i] } });
      if (w.by >= 0) ev.push({ type: "word", seat, data: { cloth: k, used: rows.length } });
      else if (w.closed) ev.push({ type: "closed", seat, data: { cloth: k } });
      else if (s.turns) this.hand(this.after(seat)); // a word that counts ends the turn at once; the lamp does not
    }
    s.fit[k] = fitting(s.words[k]!, rows).length;
    this.close(ev);
    return ev;
  }

  forfeit(seat: number): GameEvent[] {
    const s = this.s;
    if (s.over || !isInt(seat) || seat < 0 || seat >= s.seats || s.out[seat] || s.stopped[seat]) return []; // who has stopped has nothing left to give up
    s.out[seat] = s.stopped[seat] = true;
    const ev: GameEvent[] = [{ type: "forfeit", seat }];
    this.close(ev);
    this.passOver(seat);
    return ev;
  }

  /** Whoever had the turn and has stopped or left hands it on. */
  private passOver(seat: number): void {
    if (!this.s.over && this.s.turns?.seat === seat) this.hand(this.after(seat));
  }

  /** The time is up, and nothing was sent: nothing is written. The turn passes; where all guess at once, their time begins anew. */
  late(seat: number): GameEvent[] {
    if (this.s.over) throw ErrOver;
    if (!this.plays(seat)) throw ErrNotYourTurn;
    if (!this.s.turns) return [];
    this.hand(this.after(seat));
    return [{ type: "passed", seat, data: { to: this.s.turns.seat } }];
  }

  private close(ev: GameEvent[]): void {
    const s = this.s;
    if (!finished(s)) return;
    s.over = true;
    s.plans = s.plans.map(() => null);
    s.result = resultOf(s);
    ev.push({ type: "gameOver", seat: s.result.winner, data: { ranks: s.result.ranks.slice() } });
  }

  // ---- computer players

  /** In moments of the service (0.9 s): how long a computer player thinks before it types, never the same. On its own turn all wait for it. */
  pace(): number {
    return this.s.turns ? 2 + pick(this.rng, 4) : 13 + pick(this.rng, 13);
  }

  private planned(seat: number): string | null {
    const p = this.s.plans[seat] ?? null;
    return p !== null && isWord(p) && p.length === this.s.words[this.s.at]!.length && !this.s.rows[this.s.at]!.some((r) => r.word === p) ? p : null;
  }

  /** The largest number that letters on their way have at this table. */
  drafts(): number {
    return this.s.words.every((w) => w.length === 5) ? DRAFTS : WIDE;
  }
  private draft(word: string): number {
    return draftOf(this.s.at, word, this.drafts() === WIDE ? 6 : 5);
  }

  /** A computer player starts to type: what it will guess, as the number that the phones show letter by letter. Null: it types already, or nothing can be guessed now. */
  prepare(seat: number): number | null {
    if (!this.plays(seat) || this.planned(seat) !== null) return null;
    const p = this.think();
    this.s.plans[seat] = p;
    return this.draft(p);
  }

  /** What a computer player is typing right now, for a phone that comes to the table meanwhile. */
  typing(seat: number): number | null {
    const p = this.plays(seat) ? this.planned(seat) : null;
    return p !== null ? this.draft(p) : null;
  }

  /** A guess of a computer player: one time in three it remembers only the letters in their place. */
  private think(): string {
    const s = this.s;
    const word = s.words[s.at]!;
    const rows = s.rows[s.at]!;
    const w = this.woven(s.at);
    const all = answersOf(word.length);
    const sloppy = rows.length > 0 && pick(this.rng, 3) === 0;
    const tried = new Set(rows.map((r) => r.word));
    const good = (sloppy ? all.filter((a) => w.placed.every((p, i) => p === -1 || a[i] === word[i])) : fitting(word, rows)).filter((a) => !tried.has(a));
    const from = good.length > 0 ? good : all.filter((a) => !tried.has(a));
    return from[pick(this.rng, from.length)]!;
  }

  /** What a computer player guesses. For a person whose time is up ([late]) there is nothing: nobody guesses for them. */
  auto(seat: number, late = false): string | null {
    if (late || !this.plays(seat)) return null;
    return JSON.stringify({ type: "guess", cloth: this.s.at, word: this.planned(seat) ?? this.think() });
  }

  secrets(): string[] {
    return this.s.words.slice();
  }
  sum(): { played: { word: string; found: boolean }[]; typed: { seat: number; word: string }[] } {
    const s = this.s;
    return {
      played: s.words.flatMap((word, k) => { const w = this.woven(k); return w.by >= 0 || w.closed ? [{ word, found: w.by >= 0 }] : []; }),
      typed: s.rows.flat().flatMap((r) => (r.word !== undefined ? [{ seat: r.by, word: r.word }] : [])),
    };
  }
  /** The words this seat has been shown by now: every one that is done, and all of them at the end. Whoever has left saw no more. */
  told(seat: number): string[] {
    const s = this.s;
    return s.over ? (s.out[seat] ? [] : s.words.slice()) : s.words.slice(0, s.at + (this.settling() ? 1 : 0));
  }

  legal(seat: number): Record<string, unknown>[] {
    if (this.s.over || this.s.stopped[seat] !== false) return [];
    const open = this.plays(seat); // stopping is possible at any time
    return [...(open ? [entry("guess", "cloth", this.s.at)] : []), ...(open && this.lamp(seat) ? [entry("lamp", "cloth", this.s.at)] : []), entry("stop")];
  }

  /** The same for everybody at the table: the rows are common. A word is told once it is found or closed, and all of them at the end. */
  view(seat: number): Record<string, unknown> {
    const s = this.s;
    const t = tally(s);
    const between = this.settling();
    return {
      kind: "words4", turn: s.over ? -1 : !s.turns && s.stopped[seat] === false ? seat : this.turn(), ...(s.turns ? { nth: s.turns.nth, first: s.turns.first } : {}), phase: s.over ? "over" : between ? "between" : "play", seat, twist: s.twist, tries: this.tries, ...(s.seats === 1 ? { par: PAR } : {}), worth: { ...WORTH }, at: s.at, letters: s.words.map((w) => w.length),
      cloths: s.words.map((word, k) => {
        const w = this.woven(k);
        const told = w.closed || s.over;
        return {
          state: w.by >= 0 ? "found" : w.closed ? "closed" : s.over ? "left" : k > s.at ? "coming" : "open",
          by: w.by,
          rows: s.rows[k]!.map((r, i) => (r.word !== undefined ? { by: r.by, word: r.word, marks: w.marks[i], finds: w.finds[i], points: w.points[i] } : { by: r.by, pos: r.pos, letter: word[r.pos!] })),
          // each place: its letter once it is known, and who found it (-1 nobody, -2 the lamp)
          places: w.placed.map((by, i) => ({ letter: by !== -1 || told ? word[i] : "", by })),
          near: w.open.map((n) => ({ ...n })),
          ...(told ? { answer: word } : {}),
          ...(k === s.at && s.twist && this.looks(seat) ? { fit: s.fit[k], lamp: this.lamp(seat, w) } : {}),
        };
      }),
      players: t.map((x, i) => ({ seat: i, out: s.out[i]!, done: s.stopped[i]!, ...x })),
      legal: this.legal(seat),
      result: this.result(),
    };
  }
}
