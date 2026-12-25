// Hushword for two: four hidden words lie on the table at once and both guess at all of them, on rows they share.
// A letter, a place and a word count for whoever finds them first. Everything that is counted follows from the rows alone.
// A hidden word is told to nobody (no view, no event, no refusal) before it is found, closed, or the game is over.
import { entry, getOptInt, getString, isBoolArray, isInt, isIntArray, parseObject, pick, rngOrDefault } from "./common.ts";
import { ErrBadAction, ErrClosed, ErrIllegal, ErrNotYourTurn, ErrOver, ErrTried, ErrUnknownWord } from "./types.ts";
import type { Game, GameEvent, Result, RNG } from "./types.ts";
import { answers, isWord, marksOf } from "./words.ts";

export const CLOTHS = 4;
/** The rows of one word, for both together. */
export const SHARED = 7;
const LEN = 5;
/** First to show that a letter is in the word; first to put one in its place; the whole word on top. */
export const WORTH = { near: 1, place: 2, word: 5 } as const;
/** Instead of a seat: the lamp showed this place, and nobody has points for it. */
export const BY_LAMP = -2;
/** Letters on their way travel as one number: the cloth, then five digits of base 27, 0 for a place without a letter. */
const DIGITS = 27 ** LEN;
export const DRAFTS = CLOTHS * DIGITS - 1;
export const draftOf = (cloth: number, word: string): number =>
  cloth * DIGITS + [...word.padEnd(LEN, "`").slice(0, LEN)].reduce((n, c) => n * 27 + (c.charCodeAt(0) - 96), 0);

/** A guess, or a letter that the lamp showed. [by]: whose it is. */
export interface Row4 {
  by: number;
  word?: string;
  pos?: number;
}

