// Hemline: dots and boxes on cloth. A square cloth of patches with a pin at every corner; a line is a stitch between two pins.
// Whoever closes the fourth side of a patch keeps it and stitches again. When no line is left, most points win.
// A line is kept once, for both patches beside it: first the level lines (row * size + column, from the top),
// then the upright ones (row * (size + 1) + column). A patch is row * size + column.
import { entry, getOptInt, getString, isBoolArray, isInt, isIntArray, parseObject, pick, rngOrDefault, shuffle } from "./common.ts";
import { ErrBadAction, ErrIllegal, ErrNotYourTurn, ErrOver } from "./types.ts";
import type { Game, GameEvent, Result, RNG } from "./types.ts";

export const SIZE_TWO = 5;
export const SIZE_MORE = 6;
/** The twist: so many patches are marked with gold thread and count so much. */
export const GOLD = 3;

/** One size of cloth: the four lines of each patch (top, right, bottom, left) and the one or two patches of each line. */
export interface Cloth {
  size: number;
  lines: number;
  sides: number[][];
  beside: number[][];
}
function weave(size: number): Cloth {
  const level = size * (size + 1);
  const lines = 2 * level;
  const sides = Array.from({ length: size * size }, (_, b) => {
    const r = Math.floor(b / size);
    const left = level + r * (size + 1) + (b % size);
    return [b, left + 1, b + size, left];
  });
  const beside = Array.from({ length: lines }, () => [] as number[]);
  sides.forEach((four, b) => four.forEach((e) => beside[e]!.push(b)));
  return { size, lines, sides, beside };
}
export const CLOTHS: Record<number, Cloth> = { [SIZE_TWO]: weave(SIZE_TWO), [SIZE_MORE]: weave(SIZE_MORE) };
export const sizeFor = (seats: number): number => (seats === 2 ? SIZE_TWO : SIZE_MORE);

export interface BoxesState {
  twist: boolean;
  edges: number[]; // per line: who stitched it, or -1
  boxes: number[]; // per patch: who closed it, or -1
  gold: number[];
  turn: number;
  run: number[]; // the patches closed so far in this turn, in their order
  last: number; // the newest line, or -1
  out: boolean[];
  over: boolean;
  result?: Result;
}

export function newBoxes(seats: number, rng: RNG | null | undefined, twist = true): Game {
  const r = rngOrDefault(rng);
  const c = CLOTHS[sizeFor(seats)]!;
  const all = c.sides.map((_, b) => b);
  shuffle(all, r);
  return new BoxesGame({
    twist, edges: new Array<number>(c.lines).fill(-1), boxes: new Array<number>(c.sides.length).fill(-1), gold: twist ? all.slice(0, GOLD).sort((a, b) => a - b) : [],
    turn: 0, run: [], last: -1, out: new Array<boolean>(seats).fill(false), over: false,
  }, r);
}

const worthOf = (gold: readonly number[], b: number): number => (gold.includes(b) ? GOLD : 1);
function pointsOf(s: BoxesState): number[] {
  const p = s.out.map(() => 0);
  s.boxes.forEach((o, b) => { if (o >= 0) p[o]! += worthOf(s.gold, b); });
  return p;
}
/** Most points first; whoever left comes after everybody who stayed. Equal points share a place; if that is everybody, it is a draw. */
function resultOf(s: BoxesState): Result {
  const scores = pointsOf(s);
  const seats = s.out.map((_, i) => i);
  const ahead = (a: number, b: number): number => Number(s.out[a]!) - Number(s.out[b]!) || scores[b]! - scores[a]!;
  const ranks = seats.slice().sort((a, b) => ahead(a, b) || a - b);
  const places = seats.map((i) => 1 + seats.filter((x) => ahead(x, i) < 0).length);
  const first = ranks.filter((i) => places[i] === 1);
  const winners = first.length === seats.length ? [] : first;
  return { winner: winners[0] ?? -1, ranks, scores, places, winners };
}

