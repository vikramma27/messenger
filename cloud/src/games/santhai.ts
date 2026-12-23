import {
  copyInts, entry, getIntArray, getOptInt, getString, isBoolArray, isInt, isIntArray,
  parseObject, pick, rngOrDefault, shuffle,
} from "./common.ts";
import {
  sBoard, sCustoms, sGroups, sHoldFee, sMaxRounds, sNews, sOwnable, sPassStart, sSquares, sStartCash,
} from "./santhai_board.ts";
import {
  ErrBadAction, ErrIllegal, ErrNotYourTurn, ErrOver,
  type Game, type GameEvent, type Result, type RNG,
} from "./types.ts";

// Santhai: an original property-trading board game, 2-6 seats, 36 squares.

export interface SAuction {
  square: number;
  bidder: number;
  high: number;
  highSeat: number;
  passed: boolean[];
}

export interface SOffer {
  from: number;
  to: number;
  giveSquares: number[];
  giveCoins: number;
  wantSquares: number[];
  wantCoins: number;
}

export interface SDebt {
  amount: number;
  creditor: number; // seat or -1 for the bank
  after: string; // land | move
}

export interface SState {
  seats: number;
  cash: number[];
  pos: number[];
  out: boolean[];
  held: boolean[];
  tries: number[];
  passes: number[][]; // News card ids kept as hold passes
  owner: number[]; // per square, -1 bank
  mort: boolean[];
  build: number[]; // 0..4 stalls, 5 warehouse
  deck: number[]; // next card is index 0
  newsDisc: number[]; // used News cards, reshuffled into the deck when it runs out
  turn: number;
  phase: string; // roll buy act debt auction trade over
  dice: number[];
  doubles: number;
  extra: boolean;
  round: number;
  bank: number; // coins held by the bank (may be negative): sum(cash)+bank is constant
  outOrder: number[];
  auction: SAuction | null;
  offer: SOffer | null;
  debt: SDebt | null;
  over: boolean;
  result: Result | null;
}

const bad = (): Error => new Error("invalid state");

export function newSanthai(seats: number, rng: RNG | null | undefined): Game {
  const r = rngOrDefault(rng);
  const s: SState = {
    seats, phase: "roll", round: 1, dice: [0, 0], outOrder: [],
    cash: new Array<number>(seats).fill(sStartCash),
    pos: new Array<number>(seats).fill(0),
    out: new Array<boolean>(seats).fill(false),
    held: new Array<boolean>(seats).fill(false),
    tries: new Array<number>(seats).fill(0),
    passes: Array.from({ length: seats }, () => [] as number[]),
    owner: new Array<number>(sSquares).fill(-1),
    mort: new Array<boolean>(sSquares).fill(false),
    build: new Array<number>(sSquares).fill(0),
    deck: sNews.map((_, i) => i),
    newsDisc: [],
    turn: 0, doubles: 0, extra: false, bank: 0,
    auction: null, offer: null, debt: null, over: false, result: null,
  };
  shuffle(s.deck, r);
  return new SGame(s, r);
}

// ---------- snapshot reading ----------

function asObj(x: unknown): Record<string, unknown> {
  if (typeof x !== "object" || x === null || Array.isArray(x)) throw bad();
  return x as Record<string, unknown>;
}
function ints(x: unknown): number[] {
  if (!isIntArray(x)) throw bad();
  return x.slice();
}
function int(x: unknown): number {
  if (!isInt(x)) throw bad();
  return x;
}
function bools(x: unknown): boolean[] {
  if (!isBoolArray(x)) throw bad();
  return x.slice();
}
function bool(x: unknown): boolean {
  if (typeof x !== "boolean") throw bad();
  return x;
}

function parseState(v: unknown): SState {
  const o = asObj(v);
  const passes = o["passes"];
  if (!Array.isArray(passes)) throw bad();
  let auction: SAuction | null = null;
  const a = o["auction"];
  if (a !== undefined && a !== null) {
    const m = asObj(a);
    auction = {
      square: int(m["square"]), bidder: int(m["bidder"]), high: int(m["high"]),
      highSeat: int(m["highSeat"]), passed: bools(m["passed"]),
    };
  }
  let offer: SOffer | null = null;
  const f = o["offer"];
  if (f !== undefined && f !== null) {
    const m = asObj(f);
    offer = {
      from: int(m["from"]), to: int(m["to"]), giveSquares: ints(m["giveSquares"]),
      giveCoins: int(m["giveCoins"]), wantSquares: ints(m["wantSquares"]), wantCoins: int(m["wantCoins"]),
    };
  }
  let debt: SDebt | null = null;
  const d = o["debt"];
  if (d !== undefined && d !== null) {
    const m = asObj(d);
    if (typeof m["after"] !== "string") throw bad();
    debt = { amount: int(m["amount"]), creditor: int(m["creditor"]), after: m["after"] };
  }
  let result: Result | null = null;
  const r = o["result"];
  if (r !== undefined && r !== null) {
    const m = asObj(r);
    result = { winner: int(m["winner"]), ranks: ints(m["ranks"]) };
    if (m["scores"] !== undefined && m["scores"] !== null) result.scores = ints(m["scores"]);
  }
  if (typeof o["phase"] !== "string") throw bad();
  return {
    seats: int(o["seats"]), cash: ints(o["cash"]), pos: ints(o["pos"]), out: bools(o["out"]),
    held: bools(o["held"]), tries: ints(o["tries"]), passes: passes.map(ints), owner: ints(o["owner"]),
    mort: bools(o["mort"]), build: ints(o["build"]), deck: ints(o["deck"]), newsDisc: ints(o["newsDisc"]),
    turn: int(o["turn"]), phase: o["phase"], dice: ints(o["dice"]), doubles: int(o["doubles"]),
    extra: bool(o["extra"]), round: int(o["round"]), bank: int(o["bank"]), outOrder: ints(o["outOrder"]),
    auction, offer, debt, over: bool(o["over"]), result,
  };
}

