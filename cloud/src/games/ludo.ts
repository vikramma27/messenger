// Ludo: 52-square ring, 6-square home column, 4 tokens per seat.
// A six brings a token out and gives another roll; a third six in a row ends the turn. Landing on a single opposing token
// sends it back, except on the safe squares; two or more together are left alone. The centre needs the exact number.
// With the twist, a roll that moves nothing earns a stitch, and three stitches buy one roll of your own choice.
// Token position: -1 base, 0..50 ring progress from own start, 51..56 home column (56 = home).
import { copyInts, entry, getOptInt, getString, isBoolArray, isInt, isIntArray, parseObject, pick, rngOrDefault } from "./common.ts";
import { ErrBadAction, ErrIllegal, ErrNotYourTurn, ErrOver } from "./types.ts";
import type { Game, GameEvent, Result, RNG } from "./types.ts";

const ludoRing = 52;
const ludoLastRing = 50;
const ludoHomePos = 56;

export interface LudoState {
  seats: number;
  corner: number[];
  tok: number[][];
  turn: number;
  phase: string; // roll | move | over
  dice: number; // last roll, 0 before the first
  sixes: number; // consecutive sixes in the current chain
  out: boolean[]; // seat left the game
  ranks: number[]; // seats that finished, in order
  left: number[]; // seats that forfeited, in order
  over: boolean;
  twist: boolean;
  stitches: number[];
  result?: Result;
}

const STITCHES = 3;

export function newLudo(seats: number, rng: RNG | null | undefined, twist = true): Game {
  const s: LudoState = {
    seats,
    corner: [],
    tok: [],
    turn: 0,
    phase: "roll",
    dice: 0,
    sixes: 0,
    out: new Array<boolean>(seats).fill(false),
    ranks: [],
    left: [],
    over: false,
    twist,
    stitches: new Array<number>(seats).fill(0),
  };
  for (let i = 0; i < seats; i++) {
    s.corner.push(i);
    s.tok.push([-1, -1, -1, -1]);
  }
  if (seats === 2) s.corner[1] = 2;
  return new LudoGame(s, rngOrDefault(rng));
}

function bad(): never {
  throw new Error("invalid state");
}

// A missing or null number is 0; a wrong type is an error.
function num(o: Record<string, unknown>, k: string): number {
  const x = o[k];
  if (x === undefined || x === null) return 0;
  if (!isInt(x)) bad();
  return x;
}

function ints(o: Record<string, unknown>, k: string): number[] {
  const x = o[k];
  if (x === undefined || x === null) return [];
  if (!isIntArray(x)) bad();
  return x.slice();
}

export function restoreLudo(snapshot: string, rng: RNG | null | undefined): Game {
  let o: Record<string, unknown>;
  try {
    const v: unknown = JSON.parse(snapshot);
    if (typeof v !== "object" || v === null || Array.isArray(v)) bad();
    o = v as Record<string, unknown>;
    const s = decode(o);
    validate(s);
    return new LudoGame(s, rngOrDefault(rng));
  } catch (e) {
    throw new Error("ludo snapshot: " + (e instanceof Error ? e.message : "invalid state"));
  }
}

function decode(o: Record<string, unknown>): LudoState {
  const tokRaw = o["tok"];
  let tok: number[][] = [];
  if (tokRaw !== undefined && tokRaw !== null) {
    if (!Array.isArray(tokRaw)) bad();
    for (const t of tokRaw) {
      if (t === null) tok.push([]);
      else if (isIntArray(t)) tok.push(t.slice());
      else bad();
    }
  }
  const outRaw = o["out"];
  let out: boolean[] = [];
  if (outRaw !== undefined && outRaw !== null) {
    if (!isBoolArray(outRaw)) bad();
    out = outRaw.slice();
  }
  const phase = o["phase"];
  if (phase !== undefined && phase !== null && typeof phase !== "string") bad();
  const overRaw = o["over"];
  if (overRaw !== undefined && overRaw !== null && typeof overRaw !== "boolean") bad();
  const s: LudoState = {
    seats: num(o, "seats"),
    corner: ints(o, "corner"),
    tok,
    turn: num(o, "turn"),
    phase: (phase as string | undefined | null) ?? "",
    dice: num(o, "dice"),
    sixes: num(o, "sixes"),
    out,
    ranks: ints(o, "ranks"),
    left: ints(o, "left"),
    over: (overRaw as boolean | undefined | null) ?? false,
    twist: o["twist"] === true,
    stitches: ints(o, "stitches"),
  };
  const r = o["result"];
  if (r !== undefined && r !== null) {
    if (typeof r !== "object" || Array.isArray(r)) bad();
    const ro = r as Record<string, unknown>;
    const res: Result = { winner: num(ro, "winner"), ranks: ints(ro, "ranks") };
    const sc = ints(ro, "scores");
    if (sc.length > 0) res.scores = sc;
    s.result = res;
  }
  return s;
}

