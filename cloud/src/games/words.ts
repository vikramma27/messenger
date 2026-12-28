// Hushword: one hidden five-letter word, everybody guesses it at the same time on their own eight rows.
// Six guesses are the game; the seventh and the eighth are extra time: the word can still be found, but that is no win.
import { entry, getString, isBoolArray, isInt, isIntArray, parseObject, pick, rngOrDefault } from "./common.ts";
import { ErrBadAction, ErrIllegal, ErrNotYourTurn, ErrOver, ErrUnknownWord } from "./types.ts";
import type { Game, GameEvent, Result, RNG } from "./types.ts";
import { answersOf, drawWords, isWord, marksOf, type Before } from "./wordstock.ts";

export { isWord, marksOf };
export const TRIES = 8;
export const PAR = 6;
const LEN = 5;
export const answers: readonly string[] = answersOf(LEN);

/** A guess with its colours, or a letter that the lamp showed. Both take one of the eight rows. */
export interface Row {
  word?: string;
  marks?: string;
  pos?: number;
  letter?: string;
}

const fits = (w: string, rows: readonly Row[]): boolean =>
  rows.every((r) => (r.word !== undefined ? marksOf(r.word, w) === r.marks : w[r.pos!] === r.letter));

export interface WordsState {
  seats: number;
  twist: boolean;
  word: string;
  rows: Row[][];
  done: boolean[];
  found: boolean[];
  out: boolean[];
  fit: number[]; // how many everyday words still fit what each seat knows
  over: boolean;
  result?: Result;
}

export function newWords(seats: number, rng: RNG | null | undefined, twist = true, before?: Before): Game {
  const r = rngOrDefault(rng);
  const each = <T>(v: () => T): T[] => Array.from({ length: seats }, v);
  return new WordsGame(
    {
      seats, twist, word: drawWords(r, [LEN], before)[0]!, rows: each(() => []), done: each(() => false), found: each(() => false),
      out: each(() => false), fit: each(() => answers.length), over: false,
    },
    r,
  );
}

export function restoreWords(snapshot: string, rng: RNG | null | undefined): Game {
  const s = JSON.parse(snapshot) as WordsState;
  const okRow = (r: Row): boolean =>
    typeof r === "object" && r !== null &&
    (r.word !== undefined
      ? typeof r.word === "string" && r.word.length === LEN && typeof r.marks === "string" && r.marks === marksOf(r.word, s.word)
      : isInt(r.pos) && r.pos >= 0 && r.pos < LEN && r.letter === s.word[r.pos]);
  if (
    typeof s !== "object" || s === null || !isInt(s.seats) || s.seats < 1 || s.seats > 6 || typeof s.twist !== "boolean" ||
    typeof s.word !== "string" || s.word.length !== LEN || typeof s.over !== "boolean" || s.over !== !!s.result ||
    ![s.done, s.found, s.out].every((a) => isBoolArray(a) && a.length === s.seats) || !isIntArray(s.fit) || s.fit.length !== s.seats ||
    !Array.isArray(s.rows) || s.rows.length !== s.seats || !s.rows.every((a) => Array.isArray(a) && a.length <= TRIES && a.every(okRow))
  ) throw new Error("words snapshot: invalid state");
  return new WordsGame(s, rngOrDefault(rng));
}

export class WordsGame implements Game {
  readonly s: WordsState;
  /** A guess is somebody's own: nobody's is ever made by the app. */
  readonly own = true;
  private readonly rng: RNG;

  constructor(s: WordsState, rng: RNG) {
    this.s = s;
    this.rng = rng;
  }

  readonly waiting = (): number[] => this.still();
  still(): number[] {
    return this.s.over ? [] : this.s.done.flatMap((d, i) => (d ? [] : [i]));
  }

  turn(): number {
    return this.still()[0] ?? -1;
  }

  result(): Result | null {
    return this.s.result ? structuredClone(this.s.result) : null;
  }

  snapshot(): string {
    return JSON.stringify(this.s);
  }

  /** Places whose letter this seat does not know yet. */
  private dark(seat: number): number[] {
    const s = this.s;
    return [0, 1, 2, 3, 4].filter((i) => !s.rows[seat]!.some((r) => r.marks?.[i] === "g" || r.pos === i));
  }

  /** The lamp shows one letter, once, and never takes the last row. */
  private lamp(seat: number): boolean {
    const rows = this.s.rows[seat]!;
    return this.s.twist && !this.s.done[seat] && rows.length < TRIES - 1 && !rows.some((r) => r.pos !== undefined) && this.dark(seat).length > 0;
  }