/** Resume a match from snapshot(). Throws an Error on anything unreadable or inconsistent. */
export function restoreSanthai(snapshot: string, rng: RNG | null | undefined): Game {
  let v: unknown;
  try {
    v = JSON.parse(snapshot);
  } catch (e) {
    throw new Error(`santhai snapshot: ${(e as Error).message}`);
  }
  try {
    const s = parseState(v);
    sValidate(s);
    return new SGame(s, rngOrDefault(rng));
  } catch (e) {
    throw new Error(`santhai snapshot: ${e instanceof Error ? e.message : "invalid state"}`);
  }
}

/** Throws when the state breaks an invariant. */
export function sValidate(s: SState): void {
  const n = s.seats;
  if (n < 2 || n > 6 || s.cash.length !== n || s.pos.length !== n || s.out.length !== n || s.held.length !== n ||
    s.tries.length !== n || s.passes.length !== n || s.owner.length !== sSquares || s.mort.length !== sSquares ||
    s.build.length !== sSquares || s.dice.length !== 2) {
    throw bad();
  }
  let total = s.bank;
  for (let i = 0; i < n; i++) {
    if (s.cash[i]! < 0 || s.pos[i]! < 0 || s.pos[i]! >= sSquares || s.tries[i]! < 0 || s.tries[i]! > 2) throw bad();
    if (s.out[i]! && (s.cash[i] !== 0 || s.passes[i]!.length !== 0 || s.held[i]!)) throw bad();
    if (s.held[i]! && s.pos[i] !== sCustoms) throw bad();
    total += s.cash[i]!;
  }
  if (total !== n * sStartCash) throw bad();
  for (let i = 0; i < sSquares; i++) {
    const o = s.owner[i]!;
    if (o < -1 || o >= n || (o >= 0 && (!sOwnable(i) || s.out[o]!)) || (o === -1 && (s.mort[i]! || s.build[i] !== 0))) throw bad();
    if (s.build[i]! < 0 || s.build[i]! > 5 || (s.build[i]! > 0 && (sBoard[i]!.type !== "town" || s.mort[i]!))) throw bad();
    if (s.mort[i]! && !sOwnable(i)) throw bad();
  }
  const seen = new Array<boolean>(sNews.length).fill(false);
  let cnt = 0;
  for (const l of [s.deck, s.newsDisc, ...s.passes]) {
    for (const c of l) {
      if (c < 0 || c >= sNews.length || seen[c]!) throw bad();
      seen[c] = true;
      cnt++;
    }
  }
  if (cnt !== sNews.length) throw bad();
  for (const p of s.passes) {
    for (const c of p) if (sNews[c]!.kind !== "holdPass") throw bad();
  }
  for (const d of s.dice) if (d < 0 || d > 6) throw bad();
  if (s.turn < 0 || s.turn >= n || s.doubles < 0 || s.doubles > 2 || s.round < 1 || s.round > sMaxRounds + 1) throw bad();
  for (const x of s.outOrder) if (x < 0 || x >= n || !s.out[x]!) throw bad();
  if ((s.phase === "over") !== s.over || (s.over && s.result === null)) throw bad();
  if (s.over) {
    const r = s.result!;
    if (r.winner < 0 || r.winner >= n || r.ranks.length !== n) throw bad();
    for (const x of r.ranks) if (x < 0 || x >= n) throw bad();
    if (r.scores !== undefined && r.scores.length !== n) throw bad();
    return;
  }
  let alive = 0;
  for (const o of s.out) if (!o) alive++;
  if (alive < 2 || s.out[s.turn]!) throw bad();
  const sq = s.pos[s.turn]!;
  switch (s.phase) {
    case "roll":
    case "act":
      if (s.auction !== null || s.offer !== null || s.debt !== null) throw bad();
      break;
    case "buy":
      if (!sOwnable(sq) || s.owner[sq] !== -1 || s.auction !== null || s.offer !== null || s.debt !== null) throw bad();
      break;
    case "debt": {
      const d = s.debt;
      if (d === null || d.amount <= 0 || d.creditor < -1 || d.creditor >= n || (d.after !== "land" && d.after !== "move") ||
        s.auction !== null || s.offer !== null) throw bad();
      break;
    }
    case "auction": {
      const a = s.auction;
      if (a === null || !sOwnable(a.square) || s.owner[a.square] !== -1 || a.bidder < 0 || a.bidder >= n || s.out[a.bidder]! ||
        a.passed.length !== n || a.high < 0 || a.highSeat < -1 || a.highSeat >= n || s.offer !== null || s.debt !== null) throw bad();
      break;
    }
    case "trade": {
      const o = s.offer;
      if (o === null || s.auction !== null || s.debt !== null || o.from !== s.turn || !sOfferOK(s, o)) throw bad();
      break;
    }
    default:
      throw bad();
  }
}

// ---------- helpers ----------

export function sPay(s: SState, from: number, to: number, amt: number): void {
  if (from >= 0) s.cash[from]! -= amt;
  else s.bank -= amt;
  if (to >= 0) s.cash[to]! += amt;
  else s.bank += amt;
}

