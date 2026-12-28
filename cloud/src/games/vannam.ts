// Vannam: a shed-your-hand colour-matching card game. 108 cards, ids 0..107:
//   suit s (0..3) owns ids s*25 .. s*25+24:
//     +0 the zero; +1..+18 numbers 1-9 two each (id = +1 + (n-1)*2 + copy);
//     +19,+20 pause; +21,+22 turn; +23,+24 take2
//   100..103 any, 104..107 any4.
// With the twist 16 coloured cards join, four of each suit (124 cards):
//   108..115 xray, two of each suit: one random card of another player turns its face to whoever played this
//   116..119 gift: a card of one's own choice goes to another player; the last card cannot be given away
//   120..123 trade: both hands change places
//
// A turn runs by itself. Whoever holds nothing that fits is given a card by the table after a moment. If that card does not fit
// either, the turn is over in the same step; if it does, it is offered: played by a touch, kept when nobody touches it. A
// person's time that runs out costs one card and never plays one for them. The words of the moves are as they always were
// (`draw`, `pass`), so that an older app at the same table still finds what its buttons send.
import {
  containsInt,
  copyInts,
  entry,
  getBool,
  getOptInt,
  getString,
  isBoolArray,
  isInt,
  isIntArray,
  parseObject,
  removeInt,
  rngOrDefault,
  shuffle,
} from "./common.ts";
import { ErrBadAction, ErrIllegal, ErrNotYourTurn, ErrOver } from "./types.ts";
import type { Game, GameEvent, Result, RNG } from "./types.ts";

export const vCards = 108;
export const vTwistCards = 124;

export const vSuitNames: string[] = ["kaavi", "manjal", "pachai", "neelam"];

export function vSuit(id: number): number {
  if (id >= 120) return id - 120;
  if (id >= 116) return id - 116;
  if (id >= 108) return (id - 108) >> 1;
  if (id >= 100) return -1;
  return Math.floor(id / 25);
}

/** The kind and (for numbers) the face value. */
export function vKind(id: number): [string, number] {
  if (id >= 120) return ["trade", 0];
  if (id >= 116) return ["gift", 0];
  if (id >= 108) return ["xray", 0];
  if (id >= 104) return ["any4", 0];
  if (id >= 100) return ["any", 0];
  const r = id % 25;
  if (r === 0) return ["num", 0];
  if (r <= 18) return ["num", Math.floor((r - 1) / 2) + 1];
  if (r <= 20) return ["pause", 0];
  if (r <= 22) return ["turn", 0];
  return ["take2", 0];
}

export function vPoints(id: number): number {
  const [k, v] = vKind(id);
  switch (k) {
    case "num":
      return v;
    case "any":
    case "any4":
      return 50;
  }
  return 20;
}

export interface VCardView {
  id: number;
  suit: string; // "" for any / any4
  kind: string;
  value: number;
}

export function vView(id: number): VCardView {
  const [k, v] = vKind(id);
  let n = "";
  const s = vSuit(id);
  if (s >= 0) n = vSuitNames[s]!;
  return { id, suit: n, kind: k, value: v };
}

export interface VState {
  seats: number;
  hands: number[][];
  draw: number[]; // top = last
  disc: number[]; // top = last
  suit: number; // suit in force
  turn: number;
  dir: number;
  phase: string; // play | drawn | over
  drawn: number; // card drawn this turn, -1 none
  catch: number; // seat holding one undeclared card, -1 none
  out: boolean[];
  over: boolean;
  result?: Result;
  twist?: boolean; // the deck of 124; tables from before it have the plain deck
  known?: [number, number][]; // [seat, card]: this seat has seen this card in somebody else's hand
  n?: number; // how many steps the match has had: each has its own moment. Tables from before it have none
}

/** What the table does by itself next, for everybody to see: nothing, "draw" (nothing fits), or "keep" (the card that was drawn fits and is offered). */
export type VSoon = "" | "draw" | "keep";

/** The service counts the table's own moments in units of this (its LOOK_MS). */
const UNIT = 1900;
/** The light goes to the next seat after what was shown (the app's HANDOVER). */
const HANDOVER = 650;
/** Then the table draws for a hand that nothing fits. The hand shakes its head while the light arrives and afterwards: about 0.8 s of both together. */
const SHAKE_MS = 450;
/** How long a drawn card that fits lies there to be played. */
export const OFFER_MS = 5000;
/** So much longer it lies there, once, while the person who has touched it chooses a colour or somebody (the signal pick). */
export const CHOICE_MS = 7000;

