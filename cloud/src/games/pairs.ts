// Twofold: a tray of folded cloths, two of each pattern. Whoever turns two that belong together keeps them and goes on;
// two that differ lie open for a moment, fold back, and the next person has the turn. Most pairs win.
// What lies under a folded cloth is nobody's business: it is in the state and in no view, no event and no list of legal actions.
import { entry, getOptInt, getString, isBoolArray, isInt, isIntArray, parseObject, pick, rngOrDefault, shuffle } from "./common.ts";
import { ErrBadAction, ErrIllegal, ErrNotYourTurn, ErrOver } from "./types.ts";
import type { Game, GameEvent, Result, RNG } from "./types.ts";

/** How many patterns there are; a table plays with half as many of them as it has cloths. */
export const PATTERNS = 24;
/** So many misses in a row at the table bring the draught (twist). */
export const CALM = 3;
/**
 * How many cloths lie on the tray. Thirty would not fit a small phone that lies on its side with places of 44 dp for the finger
 * (292 by 184 dp are left there); twenty-four do.
 */
export const sizeOf = (seats: number): number => (seats <= 2 ? 20 : 24);

export interface PairsState {
  seats: number;
  twist: boolean;
  cards: number[]; // the pattern at each place: never told while it is folded
  found: number[]; // by place: who has it, -1 while it lies on the tray
  open: number[]; // the places turned now, in their order; two of them always differ
  seen: boolean[]; // by place: whether this cloth was ever opened (its crease goes with it)
  turn: number;
  misses: number; // in a row at the table, only with the twist
  tries: number[]; // by seat: how often two were turned
  piles: number[][]; // by seat: the patterns in the order in which they were found
  mind: number[][]; // by seat: the places a computer player there still remembers, the oldest first
  out: boolean[];
  over: boolean;
  result?: Result;
}

export function newPairs(seats: number, rng: RNG | null | undefined, twist = true): Game {
  const r = rngOrDefault(rng);
  const n = sizeOf(seats);
  const all = Array.from({ length: PATTERNS }, (_, i) => i);
  shuffle(all, r);
  const cards = all.slice(0, n / 2).flatMap((p) => [p, p]);
  shuffle(cards, r);
  const each = <T>(v: () => T): T[] => Array.from({ length: seats }, v);
  return new PairsGame(
    {
      seats, twist, cards, found: new Array<number>(n).fill(-1), open: [], seen: new Array<boolean>(n).fill(false), turn: 0, misses: 0,
      tries: each(() => 0), piles: each(() => []), mind: each(() => []), out: each(() => false), over: false,
    },
    r,
  );
}

const distinct = (a: readonly number[]): boolean => new Set(a).size === a.length;

/** Whether everything in a snapshot fits together, so that a damaged one can neither crash nor stop a table. */
function sound(s: PairsState): boolean {
  if (typeof s !== "object" || s === null || !isInt(s.seats) || s.seats < 1 || s.seats > 6 || typeof s.twist !== "boolean" || typeof s.over !== "boolean") return false;
  const n = sizeOf(s.seats);
  const place = (i: number): boolean => i >= 0 && i < n;
  if (!isIntArray(s.cards) || s.cards.length !== n || s.cards.some((p) => p < 0 || p >= PATTERNS || s.cards.filter((x) => x === p).length !== 2)) return false;
  if (!isIntArray(s.found) || s.found.length !== n || s.found.some((x, i) => x < -1 || x >= s.seats || s.found[s.cards.lastIndexOf(s.cards[i]!)] !== x)) return false;
  if (!isBoolArray(s.seen) || s.seen.length !== n || s.found.some((x, i) => x >= 0 && !s.seen[i])) return false;
  if (!isIntArray(s.open) || s.open.length > 2 || !distinct(s.open) || !s.open.every((i) => place(i) && s.found[i] === -1 && s.seen[i])) return false;
  if (s.open.length === 2 && s.cards[s.open[0]!] === s.cards[s.open[1]!]) return false;
  if (!isInt(s.misses) || s.misses < 0 || s.misses >= CALM || (!s.twist && s.misses !== 0)) return false;
  if (!isBoolArray(s.out) || s.out.length !== s.seats || !isInt(s.turn) || s.turn < 0 || s.turn >= s.seats) return false;
  const lists = (a: unknown): a is number[][] => Array.isArray(a) && a.length === s.seats && a.every((x) => isIntArray(x) && distinct(x));
  if (!lists(s.piles) || s.piles.some((p, i) => p.length !== s.found.filter((x) => x === i).length / 2 || p.some((c) => s.found[s.cards.indexOf(c)] !== i))) return false;
  if (!lists(s.mind) || s.mind.some((m) => m.some((i) => !place(i) || s.found[i] !== -1 || !s.seen[i]))) return false;
  if (!isIntArray(s.tries) || s.tries.length !== s.seats || s.tries.some((t, i) => t < s.piles[i]!.length)) return false;
  // It is over exactly when it must be, and the result is the one that follows from the piles.
  if (s.over !== finished(s) || (s.over ? s.open.length > 0 : s.out[s.turn]!)) return false;
  return s.over ? JSON.stringify(s.result) === JSON.stringify(resultOf(s)) : s.result === undefined;
}