export function sRedeemCost(sq: number): number {
  const m = sBoard[sq]!.mortgage;
  return m + Math.trunc((m + 9) / 10);
}

export function sGroupOwned(s: SState, owner: number, group: number): boolean {
  for (const q of sGroups[group]!) if (s.owner[q] !== owner) return false;
  return true;
}

function groupHasBuild(s: SState, sq: number): boolean {
  if (sBoard[sq]!.type !== "town") return false;
  for (const q of sGroups[sBoard[sq]!.group]!) if (s.build[q]! > 0) return true;
  return false;
}

function groupMort(s: SState, group: number): boolean {
  for (const q of sGroups[group]!) if (s.mort[q]!) return true;
  return false;
}

function owned(s: SState, owner: number, typ: string): number {
  let n = 0;
  for (let i = 0; i < sBoard.length; i++) if (sBoard[i]!.type === typ && s.owner[i] === owner) n++;
  return n;
}

export function sRent(s: SState, sq: number): number {
  const q = sBoard[sq]!;
  const o = s.owner[sq]!;
  switch (q.type) {
    case "town": {
      let r = q.rents[s.build[sq]!]!;
      if (s.build[sq] === 0 && sGroupOwned(s, o, q.group)) r *= 2;
      return r;
    }
    case "ferry":
      return q.rents[owned(s, o, "ferry") - 1]!;
    case "workshop": {
      let m = q.rents[0]!;
      if (owned(s, o, "workshop") >= 2) m = q.rents[1]!;
      return (s.dice[0]! + s.dice[1]!) * m;
    }
  }
  return 0;
}

export function sWorth(s: SState, seat: number): number {
  let w = s.cash[seat]!;
  for (let i = 0; i < sBoard.length; i++) {
    if (s.owner[i] !== seat) continue;
    w += s.mort[i]! ? sBoard[i]!.mortgage : sBoard[i]!.price;
    w += s.build[i]! * sBoard[i]!.buildCost;
  }
  return w;
}

function canBuild(s: SState, seat: number, sq: number): boolean {
  if (!sOwnable(sq) || sBoard[sq]!.type !== "town" || s.owner[sq] !== seat || s.build[sq]! >= 5) return false;
  const g = sBoard[sq]!.group;
  if (!sGroupOwned(s, seat, g) || groupMort(s, g) || s.cash[seat]! < sBoard[sq]!.buildCost) return false;
  for (const q of sGroups[g]!) if (s.build[q]! < s.build[sq]!) return false;
  return true;
}

function canSell(s: SState, seat: number, sq: number): boolean {
  if (!sOwnable(sq) || s.owner[sq] !== seat || s.build[sq]! <= 0) return false;
  for (const q of sGroups[sBoard[sq]!.group]!) if (s.build[q]! > s.build[sq]!) return false;
  return true;
}

function canMortgage(s: SState, seat: number, sq: number): boolean {
  return sOwnable(sq) && s.owner[sq] === seat && !s.mort[sq]! && !groupHasBuild(s, sq);
}

function canRedeem(s: SState, seat: number, sq: number): boolean {
  return sOwnable(sq) && s.owner[sq] === seat && s.mort[sq]! && s.cash[seat]! >= sRedeemCost(sq);
}

/** Checks an offer against the current state. */
export function sOfferOK(s: SState, o: SOffer): boolean {
  if (o.from < 0 || o.from >= s.seats || o.to < 0 || o.to >= s.seats || o.from === o.to || s.out[o.from]! || s.out[o.to]!) return false;
  if (o.giveCoins < 0 || o.wantCoins < 0 || o.giveCoins > s.cash[o.from]! || o.wantCoins > s.cash[o.to]!) return false;
  if (o.giveSquares.length + o.wantSquares.length === 0 && o.giveCoins === 0 && o.wantCoins === 0) return false;
  const seen = new Set<number>();
  const sides = [o.giveSquares, o.wantSquares];
  for (let side = 0; side < 2; side++) {
    const l = sides[side]!;
    const owner = side === 1 ? o.to : o.from;
    if (l.length > sSquares) return false;
    for (const q of l) {
      if (!sOwnable(q) || seen.has(q) || s.owner[q] !== owner || groupHasBuild(s, q)) return false;
      seen.add(q);
    }
  }
  return true;
}

function copyOffer(o: SOffer): SOffer {
  return {
    from: o.from, to: o.to, giveSquares: o.giveSquares.slice(), giveCoins: o.giveCoins,
    wantSquares: o.wantSquares.slice(), wantCoins: o.wantCoins,
  };
}

function completes(s: SState, seat: number, sq: number): boolean {
  if (sBoard[sq]!.type !== "town") return false;
  for (const q of sGroups[sBoard[sq]!.group]!) if (q !== sq && s.owner[q] !== seat) return false;
  return true;
}

function lotValue(s: SState, seat: number, sq: number): number {
  let v = sBoard[sq]!.price;
  if (s.mort[sq]!) v = sBoard[sq]!.mortgage;
  if (completes(s, seat, sq)) v += Math.trunc(sBoard[sq]!.price / 2);
  return v;
}

// ---------- engine ----------

export class SGame implements Game {
  s: SState;
  rng: RNG;
  ev: GameEvent[] = [];

  constructor(s: SState, rng: RNG) {
    this.s = s;
    this.rng = rng;
  }

  private emit(t: string, seat: number, data?: unknown): void {
    const e: GameEvent = { type: t, seat };
    if (data !== undefined) e.data = data;
    this.ev.push(e);
  }

  turn(): number {
    const s = this.s;
    if (s.over) return -1;
    if (s.phase === "auction" && s.auction !== null) return s.auction.bidder;
    if (s.phase === "trade" && s.offer !== null) return s.offer.to;
    return s.turn;
  }

