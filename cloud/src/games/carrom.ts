// Rosewood: carrom for 2 to 4 people. Turned coins on a polished board, a pocket in each corner, and a striker that is flicked
// from one's own base line. Everything that moves is worked out in carromsim.ts; points and fouls count when all discs rest.
//
// Coins: 0 is the queen, 1 to 9 are pale, 10 to 18 dark. Two people: pale is seat 0's, dark is seat 1's, and whoever has all
// nine in first wins. Three and four: a coin is whoever's who pockets it, and most points win when the board is empty.
// The queen must be covered by a coin of one's own in the same shot or the next, and before the last coin counts.
//
// Sides of the board: 0 bottom, 1 left, 2 top, 3 right, seen from above. A place on the base line and a direction are told as
// the shooter sees them: x to their right, y away from them.
import { entry, getBool, getOptInt, getString, isBoolArray, isInt, isIntArray, parseObject, pick, rngOrDefault } from "./common.ts";
import { ErrBadAction, ErrIllegal, ErrNotYourTurn, ErrOver } from "./types.ts";
import type { Game, GameEvent, Result, RNG } from "./types.ts";
import { COIN, COINS, DISC, DRAG, FASTER, HALF, HOLE, RATE, RUB, SLOWEST, STRIKER, simulate, type Outcome } from "./carromsim.ts";

export const QUEEN = 0;
/** The base line: how far from the middle it runs, and how far the striker may stand to each side of its middle. */
export const BASE = 25260;
export const REACH = 21900;
/** Only forwards: at most this many to the side for one ahead (the angle between the two arrows, 71.6 degrees to each side). */
export const WIDEST = 3;
export const LONGEST = 10000;
const TOUCH = COIN + DISC;
/** So many shots for each person at the table may leave no fewer coins on the board than there were before; then the points decide. */
export const QUIET = 20;
export const COIN_POINTS = 10;
export const QUEEN_POINTS = 30;
/** How long the phones show what is not the shot itself, in ms. */
const HAND = 700;
const DUST = 620;
const HUNG = 760;
/** From the second in a row on the run is shown, from the moment the last coin falls. */
const RUN = 1320;
const PASS = 650;

export interface CarromState {
  twist: boolean;
  /** Where the coins lie, x and y one after the other, in hundredths of a millimetre from the middle; 0 for those not on the board. */
  xy: number[];
  /** -1 on the board, else the seat in whose net the coin hangs. */
  at: number[];
  /** The queen is in and covered; in and not covered: seat at[0] must cover her with its next shot. */
  covered: boolean;
  turn: number;
  used: boolean[]; // who has had the powder
  out: boolean[];
  owed: number[]; // coins still to be given back for a foul
  low: number; // the fewest coins there have been on the board
  quiet: number; // shots since then
  shown: number; // how long the last shot takes to be seen, in ms
  run?: number; // shots in a row, up to now, with which whoever is on turn has earned the next one; missing in games from before it was counted
  best?: number[]; // the longest such run of each person in this game
  over: boolean;
  result?: Result;
}

/** Which side of the board a seat has: two people sit across. */
export const sideOf = (seat: number, seats: number): number => (seats === 2 ? seat * 2 : seat);
/** A place or a direction as somebody at this side sees it, on the board as the first seat sees it (y down). */
export function onBoard(side: number, right: number, ahead: number): [number, number] {
  return side === 0 ? [right, 0 - ahead] : side === 1 ? [ahead, right] : side === 2 ? [0 - right, ahead] : [0 - ahead, 0 - right];
}
/** The other way round: what lies at x, y as somebody at this side sees it. */
export function fromSide(side: number, x: number, y: number): [number, number] {
  return side === 0 ? [x, 0 - y] : side === 1 ? [y, x] : side === 2 ? [0 - x, y] : [0 - y, 0 - x];
}

/** The rose of the start: the queen, six round her, twelve round those, pale and dark in turn; turned by [turn] degrees. */
export function rose(turn: number): number[] {
  const xy = [0, 0];
  const pale: number[] = [];
  const dark: number[] = [];
  const D = 2 * COIN + 20; // a hair of air between them
  const put = (n: number, far: number, degrees: number): void => {
    const a = ((degrees + turn) * Math.PI) / 180;
    (n % 2 === 0 ? pale : dark).push(Math.round(far * Math.cos(a)), Math.round(far * Math.sin(a)));
  };
  for (let i = 0; i < 6; i++) put(i, D, i * 60);
  for (let i = 0; i < 12; i++) put(i, i % 2 === 0 ? 2 * D : Math.sqrt(3) * D, i * 30);
  return [...xy, ...pale, ...dark];
}