export function restorePairs(snapshot: string, rng: RNG | null | undefined): Game {
  const s = JSON.parse(snapshot) as PairsState;
  if (!sound(s)) throw new Error("pairs snapshot: invalid state");
  return new PairsGame(s, rngOrDefault(rng));
}

/** All cloths are found, or only one person is left of several, or the only one has left. */
function finished(s: PairsState): boolean {
  const here = s.out.filter((x) => !x).length;
  return !s.found.includes(-1) || here === 0 || (here === 1 && s.seats > 1);
}

/** Most pairs first; the same number shares the place. Who left keeps the pairs but stands behind everybody who stayed. */
function resultOf(s: PairsState): Result {
  const worth = (i: number): number => s.piles[i]!.length - (s.out[i] ? 100 : 0);
  const ranks = Array.from({ length: s.seats }, (_, i) => i).sort((a, b) => worth(b) - worth(a) || a - b);
  const places = Array.from({ length: s.seats }, (_, i) => 1 + ranks.filter((x) => worth(x) > worth(i)).length);
  const first = ranks.filter((i) => places[i] === 1 && !s.out[i]);
  const winners = first.length === s.seats && s.seats > 1 ? [] : first; // everybody has the same: a draw
  return { winner: winners[0] ?? -1, ranks, scores: s.piles.map((p) => p.length), places, winners };
}

export class PairsGame implements Game {
  readonly s: PairsState;
  private readonly rng: RNG;

  constructor(s: PairsState, rng: RNG) {
    this.s = s;
    this.rng = rng;
  }

  turn(): number {
    return this.s.over ? -1 : this.s.turn;
  }
  result(): Result | null {
    return this.s.result ? structuredClone(this.s.result) : null;
  }
  snapshot(): string {
    return JSON.stringify(this.s);
  }

  /** Two that differ lie open: nobody can do anything until the table has folded them back. */
  settling(): boolean {
    return !this.s.over && this.s.open.length === 2;
  }

  private hidden(): number[] {
    return this.s.found.flatMap((x, i) => (x === -1 && !this.s.open.includes(i) ? [i] : []));
  }

  apply(seat: number, raw: string | null | undefined): GameEvent[] {
    const s = this.s;
    if (s.over) throw ErrOver;
    const o = parseObject(raw);
    const type = getString(o, "type");
    const cell = getOptInt(o, "cell");
    if (type !== "turn" || cell === undefined) throw ErrBadAction;
    if (seat !== s.turn) throw ErrNotYourTurn;
    if (this.settling() || !this.hidden().includes(cell)) throw ErrIllegal;
    const card = s.cards[cell]!;
    s.open.push(cell);
    s.seen[cell] = true;
    this.notice(cell);
    const ev: GameEvent[] = [{ type: "turn", seat, data: { cell, card } }];
    if (s.open.length < 2) return ev;
    s.tries[seat]!++;
    const cells = s.open.slice();
    if (s.cards[cells[0]!] !== card) {
      ev.push({ type: "miss", seat, data: { cells } });
      return ev;
    }
    for (const i of cells) s.found[i] = seat;
    s.open = [];
    s.misses = 0;
    s.piles[seat]!.push(card);
    s.mind = s.mind.map((m) => m.filter((i) => !cells.includes(i)));
    ev.push({ type: "pair", seat, data: { cells, card } });
    this.close(ev);
    return ev;
  }

  /** The two that differ fold back and the next person has the turn; with the twist the third miss in a row brings a draught. */
  settle(): GameEvent[] {
    const s = this.s;
    if (!this.settling()) return [];
    const ev = this.fold();
    if (s.twist && ++s.misses >= CALM) {
      s.misses = 0;
      // Any two, also two of the same pattern: if those were left out, a draught would tell that its two are different ones.
      const h = this.hidden();
      const a = h.splice(pick(this.rng, h.length), 1)[0]!;
      const b = h[pick(this.rng, h.length)]!;
      const swap = <T>(list: T[]): void => { const t = list[a]!; list[a] = list[b]!; list[b] = t; };
      swap(s.cards);
      swap(s.seen);
      // Everybody sees which two change places. A computer player follows them with its eyes too, but loses them one time in four.
      s.mind = s.mind.map((m) => (pick(this.rng, 4) === 0 ? m.filter((i) => i !== a && i !== b) : m.map((i) => (i === a ? b : i === b ? a : i))));
      ev.push({ type: "draught", seat: -1, data: { cells: [a, b].sort((x, y) => x - y) } });
    }
    this.next();
    return ev;
  }