  result(): Result | null {
    const r = this.s.result;
    if (r === null) return null;
    const c: Result = { winner: r.winner, ranks: copyInts(r.ranks) };
    if (r.scores !== undefined && r.scores.length > 0) c.scores = copyInts(r.scores);
    return c;
  }

  snapshot(): string {
    const s = this.s;
    const o: Record<string, unknown> = {
      seats: s.seats, cash: s.cash, pos: s.pos, out: s.out, held: s.held, tries: s.tries, passes: s.passes,
      owner: s.owner, mort: s.mort, build: s.build, deck: s.deck, newsDisc: s.newsDisc, turn: s.turn,
      phase: s.phase, dice: s.dice, doubles: s.doubles, extra: s.extra, round: s.round, bank: s.bank,
      outOrder: s.outOrder,
    };
    if (s.auction !== null) o["auction"] = s.auction;
    if (s.offer !== null) o["offer"] = s.offer;
    if (s.debt !== null) o["debt"] = s.debt;
    o["over"] = s.over;
    if (s.result !== null) o["result"] = s.result;
    return JSON.stringify(o);
  }

  private collect(seat: number, amt: number, why: string): void {
    sPay(this.s, -1, seat, amt);
    this.emit("collect", seat, { amount: amt, why });
  }

  /** Takes amt from seat for creditor (-1 bank), or opens the debt phase. */
  private charge(seat: number, amt: number, creditor: number, after: string, why: string, sq: number): void {
    const s = this.s;
    if (amt <= 0) {
      this.finishCharge(after);
      return;
    }
    if (s.cash[seat]! >= amt) {
      sPay(s, seat, creditor, amt);
      this.emit(why, seat, { amount: amt, to: creditor, square: sq });
      this.finishCharge(after);
      return;
    }
    s.debt = { amount: amt, creditor, after };
    s.phase = "debt";
    this.emit("debt", seat, { amount: amt, creditor, why, square: sq });
  }

  private finishCharge(after: string): void {
    if (after === "move") {
      this.moveBy(this.s.dice[0]! + this.s.dice[1]!);
      return;
    }
    this.cont();
  }

  /** Resumes the turn after a square has been resolved. */
  private cont(): void {
    const s = this.s;
    if (s.over || this.checkEnd()) return;
    if (s.out[s.turn]!) {
      this.nextTurn();
      return;
    }
    if (s.extra && !s.held[s.turn]!) {
      s.extra = false;
      s.phase = "roll";
      return;
    }
    s.extra = false;
    s.phase = "act";
  }

  private nextTurn(): void {
    const s = this.s;
    const prev = s.turn;
    let n = prev;
    for (let i = 0; i < s.seats; i++) {
      n = (n + 1) % s.seats;
      if (!s.out[n]!) break;
    }
    s.doubles = 0;
    s.extra = false;
    s.offer = null;
    s.debt = null;
    s.auction = null;
    if (n <= prev) {
      s.round++;
      if (s.round > sMaxRounds) {
        this.endByWorth();
        return;
      }
      this.emit("round", n, { round: s.round });
    }
    s.turn = n;
    s.phase = "roll";
  }

  private checkEnd(): boolean {
    const s = this.s;
    const alive: number[] = [];
    for (let i = 0; i < s.seats; i++) if (!s.out[i]!) alive.push(i);
    if (alive.length > 1) return false;
    const ranks = alive.slice();
    for (let i = s.outOrder.length - 1; i >= 0; i--) ranks.push(s.outOrder[i]!);
    this.over(ranks);
    return true;
  }

  private endByWorth(): void {
    const s = this.s;
    const ranks: number[] = [];
    for (let i = 0; i < s.seats; i++) if (!s.out[i]!) ranks.push(i);
    ranks.sort((a, b) => sWorth(s, b) - sWorth(s, a)); // stable: equals keep their order
    for (let i = s.outOrder.length - 1; i >= 0; i--) ranks.push(s.outOrder[i]!);
    this.over(ranks);
  }

  private over(ranks: number[]): void {
    const s = this.s;
    const scores = new Array<number>(s.seats).fill(0);
    for (let i = 0; i < scores.length; i++) if (!s.out[i]!) scores[i] = sWorth(s, i);
    s.over = true;
    s.phase = "over";
    s.auction = null;
    s.offer = null;
    s.debt = null;
    s.result = { winner: ranks[0]!, ranks: ranks.slice(), scores: scores.slice() };
    this.emit("gameOver", ranks[0]!, { ranks: ranks.slice(), scores: scores.slice() });
  }

  private toCustoms(seat: number, why: string): void {
    const s = this.s;
    s.pos[seat] = sCustoms;
    s.held[seat] = true;
    s.tries[seat] = 0;
    s.doubles = 0;
    s.extra = false;
    this.emit("customs", seat, { why });
  }

  private moveBy(n: number): void {
    const s = this.s;
    const seat = s.turn;
    const from = s.pos[seat]!;
    const to = (from + n) % sSquares;
    s.pos[seat] = to;
    this.emit("move", seat, { from, to });
    if (from + n >= sSquares) this.collect(seat, sPassStart, "passStart");
    this.land();
  }

  /** Moves forward to square `to`, collecting the passing bonus when it wraps. */
  private advanceTo(to: number): void {
    const s = this.s;
    const seat = s.turn;
    const from = s.pos[seat]!;
    s.pos[seat] = to;
    this.emit("move", seat, { from, to });
    if (to < from) this.collect(seat, sPassStart, "passStart");
    this.land();
  }