export function restoreBoxes(snapshot: string, rng: RNG | null | undefined): Game {
  const s = JSON.parse(snapshot) as BoxesState;
  const bad = (): never => { throw new Error("boxes snapshot: invalid state"); };
  if (typeof s !== "object" || s === null || typeof s.twist !== "boolean" || typeof s.over !== "boolean" || !isBoolArray(s.out)) return bad();
  const seats = s.out.length;
  if (seats < 2 || seats > 4 || ![s.edges, s.boxes, s.gold, s.run].every(isIntArray) || ![s.turn, s.last].every(isInt)) return bad();
  const c = CLOTHS[sizeFor(seats)]!;
  const seat = (x: number): boolean => x >= 0 && x < seats;
  if (s.edges.length !== c.lines || s.boxes.length !== c.sides.length || ![...s.edges, ...s.boxes].every((x) => x === -1 || seat(x)) || !seat(s.turn)) return bad();
  // a patch belongs to somebody exactly when its four sides are stitched, and then to one of those who stitched them
  if (!s.boxes.every((o, b) => { const four = c.sides[b]!.map((e) => s.edges[e]!); return o === -1 ? four.includes(-1) : !four.includes(-1) && four.includes(o); })) return bad();
  if (s.gold.length !== (s.twist ? GOLD : 0) || !s.gold.every((b, i) => b >= 0 && b < c.sides.length && (i === 0 || b > s.gold[i - 1]!))) return bad();
  const begun = s.edges.some((x) => x >= 0);
  if (begun ? !(s.last >= 0 && s.last < c.lines && s.edges[s.last]! >= 0) : s.last !== -1) return bad();
  // a run is this seat's own patches, each once, and the newest line has closed the last of them
  if (new Set(s.run).size !== s.run.length || !s.run.every((b) => s.boxes[b] === s.turn)) return bad();
  if (s.run.length > 0 && (s.edges[s.last] !== s.turn || !c.beside[s.last]!.includes(s.run.at(-1)!))) return bad();
  const stay = s.out.filter((x) => !x).length;
  if (stay === 0 || s.over !== (stay === 1 || !s.edges.includes(-1)) || (!s.over && s.out[s.turn])) return bad();
  if (s.over ? JSON.stringify(s.result) !== JSON.stringify(resultOf(s)) : s.result !== undefined) return bad();
  return new BoxesGame(s, rngOrDefault(rng));
}

/** What somebody else can take after a line: the patches, and what they are worth. */
interface Gift {
  line: number;
  boxes: number;
  worth: number;
}

export class BoxesGame implements Game {
  readonly s: BoxesState;
  private readonly rng: RNG;
  private readonly c: Cloth;