  private fold(): GameEvent[] {
    const cells = this.s.open;
    this.s.open = [];
    return cells.length > 0 ? [{ type: "fold", seat: this.s.turn, data: { cells } }] : [];
  }

  private next(): void {
    const s = this.s;
    for (let k = 1; k <= s.seats; k++) {
      const i = (s.turn + k) % s.seats;
      if (!s.out[i]) { s.turn = i; return; }
    }
  }

  private close(ev: GameEvent[]): void {
    const s = this.s;
    if (!finished(s)) return;
    s.over = true;
    s.result = resultOf(s);
    ev.push({ type: "gameOver", seat: s.result.winner, data: { ranks: s.result.ranks.slice() } });
  }

  forfeit(seat: number): GameEvent[] {
    const s = this.s;
    if (s.over || !isInt(seat) || seat < 0 || seat >= s.seats || s.out[seat]) return [];
    s.out[seat] = true;
    s.mind[seat] = [];
    const ev: GameEvent[] = [{ type: "forfeit", seat }];
    if (finished(s)) {
      ev.push(...this.fold()); // what still lies on the tray stays folded for good
      this.close(ev);
    } else if (s.turn === seat) {
      if (this.settling()) ev.push(...this.settle());
      else { ev.push(...this.fold()); this.next(); }
    }
    return ev;
  }

  // ---- the computer players' memory, like a person's: most of what was shown stays, and the more there is, the more gets lost

  private notice(cell: number): void {
    this.s.mind = this.s.mind.map((m, i) => {
      const list = m.filter((x) => x !== cell);
      if (this.s.out[i]) return list;
      if (pick(this.rng, 4) > 0) list.push(cell);
      if (list.length > 4 && pick(this.rng, 100) < 12 * (list.length - 4)) list.splice(pick(this.rng, Math.ceil(list.length / 2)), 1);
      return list;
    });
  }

  /** A computer player uses what it remembers; for a person whose time is up ([late]) any folded cloth is turned. Neither looks under one. */
  auto(seat: number, late = false): string | null {
    const s = this.s;
    if (s.over || seat !== s.turn || this.settling()) return null;
    const hidden = this.hidden();
    const say = (cell: number): string => JSON.stringify({ type: "turn", cell });
    if (late) return say(hidden[pick(this.rng, hidden.length)]!);
    const known = s.mind[seat]!.filter((i) => hidden.includes(i));
    const first = s.open[0];
    if (first !== undefined) {
      const mate = known.find((i) => s.cards[i] === s.cards[first]);
      if (mate !== undefined) return say(mate);
    } else {
      const one = known.find((i) => known.some((k) => k !== i && s.cards[k] === s.cards[i]));
      if (one !== undefined) return say(one);
    }
    const fresh = hidden.filter((i) => !known.includes(i));
    const from = fresh.length > 0 ? fresh : hidden;
    return say(from[pick(this.rng, from.length)]!);
  }

  legal(seat: number): Record<string, unknown>[] {
    return this.s.over || seat !== this.s.turn || this.settling() ? [] : this.hidden().map((i) => entry("turn", "cell", i));
  }

  /** The same for everybody, also for somebody who only looks on or comes back: a pattern only where it lies open or was found. */
  view(seat: number): Record<string, unknown> {
    const s = this.s;
    return {
      kind: "pairs", turn: this.turn(), phase: s.over ? "over" : ["one", "two", "look"][s.open.length], seat, twist: s.twist, size: s.cards.length,
      cards: s.cards.map((p, i) => (s.found[i] !== -1 || s.open.includes(i) ? p : -1)),
      found: s.found.slice(), open: s.open.slice(), seen: s.seen.flatMap((x, i) => (x && s.found[i] === -1 ? [i] : [])),
      ...(s.twist ? { misses: s.misses } : {}),
      players: s.piles.map((p, i) => ({ seat: i, out: s.out[i]!, pairs: p.length, tries: s.tries[i]!, pile: p.slice() })),
      legal: this.legal(seat), result: this.result(),
    };
  }
}