  apply(seat: number, raw: string | null | undefined): GameEvent[] {
    const s = this.s;
    if (s.over) throw ErrOver;
    const o = parseObject(raw);
    const type = getString(o, "type");
    const word = getString(o, "word").toLowerCase();
    if (type !== "guess" && type !== "lamp" && type !== "stop") throw ErrBadAction;
    if (seat < 0 || seat >= s.seats || s.done[seat]) throw ErrNotYourTurn;
    const rows = s.rows[seat]!;
    const ev: GameEvent[] = [];
    if (type === "stop") {
      s.done[seat] = true;
      ev.push({ type: "stopped", seat });
    } else if (type === "lamp") {
      if (!this.lamp(seat)) throw ErrIllegal;
      const dark = this.dark(seat);
      const pos = dark[pick(this.rng, dark.length)]!;
      rows.push({ pos, letter: s.word[pos]! });
      ev.push({ type: "lamp", seat, data: { row: rows.length - 1 } }); // the letter is only in this seat's own view
    } else {
      if (!/^[a-z]{5}$/.test(word)) throw ErrBadAction;
      if (!isWord(word)) throw ErrUnknownWord;
      if (rows.some((r) => r.word === word)) throw ErrIllegal;
      const marks = marksOf(word, s.word);
      rows.push({ word, marks });
      ev.push({ type: "guess", seat, data: { row: rows.length - 1, marks } });
      if (word === s.word) {
        s.done[seat] = s.found[seat] = true;
        ev.push({ type: "found", seat, data: { used: rows.length } });
      } else if (rows.length === TRIES) {
        s.done[seat] = true;
        ev.push({ type: "missed", seat });
      }
    }
    if (type !== "stop") s.fit[seat] = answers.reduce((n, w) => n + (fits(w, rows) ? 1 : 0), 0);
    this.close(ev);
    return ev;
  }

  forfeit(seat: number): GameEvent[] {
    const s = this.s;
    if (s.over || seat < 0 || seat >= s.seats || s.out[seat]) return [];
    if (s.done[seat]) return []; // nothing left to give up: who has found the word (or used every row) keeps the place
    s.out[seat] = s.done[seat] = true;
    const ev: GameEvent[] = [{ type: "forfeit", seat }];
    this.close(ev);
    return ev;
  }

  /** The table is finished when nobody can guess any more. The same number of rows shares the place. */
  private close(ev: GameEvent[]): void {
    const s = this.s;
    if (s.done.includes(false)) return;
    const worth = (i: number): number => (s.out[i] ? 100 : s.found[i] ? s.rows[i]!.length : 50);
    const ranks = Array.from({ length: s.seats }, (_, i) => i).sort((a, b) => worth(a) - worth(b) || a - b);
    const places = Array.from({ length: s.seats }, (_, i) => 1 + ranks.filter((x) => worth(x) < worth(i)).length);
    const winners = worth(ranks[0]!) <= PAR ? ranks.filter((i) => places[i] === 1) : [];
    s.over = true;
    s.result = { winner: winners[0] ?? -1, ranks, places, winners };
    ev.push({ type: "gameOver", seat: s.result.winner, data: { ranks: ranks.slice() } });
  }

  /** Somebody's time is up: nothing is written, and it begins anew. */
  late(seat: number): GameEvent[] {
    if (this.s.over) throw ErrOver;
    if (this.s.done[seat] !== false) throw ErrNotYourTurn;
    return [];
  }

  /** A computer player guesses a word that fits, but now and then remembers only the letters in place. For a person ([late]) nobody guesses. */
  auto(seat: number, late = false): string | null {
    const s = this.s;
    if (late || s.over || s.done[seat] !== false) return null;
    const rows = s.rows[seat]!;
    const sloppy = rows.length > 0 && pick(this.rng, 3) === 0;
    const fresh = answers.filter((w) => !rows.some((r) => r.word === w));
    const good = fresh.filter((w) => (sloppy ? rows.every((r) => [...w].every((c, i) => r.marks?.[i] !== "g" || r.word![i] === c)) : fits(w, rows)));
    const from = good.length > 0 ? good : fresh;
    return JSON.stringify({ type: "guess", word: from[pick(this.rng, from.length)]! });
  }

  secrets(): string[] {
    return [this.s.word];
  }
  sum(): { played: { word: string; found: boolean }[]; typed: { seat: number; word: string }[] } {
    const s = this.s;
    return { played: [{ word: s.word, found: s.found.includes(true) }], typed: s.rows.flatMap((rows, seat) => rows.flatMap((r) => (r.word !== undefined ? [{ seat, word: r.word }] : []))) };
  }
  /** The word, for a seat that has been shown it: whoever has nothing left to guess, and everybody who stayed at the end. */
  told(seat: number): string[] {
    const s = this.s;
    return !s.out[seat] && (s.over || s.done[seat]) ? [s.word] : [];
  }

  legal(seat: number): Record<string, unknown>[] {
    if (this.s.over || this.s.done[seat] !== false) return [];
    return [entry("guess"), ...(this.lamp(seat) ? [entry("lamp")] : []), entry("stop")];
  }

  /** Others' words and letters, and the answer, are shown only to a seat that has nothing left to guess. */
  view(seat: number): Record<string, unknown> {
    const s = this.s;
    const mine = seat >= 0 && seat < s.seats;
    const guessing = mine && !s.done[seat] && !s.over;
    const open = s.over || (mine && !guessing && !s.out[seat]);
    const v: Record<string, unknown> = {
      kind: "words", turn: guessing ? seat : s.over ? -1 : this.turn(), phase: s.over ? "over" : "play", seat, twist: s.twist, tries: TRIES, par: PAR,
      players: s.rows.map((rows, i) => ({
        seat: i, out: s.out[i]!, done: s.done[i]!, found: s.found[i]!, used: rows.length,
        rows: rows.map((r) => (open || i === seat ? { ...r } : r.word !== undefined ? { marks: r.marks } : { pos: r.pos })),
      })),
      lamp: mine && this.lamp(seat),
      legal: this.legal(seat),
      result: this.result(),
    };
    if (guessing && s.twist) v.fit = s.fit[seat]!;
    if (open) v.answer = s.word;
    return v;
  }
}