  constructor(s: BoxesState, rng: RNG) {
    this.s = s;
    this.rng = rng;
    this.c = CLOTHS[sizeFor(s.out.length)]!;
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

  /** How many sides of a patch are stitched. */
  private closed(edges: readonly number[], b: number): number {
    let n = 0;
    for (const e of this.c.sides[b]!) if (edges[e] !== -1) n++;
    return n;
  }
  private open(edges: readonly number[]): number[] {
    return edges.flatMap((x, e) => (x === -1 ? [e] : []));
  }
  /** Whether a line leaves a patch that needs only one more. */
  private gives(edges: readonly number[], e: number): boolean {
    return this.c.beside[e]!.some((b) => this.closed(edges, b) === 2);
  }

  apply(seat: number, raw: string | null | undefined): GameEvent[] {
    const s = this.s;
    if (s.over) throw ErrOver;
    const o = parseObject(raw);
    const type = getString(o, "type");
    const edge = getOptInt(o, "edge");
    if (type !== "line" || edge === undefined) throw ErrBadAction;
    if (seat !== s.turn) throw ErrNotYourTurn;
    if (edge < 0 || edge >= this.c.lines || s.edges[edge] !== -1) throw ErrIllegal;
    s.edges[edge] = seat;
    s.last = edge;
    const ev: GameEvent[] = [{ type: "line", seat, data: { edge } }];
    const done = this.c.beside[edge]!.filter((b) => this.closed(s.edges, b) === 4);
    for (const box of done) {
      s.boxes[box] = seat;
      s.run.push(box);
      ev.push({ type: "close", seat, data: { box, points: worthOf(s.gold, box), run: s.run.length } });
    }
    if (!s.edges.includes(-1)) this.end(ev);
    else if (done.length === 0) this.pass();
    return ev;
  }

  private pass(): void {
    const s = this.s;
    s.run = [];
    do s.turn = (s.turn + 1) % s.out.length;
    while (s.out[s.turn]);
  }

  private end(ev: GameEvent[]): void {
    const r = resultOf(this.s);
    this.s.over = true;
    this.s.result = r;
    ev.push({ type: "gameOver", seat: r.winner, data: { ranks: r.ranks.slice(), scores: r.scores!.slice() } });
  }

  forfeit(seat: number): GameEvent[] {
    const s = this.s;
    if (s.over || !Number.isInteger(seat) || seat < 0 || seat >= s.out.length || s.out[seat]) return [];
    s.out[seat] = true; // the patches stay where they are, and theirs
    const ev: GameEvent[] = [{ type: "forfeit", seat }];
    if (s.turn === seat) this.pass();
    if (s.out.filter((x) => !x).length === 1) this.end(ev);
    return ev;
  }

  legal(seat: number): Record<string, unknown>[] {
    const s = this.s;
    if (s.over || seat !== s.turn) return [];
    return this.open(s.edges).map((e) =>
      entry("line", "edge", e, "closes", this.c.beside[e]!.filter((b) => this.closed(s.edges, b) === 3).length, "risk", this.gives(s.edges, e)));
  }

  // ---- the computer player

  /** Stitches a line on a copy and closes all that can be closed after it: how much there is to take. */
  private follow(edges: number[], line: number): Gift {
    edges[line] = 0;
    const look = this.c.beside[line]!.slice();
    let boxes = 0;
    let worth = 0;
    for (let i = 0; i < look.length; i++) {
      const b = look[i]!;
      const n = this.closed(edges, b);
      if (n === 4 && !look.includes(b, i + 1)) {
        boxes++;
        worth += worthOf(this.s.gold, b);
      }
      if (n !== 3) continue;
      const e = this.c.sides[b]!.find((x) => edges[x] === -1)!;
      edges[e] = 0;
      look.push(...this.c.beside[e]!);
    }
    return { line, boxes, worth };
  }

  /** The line that gives the least away. */
  private smallest(edges: readonly number[]): Gift[] {
    const all = this.open(edges).map((e) => this.follow(edges.slice(), e));
    const least = Math.min(...all.map((g) => g.worth));
    return all.filter((g) => g.worth === least);
  }

  /** What the rest of the cloth brings to whoever does not have to open it, when both play well: every row of patches from the smallest on. */
  private rest(edges: number[]): number {
    const rows: Gift[] = [];
    while (edges.includes(-1)) {
      const g = this.smallest(edges)[0]!;
      this.follow(edges, g.line);
      rows.push(g);
    }
    let v = 0;
    for (const g of rows.reverse()) v = g.worth + Math.max(-v, g.boxes > 2 ? v - 4 : -Infinity);
    return v;
  }

  /** The patches that can be closed one after the other from a patch with three sides, in their order. */
  private row(from: number): { boxes: number[]; exit: number } {
    const edges = this.s.edges.slice();
    const boxes: number[] = [];
    let exit = -1;
    for (let b: number | undefined = from; b !== undefined; ) {
      boxes.push(b);
      const e: number | undefined = this.c.sides[b]!.find((x) => edges[x] === -1);
      if (e === undefined) break;
      exit = e;
      edges[e] = 0;
      const next: number | undefined = this.c.beside[e]!.find((x) => x !== b);
      b = next !== undefined && this.closed(edges, next) >= 3 ? next : undefined;
    }
    return { boxes, exit };
  }

  /**
   * Leaves the last two patches of the last open row (or the last four of a ring) to the other one, who then has to open the next
   * row. Only when nothing else is left to do on the cloth, only between two, and only when the rest is worth more.
   */
  private leave(rows: { boxes: number[]; exit: number }[]): number {
    const s = this.s;
    const worth = (b: number[]): number => b.reduce((n, x) => n + worthOf(s.gold, x), 0);
    const three = (b: number): boolean => this.closed(s.edges, b) === 3;
    const [a] = rows;
    let line = -1;
    let given: number[] = [];
    if (rows.length === 1 && a!.boxes.length === 2 && !three(a!.boxes[1]!)) [line, given] = [a!.exit, a!.boxes];
    else if (rows.length === 2 && a!.boxes.length === 4 && three(a!.boxes[3]!)) {
      line = this.c.sides[a!.boxes[1]!]!.find((e) => s.edges[e] === -1 && this.c.beside[e]!.includes(a!.boxes[2]!)) ?? -1;
      given = a!.boxes;
    }
    if (line < 0) return -1;
    const after = s.edges.slice();
    for (const b of given) for (const e of this.c.sides[b]!) after[e] = 0;
    return this.rest(after) > worth(given) ? line : -1;
  }

  auto(seat: number): string | null {
    const s = this.s;
    if (s.over || seat !== s.turn) return null;
    const c = this.c;
    const line = (edge: number): string => JSON.stringify({ type: "line", edge });
    const open = this.open(s.edges);
    const safe = open.filter((e) => !this.gives(s.edges, e));
    const three = c.sides.flatMap((_, b) => (this.closed(s.edges, b) === 3 ? [b] : []));
    if (three.length > 0) {
      const rows = three.map((b) => this.row(b)).sort((a, b) => a.boxes.length - b.boxes.length);
      if (safe.length === 0 && s.out.filter((x) => !x).length === 2) {
        const keep = this.leave(rows);
        if (keep >= 0) return line(keep);
      }
      return line(c.sides[rows[0]!.boxes[0]!]!.find((e) => s.edges[e] === -1)!); // the shortest row first, and each to its end
    }
    if (safe.length > 0) return line(safe[pick(this.rng, safe.length)]!);
    const least = this.smallest(s.edges);
    // two patches are given with the line between them: then they cannot be used to pass the turn back
    const between = least.filter((g) => g.boxes === 2 && c.beside[g.line]!.length === 2 && c.beside[g.line]!.every((b) => this.closed(s.edges, b) === 2));
    const from = between.length > 0 ? between : least;
    return line(from[pick(this.rng, from.length)]!.line);
  }

  /** Nothing is hidden here: every seat sees the same cloth. */
  view(seat: number): Record<string, unknown> {
    const s = this.s;
    const points = pointsOf(s);
    return {
      kind: "boxes", turn: this.turn(), phase: s.over ? "over" : "play", seat, twist: s.twist, size: this.c.size, edges: s.edges.slice(), boxes: s.boxes.slice(),
      gold: s.gold.slice(), last: s.last, run: s.run.slice(), left: this.open(s.edges).length,
      players: s.out.map((out, i) => ({ seat: i, out, boxes: s.boxes.filter((o) => o === i).length, points: points[i]! })),
      legal: this.legal(seat), result: this.result(),
    };
  }
}