function validate(s: LudoState): void {
  if (s.seats < 2 || s.seats > 4 || s.corner.length !== s.seats || s.tok.length !== s.seats || s.out.length !== s.seats || s.stitches.length !== s.seats) bad();
  if (s.stitches.some((x) => x < 0 || x > STITCHES)) bad();
  const seenC = new Set<number>();
  for (let i = 0; i < s.seats; i++) {
    const c = s.corner[i]!;
    if (c < 0 || c > 3 || seenC.has(c) || s.tok[i]!.length !== 4) bad();
    seenC.add(c);
    for (const p of s.tok[i]!) {
      if (p < -1 || p > ludoHomePos) bad();
    }
  }
  if (s.turn < 0 || s.turn >= s.seats || s.dice < 0 || s.dice > 6 || s.sixes < 0 || s.sixes > 2) bad();
  if (s.phase !== "roll" && s.phase !== "move" && s.phase !== "over") bad();
  if (s.phase === "move" && s.dice === 0) bad();
  if ((s.phase === "over") !== s.over || (s.over && !s.result)) bad();
  const seen = new Set<number>();
  for (const l of [s.ranks, s.left]) {
    for (const x of l) {
      if (x < 0 || x >= s.seats || seen.has(x)) bad();
      seen.add(x);
    }
  }
  for (const x of s.left) {
    if (!s.out[x]) bad();
  }
  if (s.over) {
    const r = s.result!;
    if (r.winner < 0 || r.winner >= s.seats || r.ranks.length === 0 || r.ranks.length > s.seats) bad();
    for (const x of r.ranks) {
      if (x < 0 || x >= s.seats) bad();
    }
  } else if (s.out[s.turn] || finished(s, s.turn)) {
    bad();
  }
}

function finished(s: LudoState, seat: number): boolean {
  for (const p of s.tok[seat]!) {
    if (p !== ludoHomePos) return false;
  }
  return true;
}

function active(s: LudoState, seat: number): boolean {
  return !s.out[seat] && !finished(s, seat);
}

function ludoSafe(sq: number): boolean {
  return sq % 13 === 0 || sq % 13 === 8;
}

/** The ring square of progress p for seat, or -1 when off the ring. */
function ring(s: LudoState, seat: number, p: number): number {
  if (p < 0 || p > ludoLastRing) return -1;
  return (s.corner[seat]! * 13 + p) % ludoRing;
}

/** Where token t of seat would go with dice, if the move is legal. */
function target(s: LudoState, seat: number, t: number, dice: number): [number, boolean] {
  if (t < 0 || t > 3 || dice < 1 || dice > 6) return [0, false];
  const pos = s.tok[seat]![t]!;
  if (pos === -1) return [0, dice === 6];
  const to = pos + dice;
  if (pos === ludoHomePos || to > ludoHomePos) return [0, false];
  return [to, true];
}

function moves(s: LudoState, seat: number, dice: number): number[] {
  const m: number[] = [];
  for (let t = 0; t < 4; t++) {
    if (target(s, seat, t, dice)[1]) m.push(t);
  }
  return m;
}

/** (seat, token) of the opposing token captured by landing on progress `to`: only one that stands alone. */
function victims(s: LudoState, seat: number, to: number): [number, number][] {
  const sq = ring(s, seat, to);
  if (sq < 0 || ludoSafe(sq)) return [];
  const v: [number, number][] = [];
  for (let o = 0; o < s.seats; o++) {
    if (o === seat) continue;
    s.tok[o]!.forEach((p, t) => {
      if (ring(s, o, p) === sq) v.push([o, t]);
    });
  }
  return v.length === 1 ? v : [];
}

/** The numbers with which an opponent could send token t back right after it has gone to progress `to`. */
function danger(s: LudoState, seat: number, t: number, to: number): number[] {
  const sq = ring(s, seat, to);
  if (sq < 0 || ludoSafe(sq)) return [];
  const caught = victims(s, seat, to)[0];
  const on: number[] = []; // who else stands there then
  s.tok.forEach((ps, o) => ps.forEach((p, i) => {
    if (ring(s, o, p) === sq && !(o === seat && i === t) && !(caught && caught[0] === o && caught[1] === i)) on.push(o);
  }));
  const dice = new Set<number>();
  for (let o = 0; o < s.seats; o++) {
    if (o === seat || on.some((x) => x !== o)) continue;
    s.tok[o]!.forEach((p, i) => {
      if (p < 0 || (caught && caught[0] === o && caught[1] === i)) return;
      for (let d = 1; d <= 6; d++) if (ring(s, o, p + d) === sq) dice.add(d);
    });
  }
  return [...dice].sort((a, b) => a - b);
}