/**
 * How long the phones show each thing that happens, one after the other, in ms: the same numbers stand in the app's Shades.kt
 * (object Pace). Change both together.
 */
export const vPace = { least: 850, deal: 3900, play: 660, skip: 360, wild: 240, reverse: 600, penalty: 460, card: 130, draw: 660, pass: 300, last: 600, caught: 820, shuffle: 520, person: 1300, left: 500 } as const;

const deckOf = (s: { twist?: boolean }): number => (s.twist ? vTwistCards : vCards);

export function newVannam(seats: number, rng: RNG | null | undefined, twist = false): Game {
  const r = rngOrDefault(rng);
  const s: VState = {
    seats,
    hands: [],
    draw: [],
    disc: [],
    suit: 0,
    turn: 0,
    dir: 1,
    phase: "play",
    drawn: -1,
    catch: -1,
    out: new Array<boolean>(seats).fill(false),
    over: false,
  };
  if (twist) {
    s.twist = true;
    s.known = [];
  }
  const deck: number[] = [];
  for (let i = 0; i < deckOf(s); i++) deck.push(i);
  shuffle(deck, r);
  for (let i = 0; i < seats; i++) s.hands.push([]);
  for (let i = 0; i < 7 * seats; i++) {
    s.hands[i % seats]!.push(deck.pop()!);
  }
  // First card: any / any4 and the cards of the twist go back into the pile, which is reshuffled.
  for (let tries = 0; ; tries++) {
    const top = deck[deck.length - 1]!;
    if (top < 100) break;
    if (tries > 200) {
      // cannot realistically happen; keep the loop bounded
      for (let i = 0; i < deck.length; i++) {
        if (deck[i]! < 100) {
          const t = deck[i]!;
          deck[i] = deck[deck.length - 1]!;
          deck[deck.length - 1] = t;
          break;
        }
      }
      break;
    }
    shuffle(deck, r);
  }
  const top = deck.pop()!;
  s.disc = [top];
  s.draw = deck;
  s.suit = vSuit(top);
  return new VGame(s, r);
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

function decode(o: Record<string, unknown>): VState {
  const handsRaw = o["hands"];
  const hands: number[][] = [];
  if (handsRaw !== undefined && handsRaw !== null) {
    if (!Array.isArray(handsRaw)) bad();
    for (const h of handsRaw) {
      if (h === null) hands.push([]);
      else if (isIntArray(h)) hands.push(h.slice());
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
  const s: VState = {
    seats: num(o, "seats"),
    hands,
    draw: ints(o, "draw"),
    disc: ints(o, "disc"),
    suit: num(o, "suit"),
    turn: num(o, "turn"),
    dir: num(o, "dir"),
    phase: (phase as string | undefined | null) ?? "",
    drawn: num(o, "drawn"),
    catch: num(o, "catch"),
    out,
    over: (overRaw as boolean | undefined | null) ?? false,
  };
  if (o["twist"] === true) {
    s.twist = true;
    const known = o["known"] ?? [];
    if (!Array.isArray(known)) bad();
    s.known = known.map((p): [number, number] => {
      if (!isIntArray(p) || p.length !== 2) bad();
      return [p[0]!, p[1]!];
    });
  }
  if (o["n"] !== undefined) s.n = num(o, "n");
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

export function restoreVannam(snapshot: string, rng: RNG | null | undefined): Game {
  try {
    const v: unknown = JSON.parse(snapshot);
    if (typeof v !== "object" || v === null || Array.isArray(v)) bad();
    const s = decode(v as Record<string, unknown>);
    validateVannam(s);
    return new VGame(s, rngOrDefault(rng));
  } catch (e) {
    throw new Error("vannam snapshot: " + (e instanceof Error ? e.message : "invalid state"));
  }
}

export function validateVannam(s: VState): void {
  if (s.seats < 2 || s.seats > 6 || s.hands.length !== s.seats || s.out.length !== s.seats) bad();
  const all = deckOf(s);
  const seen: boolean[] = new Array<boolean>(all).fill(false);
  let count = 0;
  const add = (l: number[]): boolean => {
    for (const c of l) {
      if (c < 0 || c >= all || seen[c]) return false;
      seen[c] = true;
      count++;
    }
    return true;
  };
  for (const h of s.hands) {
    if (!add(h)) bad();
  }
  if (!add(s.draw) || !add(s.disc) || count !== all || s.disc.length === 0) bad();
  if ((s.n ?? 0) < 0) bad();
  if (s.suit < 0 || s.suit > 3 || (s.dir !== 1 && s.dir !== -1) || s.turn < 0 || s.turn >= s.seats) bad();
  if (s.phase !== "play" && s.phase !== "drawn" && s.phase !== "over") bad();
  if ((s.phase === "over") !== s.over || (s.over && !s.result)) bad();
  if (s.phase === "drawn") {
    if (s.drawn !== -1 && !containsInt(s.hands[s.turn]!, s.drawn)) bad();
  } else if (s.drawn !== -1) {
    bad();
  }
  for (const [viewer, card] of s.known ?? []) {
    if (viewer < 0 || viewer >= s.seats || holder(s, card) < 0 || holder(s, card) === viewer) bad();
  }
  if (s.catch < -1 || s.catch >= s.seats || (s.catch >= 0 && s.hands[s.catch]!.length !== 1)) bad();
  if (!s.over) {
    if (s.out[s.turn]) bad();
    if (activeCount(s) < 2) bad();
  } else {
    const r = s.result!;
    if (r.winner < 0 || r.winner >= s.seats || r.ranks.length !== s.seats || (r.scores?.length ?? 0) !== s.seats) bad();
  }
}

/** The seat with this card in its hand, or -1. */
function holder(s: VState, card: number): number {
  return s.hands.findIndex((h) => containsInt(h, card));
}

function activeCount(s: VState): number {
  let n = 0;
  for (const o of s.out) {
    if (!o) n++;
  }
  return n;
}

/** The next seat in direction dir (-1/+1) that has not left. */
function nextActive(s: VState, from: number, dir: number): number {
  let n = from;
  for (let i = 0; i < s.seats; i++) {
    n = (((n + dir) % s.seats) + s.seats) % s.seats;
    if (!s.out[n]) return n;
  }
  return from;
}

export function vTop(s: VState): number {
  return s.disc[s.disc.length - 1]!;
}

function sameFace(a: number, b: number): boolean {
  const [ka, va] = vKind(a);
  const [kb, vb] = vKind(b);
  if (ka === "any" || ka === "any4" || ka !== kb) return false;
  return ka !== "num" || va === vb;
}

function hasSuit(s: VState, seat: number): boolean {
  for (const c of s.hands[seat]!) {
    if (vSuit(c) === s.suit) return true;
  }
  return false;
}

function playable(s: VState, seat: number, c: number): boolean {
  const [k] = vKind(c);
  switch (k) {
    case "any":
      return true;
    case "any4":
      return !hasSuit(s, seat);
  }
  return vSuit(c) === s.suit || sameFace(c, vTop(s));
}

/** The cards the seat may play now (turn phase aware), sorted. */
export function vPlayableCards(s: VState, seat: number): number[] {
  let l: number[] = [];
  switch (s.phase) {
    case "play":
      for (const c of s.hands[seat]!) {
        if (playable(s, seat, c)) l.push(c);
      }
      break;
    case "drawn":
      if (s.drawn >= 0 && playable(s, seat, s.drawn)) l = [s.drawn];
      break;
  }
  l.sort((a, b) => a - b);
  return l;
}

export class VGame implements Game {
  /** No card is played for somebody who has the table open, however often their time ran out. */
  readonly keeps = true;
  s: VState;
  rng: RNG;
  ev: GameEvent[] = [];

  constructor(s: VState, rng: RNG) {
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
    if (r.scores) c.scores = copyInts(r.scores);
    return c;
  }

  snapshot(): string {
    return JSON.stringify(this.s);
  }

  // ---- what the table does by itself

  soon(): VSoon {
    const s = this.s;
    if (s.over) return "";
    const fits = vPlayableCards(s, s.turn).length > 0;
    return !fits ? "draw" : s.phase === "drawn" ? "keep" : "";
  }

  settling(): boolean {
    return this.soon() !== "";
  }

  offers(): boolean {
    return this.soon() === "keep";
  }

  moments(): number {
    return (this.offers() ? OFFER_MS : SHAKE_MS) / UNIT;
  }

  step(): number {
    return this.s.n ?? 0;
  }

  settle(): GameEvent[] {
    const s = this.s;
    const soon = this.soon();
    if (soon === "") throw ErrIllegal;
    this.ev = [];
    if (s.phase === "drawn") this.pass(s.turn, soon === "keep" ? "kept" : "none");
    else this.drawOne(s.turn, "none");
    return this.ev;
  }

  /** The time of this seat is up: one card, and the turn goes on. */
  late(seat: number): GameEvent[] {
    const s = this.s;
    if (s.over) throw ErrOver;
    if (seat !== s.turn) throw ErrNotYourTurn;
    this.ev = [];
    if (s.phase === "drawn") this.pass(seat, "kept");
    else this.drawOne(seat, "time");
    return this.ev;
  }

  shown(): number {
    const p = vPace;
    if (this.ev.length === 0) return this.step() === 0 ? p.deal + HANDOVER : 0;
    let ms = 0;
    for (const e of this.ev) {
      const d = (e.data ?? {}) as { card?: VCardView; count?: number; auto?: string };
      switch (e.type) {
        case "play":
          ms += p.play + (d.card!.kind === "pause" ? p.skip : 0) + (d.card!.suit === "" ? p.wild : 0);
          break;
        case "reverse":
          ms += p.reverse;
          break;
        case "penalty":
          ms += p.penalty + p.card * (d.count ?? 0);
          break;
        case "draw":
          ms += p.draw;
          break;
        case "pass":
          if (d.auto === undefined) ms += p.pass;
          break;
        case "last":
          ms += p.last;
          break;
        case "catch":
          ms += p.caught;
          break;
        case "reshuffle":
          ms += p.shuffle;
          break;
        case "forfeit":
          ms += p.left;
          break;
        case "xray":
        case "gift":
        case "trade":
          ms += p.person;
          break;
      }
    }
    return Math.max(p.least, ms) + (this.s.phase === "play" ? HANDOVER : 0); // while a drawn card is offered the turn stays
  }

  /**
   * One card from the pile, by this person's own wish or by the table's ([auto]: "none", nothing fitted; "time", their time was up).
   * What does not fit ends the turn at once. A card that fits is offered, except to somebody whose time was up.
   */
  private drawOne(seat: number, auto?: "none" | "time"): void {
    const s = this.s;
    s.catch = -1;
    s.n = this.step() + 1;
    const n = this.give(seat, 1);
    s.phase = "drawn";
    s.drawn = n === 1 ? s.hands[seat]![s.hands[seat]!.length - 1]! : -1;
    this.emit("draw", seat, { count: n, ...(auto ? { auto } : {}) });
    if (auto === "time" || vPlayableCards(s, seat).length === 0) this.pass(seat, auto ?? "none");
  }

  private pass(seat: number, auto?: "none" | "time" | "kept"): void {
    this.s.catch = -1;
    this.emit("pass", seat, auto ? { auto } : undefined);
    this.advance(seat, 1);
  }

  /** Turn the discard pile (except its top card) into a new draw pile. */
  private reshuffle(): void {
    const s = this.s;
    if (s.disc.length <= 1) return;
    const n = s.disc.length - 1;
    const pile = copyInts(s.disc.slice(0, n));
    s.disc = [s.disc[n]!];
    shuffle(pile, this.rng);
    s.draw = [...pile, ...s.draw]; // the draw pile is empty when this runs
    this.emit("reshuffle", -1, { count: n });
  }

  /** Move up to n cards from the pile into the seat's hand and return how many. */
  private give(seat: number, n: number): number {
    const s = this.s;
    let got = 0;
    for (let i = 0; i < n; i++) {
      if (s.draw.length === 0) this.reshuffle();
      if (s.draw.length === 0) break;
      s.hands[seat]!.push(s.draw.pop()!);
      got++;
    }
    if (s.catch === seat && s.hands[seat]!.length !== 1) s.catch = -1;
    return got;
  }

  apply(seat: number, raw: string | null | undefined): GameEvent[] {
    const s = this.s;
    if (s.over) throw ErrOver;
    const o = parseObject(raw);
    const type = getString(o, "type");
    const card = getOptInt(o, "card");
    const suitName = getString(o, "suit");
    const last = getBool(o, "last");
    const aSeat = getOptInt(o, "seat");
    const aTarget = getOptInt(o, "target");
    const give = getOptInt(o, "give");
    switch (type) {
      case "play":
      case "draw":
      case "pass":
      case "call":
      case "catch":
        break;
      default:
        throw ErrBadAction;
    }
    if (seat < 0 || seat >= s.seats || s.out[seat]) throw ErrIllegal;
    switch (type) {
      case "call":
        if (s.catch !== seat) throw ErrIllegal;
        this.ev = [];
        s.catch = -1;
        this.emit("last", seat);
        break;
      case "catch": {
        if (aSeat === undefined) throw ErrBadAction;
        const t = aSeat;
        if (t < 0 || t >= s.seats || t === seat || s.catch !== t) throw ErrIllegal;
        this.ev = [];
        s.catch = -1;
        const n = this.give(t, 2);
        this.emit("catch", seat, { target: t, count: n });
        break;
      }
      case "draw": {
        if (seat !== s.turn) throw ErrNotYourTurn;
        if (s.phase !== "play") throw ErrIllegal;
        this.ev = [];
        this.drawOne(seat);
        break;
      }
      case "pass":
        if (seat !== s.turn) throw ErrNotYourTurn;
        if (s.phase !== "drawn") throw ErrIllegal;
        this.ev = [];
        this.pass(seat);
        break;
      case "play": {
        if (seat !== s.turn) throw ErrNotYourTurn;
        if (card === undefined) throw ErrBadAction;
        const c = card;
        if (s.phase === "over" || !containsInt(vPlayableCards(s, seat), c)) throw ErrIllegal;
        const [k] = vKind(c);
        let suit = vSuit(c);
        if (k === "any" || k === "any4") {
          suit = -1;
          vSuitNames.forEach((n, i) => {
            if (n === suitName) suit = i;
          });
          if (suit < 0) throw ErrBadAction;
        }
        let target = -1;
        if (this.aims(seat, c)) {
          target = aTarget ?? nextActive(s, seat, s.dir);
          if (!containsInt(this.targets(seat), target)) throw ErrIllegal;
          if (k === "gift" && this.gives(seat, c).length > 0) {
            if (give === undefined) throw ErrBadAction;
            if (!containsInt(this.gives(seat, c), give)) throw ErrIllegal;
          }
        }
        this.ev = [];
        this.play(seat, c, k, suit, last, target, give ?? -1);
        break;
      }
    }
    return this.ev;
  }

  /** Everybody at whom a card can be played. */
  private targets(seat: number): number[] {
    const l: number[] = [];
    this.s.out.forEach((o, i) => {
      if (!o && i !== seat) l.push(i);
    });
    return l;
  }

  /** Whether this card is played at somebody. The last card of a hand ends the round and does nothing more. */
  private aims(seat: number, c: number): boolean {
    const [k] = vKind(c);
    return (k === "xray" || k === "gift" || k === "trade") && this.s.hands[seat]!.length > 1;
  }

  /** The cards that can be given away with this gift. One card always stays. */
  private gives(seat: number, c: number): number[] {
    const rest = removeInt(this.s.hands[seat]!, c);
    return rest.length > 1 ? rest.sort((a, b) => a - b) : [];
  }

  /** Whether the seat holds one card after playing this one, and has to say so. */
  private leavesOne(seat: number, c: number): boolean {
    const n = this.s.hands[seat]!.length;
    const [k] = vKind(c);
    return k === "trade" ? false : k === "gift" ? n === 2 || n === 3 : n === 2;
  }

  /** What a seat saw stays seen, also when the card moves on to a third hand. It ends in the pile or in the seat's own hand. */
  private remember(): void {
    const s = this.s;
    if (!s.known) return;
    const at = new Map<number, number>();
    s.hands.forEach((h, i) => h.forEach((c) => at.set(c, i)));
    s.known = s.known.filter(([viewer, c], i, l) => {
      const h = at.get(c);
      return h !== undefined && h !== viewer && l.findIndex((x) => x[0] === viewer && x[1] === c) === i;
    });
  }

  private play(seat: number, c: number, kind: string, suit: number, last: boolean, target: number, give: number): void {
    const s = this.s;
    s.catch = -1;
    s.hands[seat] = removeInt(s.hands[seat]!, c);
    s.disc.push(c);
    s.suit = suit;
    s.drawn = -1;
    s.phase = "play";
    this.emit("play", seat, { card: vView(c), suit: vSuitNames[suit] });
    const left = s.hands[seat]!.length;
    if (target >= 0) {
      const mine = s.hands[seat]!;
      const theirs = s.hands[target]!;
      switch (kind) {
        case "xray": {
          const hidden = theirs.filter((x) => !s.known!.some(([v, k]) => v === seat && k === x));
          const from = hidden.length > 0 ? hidden : theirs;
          s.known!.push([seat, from[this.rng.intn(from.length)]!]);
          break;
        }
        case "gift":
          if (give >= 0) {
            s.hands[seat] = removeInt(mine, give);
            theirs.push(give);
            s.known!.push([seat, give]);
          }
          break;
        case "trade":
          s.hands[seat] = theirs;
          s.hands[target] = mine;
          break;
      }
      // Which card it was stays between the two: everybody else sees only that it happened.
      if (kind !== "gift" || give >= 0) this.emit(kind, seat, { target });
    }
    this.remember();
    if (kind === "trade" && target >= 0) {
      // Nobody chose to be down to one card: the app says it for both.
      for (const x of [seat, target]) if (s.hands[x]!.length === 1) this.emit("last", x);
    } else if (s.hands[seat]!.length === 1) {
      if (last) this.emit("last", seat);
      else s.catch = seat;
    }
    let steps = 1;
    switch (kind) {
      case "pause":
        steps = 2;
        break;
      case "turn":
        s.dir = -s.dir;
        this.emit("reverse", seat);
        if (activeCount(s) === 2) steps = 2;
        break;
      case "take2":
      case "any4": {
        const n = kind === "any4" ? 4 : 2;
        const v = nextActive(s, seat, s.dir);
        const got = this.give(v, n);
        this.emit("penalty", v, { count: got, reason: kind });
        steps = 2;
        break;
      }
    }
    if (left === 0) {
      this.finish(seat);
      return;
    }
    this.advance(seat, steps);
  }

  /** Move the turn `steps` active seats from `from` in the current direction. */
  private advance(from: number, steps: number): void {
    const s = this.s;
    let n = from;
    for (let i = 0; i < steps; i++) n = nextActive(s, n, s.dir);
    s.turn = n;
    s.phase = "play";
    s.drawn = -1;
    s.n = this.step() + 1;
  }

  private scoreOf(seat: number): number {
    let t = 0;
    for (const c of this.s.hands[seat]!) t += vPoints(c);
    return t;
  }

  /** End the round. winner is the seat that goes first in the ranking. */
  private finish(winner: number): void {
    const s = this.s;
    const scores: number[] = [];
    const order: number[] = [];
    for (let i = 0; i < s.seats; i++) {
      scores.push(this.scoreOf(i));
      order.push(i);
    }
    const less = (a: number, b: number): boolean => {
      if ((a === winner) !== (b === winner)) return a === winner;
      if (s.out[a] !== s.out[b]) return !s.out[a];
      return scores[a]! < scores[b]!;
    };
    order.sort((a, b) => (less(a, b) ? -1 : less(b, a) ? 1 : 0));
    s.over = true;
    s.phase = "over";
    s.catch = -1;
    s.drawn = -1;
    s.result = { winner, ranks: order, scores };
    this.emit("gameOver", winner, { scores: scores.slice(), ranks: order.slice() });
  }

  forfeit(seat: number): GameEvent[] {
    const s = this.s;
    if (s.over || seat < 0 || seat >= s.seats || s.out[seat]) return [];
    this.ev = [];
    s.out[seat] = true;
    if (s.catch === seat) s.catch = -1;
    this.emit("forfeit", seat);
    if (activeCount(s) < 2) {
      s.out.forEach((o, i) => {
        if (!o) this.finish(i);
      });
      return this.ev;
    }
    if (s.turn === seat) this.advance(seat, 1);
    return this.ev;
  }

  auto(seat: number): string | null {
    const s = this.s;
    if (s.over || seat < 0 || seat >= s.seats || s.out[seat]) return null;
    if (s.catch === seat) return '{"type":"call"}';
    if (seat !== s.turn) {
      if (s.catch >= 0) return `{"type":"catch","seat":${s.catch}}`;
      return null;
    }
    const cards = vPlayableCards(s, seat);
    if (cards.length === 0) {
      if (s.phase === "drawn") return '{"type":"pass"}';
      return '{"type":"draw"}';
    }
    const own = s.hands[seat]!;
    const least = this.targets(seat).reduce((a, b) => (s.hands[b]!.length < s.hands[a]!.length ? b : a));
    // Prefer coloured cards that carry the most points, wilds only when forced.
    let best = -1;
    let bestScore = -1;
    for (const c of cards) {
      const [k] = vKind(c);
      let sc = vPoints(c);
      if (k === "any") sc = -1;
      if (k === "any4") sc = -2;
      // Changing hands is worth it only for a smaller one.
      if (k === "trade" && own.length > 1) sc = s.hands[least]!.length < own.length - 1 ? 60 : -3;
      if (sc > bestScore || best < 0) {
        best = c;
        bestScore = sc;
      }
    }
    if (bestScore === -3) return s.phase === "drawn" ? '{"type":"pass"}' : '{"type":"draw"}';
    let suit = "";
    const [bk] = vKind(best);
    if (bk === "any" || bk === "any4") {
      const cnt = [0, 0, 0, 0];
      for (const c of s.hands[seat]!) {
        const su = vSuit(c);
        if (su >= 0) cnt[su]!++;
      }
      let bs = 0;
      for (let i = 1; i < 4; i++) {
        if (cnt[i]! > cnt[bs]!) bs = i;
      }
      suit = `,"suit":${JSON.stringify(vSuitNames[bs])}`;
    }
    let aim = "";
    if (this.aims(seat, best)) {
      aim = `,"target":${least}`;
      const gives = bk === "gift" ? this.gives(seat, best) : [];
      const tame = gives.filter((c) => vSuit(c) >= 0);
      if (gives.length > 0) aim += `,"give":${(tame.length > 0 ? tame : gives).reduce((a, b) => (vPoints(b) > vPoints(a) ? b : a))}`;
    }
    return `{"type":"play","card":${best},"last":${this.leavesOne(seat, best)}${suit}${aim}}`;
  }

  legal(seat: number): Record<string, unknown>[] {
    const s = this.s;
    const l: Record<string, unknown>[] = [];
    if (s.over || seat < 0 || seat >= s.seats || s.out[seat]) return l;
    if (s.catch === seat) l.push(entry("call"));
    else if (s.catch >= 0) l.push(entry("catch", "seat", s.catch));
    if (seat !== s.turn) return l;
    for (const c of vPlayableCards(s, seat)) {
      const e = entry("play", "card", c, "leavesOne", this.leavesOne(seat, c));
      const [k] = vKind(c);
      if (k === "xray" || k === "gift" || k === "trade") e["targets"] = this.aims(seat, c) ? this.targets(seat) : [];
      if (k === "gift") e["gives"] = this.gives(seat, c);
      if (k === "any" || k === "any4") e["suits"] = vSuitNames.slice();
      l.push(e);
    }
    if (s.phase === "play") l.push(entry("draw"));
    else if (s.phase === "drawn") l.push(entry("pass"));
    return l;
  }

  view(seat: number): Record<string, unknown> {
    const s = this.s;
    const players: Record<string, unknown>[] = [];
    for (let i = 0; i < s.seats; i++) {
      const n = s.hands[i]!.length;
      const p: Record<string, unknown> = { seat: i, count: n, out: s.out[i]!, last: n === 1, catchable: s.catch === i };
      // Cards that this seat has seen through the back. All others stay a number.
      if (s.twist) p["open"] = s.known!.filter(([v, c]) => v === seat && containsInt(s.hands[i]!, c)).map(([, c]) => vView(c));
      players.push(p);
    }
    const hand: VCardView[] = [];
    if (seat >= 0 && seat < s.seats) {
      const h = copyInts(s.hands[seat]);
      h.sort((a, b) => a - b);
      for (const c of h) hand.push(vView(c));
    }
    const seenBy: Record<string, number[]> = {};
    if (seat >= 0 && seat < s.seats) {
      for (const [v, c] of s.known ?? []) if (containsInt(s.hands[seat]!, c)) (seenBy[c] ??= []).push(v);
    }
    let drawn = -1;
    if (seat === s.turn && !s.over) drawn = s.drawn;
    return {
      kind: "vannam",
      turn: this.turn(),
      phase: s.phase,
      seat,
      dir: s.dir,
      suit: vSuitNames[s.suit]!,
      top: vView(vTop(s)),
      drawCount: s.draw.length,
      discardCount: s.disc.length,
      hand,
      drawn,
      catch: s.catch,
      soon: this.soon(),
      players,
      twist: s.twist === true,
      seenBy,
      legal: this.legal(seat),
      result: s.result ? this.result() : null,
    };
  }
}
