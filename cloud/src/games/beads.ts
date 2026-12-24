// Beadfall: seven threads, six beads high. Four or more of your own in a line win at once; a full board is a draw.
// Cells are counted from the bottom: index = row * 7 + column.
import { entry, getOptInt, getString, isBoolArray, isInt, isIntArray, parseObject, pick, rngOrDefault } from "./common.ts";
import { ErrBadAction, ErrIllegal, ErrNotYourTurn, ErrOver } from "./types.ts";
import type { Game, GameEvent, Result, RNG } from "./types.ts";

export const COLS = 7;
export const ROWS = 6;
const FULL = COLS * ROWS;
const MIDDLE_FIRST = [3, 2, 4, 1, 5, 0, 6];

/** All 69 lines of four: 24 level, 21 upright, 24 slanting. */
export const LINES: number[][] = [];
for (const [dc, dr] of [[1, 0], [0, 1], [1, 1], [1, -1]] as const) {
  for (let r = 0; r < ROWS; r++) {
    for (let c = 0; c < COLS; c++) {
      const er = r + 3 * dr;
      if (c + 3 * dc < COLS && er >= 0 && er < ROWS) LINES.push([0, 1, 2, 3].map((k) => (r + k * dr) * COLS + c + k * dc));
    }
  }
}
const THROUGH: number[][][] = Array.from({ length: FULL }, (_, i) => LINES.filter((l) => l.includes(i)));

const owns = (cells: readonly number[], l: readonly number[], seat: number): boolean => l.every((i) => cells[i] === seat);
/** Every cell of this seat's lines of four or more, from the bottom up. */
export function fours(cells: readonly number[], seat: number): number[] {
  return [...new Set(LINES.filter((l) => owns(cells, l, seat)).flat())].sort((a, b) => a - b);
}
/** The lowest free cell of a thread, or -1. */
export function landing(cells: readonly number[], col: number): number {
  for (let i = col; i < FULL; i += COLS) if (cells[i] === -1) return i;
  return -1;
}
/** The board after the lowest bead of a thread is gone and the ones above have come down. */
export function pulled(cells: readonly number[], col: number): number[] {
  const c = cells.slice();
  for (let i = col; i < FULL; i += COLS) c[i] = i + COLS < FULL ? c[i + COLS]! : -1;
  return c;
}

export interface BeadsState {
  twist: boolean;
  cells: number[];
  turn: number;
  used: boolean[]; // who has pulled a bead out
  out: boolean[];
  last: number;
  over: boolean;
  line: number[];
  result?: Result;
}

export function newBeads(_seats: number, rng: RNG | null | undefined, twist = true): Game {
  return new BeadsGame({ twist, cells: new Array<number>(FULL).fill(-1), turn: 0, used: [false, false], out: [false, false], last: -1, over: false, line: [] }, rngOrDefault(rng));
}

export function restoreBeads(snapshot: string, rng: RNG | null | undefined): Game {
  const s = JSON.parse(snapshot) as BeadsState;
  const cell = (x: number): boolean => x >= -1 && x < FULL;
  if (
    typeof s !== "object" || s === null || typeof s.twist !== "boolean" || !isIntArray(s.cells) || s.cells.length !== FULL || s.cells.some((x) => x < -1 || x > 1) ||
    s.cells.some((x, i) => x !== -1 && i >= COLS && s.cells[i - COLS] === -1) || (s.turn !== 0 && s.turn !== 1) || !isInt(s.last) || !cell(s.last) ||
    ![s.used, s.out].every((a) => isBoolArray(a) && a.length === 2) || typeof s.over !== "boolean" || s.over !== !!s.result || !isIntArray(s.line) || !s.line.every(cell)
  ) throw new Error("beads snapshot: invalid state");
  return new BeadsGame(s, rngOrDefault(rng));
}

interface Move {
  type: "drop" | "pull";
  col: number;
}

export class BeadsGame implements Game {
  readonly s: BeadsState;
  private readonly rng: RNG;