export function newCarrom(seats: number, rng: RNG | null | undefined, twist = true): Game {
  const r = rngOrDefault(rng);
  const no = (): boolean[] => new Array<boolean>(seats).fill(false);
  return new CarromGame({
    twist, xy: rose(pick(r, 60)), at: new Array<number>(COINS).fill(-1), covered: false, turn: 0, used: no(), out: no(),
    owed: new Array<number>(seats).fill(0), low: COINS, quiet: 0, shown: 0, run: 0, best: new Array<number>(seats).fill(0), over: false,
  }, r);
}

export function restoreCarrom(snapshot: string, rng: RNG | null | undefined): Game {
  const s = JSON.parse(snapshot) as CarromState;
  const bad = (): never => {
    throw new Error("carrom snapshot: invalid state");
  };
  if (typeof s !== "object" || s === null || typeof s.twist !== "boolean" || typeof s.covered !== "boolean" || typeof s.over !== "boolean") return bad();
  const n = Array.isArray(s.out) ? s.out.length : 0;
  if (n < 2 || n > 4 || !isBoolArray(s.out) || !isBoolArray(s.used) || s.used.length !== n || !isIntArray(s.owed) || s.owed.length !== n || s.owed.some((x) => x < 0 || x > 1000)) return bad();
  if (!isIntArray(s.at) || s.at.length !== COINS || s.at.some((x) => x < -1 || x >= n) || !isIntArray(s.xy) || s.xy.length !== 2 * COINS) return bad();
  if (!isInt(s.turn) || s.turn < 0 || s.turn >= n || !isInt(s.low) || !isInt(s.quiet) || s.quiet < 0 || !isInt(s.shown) || s.shown < 0 || s.shown > 60000) return bad();
  s.run ??= 0;
  s.best ??= new Array<number>(n).fill(0);
  if (!isInt(s.run) || s.run < 0 || s.run > 1000 || !isIntArray(s.best) || s.best.length !== n || s.best.some((x) => x < 0 || x > 1000) || (!s.over && s.run > s.best[s.turn]!)) return bad();
  const lim = HALF - COIN;
  for (let i = 0; i < COINS; i++) {
    const [x, y] = [s.xy[2 * i]!, s.xy[2 * i + 1]!];
    if (s.at[i] === -1 ? x > lim || x < -lim || y > lim || y < -lim : x !== 0 || y !== 0) return bad();
    if (s.at[i] === -1) for (let j = 0; j < i; j++) {
      const [dx, dy] = [s.xy[2 * j]! - x, s.xy[2 * j + 1]! - y];
      if (s.at[j] === -1 && dx * dx + dy * dy < 3 * COIN * COIN) return bad(); // one lies in the other
    }
    if (n === 2 && i > 0 && s.at[i] !== -1 && s.at[i] !== (i < 10 ? 0 : 1)) return bad(); // a coin in the wrong net
  }
  const lying = s.at.filter((x) => x === -1).length;
  if (s.low > lying || s.low < 0 || (s.covered && s.at[QUEEN] === -1)) return bad();
  if (!s.over && (s.out[s.turn] || s.out.filter((x) => !x).length < 2 || (s.at[QUEEN] !== -1 && !s.covered && s.at[QUEEN] !== s.turn))) return bad();
  if (s.over !== (typeof s.result === "object" && s.result !== null)) return bad();
  if (s.over && (!isInt(s.result!.winner) || s.result!.winner < -1 || s.result!.winner >= n || !isIntArray(s.result!.ranks) || s.result!.ranks.length !== n || new Set(s.result!.ranks).size !== n || s.result!.ranks.some((x) => x < 0 || x >= n))) return bad();
  const g = new CarromGame(s, rngOrDefault(rng));
  if (!s.over && (g.finished() || g.left() < 1)) return bad(); // it should have ended
  return g;
}

/** A shot as the shooter sees it. */
interface Flick {
  place: number;
  dx: number;
  dy: number;
  power: number;
}

export class CarromGame implements Game {
  readonly s: CarromState;
  private readonly rng: RNG;