export interface Words4State {
  seats: number;
  twist: boolean;
  words: string[];
  rows: Row4[][]; // by cloth
  fit: number[]; // by cloth: how many everyday words still agree with everything its rows tell
  stopped: boolean[];
  out: boolean[];
  plans: ({ cloth: number; word: string } | null)[]; // what a computer player is typing now
  last: number[]; // by seat: the cloth of the last own guess, -1 at first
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
export function weave(word: string, rows: readonly Row4[]): Woven {
  const w: Woven = { marks: [], finds: [], points: [], placed: new Array<number>(LEN).fill(-1), near: [], open: [], by: -1, closed: false };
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
    const finds = new Array<string>(LEN).fill("-");
    let points = 0;
    for (const c of new Set(guess)) {
      const at = [0, 1, 2, 3, 4].filter((i) => guess[i] === c);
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
      points += WORTH.word;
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
  w.closed = w.by >= 0 || rows.length >= SHARED;
  return w;
}

/** The everyday words that agree with everything these rows tell of the hidden word. */
function fitting(word: string, rows: readonly Row4[]): string[] {
  const told = rows.map((r) => (r.word !== undefined ? marksOf(r.word, word) : ""));
  return answers.filter((a) => rows.every((r, i) => (r.word !== undefined ? marksOf(r.word, a) === told[i] : a[r.pos!] === word[r.pos!])));
}

export function newWords4(seats: number, rng: RNG | null | undefined, twist = true): Game {
  const r = rngOrDefault(rng);
  const words = new Set<string>();
  // Four different words. A broken source of chance gives the ones that follow each other, never an endless search.
  for (let at = pick(r, answers.length); words.size < CLOTHS; at = words.has(answers[at]!) ? (at + 1) % answers.length : pick(r, answers.length)) {
    words.add(answers[at]!);
  }
  const each = <T>(v: () => T): T[] => Array.from({ length: seats }, v);
  return new Words4Game(
    {
      seats, twist, words: [...words], rows: Array.from({ length: CLOTHS }, () => []), fit: new Array<number>(CLOTHS).fill(answers.length),
      stopped: each(() => false), out: each(() => false), plans: each(() => null), last: each(() => -1), over: false,
    },
    r,
  );
}

/** Whether everything in a snapshot fits together, so that a damaged one can neither crash nor stop a table. */
function sound(s: Words4State): boolean {
  if (typeof s !== "object" || s === null || s.seats !== 2 || typeof s.twist !== "boolean" || typeof s.over !== "boolean") return false;
  if (!Array.isArray(s.words) || s.words.length !== CLOTHS || new Set(s.words).size !== CLOTHS || !s.words.every((w) => typeof w === "string" && isWord(w))) return false;
  if (!isBoolArray(s.stopped) || !isBoolArray(s.out) || s.stopped.length !== 2 || s.out.length !== 2) return false;
  if (!isIntArray(s.fit) || s.fit.length !== CLOTHS || !isIntArray(s.last) || s.last.length !== 2 || s.last.some((k) => k < -1 || k >= CLOTHS)) return false;
  const seat = (x: unknown): boolean => x === 0 || x === 1;
  const cloth = (rows: unknown, k: number): boolean =>
    Array.isArray(rows) && rows.length <= SHARED && rows.every((r: Row4, i) =>
      typeof r === "object" && r !== null && seat(r.by) &&
      (r.word !== undefined
        ? typeof r.word === "string" && isWord(r.word) && r.pos === undefined && (r.word !== s.words[k] || i === rows.length - 1) && !rows.slice(0, i).some((x: Row4) => x.word === r.word)
        : isInt(r.pos) && r.pos >= 0 && r.pos < LEN && i < SHARED - 1));
  if (!Array.isArray(s.rows) || s.rows.length !== CLOTHS || !s.rows.every(cloth)) return false;
  const plan = (p: unknown): boolean => {
    if (p === null) return true;
    const x = p as { cloth: number; word: string };
    return typeof x === "object" && isInt(x.cloth) && x.cloth >= 0 && x.cloth < CLOTHS && typeof x.word === "string" && isWord(x.word);
  };
  if (!Array.isArray(s.plans) || s.plans.length !== 2 || !s.plans.every(plan)) return false;
  if (s.over !== finished(s)) return false;
  return s.over ? JSON.stringify(s.result) === JSON.stringify(resultOf(s)) : s.result === undefined;
}

export function restoreWords4(snapshot: string, rng: RNG | null | undefined): Game {
  const s = JSON.parse(snapshot) as Words4State;
  if (!sound(s)) throw new Error("words4 snapshot: invalid state");
  return new Words4Game(s, rngOrDefault(rng));
}

/** Every word is found or closed, both have stopped, or somebody left while still playing. */
function finished(s: Words4State): boolean {
  return s.out.includes(true) || !s.stopped.includes(false) || s.words.every((w, k) => weave(w, s.rows[k]!).closed);
}

export interface Tally { words: number; placed: number; letters: number; points: number }

/** What each person has found, over all four words. */
export function tally(s: Words4State): Tally[] {
  const t = s.stopped.map(() => ({ words: 0, placed: 0, letters: 0, points: 0 }));
  s.words.forEach((word, k) => {
    const w = weave(word, s.rows[k]!);
    t.forEach((x, i) => {
      x.words += w.by === i ? 1 : 0;
      x.placed += w.placed.filter((p) => p === i).length;
      x.letters += w.near.filter((n) => n.by === i).length;
    });
  });
  for (const x of t) x.points = x.letters * WORTH.near + x.placed * WORTH.place + x.words * WORTH.word;
  return t;
}

/** More points win; with the same, more whole words; still the same, both. Who left has lost. Nothing found by anybody is a draw. */
function resultOf(s: Words4State): Result {
  const t = tally(s);
  const worth = (i: number): number => (s.out[i] ? -1 : t[i]!.points * 10 + t[i]!.words);
  const ranks = [0, 1].sort((a, b) => worth(b) - worth(a) || a - b);
  const places = [0, 1].map((i) => 1 + ranks.filter((x) => worth(x) > worth(i)).length);
  const top = ranks.filter((i) => places[i] === 1 && !s.out[i]);
  const winners = top.length === 2 && t[0]!.points === 0 ? [] : top;
  return { winner: winners[0] ?? -1, ranks, scores: t.map((x) => x.points), places, winners };
}

export class Words4Game implements Game {
  readonly s: Words4State;
  /** Both guess on the same rows: what the app guesses for somebody who is away is taken from the other. */
  readonly shared = true;
  private readonly rng: RNG;

  constructor(s: Words4State, rng: RNG) {
    this.s = s;
    this.rng = rng;
  }

  waiting(): number[] {
    return this.s.over ? [] : this.s.stopped.flatMap((d, i) => (d ? [] : [i]));
  }
  turn(): number {
    return this.waiting()[0] ?? -1;
  }
  result(): Result | null {
    return this.s.result ? structuredClone(this.s.result) : null;
  }
  snapshot(): string {
    return JSON.stringify(this.s);
  }

  private woven(k: number): Woven {
    return weave(this.s.words[k]!, this.s.rows[k]!);
  }
  private plays(seat: number): boolean {
    return !this.s.over && this.s.stopped[seat] === false;
  }
  private open(): number[] {
    return [0, 1, 2, 3].filter((k) => !this.woven(k).closed);
  }
  /** The lamp shows one letter on the common rows, once for each person, and never takes a last row. */
  private lamp(seat: number, k: number, w = this.woven(k)): boolean {
    const s = this.s;
    return s.twist && this.plays(seat) && !w.closed && s.rows[k]!.length < SHARED - 1 && w.placed.includes(-1) && !s.rows.some((a) => a.some((r) => r.pos !== undefined && r.by === seat));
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
    const ev: GameEvent[] = [];
    if (type === "stop") {
      s.stopped[seat] = true;
      s.plans[seat] = null;
      ev.push({ type: "stopped", seat });
      this.close(ev);
      return ev;
    }
    if (k === undefined || k < 0 || k >= CLOTHS) throw ErrBadAction;
    if (type === "guess" && !/^[a-z]{5}$/.test(word)) throw ErrBadAction;
    const before = this.woven(k);
    if (before.closed) throw ErrClosed;
    const rows = s.rows[k]!;
    if (type === "lamp") {
      if (!this.lamp(seat, k, before)) throw ErrIllegal;
      const dark = before.placed.flatMap((x, i) => (x === -1 ? [i] : []));
      const pos = dark[pick(this.rng, dark.length)]!;
      rows.push({ by: seat, pos });
      ev.push({ type: "lamp", seat, data: { cloth: k, row: rows.length - 1, pos } });
    } else {
      if (!isWord(word)) throw ErrUnknownWord;
      if (rows.some((r) => r.word === word)) throw ErrTried;
      rows.push({ by: seat, word });
      s.last[seat] = k;
      s.plans[seat] = null;
      const w = this.woven(k);
      const i = rows.length - 1;
      ev.push({ type: "guess", seat, data: { cloth: k, row: i, marks: w.marks[i], finds: w.finds[i], points: w.points[i] } });
      if (w.by >= 0) ev.push({ type: "word", seat, data: { cloth: k, used: rows.length } });
      else if (w.closed) ev.push({ type: "closed", seat, data: { cloth: k } });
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
    return ev;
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

  /** In moments of the service (0.9 s): how long a computer player thinks before it types, never the same. */
  pace(): number {
    return 16 + pick(this.rng, 13);
  }

  private planned(seat: number): { cloth: number; word: string } | null {
    const p = this.s.plans[seat];
    return p && !this.woven(p.cloth).closed && !this.s.rows[p.cloth]!.some((r) => r.word === p.word) ? p : null;
  }

  /** A computer player starts to type: what it will guess, as the number that the phones show letter by letter. Null: it types already. */
  prepare(seat: number): number | null {
    if (!this.plays(seat) || this.planned(seat)) return null;
    const p = this.think(seat);
    this.s.plans[seat] = p;
    return draftOf(p.cloth, p.word);
  }

  /** What a computer player is typing right now, for a phone that comes to the table meanwhile. */
  typing(seat: number): number | null {
    const p = this.plays(seat) ? this.planned(seat) : null;
    return p ? draftOf(p.cloth, p.word) : null;
  }

  /** It likes to stay with its last word, and one time in three it remembers only the letters in their place. */
  private think(seat: number): { cloth: number; word: string } {
    const s = this.s;
    const open = this.open();
    const cloth = open.includes(s.last[seat]!) && pick(this.rng, 5) < 3 ? s.last[seat]! : open[pick(this.rng, open.length)]!;
    const rows = s.rows[cloth]!;
    const w = this.woven(cloth);
    const sloppy = rows.length > 0 && pick(this.rng, 3) === 0;
    const tried = new Set(rows.map((r) => r.word));
    const good = (sloppy ? answers.filter((a) => w.placed.every((p, i) => p === -1 || a[i] === s.words[cloth]![i])) : fitting(s.words[cloth]!, rows)).filter((a) => !tried.has(a));
    const from = good.length > 0 ? good : answers.filter((a) => !tried.has(a));
    return { cloth, word: from[pick(this.rng, from.length)]! };
  }

  /** For a person whose time is up ([late]): any everyday word on the word with the most free rows. It uses nothing of what is known. */
  auto(seat: number, late = false): string | null {
    const s = this.s;
    if (!this.plays(seat)) return null;
    if (!late) return JSON.stringify({ type: "guess", ...(this.planned(seat) ?? this.think(seat)) });
    const cloth = this.open().reduce((a, k) => (s.rows[k]!.length < s.rows[a]!.length ? k : a));
    const fresh = answers.filter((a) => !s.rows[cloth]!.some((r) => r.word === a));
    return JSON.stringify({ type: "guess", cloth, word: fresh[pick(this.rng, fresh.length)]! });
  }

  legal(seat: number): Record<string, unknown>[] {
    if (!this.plays(seat)) return [];
    const open = this.open();
    return [...open.map((k) => entry("guess", "cloth", k)), ...open.filter((k) => this.lamp(seat, k)).map((k) => entry("lamp", "cloth", k)), entry("stop")];
  }

  /** The same for everybody at the table: the rows are common. A word is told once it is found or closed, and all of them at the end. */
  view(seat: number): Record<string, unknown> {
    const s = this.s;
    const t = tally(s);
    const playing = this.plays(seat);
    return {
      kind: "words4", turn: s.over ? -1 : playing ? seat : this.turn(), phase: s.over ? "over" : "play", seat, twist: s.twist, tries: SHARED, worth: { ...WORTH },
      cloths: s.words.map((word, k) => {
        const w = this.woven(k);
        const told = w.closed || s.over;
        return {
          state: w.by >= 0 ? "found" : w.closed ? "closed" : s.over ? "left" : "open",
          by: w.by,
          rows: s.rows[k]!.map((r, i) => (r.word !== undefined ? { by: r.by, word: r.word, marks: w.marks[i], finds: w.finds[i], points: w.points[i] } : { by: r.by, pos: r.pos, letter: word[r.pos!] })),
          // each place: its letter once it is known, and who found it (-1 nobody, -2 the lamp)
          places: w.placed.map((by, i) => ({ letter: by !== -1 || told ? word[i] : "", by })),
          near: w.open.map((n) => ({ ...n })),
          ...(told ? { answer: word } : {}),
          ...(playing && s.twist && !told ? { fit: s.fit[k], lamp: this.lamp(seat, k, w) } : {}),
        };
      }),
      players: t.map((x, i) => ({ seat: i, out: s.out[i]!, done: s.stopped[i]!, ...x })),
      legal: this.legal(seat),
      result: this.result(),
    };
  }
}