  constructor(s: BeadsState, rng: RNG) {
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

  private mayPull(cells: readonly number[], seat: number, col: number): boolean {
    return this.s.twist && !this.s.used[seat] && cells[col] === seat;
  }
  private moves(cells: readonly number[], seat: number, pulls = true): Move[] {
    return [
      ...MIDDLE_FIRST.filter((col) => landing(cells, col) >= 0).map((col): Move => ({ type: "drop", col })),
      ...(pulls ? MIDDLE_FIRST.filter((col) => this.mayPull(cells, seat, col)).map((col): Move => ({ type: "pull", col })) : []),
    ];
  }
  /** Board after a move, and who has four then: the mover comes first when a pull gives it to both. */
  private after(cells: readonly number[], seat: number, m: Move): { cells: number[]; to: number; four: number } {
    if (m.type === "pull") {
      const c = pulled(cells, m.col);
      const four = [seat, 1 - seat].find((x) => LINES.some((l) => owns(c, l, x))) ?? -1;
      return { cells: c, to: -1, four };
    }
    const to = landing(cells, m.col);
    const c = cells.slice();
    c[to] = seat;
    return { cells: c, to, four: THROUGH[to]!.some((l) => owns(c, l, seat)) ? seat : -1 };
  }

  apply(seat: number, raw: string | null | undefined): GameEvent[] {
    const s = this.s;
    if (s.over) throw ErrOver;
    const o = parseObject(raw);
    const type = getString(o, "type");
    const col = getOptInt(o, "col");
    if ((type !== "drop" && type !== "pull") || col === undefined) throw ErrBadAction;
    if (seat !== s.turn) throw ErrNotYourTurn;
    if (col < 0 || col >= COLS || (type === "drop" ? landing(s.cells, col) < 0 : !this.mayPull(s.cells, seat, col))) throw ErrIllegal;
    const a = this.after(s.cells, seat, { type, col });
    s.cells = a.cells;
    s.last = a.to;
    const ev: GameEvent[] = [];
    if (type === "pull") {
      s.used[seat] = true;
      ev.push({ type: "pull", seat, data: { col } });
    } else ev.push({ type: "drop", seat, data: { col, to: a.to } });
    if (a.four >= 0) {
      s.line = fours(s.cells, a.four);
      ev.push({ type: "four", seat: a.four, data: { cells: s.line.slice() } });
      this.end(ev, a.four);
    } else if (!s.cells.includes(-1)) {
      ev.push({ type: "full", seat });
      this.end(ev, -1);
    } else s.turn = 1 - seat;
    return ev;
  }

  private end(ev: GameEvent[], winner: number): void {
    const ranks = winner === 1 ? [1, 0] : [0, 1];
    this.s.over = true;
    this.s.result = { winner, ranks, places: winner < 0 ? [1, 1] : winner === 0 ? [1, 2] : [2, 1], winners: winner < 0 ? [] : [winner] };
    ev.push({ type: "gameOver", seat: winner, data: { ranks: ranks.slice() } });
  }

  forfeit(seat: number): GameEvent[] {
    const s = this.s;
    if (s.over || (seat !== 0 && seat !== 1)) return [];
    s.out[seat] = true;
    const ev: GameEvent[] = [{ type: "forfeit", seat }];
    this.end(ev, 1 - seat);
    return ev;
  }

  /** Whether the other player can finish four at once after this move. */
  private opens(seat: number, m: Move): boolean {
    const a = this.after(this.s.cells, seat, m);
    if (a.four >= 0) return a.four !== seat;
    return this.moves(a.cells, 1 - seat).some((x) => this.after(a.cells, 1 - seat, x).four === 1 - seat);
  }

  legal(seat: number): Record<string, unknown>[] {
    const s = this.s;
    if (s.over || seat !== s.turn) return [];
    const all = this.moves(s.cells, seat).sort((a, b) => (a.type === b.type ? a.col - b.col : a.type === "drop" ? -1 : 1));
    const open = all.map((m) => s.twist && this.opens(seat, m));
    const warn = open.includes(false); // when nothing helps any more there is nothing to warn about
    return all.map((m, i) =>
      m.type === "drop"
        ? entry("drop", "col", m.col, "to", landing(s.cells, m.col), "risk", warn && open[i]!)
        : entry("pull", "col", m.col, "risk", warn && open[i]!),
    );
  }

  // ---- the computer player looks five moves ahead

  private worth(cells: readonly number[], seat: number): number {
    let sum = 0;
    for (const l of LINES) {
      let mine = 0;
      let theirs = 0;
      for (const i of l) {
        if (cells[i] === seat) mine++;
        else if (cells[i] !== -1) theirs++;
      }
      if (theirs === 0) sum += mine * mine * mine;
      else if (mine === 0) sum -= theirs * theirs * theirs;
    }
    return sum;
  }
  private search(cells: readonly number[], seat: number, depth: number, low: number, high: number): number {
    if (depth === 0) return this.worth(cells, seat);
    const moves = this.moves(cells, seat, false);
    if (moves.length === 0) return 0;
    for (const m of moves) {
      const a = this.after(cells, seat, m);
      const v = a.four === seat ? 10000 + depth : -this.search(a.cells, 1 - seat, depth - 1, -high, -low);
      if (v >= high) return v;
      if (v > low) low = v;
    }
    return low;
  }

  auto(seat: number): string | null {
    const s = this.s;
    if (s.over || seat !== s.turn) return null;
    const scored = this.moves(s.cells, seat).map((m) => {
      const a = this.after(s.cells, seat, m);
      const v = a.four === seat ? 100000 : a.four >= 0 ? -100000 : -this.search(a.cells, 1 - seat, 4, -Infinity, Infinity);
      const cost = m.type === "pull" ? 12 : 0; // the one pull is kept for when it matters
      return { m, v: (this.opens(seat, m) && a.four !== seat ? v - 20000 : v) - cost };
    });
    const best = Math.max(...scored.map((x) => x.v));
    const near = scored.filter((x) => x.v >= best - 3);
    return JSON.stringify(near[pick(this.rng, near.length)]!.m);
  }

  /** Nothing is hidden here: every seat sees the same board. */
  view(seat: number): Record<string, unknown> {
    const s = this.s;
    return {
      kind: "beads", turn: this.turn(), phase: s.over ? "over" : "play", seat, twist: s.twist, cols: COLS, rows: ROWS, cells: s.cells.slice(), last: s.last,
      count: s.cells.filter((x) => x >= 0).length, players: [0, 1].map((i) => ({ seat: i, out: s.out[i]!, pull: s.twist && !s.used[i] })),
      line: s.line.slice(), legal: this.legal(seat), result: this.result(),
    };
  }
}