  private land(): void {
    const s = this.s;
    const seat = s.turn;
    const sq = s.pos[seat]!;
    const q = sBoard[sq]!;
    switch (q.type) {
      case "toll":
        this.charge(seat, q.amount, -1, "land", "toll", sq);
        break;
      case "goCustoms":
        this.toCustoms(seat, "gate");
        this.cont();
        break;
      case "news":
        this.drawNews();
        break;
      case "town":
      case "ferry":
      case "workshop": {
        const o = s.owner[sq]!;
        if (o === -1) s.phase = "buy";
        else if (o === seat || s.mort[sq]!) this.cont();
        else this.charge(seat, sRent(s, sq), o, "land", "rent", sq);
        break;
      }
      default:
        this.cont();
    }
  }

  private drawNews(): void {
    const s = this.s;
    const seat = s.turn;
    if (s.deck.length === 0) {
      s.deck = s.newsDisc;
      s.newsDisc = [];
      shuffle(s.deck, this.rng);
    }
    if (s.deck.length === 0) {
      this.cont();
      return;
    }
    const id = s.deck[0]!;
    s.deck = s.deck.slice(1);
    const c = sNews[id]!;
    this.emit("news", seat, { card: id, key: c.key, text: c.text });
    if (c.kind === "holdPass") s.passes[seat]!.push(id);
    else s.newsDisc.push(id);
    switch (c.kind) {
      case "collect":
        this.collect(seat, c.arg, "news");
        this.cont();
        break;
      case "pay":
        this.charge(seat, c.arg, -1, "land", "newsPay", s.pos[seat]!);
        break;
      case "perBuilding": {
        let tot = 0;
        for (let i = 0; i < sBoard.length; i++) {
          if (s.owner[i] === seat && s.build[i]! > 0) {
            if (s.build[i] === 5) tot += c.arg2;
            else tot += s.build[i]! * c.arg;
          }
        }
        this.charge(seat, tot, -1, "land", "newsPay", s.pos[seat]!);
        break;
      }
      case "moveTo":
        this.advanceTo(c.arg);
        break;
      case "back": {
        const from = s.pos[seat]!;
        s.pos[seat] = (((from - c.arg) % sSquares) + sSquares) % sSquares;
        this.emit("move", seat, { from, to: s.pos[seat]! });
        this.land();
        break;
      }
      case "nearestFerry":
      case "nearestWorkshop": {
        const typ = c.kind === "nearestWorkshop" ? "workshop" : "ferry";
        for (let i = 1; i <= sSquares; i++) {
          const t = (s.pos[seat]! + i) % sSquares;
          if (sBoard[t]!.type === typ) {
            this.advanceTo(t);
            return;
          }
        }
        break;
      }
      case "customs":
        this.toCustoms(seat, "news");
        this.cont();
        break;
      default: // holdPass
        this.cont();
    }
  }

  private doRoll(): void {
    const s = this.s;
    const seat = s.turn;
    const d1 = pick(this.rng, 6) + 1;
    const d2 = pick(this.rng, 6) + 1;
    s.dice = [d1, d2];
    const dbl = d1 === d2;
    this.emit("roll", seat, { dice: [d1, d2], double: dbl });
    if (s.held[seat]!) {
      s.extra = false;
      if (dbl) {
        s.held[seat] = false;
        s.tries[seat] = 0;
        this.emit("released", seat, { how: "double" });
        this.moveBy(d1 + d2);
        return;
      }
      s.tries[seat]!++;
      if (s.tries[seat]! >= 3) {
        s.held[seat] = false;
        s.tries[seat] = 0;
        this.emit("released", seat, { how: "forced" });
        this.charge(seat, sHoldFee, -1, "move", "holdFee", sCustoms);
        return;
      }
      s.phase = "act";
      return;
    }
    if (dbl) {
      s.doubles++;
      if (s.doubles >= 3) {
        this.toCustoms(seat, "tripleDouble");
        s.phase = "act";
        return;
      }
      s.extra = true;
    } else {
      s.extra = false;
      s.doubles = 0;
    }
    this.moveBy(d1 + d2);
  }

  private startAuction(sq: number): void {
    const s = this.s;
    s.auction = { square: sq, bidder: s.turn, high: 0, highSeat: -1, passed: new Array<boolean>(s.seats).fill(false) };
    s.phase = "auction";
    this.emit("auctionStart", s.turn, { square: sq });
    this.auctionAdvance(s.turn);
  }

  private auctionAdvance(from: number): void {
    const s = this.s;
    const a = s.auction!;
    for (let i = 1; i <= s.seats; i++) {
      const n = (from + i) % s.seats;
      if (s.out[n]! || a.passed[n]! || n === a.highSeat) continue;
      if (s.cash[n]! < a.high + 10) {
        a.passed[n] = true;
        continue;
      }
      a.bidder = n;
      return;
    }
    this.endAuction();
  }

  private endAuction(): void {
    const s = this.s;
    const a = s.auction!;
    if (a.highSeat >= 0) {
      sPay(s, a.highSeat, -1, a.high);
      s.owner[a.square] = a.highSeat;
    }
    this.emit("auctionEnd", a.highSeat, { square: a.square, winner: a.highSeat, price: a.high });
    s.auction = null;
    s.phase = "act";
    this.cont();
  }