export class LudoGame implements Game {
  s: LudoState;
  rng: RNG;
  ev: GameEvent[] = [];

  constructor(s: LudoState, rng: RNG) {
    this.s = s;
    this.rng = rng;
  }

  private emit(type: string, seat: number, data?: unknown): void {
    const e: GameEvent = { type, seat };
    if (data !== undefined) e.data = data;
    this.ev.push(e);
  }

  turn(): number {
    return this.s.over ? -1 : this.s.turn;
  }

  result(): Result | null {
    const r = this.s.result;
    if (!r) return null;
    const c: Result = { winner: r.winner, ranks: copyInts(r.ranks) };
    if (r.scores) c.scores = r.scores.slice();
    return c;
  }

  snapshot(): string {
    return JSON.stringify(this.s);
  }

  apply(seat: number, raw: string | null | undefined): GameEvent[] {
    const s = this.s;
    if (s.over) throw ErrOver;
    const o = parseObject(raw);
    const type = getString(o, "type");
    const token = getOptInt(o, "token");
    const dice = getOptInt(o, "dice");
    if (type !== "roll" && type !== "move" && type !== "choose") throw ErrBadAction;
    if (seat !== s.turn) throw ErrNotYourTurn;
    switch (type) {
      case "roll":
        if (s.phase !== "roll") throw ErrIllegal;
        this.ev = [];
        this.roll(pick(this.rng, 6) + 1);
        break;
      case "choose":
        if (s.phase !== "roll" || !this.choices(seat).includes(dice ?? 0)) throw ErrIllegal;
        this.ev = [];
        s.stitches[seat] = 0;
        this.emit("choose", seat, { dice });
        this.roll(dice!);
        break;
      case "move": {
        if (s.phase !== "move") throw ErrIllegal;
        if (token === undefined) throw ErrBadAction;
        const [to, ok] = target(s, seat, token, s.dice);
        if (!ok) throw ErrIllegal;
        this.ev = [];
        this.move(token, to);
        break;
      }
    }
    return this.ev;
  }

  /** The numbers three stitches can buy now: those that move something and do not end the turn. */
  private choices(seat: number): number[] {
    const s = this.s;
    if (!s.twist || s.stitches[seat]! < STITCHES) return [];
    return [1, 2, 3, 4, 5, 6].filter((d) => moves(s, seat, d).length > 0 && !(d === 6 && s.sixes === 2));
  }

  private roll(d: number): void {
    const s = this.s;
    s.dice = d;
    this.emit("roll", s.turn, { dice: d });
    if (d === 6) {
      s.sixes++;
      if (s.sixes >= 3) {
        this.emit("tripleSix", s.turn);
        this.next();
        return;
      }
    } else {
      s.sixes = 0;
    }
    if (moves(s, s.turn, d).length === 0) {
      this.emit("noMove", s.turn, { dice: d });
      if (s.twist && s.stitches[s.turn]! < STITCHES) this.emit("stitch", s.turn, { count: ++s.stitches[s.turn]! });
      this.next();
      return;
    }
    s.phase = "move";
  }

  private move(t: number, to: number): void {
    const s = this.s;
    const seat = s.turn;
    const from = s.tok[seat]![t]!;
    const caught = victims(s, seat, to);
    s.tok[seat]![t] = to;
    this.emit("move", seat, { token: t, from, to, ring: ring(s, seat, to) });
    for (const v of caught) {
      s.tok[v[0]]![v[1]] = -1;
      this.emit("capture", seat, { victim: v[0], token: v[1] });
    }
    if (finished(s, seat)) {
      s.ranks.push(seat);
      this.emit("finish", seat, { rank: s.ranks.length });
      if (this.checkEnd()) return;
      this.next();
      return;
    }
    if (to === ludoHomePos) this.emit("home", seat, { token: t });
    if (s.dice === 6) {
      s.phase = "roll";
      return;
    }
    this.next();
  }

  /** Pass the turn to the next seat still playing. */
  private next(): void {
    const s = this.s;
    s.sixes = 0;
    s.phase = "roll";
    for (let i = 1; i <= s.seats; i++) {
      const n = (s.turn + i) % s.seats;
      if (active(s, n)) {
        s.turn = n;
        return;
      }
    }
  }