  constructor(s: CarromState, rng: RNG) {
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
  shown(): number {
    return this.s.shown;
  }

  private get seats(): number {
    return this.s.out.length;
  }
  private get two(): boolean {
    return this.seats === 2;
  }
  /** Whose coin this is, once [shooter] has it in a pocket. */
  private ownerOf(coin: number, shooter: number): number {
    return this.two && coin !== QUEEN ? (coin < 10 ? 0 : 1) : shooter;
  }
  private net(seat: number): number[] {
    return this.s.at.flatMap((x, i) => (x === seat && i !== QUEEN ? [i] : []));
  }
  points(seat: number): number {
    return this.net(seat).length * COIN_POINTS + (this.s.covered && this.s.at[QUEEN] === seat ? QUEEN_POINTS : 0) - this.s.owed[seat]! * COIN_POINTS;
  }

  // ---- where the striker may stand

  /** The stretches of the base line, first and last place each, where the striker touches no coin. If there is none, the whole line. */
  free(seat: number): number[] {
    const side = sideOf(seat, this.seats);
    const shut: [number, number][] = [];
    for (let i = 0; i < COINS; i++) {
      if (this.s.at[i] !== -1) continue;
      const [right, ahead] = fromSide(side, this.s.xy[2 * i]!, this.s.xy[2 * i + 1]!);
      const up = ahead + BASE;
      const room = TOUCH * TOUCH - up * up;
      if (room <= 0) continue;
      let h = Math.floor(Math.sqrt(room));
      while (h * h >= room) h--;
      shut.push([right - h, right + h]);
    }
    shut.sort((a, b) => a[0] - b[0]);
    const out: number[] = [];
    let from = -REACH;
    for (const [a, b] of shut) {
      if (a > REACH) break;
      if (a - 1 >= from) out.push(from, a - 1);
      if (b + 1 > from) from = b + 1;
    }
    if (from <= REACH) out.push(from, REACH);
    return out.length > 0 ? out : [-REACH, REACH];
  }
  private stands(seat: number, place: number): boolean {
    const f = this.free(seat);
    for (let i = 0; i < f.length; i += 2) if (place >= f[i]! && place <= f[i + 1]!) return true;
    return false;
  }

  // ---- a shot

  private play(seat: number, f: Flick, powder: boolean): Outcome {
    const side = sideOf(seat, this.seats);
    const [x, y] = onBoard(side, f.place, -BASE);
    const [dx, dy] = onBoard(side, f.dx, f.dy);
    return simulate({ xy: this.s.xy, on: this.s.at.map((a) => a === -1), x, y, dx, dy, power: f.power, powder });
  }

  apply(seat: number, raw: string | null | undefined): GameEvent[] {
    const s = this.s;
    if (s.over) throw ErrOver;
    const o = parseObject(raw);
    const [place, dx, dy, power] = [getOptInt(o, "place"), getOptInt(o, "dx"), getOptInt(o, "dy"), getOptInt(o, "power")];
    const powder = getBool(o, "powder");
    if (getString(o, "type") !== "shoot" || place === undefined || dx === undefined || dy === undefined || power === undefined) throw ErrBadAction;
    if (seat !== s.turn) throw ErrNotYourTurn;
    if (dy < 1 || dy > LONGEST || dx > WIDEST * dy || dx < -WIDEST * dy || power < 1 || power > 100) throw ErrIllegal;
    if ((powder && !this.hasPowder(seat)) || place < -REACH || place > REACH || !this.stands(seat, place)) throw ErrIllegal;

    const from = s.at.flatMap((a, i) => (a === -1 ? [i, s.xy[2 * i]!, s.xy[2 * i + 1]!] : []));
    const r = this.play(seat, { place, dx, dy, power }, powder);
    const ms = Math.ceil((r.steps * 1000) / RATE);
    const ev: GameEvent[] = [{ type: "shot", seat, data: { place, dx, dy, power, powder, side: sideOf(seat, this.seats), from, ms } }];
    s.xy = r.xy;
    if (powder) s.used[seat] = true;
    this.tally(seat, r, ev);
    // The next turn's time, and a computer's move, wait until everybody has seen this one: the hand, the powder, the shot, what
    // is hung in the nets, what comes back, the thread round the queen, and the turn passing on (RosewoodPlan.kt in the app).
    const backs = ev.filter((e) => e.type === "back").length;
    s.shown = HAND + (powder ? DUST : 0) + ms + (ev.some((e) => e.type === "run") ? Math.max(120, Math.ceil((r.last * 1000) / RATE) + RUN - ms) : r.fell.length > 0 ? HUNG : 120) + (backs > 0 ? 420 + 160 * backs : 0) + (ev.some((e) => e.type === "covered") ? 900 : 0) + PASS;
    return ev;
  }

  /** The time is up: nobody shoots, and the turn passes at once. A queen that was still to be covered goes back to the middle. */
  late(seat: number): GameEvent[] {
    const s = this.s;
    if (s.over) throw ErrOver;
    if (seat !== s.turn) throw ErrNotYourTurn;
    const ev: GameEvent[] = [{ type: "time_up", seat }];
    if (s.at[QUEEN] === seat && !s.covered) this.back(QUEEN, "queen", seat, ev);
    s.shown = 0;
    this.pass();
    return ev;
  }

  private hasPowder(seat: number): boolean {
    return this.s.twist && !this.s.used[seat];
  }

  /** All discs rest: what fell is counted, what must come back comes back, and the turn passes or stays. */
  private tally(seat: number, r: Outcome, ev: GameEvent[]): void {
    const s = this.s;
    const foul = r.fell.includes(STRIKER);
    const waits = s.at[QUEEN] === seat && !s.covered; // the queen was to be covered by this shot
    const mine: number[] = [];
    for (const i of r.fell) {
      if (i === STRIKER) continue;
      const to = this.ownerOf(i, seat);
      s.at[i] = to;
      if (i !== QUEEN && to === seat) mine.push(i);
      ev.push({ type: "pocket", seat, data: { coin: i, to } });
    }
    const queen = r.fell.includes(QUEEN);
    if (r.first < 0 && r.fell.length === 0) ev.push({ type: "miss", seat });
    let more = false;
    if (foul) {
      ev.push({ type: "foul", seat });
      for (const i of mine) this.back(i, "foul", seat, ev);
      if (queen || waits) this.back(QUEEN, "queen", seat, ev);
      const fine = this.net(seat).at(-1);
      if (fine !== undefined) this.back(fine, "fine", seat, ev);
      else {
        s.owed[seat]!++;
        ev.push({ type: "owes", seat, data: { count: s.owed[seat]! } });
      }
    } else {
      if ((queen || waits) && mine.length > 0) {
        s.covered = true;
        ev.push({ type: "covered", seat });
      } else if (waits) this.back(QUEEN, "queen", seat, ev);
      more = mine.length > 0 || queen;
    }
    // Whoever owes a coin gives back the next one that falls for them.
    for (const i of r.fell) {
      const to = i === STRIKER || i === QUEEN ? -1 : s.at[i]!;
      if (to >= 0 && s.owed[to]! > 0) {
        s.owed[to]!--;
        this.back(i, "debt", to, ev);
      }
    }
    // The last coin does not count before the queen is in and covered.
    if (!s.covered) {
      const last = r.fell.filter((i) => i !== STRIKER && i !== QUEEN && s.at[i] !== -1 && this.lastOne(s.at[i]!)).reverse();
      for (const i of last) {
        const to = s.at[i]!;
        if (to < 0 || !this.lastOne(to)) continue;
        this.back(i, "last", to, ev);
        if (mine.length === 1 && mine[0] === i && !queen) more = false;
      }
    }
    // How many in a row: every shot that earns the next one, and the one that ends the game.
    if (more) {
      s.run = (s.run ?? 0) + 1;
      s.best![seat] = Math.max(s.best![seat]!, s.run);
      if (s.run >= 2) ev.push({ type: "run", seat, data: { count: s.run } });
    } else s.run = 0;
    const lying = s.at.filter((a) => a === -1).length;
    if (lying < s.low) {
      s.low = lying;
      s.quiet = 0;
    } else s.quiet++;
    if (this.finished()) this.end(ev, this.two && this.net(seat).length === 9 ? seat : -1);
    else if (this.left() < 1) {
      ev.push({ type: "quiet", seat: -1 });
      this.end(ev, -1);
    } else if (!more) this.pass();
  }

  /** Two people: has this seat all nine? More: is no coin left at all? */
  private lastOne(seat: number): boolean {
    return this.two ? this.net(seat).length === 9 : !this.s.at.some((a, i) => a === -1 && i !== QUEEN);
  }
  finished(): boolean {
    return this.s.covered && (this.two ? this.lastOne(0) || this.lastOne(1) : this.lastOne(0));
  }
  private limit(): number {
    return QUIET * this.s.out.filter((x) => !x).length;
  }
  /** So many shots may still leave no fewer coins on the board than there have been; after them the points decide. */
  left(): number {
    return this.limit() - this.s.quiet;
  }
  private pass(): void {
    const s = this.s;
    s.run = 0;
    do s.turn = (s.turn + 1) % this.seats;
    while (s.out[s.turn]);
  }

  /** A coin comes back to the middle, or to the nearest place round it that is free. */
  private back(coin: number, why: string, seat: number, ev: GameEvent[]): void {
    const s = this.s;
    s.at[coin] = -1;
    const [x, y] = this.spot(coin);
    s.xy[2 * coin] = x;
    s.xy[2 * coin + 1] = y;
    ev.push({ type: "back", seat, data: { coin, x, y, why } });
  }
  private spot(coin: number): [number, number] {
    const s = this.s;
    const clear = (x: number, y: number): boolean => {
      for (let i = 0; i < COINS; i++) {
        if (i === coin || s.at[i] !== -1) continue;
        const [dx, dy] = [s.xy[2 * i]! - x, s.xy[2 * i + 1]! - y];
        if (dx * dx + dy * dy < 4 * COIN * COIN) return false;
      }
      return true;
    };
    if (clear(0, 0)) return [0, 0];
    for (let far = 400; far <= 24000; far += 400) {
      const n = Math.max(6, Math.floor(far / 200));
      for (let k = 0; k < n; k++) {
        const a = (2 * Math.PI * k) / n;
        const [x, y] = [Math.round(far * Math.cos(a)) + 0, Math.round(far * Math.sin(a)) + 0];
        if (clear(x, y)) return [x, y];
      }
    }
    return [0, 0]; // never: nineteen coins cannot fill the board
  }

  /** The end: [cleared] has all nine of their own in, or -1: the points decide. Who left comes last. */
  private end(ev: GameEvent[], cleared: number): void {
    const s = this.s;
    const all = s.out.map((_, i) => i);
    const scores = all.map((i) => this.points(i));
    if (cleared < 0 && this.two && this.finished()) cleared = this.lastOne(0) ? 0 : 1; // the other's last coin fell
    const worth = (i: number): number => (s.out[i] ? -100000 : 0) + (i === cleared ? 10000 : 0) + (this.two && s.covered && cleared >= 0 ? 0 : scores[i]!);
    const ranks = all.slice().sort((a, b) => worth(b) - worth(a) || a - b);
    const places = all.map((i) => 1 + all.filter((j) => worth(j) > worth(i)).length);
    const winners = all.filter((i) => places[i] === 1);
    const draw = winners.length === s.out.filter((x) => !x).length && winners.length > 1; // all the same: nobody has won
    s.over = true;
    s.result = { winner: winners.length === 1 ? winners[0]! : draw ? -1 : ranks[0]!, ranks, scores, places, winners: draw ? [] : winners };
    ev.push({ type: "gameOver", seat: s.result.winner, data: { ranks: ranks.slice(), scores: scores.slice() } });
  }

  forfeit(seat: number): GameEvent[] {
    const s = this.s;
    if (s.over || !isInt(seat) || seat < 0 || seat >= this.seats || s.out[seat]) return [];
    s.out[seat] = true;
    s.shown = 0;
    const ev: GameEvent[] = [{ type: "forfeit", seat }];
    if (s.at[QUEEN] === seat && !s.covered) this.back(QUEEN, "queen", seat, ev);
    const left = s.out.flatMap((x, i) => (x ? [] : [i]));
    if (left.length === 1) this.end(ev, left[0]!);
    else {
      if (s.turn === seat) this.pass();
      if (this.left() < 1) s.quiet = this.limit() - 1; // fewer people, fewer shots: but one is always left
    }
    return ev;
  }

  legal(seat: number): Record<string, unknown>[] {
    if (this.s.over || seat !== this.s.turn) return [];
    return [entry("shoot", "free", this.free(seat), "widest", WIDEST, "powder", this.hasPowder(seat))];
  }

  // ---- the computer player: looks for a coin, a pocket and a place from which one sees both, tries the best three, and then
  // aims like a person, a little beside it

  /** What a shot is worth to this seat, from what it did. */
  private worth(seat: number, r: Outcome): number {
    if (r.fell.includes(STRIKER)) return -50;
    const own = r.fell.filter((i) => i !== QUEEN && this.ownerOf(i, seat) === seat).length;
    const theirs = r.fell.filter((i) => i !== QUEEN).length - own;
    const waits = this.s.at[QUEEN] === seat && !this.s.covered;
    const queen = r.fell.includes(QUEEN);
    const early = !this.s.covered && !waits && !queen && (this.two ? this.net(seat).length + own >= 9 : this.s.at.filter((a) => a === -1).length - own <= 1);
    return own * 10 - theirs * 8 + (queen ? (own > 0 ? 35 : 12) : 0) + (waits ? (own > 0 ? 30 : -10) : 0) - (early ? 12 : 0) + (r.first < 0 ? -3 : 0);
  }
  /** A direction in whole numbers, never wider than allowed. */
  private aimed(place: number, dx: number, dy: number, power: number): Flick {
    const most = Math.max(dy, Math.abs(dx) / WIDEST);
    const ahead = Math.max(1, Math.floor((dy * LONGEST) / most));
    const side = Math.max(-WIDEST * ahead, Math.min(WIDEST * ahead, Math.round((dx * LONGEST) / most)));
    return { place, dx: side + 0, dy: ahead, power: Math.max(1, Math.min(100, Math.round(power))) };
  }
  /** The direct shots, the best first. All lengths as the shooter sees them. */
  private chances(seat: number): Flick[] {
    const s = this.s;
    const side = sideOf(seat, this.seats);
    const lie = s.at.map((a, i) => (a === -1 ? fromSide(side, s.xy[2 * i]!, s.xy[2 * i + 1]!) : null));
    const waits = s.at[QUEEN] === seat && !s.covered;
    const mine = lie.flatMap((c, i) => (c && i !== QUEEN && this.ownerOf(i, seat) === seat ? [i] : []));
    const queenFirst = !s.covered && !waits && s.at[QUEEN] === -1 && mine.length <= 1;
    const targets = queenFirst ? [QUEEN] : s.at[QUEEN] === -1 && this.net(seat).length > 0 ? [...mine, QUEEN] : mine;
    /** Does somebody lie within [room] of the straight way from a to b? */
    const shut = (ax: number, ay: number, bx: number, by: number, room: number, not: number): boolean => {
      const [wx, wy] = [bx - ax, by - ay];
      const len = wx * wx + wy * wy;
      for (let i = 0; i < COINS; i++) {
        const c = lie[i];
        if (!c || i === not) continue;
        const [cx, cy] = [c[0] - ax, c[1] - ay];
        const t = Math.max(0, Math.min(1, (cx * wx + cy * wy) / len));
        const [ex, ey] = [cx - wx * t, cy - wy * t];
        if (ex * ex + ey * ey < room * room) return true;
      }
      return false;
    };
    const free = this.free(seat);
    const stands = (p: number): boolean => free.some((a, i) => i % 2 === 0 && p >= a && p <= free[i + 1]!);
    const usual = Array.from({ length: 11 }, (_, i) => Math.round(-REACH + (i * 2 * REACH) / 10)).filter(stands);
    const best: { f: Flick; v: number }[] = [];
    for (const t of targets) {
      const [tx, ty] = lie[t]!;
      for (const hx of [-HOLE, HOLE]) for (const hy of [-HOLE, HOLE]) {
        const far = Math.sqrt((hx - tx) * (hx - tx) + (hy - ty) * (hy - ty));
        if (far < 1) continue;
        const [ux, uy] = [(hx - tx) / far, (hy - ty) / far];
        const [gx, gy] = [tx - ux * TOUCH, ty - uy * TOUCH]; // where the striker must be when it touches
        if (Math.abs(gx) > HALF - DISC || Math.abs(gy) > HALF - DISC || gy <= -BASE) continue;
        if (shut(tx, ty, hx, hy, 2 * COIN - 60, t)) continue;
        const straight = uy > 0.05 ? Math.round(gx - (ux * (gy + BASE)) / uy) : REACH + 1;
        for (const p of straight >= -REACH && straight <= REACH && stands(straight) ? [straight, ...usual] : usual) {
          const [ax, ay] = [gx - p, gy + BASE];
          if (Math.abs(ax) > WIDEST * ay) continue;
          const len = Math.sqrt(ax * ax + ay * ay);
          const cos = (ax * ux + ay * uy) / len;
          if (cos < 0.35) continue;
          const v = ((t === QUEEN ? 1.2 : 1) * cos) / ((1 + len / 40000) * (1 + far / 25000));
          if (best.length >= 3 && v <= best[2]!.v) continue;
          if (best.some((b) => Math.abs(b.v - v) < 1e-9) || shut(p, -BASE, gx, gy, TOUCH - 40, t)) continue;
          const push = (Math.sqrt(2 * RUB * far) + DRAG * far + 30000) / (cos * 1.42);
          const power = (Math.sqrt(push * push + 2 * RUB * len) + DRAG * len - SLOWEST) / FASTER;
          if (power > 115) continue;
          best.push({ f: this.aimed(p, ax, ay, Math.max(6, power)), v });
          best.sort((a, b) => b.v - a.v);
          if (best.length > 3) best.pop();
        }
      }
    }
    return best.map((b) => b.f);
  }
  /** When no coin can be sent straight home: hard into the rose, onto a coin of one's own, or back off the far cushion. */
  private blows(seat: number): Flick[] {
    const s = this.s;
    const free = this.free(seat);
    const spot = (): number => {
      const k = 2 * pick(this.rng, free.length / 2);
      return free[k]! + pick(this.rng, free[k + 1]! - free[k]! + 1);
    };
    if (s.low === COINS && s.quiet === 0) { // the opening shot
      const p = Math.max(free[0]!, Math.min(free[1]!, pick(this.rng, 6001) - 3000));
      return [this.aimed(p, -p + pick(this.rng, 1201) - 600, BASE, 82 + pick(this.rng, 19))];
    }
    const side = sideOf(seat, this.seats);
    const want = s.at.flatMap((a, i) => (a === -1 && i !== QUEEN && this.ownerOf(i, seat) === seat ? [i] : []));
    if (want.length === 0) want.push(QUEEN);
    return [0, 1, 2].map(() => {
      const i = want[pick(this.rng, want.length)]!;
      const [x, y] = fromSide(side, s.xy[2 * i]!, s.xy[2 * i + 1]!);
      const p = spot();
      const direct = (y + BASE) * WIDEST > Math.abs(x - p) + 2000;
      const up = direct ? y + BASE : 2 * (HALF - DISC) - y + BASE;
      return this.aimed(p, x - p + pick(this.rng, 2401) - 1200, up, 55 + pick(this.rng, 46));
    });
  }

  auto(seat: number): string | null {
    if (this.s.over || seat !== this.s.turn) return null;
    const direct = this.chances(seat);
    const tries = direct.length > 0 ? direct : this.blows(seat);
    let f = tries[0]!;
    if (tries.length > 1) {
      let most = -Infinity;
      for (const t of tries) {
        const v = this.worth(seat, this.play(seat, t, false));
        if (v > most) [most, f] = [v, t];
      }
    }
    // The hand is not a machine: up to a degree beside the line, up to a fifteenth harder or softer.
    const off = (pick(this.rng, 41) + pick(this.rng, 41) - 40) / 1500;
    const hand = this.aimed(f.place, f.dx - off * f.dy, f.dy + off * f.dx, f.power * (1 + (pick(this.rng, 21) - 10) / 150));
    const powder = this.hasPowder(seat) && direct.length === 0 && this.s.low < COINS && pick(this.rng, 4) === 0;
    return JSON.stringify({ type: "shoot", ...hand, ...(powder ? { powder } : {}) });
  }

  /** Nothing is hidden on a board: every seat sees the same. */
  view(seat: number): Record<string, unknown> {
    const s = this.s;
    return {
      kind: "carrom", turn: this.turn(), phase: s.over ? "over" : "play", seat, twist: s.twist,
      lying: s.at.flatMap((a, i) => (a === -1 ? [i, s.xy[2 * i]!, s.xy[2 * i + 1]!] : [])),
      cover: !s.over && s.at[QUEEN]! >= 0 && !s.covered ? s.at[QUEEN]! : -1,
      left: s.over ? 0 : this.left(),
      run: s.run ?? 0,
      players: s.out.map((out, i) => ({
        seat: i, side: sideOf(i, this.seats), out, coins: this.net(i), queen: s.covered && s.at[QUEEN] === i, owes: s.owed[i]!, points: this.points(i), powder: this.hasPowder(i), best: s.best?.[i] ?? 0,
      })),
      legal: this.legal(seat), result: this.result(),
    };
  }
}