  /** Removes a seat: coins and lots go to the creditor (seat) or back to the bank (-1). */
  private eliminate(seat: number, creditor: number): void {
    const s = this.s;
    if (creditor === seat || creditor >= s.seats || (creditor >= 0 && s.out[creditor]!)) creditor = -1;
    const c = s.cash[seat]!;
    if (c > 0) sPay(s, seat, creditor, c);
    for (let i = 0; i < s.owner.length; i++) {
      if (s.owner[i] !== seat) continue;
      s.build[i] = 0;
      if (creditor >= 0) {
        s.owner[i] = creditor;
      } else {
        s.owner[i] = -1;
        s.mort[i] = false;
      }
    }
    s.newsDisc.push(...s.passes[seat]!);
    s.passes[seat] = [];
    s.out[seat] = true;
    s.held[seat] = false;
    s.outOrder.push(seat);
    this.emit("bankrupt", seat, { creditor });
  }

  private checkDebt(): void {
    const s = this.s;
    if (s.phase !== "debt" || s.debt === null || s.cash[s.turn]! < s.debt.amount) return;
    const d = s.debt;
    sPay(s, s.turn, d.creditor, d.amount);
    s.debt = null;
    this.emit("debtPaid", s.turn, { amount: d.amount, to: d.creditor });
    s.phase = "act";
    this.finishCharge(d.after);
  }

  apply(seat: number, raw: string | null | undefined): GameEvent[] {
    const s = this.s;
    if (s.over) throw ErrOver;
    // decode every field first, so a wrong one stops the whole action
    const o = parseObject(raw);
    const type = getString(o, "type");
    const amount = getOptInt(o, "amount");
    const square = getOptInt(o, "square");
    const to = getOptInt(o, "to");
    const giveSquares = getIntArray(o, "giveSquares");
    const giveCoins = getOptInt(o, "giveCoins");
    const wantSquares = getIntArray(o, "wantSquares");
    const wantCoins = getOptInt(o, "wantCoins");
    switch (type) {
      case "roll": case "buy": case "decline": case "bid": case "pass": case "build": case "sellBuilding":
      case "mortgage": case "redeem": case "offer": case "accept": case "reject": case "withdraw":
      case "payHold": case "useHoldPass": case "endTurn": case "bankrupt":
        break;
      default:
        throw ErrBadAction;
    }
    if (!Number.isInteger(seat) || seat < 0 || seat >= s.seats || s.out[seat]!) throw ErrIllegal;
    if (type === "withdraw") {
      if (s.phase !== "trade" || s.offer === null || s.offer.from !== seat) throw ErrIllegal;
      this.ev = [];
      this.emit("tradeWithdrawn", seat);
      s.offer = null;
      s.phase = "act";
      return this.ev;
    }
    if (seat !== this.turn()) throw ErrNotYourTurn;
    let sq = -1;
    switch (type) {
      case "build": case "sellBuilding": case "mortgage": case "redeem":
        if (square === undefined || square < 0 || square >= sSquares) throw ErrBadAction;
        sq = square;
    }
    const ph = s.phase;
    switch (type) {
      case "roll":
        if (ph !== "roll") throw ErrIllegal;
        this.ev = [];
        this.doRoll();
        break;
      case "payHold":
        if (ph !== "roll" || !s.held[seat]! || s.cash[seat]! < sHoldFee) throw ErrIllegal;
        this.ev = [];
        sPay(s, seat, -1, sHoldFee);
        s.held[seat] = false;
        s.tries[seat] = 0;
        this.emit("released", seat, { how: "paid", amount: sHoldFee });
        break;
      case "useHoldPass": {
        if (ph !== "roll" || !s.held[seat]! || s.passes[seat]!.length === 0) throw ErrIllegal;
        this.ev = [];
        const id = s.passes[seat]!.pop()!;
        s.newsDisc.push(id);
        s.held[seat] = false;
        s.tries[seat] = 0;
        this.emit("released", seat, { how: "pass" });
        break;
      }
      case "buy": {
        const pos = s.pos[seat]!;
        if (ph !== "buy" || s.cash[seat]! < sBoard[pos]!.price) throw ErrIllegal;
        this.ev = [];
        sPay(s, seat, -1, sBoard[pos]!.price);
        s.owner[pos] = seat;
        this.emit("buy", seat, { square: pos, price: sBoard[pos]!.price });
        this.cont();
        break;
      }
      case "decline":
        if (ph !== "buy") throw ErrIllegal;
        this.ev = [];
        this.emit("decline", seat, { square: s.pos[seat]! });
        this.startAuction(s.pos[seat]!);
        break;
      case "bid": {
        if (ph !== "auction" || amount === undefined) throw ErrIllegal;
        if (amount < s.auction!.high + 10 || amount > s.cash[seat]!) throw ErrIllegal;
        this.ev = [];
        s.auction!.high = amount;
        s.auction!.highSeat = seat;
        this.emit("bid", seat, { amount, square: s.auction!.square });
        this.auctionAdvance(seat);
        break;
      }
      case "pass":
        if (ph !== "auction") throw ErrIllegal;
        this.ev = [];
        s.auction!.passed[seat] = true;
        this.emit("auctionPass", seat);
        this.auctionAdvance(seat);
        break;
      case "build":
        if (ph !== "act" || !canBuild(s, seat, sq)) throw ErrIllegal;
        this.ev = [];
        sPay(s, seat, -1, sBoard[sq]!.buildCost);
        s.build[sq]!++;
        this.emit("build", seat, { square: sq, level: s.build[sq]!, cost: sBoard[sq]!.buildCost });
        break;
      case "sellBuilding":
        if ((ph !== "act" && ph !== "debt") || !canSell(s, seat, sq)) throw ErrIllegal;
        this.ev = [];
        sPay(s, -1, seat, Math.trunc(sBoard[sq]!.buildCost / 2));
        s.build[sq]!--;
        this.emit("sellBuilding", seat, { square: sq, level: s.build[sq]!, refund: Math.trunc(sBoard[sq]!.buildCost / 2) });
        this.checkDebt();
        break;
      case "mortgage":
        if ((ph !== "act" && ph !== "debt") || !canMortgage(s, seat, sq)) throw ErrIllegal;
        this.ev = [];
        sPay(s, -1, seat, sBoard[sq]!.mortgage);
        s.mort[sq] = true;
        this.emit("mortgage", seat, { square: sq, value: sBoard[sq]!.mortgage });
        this.checkDebt();
        break;
      case "redeem":
        if (ph !== "act" || !canRedeem(s, seat, sq)) throw ErrIllegal;
        this.ev = [];
        sPay(s, seat, -1, sRedeemCost(sq));
        s.mort[sq] = false;
        this.emit("redeem", seat, { square: sq, cost: sRedeemCost(sq) });
        break;
      case "offer": {
        if (ph !== "act" || to === undefined) throw ErrIllegal;
        const of: SOffer = {
          from: seat, to, giveSquares: giveSquares.slice(), giveCoins: giveCoins ?? 0,
          wantSquares: wantSquares.slice(), wantCoins: wantCoins ?? 0,
        };
        if (!sOfferOK(s, of)) throw ErrIllegal;
        this.ev = [];
        s.offer = of;
        s.phase = "trade";
        this.emit("offer", seat, copyOffer(of));
        break;
      }
      case "accept": {
        if (ph !== "trade" || s.offer === null || !sOfferOK(s, s.offer)) throw ErrIllegal;
        this.ev = [];
        const of = s.offer;
        for (const q of of.giveSquares) s.owner[q] = of.to;
        for (const q of of.wantSquares) s.owner[q] = of.from;
        sPay(s, of.from, of.to, of.giveCoins);
        sPay(s, of.to, of.from, of.wantCoins);
        s.offer = null;
        s.phase = "act";
        this.emit("tradeDone", seat, copyOffer(of));
        break;
      }
      case "reject":
        if (ph !== "trade" || s.offer === null) throw ErrIllegal;
        this.ev = [];
        this.emit("tradeRejected", seat, { from: s.offer.from });
        s.offer = null;
        s.phase = "act";
        break;
      case "endTurn":
        if (ph !== "act") throw ErrIllegal;
        this.ev = [];
        this.emit("endTurn", seat);
        this.nextTurn();
        break;
      case "bankrupt": {
        if (ph !== "debt" || s.debt === null) throw ErrIllegal;
        this.ev = [];
        const cr = s.debt.creditor;
        s.debt = null;
        this.eliminate(seat, cr);
        if (!this.checkEnd()) this.nextTurn();
        break;
      }
    }
    return this.ev;
  }