  /** Close the game when at most one seat is still unfinished. */
  private checkEnd(): boolean {
    const s = this.s;
    const rem: number[] = [];
    for (let i = 0; i < s.seats; i++) {
      if (active(s, i)) rem.push(i);
    }
    if (rem.length > 1) return false;
    const ranks = [...copyInts(s.ranks), ...rem];
    for (let i = s.left.length - 1; i >= 0; i--) ranks.push(s.left[i]!);
    s.over = true;
    s.phase = "over";
    s.result = { winner: ranks[0]!, ranks };
    this.emit("gameOver", ranks[0]!, { ranks: ranks.slice() });
    return true;
  }

  forfeit(seat: number): GameEvent[] {
    const s = this.s;
    if (s.over || seat < 0 || seat >= s.seats || s.out[seat] || finished(s, seat)) return [];
    this.ev = [];
    s.out[seat] = true;
    s.left.push(seat);
    for (let t = 0; t < s.tok[seat]!.length; t++) s.tok[seat]![t] = -1;
    this.emit("forfeit", seat);
    if (!this.checkEnd() && s.turn === seat) this.next();
    return this.ev;
  }

  auto(seat: number): string | null {
    const s = this.s;
    if (s.over || seat !== s.turn) return null;
    if (s.phase === "roll") {
      const buy = this.choices(seat);
      return buy.length > 0 ? JSON.stringify({ type: "choose", dice: Math.max(...buy) }) : '{"type":"roll"}';
    }
    let best = -1;
    let bestScore = -(1 << 30);
    for (const t of moves(s, seat, s.dice)) {
      const [to] = target(s, seat, t, s.dice);
      let sc = to;
      if (to === ludoHomePos) sc += 1000;
      else if (s.tok[seat]![t] === -1) sc += 500;
      if (victims(s, seat, to).length > 0) sc += 800;
      const sq = ring(s, seat, to);
      if ((sq >= 0 && ludoSafe(sq)) || to > ludoLastRing) sc += 150;
      s.tok[seat]!.forEach((p, u) => {
        if (u !== t && p === to && to >= 0 && to <= ludoLastRing) sc += 100; // two together are safe
      });
      sc -= danger(s, seat, t, to).length * 30;
      if (sc > bestScore) {
        best = t;
        bestScore = sc;
      }
    }
    if (best < 0) return null;
    return `{"type":"move","token":${best}}`;
  }

  legal(seat: number): Record<string, unknown>[] {
    const s = this.s;
    const l: Record<string, unknown>[] = [];
    if (s.over || seat !== s.turn) return l;
    if (s.phase === "roll") {
      l.push(entry("roll"));
      for (const d of this.choices(seat)) l.push(entry("choose", "dice", d));
      return l;
    }
    for (const t of moves(s, seat, s.dice)) {
      const [to] = target(s, seat, t, s.dice);
      const m = entry("move", "token", t, "to", to);
      // Facts for the hints. Whether they are shown is each person's own choice, on their own phone.
      m.catches = victims(s, seat, to)[0]?.[0] ?? -1;
      m.danger = danger(s, seat, t, to);
      l.push(m);
    }
    return l;
  }

  /** Nothing is hidden in ludo; every seat and spectators see the same board. */
  view(seat: number): Record<string, unknown> {
    const s = this.s;
    const players: Record<string, unknown>[] = [];
    for (let i = 0; i < s.seats; i++) {
      const ringArr: number[] = [0, 0, 0, 0];
      let home = 0;
      s.tok[i]!.forEach((pos, t) => {
        ringArr[t] = ring(s, i, pos);
        if (pos === ludoHomePos) home++;
      });
      let rank = 0; // 1-based finishing rank, 0 while playing
      s.ranks.forEach((x, r) => {
        if (x === i) rank = r + 1;
      });
      players.push({
        seat: i,
        corner: s.corner[i]!,
        tokens: copyInts(s.tok[i]),
        ring: ringArr,
        home,
        out: s.out[i]!,
        finished: finished(s, i),
        rank,
        stitches: s.stitches[i]!,
        start: s.corner[i]! * 13,
      });
    }
    return {
      kind: "ludo",
      turn: this.turn(),
      phase: s.phase,
      seat,
      dice: s.dice,
      sixes: s.sixes,
      twist: s.twist,
      safe: [0, 8, 13, 21, 26, 34, 39, 47],
      players,
      legal: this.legal(seat),
      result: s.result ? this.result() : null,
    };
  }
}

// Exposed for the tests, which poke at the rules directly.
export { ludoSafe, moves as ludoMoves, ring as ludoRingOf, validate as validateLudo };