  forfeit(seat: number): GameEvent[] {
    const s = this.s;
    if (s.over || !Number.isInteger(seat) || seat < 0 || seat >= s.seats || s.out[seat]!) return [];
    this.ev = [];
    this.emit("forfeit", seat);
    this.eliminate(seat, -1);
    if (this.checkEnd()) return this.ev;
    if (s.debt !== null && s.debt.creditor === seat) s.debt.creditor = -1;
    const a = s.auction;
    if (a !== null) {
      a.passed[seat] = true;
      if (a.highSeat === seat) a.highSeat = -1;
      if (a.bidder === seat) this.auctionAdvance(seat);
      return this.ev;
    }
    const o = s.offer;
    if (o !== null && (o.from === seat || o.to === seat)) {
      s.offer = null;
      s.phase = "act";
    }
    if (s.turn === seat) this.nextTurn();
    return this.ev;
  }

  // ---------- auto ----------

  auto(seat: number): string | null {
    const s = this.s;
    if (s.over || !Number.isInteger(seat) || seat < 0 || seat >= s.seats || seat !== this.turn()) return null;
    const cash = s.cash[seat]!;
    switch (s.phase) {
      case "roll":
        if (s.held[seat]!) {
          if (s.passes[seat]!.length > 0) return `{"type":"useHoldPass"}`;
          if (cash >= 400) return `{"type":"payHold"}`;
        }
        return `{"type":"roll"}`;
      case "buy": {
        const sq = s.pos[seat]!;
        if (cash >= sBoard[sq]!.price && (cash - sBoard[sq]!.price >= 150 || completes(s, seat, sq))) return `{"type":"buy"}`;
        return `{"type":"decline"}`;
      }
      case "auction": {
        const a = s.auction!;
        let limit = lotValue(s, seat, a.square);
        if (limit > cash - 100) limit = cash - 100;
        const min = a.high + 10;
        if (min > limit) return `{"type":"pass"}`;
        const amt = min + Math.trunc(Math.trunc((limit - min) / 4) / 10) * 10;
        return `{"type":"bid","amount":${amt}}`;
      }
      case "trade": {
        const o = s.offer!;
        if (!sOfferOK(s, o)) return `{"type":"reject"}`;
        let recv = o.giveCoins;
        let give = o.wantCoins;
        for (const q of o.giveSquares) recv += lotValue(s, seat, q);
        for (const q of o.wantSquares) {
          if (sGroupOwned(s, seat, sBoard[q]!.group) && sBoard[q]!.type === "town") return `{"type":"reject"}`;
          give += sBoard[q]!.price;
          if (completes(s, o.from, q)) give += sBoard[q]!.price;
        }
        if (recv * 10 >= give * 11 + 250) return `{"type":"accept"}`;
        return `{"type":"reject"}`;
      }
      case "act": {
        let best = -1;
        let bl = 99;
        let bg = -1;
        for (let q = 1; q < sSquares; q++) {
          if (canBuild(s, seat, q) && cash - sBoard[q]!.buildCost >= 150 &&
            (s.build[q]! < bl || (s.build[q] === bl && sBoard[q]!.group > bg))) {
            best = q;
            bl = s.build[q]!;
            bg = sBoard[q]!.group;
          }
        }
        if (best >= 0) return `{"type":"build","square":${best}}`;
        for (let q = 1; q < sSquares; q++) {
          if (canRedeem(s, seat, q) && cash - sRedeemCost(q) >= 300) return `{"type":"redeem","square":${q}}`;
        }
        return `{"type":"endTurn"}`;
      }
      case "debt": {
        const need = s.debt!.amount - cash;
        let best = -1;
        let lvl = 0;
        for (let q = 0; q < sSquares; q++) {
          if (canSell(s, seat, q) && s.build[q]! > lvl) {
            best = q;
            lvl = s.build[q]!;
          }
        }
        if (best >= 0) return `{"type":"sellBuilding","square":${best}}`;
        best = -1;
        for (let q = 0; q < sSquares; q++) {
          if (!canMortgage(s, seat, q)) continue;
          const m = sBoard[q]!.mortgage;
          if (best < 0) {
            best = q;
            continue;
          }
          const bm = sBoard[best]!.mortgage;
          if ((bm < need && m > bm) || (m >= need && bm >= need && m < bm) || (m >= need && bm < need)) best = q;
        }
        if (best >= 0) return `{"type":"mortgage","square":${best}}`;
        return `{"type":"bankrupt"}`;
      }
    }
    return null;
  }

  // ---------- view ----------

  legal(seat: number): Record<string, unknown>[] {
    const s = this.s;
    const l: Record<string, unknown>[] = [];
    if (s.over || !Number.isInteger(seat) || seat < 0 || seat >= s.seats || s.out[seat]!) return l;
    if (s.phase === "trade" && s.offer !== null && s.offer.from === seat) return [entry("withdraw")];
    if (seat !== this.turn()) return l;
    switch (s.phase) {
      case "roll":
        l.push(entry("roll"));
        if (s.held[seat]!) {
          if (s.cash[seat]! >= sHoldFee) l.push(entry("payHold", "amount", sHoldFee));
          if (s.passes[seat]!.length > 0) l.push(entry("useHoldPass"));
        }
        break;
      case "buy": {
        const pos = s.pos[seat]!;
        if (s.cash[seat]! >= sBoard[pos]!.price) l.push(entry("buy", "square", pos, "price", sBoard[pos]!.price));
        l.push(entry("decline"));
        break;
      }
      case "auction":
        l.push(entry("pass"));
        if (s.cash[seat]! >= s.auction!.high + 10) l.push(entry("bid", "min", s.auction!.high + 10, "max", s.cash[seat]!));
        break;
      case "trade":
        l.push(entry("accept"), entry("reject"));
        break;
      case "act":
      case "debt": {
        for (let q = 0; q < sSquares; q++) {
          if (s.phase === "act" && canBuild(s, seat, q)) l.push(entry("build", "square", q, "cost", sBoard[q]!.buildCost));
          if (canSell(s, seat, q)) l.push(entry("sellBuilding", "square", q, "refund", Math.trunc(sBoard[q]!.buildCost / 2)));
          if (canMortgage(s, seat, q)) l.push(entry("mortgage", "square", q, "value", sBoard[q]!.mortgage));
          if (s.phase === "act" && canRedeem(s, seat, q)) l.push(entry("redeem", "square", q, "cost", sRedeemCost(q)));
        }
        if (s.phase === "act") {
          const to: number[] = [];
          for (let i = 0; i < s.seats; i++) if (i !== seat && !s.out[i]!) to.push(i);
          l.push(entry("offer", "to", to.length > 0 ? to : null), entry("endTurn"));
        } else {
          l.push(entry("bankrupt"));
        }
        break;
      }
    }
    return l;
  }

  view(seat: number): Record<string, unknown> {
    const s = this.s;
    const players: Record<string, unknown>[] = [];
    for (let i = 0; i < s.seats; i++) {
      players.push({
        seat: i, cash: s.cash[i]!, pos: s.pos[i]!, out: s.out[i]!, held: s.held[i]!,
        tries: s.tries[i]!, passes: s.passes[i]!.length, worth: sWorth(s, i),
      });
    }
    const lots: Record<string, unknown>[] = [];
    for (let i = 0; i < sBoard.length; i++) {
      if (sOwnable(i)) lots.push({ square: i, owner: s.owner[i]!, mortgaged: s.mort[i]!, build: s.build[i]! });
    }
    const a = s.auction;
    return {
      kind: "santhai", turn: this.turn(), phase: s.phase, seat, round: s.round, maxRounds: sMaxRounds,
      roller: s.turn, dice: copyInts(s.dice), doubles: s.doubles, players, lots,
      newsLeft: s.deck.length,
      auction: a === null ? null : {
        square: a.square, bidder: a.bidder, high: a.high, highSeat: a.highSeat, passed: a.passed.slice(),
      },
      offer: s.offer === null ? null : copyOffer(s.offer),
      debt: s.debt === null ? null : { amount: s.debt.amount, creditor: s.debt.creditor, after: s.debt.after },
      boardVersion: 1,
      legal: this.legal(seat),
      result: this.result(),
    };
  }
}
