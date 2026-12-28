// Game rooms. Every state change happens here, is saved before it is announced, and reaches
// each player as their own view. Computer moves and timeouts run from one alarm, never a timer.
import { FOUR, FOUR_ALONE, Kinds, newGame, restoreGame, type Game, type GameEvent, type Kind, type RNG } from "./games/index.ts";
import { GameError } from "./games/types.ts";
import { CHOICE_MS } from "./games/vannam.ts";
import { WIDE } from "./games/words4.ts";
import { Met, Stock, type Before } from "./games/wordstock.ts";
import { bad, conflict, errNotFound, Fail } from "./errors.ts";
import { randomId, equalBytes, utf8 } from "./util.ts";
import type { Obj } from "./body.ts";
import type { Config } from "./config.ts";
import type { Store } from "./store.ts";
import { fault } from "./log.ts";

/** Chance comes from the platform's secure random numbers, without modulo bias. */
export const cryptoRNG: RNG = {
  intn(n: number): number {
    const limit = Math.floor(0x100000000 / n) * n;
    const one = new Uint32Array(1);
    for (;;) {
      crypto.getRandomValues(one);
      if (one[0]! < limit) return one[0]! % n;
    }
  },
};

export interface Seat {
  account?: string;
  bot?: boolean;
  left?: boolean;
  /** Turns in a row that the app had to play because the person did not. */
  missed?: number;
  /** After the end: this person would like another round. Only the host can start it. */
  again?: boolean;
  /** The key of this person's last move: the same move sent twice (a lost answer, a second tap) counts once. Never shown. */
  last?: string;
  /** This person's app has said that it knows Hushword with four words. Without it the table plays the one word that every app knows. */
  four?: boolean;
  /** This person's app also knows them for one person alone. */
  alone?: boolean;
  /** This person's app knows Hushword as it is today: one guesses at a time, on more rows, and the words have four to six letters. */
  turns?: boolean;
  /** When this person was last called to the table: once a minute at most, whoever calls. Never shown. */
  rang?: number;
}

/** Whether four words are played with these seats: everybody's app must know them, and for one alone it must know that too. */
const knowFour = (seats: readonly Seat[]): boolean => (seats.length === 1 ? !!seats[0]!.four && !!seats[0]!.alone : seats.every((x) => x.bot || x.four));
/** What the host chose for the words of Hushword: 5, every one has five letters; 0, they are mixed. */
const lettersOf = (v: unknown): number => {
  if (v !== 0 && v !== 5) throw bad("letters");
  return v;
};
/** Whether it is played as it is today with these seats. */
const knowTurns = (seats: readonly Seat[]): boolean => seats.every((x) => x.bot || x.turns);

/**
 * Fleeting signals between the phones at a table: what each one is, and the numbers it may carry. Nothing else passes.
 * draft, only while four words are played: the letters this person is typing, and at which word; -1 asks the others for theirs.
 */
const SIGNALS: Record<string, [number, number]> = { aim: [-1, 15], shake: [0, 1], hold: [-1, 63], typing: [0, 12], cheer: [0, 7], draft: [-1, WIDE], flick: [-1, 32767], needle: [-1, 83], pick: [0, 1] };

/** Whoever lets the timer run out so many times in a row is played for at once until they move again; nobody is thrown out. */
const MISSES = 3;
/** Where one waits for the other's own word, two are enough. */
const missesOf = (g: Game | null): number => ((g?.nth?.() ?? -1) >= 0 ? 2 : MISSES);
/** So long before the end of the common opening the phones begin to deal (the app's Reel.kt, leadOf). */
const SET_OUT = 1900;
const DAY = 86400000;
/** So long a call back to the table is news for a phone that was away. */
const CALL_LIFE = 3600000;
/** The seconds a turn timer may have; 0 is no timer at all. */
export const CLOCKS = [10, 15, 30, 60];
const nums = (x: unknown): number[] => (Array.isArray(x) ? x.map((n) => (typeof n === "number" ? n : 0)) : []);

export interface RoomHost {
  readonly store: Store;
  readonly cfg: Config;
  online(account: string): boolean;
  /** Sends a {"t":"room"} frame to every connected device of the account, except [not]. */
  pushRoom(account: string, room: unknown, not?: number): void;
  /** Something at this table is news for this person: their phones are woken, unless one of them has the table open. */
  wakeFor(account: string, room: string): void;
  /** Whether this account has the table open on a connected phone right now. */
  here(account: string, room: string): boolean;
  /** Sends a fleeting frame to the phones of the account that have this table open; nothing is stored or queued. */
  pushLive(account: string, room: string, frame: unknown): void;
  /** Asks for the alarm to fire at or before this time. */
  wantAlarm(at: number): void;
}

export class Room {
  id = "";
  kind = "";
  secret = "";
  host = "";
  status = "lobby"; // lobby, playing, done
  seats: Seat[] = [];
  rev = 0;
  updated = 0;
  due = 0; // the earliest time the alarm must act for a seat
  /** Per seat: when the timer runs out (shown), when the service acts, since when it waits for a phone to come back. 0: nothing. */
  ends: number[] = [];
  at: number[] = [];
  away: number[] = [];
  since = 0; // since when the people now on turn are waited for (tables from before `turns` and `waits`)
  /** Per seat, 0 when the table does not wait for this person: since when it has been their turn, and since when nothing came from them. */
  turns: number[] = [];
  waits: number[] = [];
  calls: number[] = []; // per seat: when the others last called this person back, until they come
  nudges: number[] = []; // per seat: when this person was last nudged, until they do something or their turn is over
  key = ""; // who they are
  nudged = 0; // how often they were nudged while waited for
  lastNudge = 0;
  step = 0; // the game's step that [look] belongs to: the next one has a moment of its own
  look = 0; // while the table itself is about to do something (two cards that differ fold back, the next word begins): when
  begins = 0; // everybody is at the table: the first turn begins after the common opening, or after the count-in alone
  opens = 0; // how long that opening is in all, the count-in with it; 0: only a count-in, or none
  starting = false; // the host has started it, and it begins as soon as everybody who sits here is at the table
  stopped = ""; // why the last opening was broken off: somebody went "away" from the table, or "left" it
  again = false; // a round was played here: the next opening is a short one
  snap = "";
  game: Game | null = null;
  events: GameEvent[] = [];
  gone = false;
  clock = 0; // seconds for a turn; 0: no timer at all, nobody is ever hurried
  twist = true; // helpers and a twist, or the plain rules; only for kinds that have both
  four = true; // Hushword with two or more seats: four words, one after the other (the host may choose the one word instead)
  play = ""; // the game that is played now when it is not the table's own kind (FOUR)
  nth = -1; // the number of the turn whose time runs, where the game counts them
  told: number[] = []; // per seat: how many of the hidden words this person has been shown, so that they do not come again
  letters = 0; // Hushword, what the host chose: 5, every word has five letters; 0, they are mixed
  lengths = ""; // the lengths of the words of the last game, "4556": not twice in a row
  typed: string[] = []; // the waiting words of the stock that were counted at this table: each only once

  seatOf(account: string): number {
    return this.seats.findIndex((s) => s.account === account && !s.left && account !== "");
  }
}

const kindOf = (id: string): Kind => Kinds.find((k) => k.id === id) ?? { id: "", minSeats: 0, maxSeats: 0 };

export class Rooms {
  private m = new Map<string, Room>();
  private loaded = false;

  constructor(private readonly h: RoomHost) {}

  /** Rooms are read from storage when first needed after the object woke up. */
  private load(): void {
    if (this.loaded) return;
    this.loaded = true;
    for (const text of this.h.store.rooms()) {
      try {
        const o = JSON.parse(text) as Record<string, unknown>;
        const r = new Room();
        r.id = String(o.id);
        r.kind = String(o.kind);
        r.secret = String(o.secret);
        r.host = String(o.host);
        r.status = String(o.status);
        r.seats = o.seats as Seat[];
        r.rev = Number(o.rev);
        r.updated = Number(o.updated);
        r.due = Number(o.due ?? 0);
        r.ends = nums(o.ends);
        r.at = nums(o.at);
        r.away = nums(o.away);
        if (!Array.isArray(o.seats)) throw new Error("a table without seats");
        r.since = Number(o.since ?? 0);
        r.turns = nums(o.turns);
        r.waits = nums(o.waits);
        r.calls = nums(o.calls);
        r.nudges = nums(o.nudges);
        r.key = typeof o.key === "string" ? o.key : "";
        r.nudged = Number(o.nudged ?? 0);
        r.lastNudge = Number(o.lastNudge ?? 0);
        r.begins = Number(o.begins ?? 0);
        r.opens = Number(o.opens ?? 0);
        r.starting = o.starting === true;
        r.stopped = typeof o.stopped === "string" ? o.stopped : "";
        r.again = o.again === true;
        r.look = Number(o.look ?? 0);
        r.step = Number(o.step ?? 0);
        r.twist = o.twist !== false;
        r.four = o.four !== false;
        r.play = o.play === FOUR ? FOUR : "";
        r.nth = Number(o.nth ?? -1);
        r.told = nums(o.told);
        r.letters = o.letters === 5 ? 5 : 0;
        r.lengths = typeof o.lengths === "string" ? o.lengths : "";
        r.typed = Array.isArray(o.typed) ? o.typed.map(String) : [];
        // tables from before the timer: quick was a minute, the calm pace had none
        r.clock = typeof o.clock === "number" && CLOCKS.includes(o.clock) ? o.clock : o.quick === true ? 60 : 0;
        r.snap = typeof o.snapshot === "string" ? o.snapshot : "";
        if (r.snap) r.game = restoreGame(r.play || r.kind, r.snap, cryptoRNG);
        this.m.set(r.id, r);
      } catch (e) {
        fault("skip unreadable game room", e);
      }
    }
  }

  all(): Room[] {
    this.load();
    return [...this.m.values()];
  }

  /** The earliest time at which something must happen, or 0. */
  nextDue(): number {
    let t = 0;
    for (const r of this.all()) if (r.due > 0 && r.status === "playing" && (t === 0 || r.due < t)) t = r.due;
    return t;
  }

  /** Acts for every seat whose time has come: a computer's move, a person's when the timer ran out or the phone stayed away. */
  runDue(now: number): void {
    for (const r of this.all()) {
      if (r.gone || r.due === 0 || r.due > now || r.status !== "playing" || !r.game) continue;
      const seat = r.at.findIndex((t) => t > 0 && t <= now);
      if (seat < 0) {
        // the day of waiting is over (the others may now nudge), or a table from before the timer
        this.schedule(r, -2);
        this.save(r);
        this.announce(r);
        continue;
      }
      if (this.types(r, seat, now)) continue;
      if (this.settle(r, now)) continue;
      let ev: GameEvent[];
      try {
        const s = r.seats[seat]!;
        const told = this.playedFor(r, seat);
        // Where a missed turn simply passes, it does so; who has missed so many that the app plays for them gets a move. Where a word is
        // everybody's own, nobody gets one, ever: only a computer player.
        const there = r.game.keeps === true && this.h.here(s.account ?? "", r.id);
        const passes = !s.bot && !s.left && r.game.late !== undefined && (r.game.own || (s.missed ?? 0) < MISSES || there);
        ev = [...told, ...(this.givesUp(r, seat) ? r.game.apply(seat, '{"type":"stop"}') : passes ? r.game.late!(seat) : r.game.apply(seat, r.game.auto(seat, !s.bot)))];
      } catch (e) {
        fault("automatic move failed", e, r.kind);
        ev = r.game.forfeit(seat); // never leave a table stuck
      }
      try {
        this.commit(r, ev, seat);
      } catch (e) {
        fault("save game", e);
      }
    }
  }

  /**
   * Where all guess at once and nobody is guessed for: whoever has not answered for so long that only they are left, while somebody who is
   * done waits for the end, counts as having stopped.
   */
  private givesUp(r: Room, seat: number): boolean {
    const g = r.game;
    if (!g?.own || !g.waiting || r.seats[seat]!.bot) return false;
    const left = g.still!();
    return left.every((i) => !r.seats[i]!.bot && (r.seats[i]!.missed ?? 0) >= MISSES) && r.seats.some((x, i) => !x.bot && !x.left && !left.includes(i));
  }

  /**
   * Where typing is seen, a computer player types before it sends: the phones that show the table get all its letters as one sign
   * and let them appear one after the other. False: it has typed already, or nobody looks.
   */
  private types(r: Room, seat: number, now: number): boolean {
    if (!r.seats[seat]!.bot || !r.game?.prepare) return false;
    const looking = r.seats.filter((s) => s.account && !s.left && this.h.here(s.account, r.id));
    if (looking.length === 0 || r.game.still!().every((i) => r.seats[i]!.bot)) return false;
    try {
      const value = r.game.prepare(seat);
      if (value === null) return false;
      for (const s of looking) this.h.pushLive(s.account!, r.id, { t: "live", id: r.id, seat, what: "draft", value });
      r.snap = r.game.snapshot();
      r.at[seat] = now + 5 * this.h.cfg.botDelayMs; // the phones show it letter by letter, at the pace of a hand
      r.due = Math.min(...r.at.filter((t) => t > 0));
      this.save(r);
      this.h.wantAlarm(r.due);
      return true;
    } catch (e) {
      fault("typing of a computer player", e, r.play || r.kind);
      return false;
    }
  }

  /**
   * The table's own step (two cards that differ fold back) when its moment is over. The alarm does it; if that comes late,
   * whoever looks at the table or wants to move does it.
   */
  private settle(r: Room, now = Date.now()): boolean {
    if (r.gone || r.status !== "playing" || !r.game?.settling?.() || r.look === 0 || r.look > now) return false;
    const seat = r.game.step ? -1 : r.game.turn(); // where the table plays a turn itself nobody has moved
    try {
      this.commit(r, r.game.settle!(), seat);
    } catch (e) {
      fault("save game", e);
    }
    return true;
  }

  /** In how many ms the table acts by itself, once the last move has been watched for [watch] ms; 0: it does not. */
  private own(r: Room, watch = 0): number {
    const g = r.game;
    if (r.gone || r.status !== "playing" || !g?.settling?.()) return 0;
    const share = (g.moments?.() ?? 1) * this.h.cfg.lookMs + watch;
    if (!g.offers?.()) return share;
    // The moment is a person's. A computer player decides at its own pace, and so does the app for whoever it plays for; without a timer,
    // or alone with computers, nobody is hurried who is not looking: it begins when they are at the table.
    const s = r.seats[g.turn()]!;
    const waits = r.clock === 0 || (s.missed ?? 0) >= MISSES || r.seats.filter((x) => !x.bot && !x.left).length < 2;
    if (s.bot || s.left || (waits && !this.h.here(s.account ?? "", r.id))) return 0;
    return share + this.h.cfg.clockGraceMs;
  }

  /** Says honestly that a move was not made by the person. */
  private playedFor(r: Room, seat: number): GameEvent[] {
    const s = r.seats[seat]!;
    if (s.bot || s.left) return [];
    s.missed = (s.missed ?? 0) + 1;
    return [{ type: "played_for", seat, data: { missed: s.missed, left: false } }];
  }

  /** A game that somebody plays alone waits for a month, everything else goes after a week without a move. Players see the day. */
  private until(r: Room): number {
    return r.updated + (r.status === "playing" ? 30 : 7) * DAY;
  }

  expire(now = Date.now()): void {
    for (const r of this.all()) if (now > this.until(r)) this.remove(r);
  }

  /**
   * A fleeting signal from a seat (aim, shake, hold, typing, cheer, draft, flick, needle): checked, passed to the others who have the table open,
   * never stored. It carries one number, never a card or anything else that the others may not know: the letters of a draft are
   * those the person types on rows that belong to both.
   */
  tell(account: string, id: string, what: string, value: unknown): void {
    const range = Object.hasOwn(SIGNALS, what) ? SIGNALS[what]! : null;
    if (!range) throw bad("what");
    if (typeof value !== "number" || !Number.isInteger(value) || value < range[0] || value > range[1]) throw bad("value");
    const r = this.find(id);
    const me = r.seatOf(account);
    if (me < 0) throw errNotFound();
    if (r.status !== "playing" && what !== "cheer") return;
    if (what === "pick") return this.picks(r, me, value === 1);
    if (what === "draft") {
      if (r.play !== FOUR || !r.game || value > r.game.drafts!()) return;
      // whoever comes (back) to the table also gets what a computer player is typing
      if (value === -1) r.seats.forEach((s, seat) => {
        const now = s.bot ? r.game!.typing?.(seat) ?? null : null;
        if (now !== null) this.h.pushLive(account, id, { t: "live", id, seat, what, value: now });
      });
    }
    const frame = { t: "live", id, seat: me, what, value };
    for (const s of r.seats) if (s.account && !s.left && s.account !== account) this.h.pushLive(s.account, id, frame);
  }

  /** Offers that are being chosen for: at which revision of the table, and when the offer would have ended. Nothing is lost with it. */
  private picked = new Map<string, { rev: number; end: number }>();

  /** Whoever has touched the offered card and now names a colour or a person gets so much more time; [on] false: they went back. Nobody else is told. */
  private picks(r: Room, seat: number, on: boolean): void {
    if (r.look === 0 || !r.game?.offers?.() || r.game.turn() !== seat) return;
    let was = this.picked.get(r.id);
    if (was?.rev !== r.rev) this.picked.set(r.id, (was = { rev: r.rev, end: r.look }));
    const look = on ? was.end + (CHOICE_MS * this.h.cfg.lookMs) / 1900 : Math.max(Date.now(), was.end);
    if (look === r.look) return;
    r.look = look;
    this.schedule(r, -2);
    this.save(r);
  }

  /** The account opened or left a table on one of its phones: everybody there sees who is at the table. */
  seen(account: string, ids: string[]): void {
    for (const r of this.all()) if (ids.includes(r.id) && !r.gone && r.seatOf(account) >= 0) {
      r.events = [];
      const me = r.seatOf(account);
      if ((r.calls[me] ?? 0) > 0 && this.h.here(account, r.id)) { // who was called back is here
        r.calls[me] = 0;
        this.save(r);
      }
      if (r.look === 0 && this.own(r) > 0) { // a drawn card waited for them
        this.schedule(r, -2);
        this.save(r);
      }
      if (!this.gather(r)) this.announce(r);
    }
  }

  /** Whether two or more people sit here, and each of them has the table open now. */
  private gathered(r: Room): boolean {
    const people = r.seats.filter((x) => !x.bot && !x.left);
    return people.length >= 2 && people.every((x) => this.h.here(x.account ?? "", r.id));
  }

  /** The common opening still runs: nothing was played yet, and nobody's time. */
  private opening(r: Room): boolean {
    return r.status === "playing" && r.opens > 0 && Date.now() < r.begins;
  }

  /** The table is as it was before the start. */
  private unstart(r: Room, why: string): void {
    r.status = "lobby";
    r.game = null;
    r.snap = r.play = "";
    r.begins = r.opens = 0;
    r.stopped = why;
  }

  /**
   * Who is at the table has changed. A table that was started begins when the last one has come, and an opening that somebody goes
   * away from is broken off: the table waits for them again. True: everybody was told of it.
   */
  private gather(r: Room): boolean {
    if (r.gone) return false;
    if (r.status === "lobby" && r.starting && r.seats.length >= kindOf(r.kind).minSeats && this.gathered(r)) this.begin(r, true);
    else if (this.opening(r) && !this.gathered(r)) {
      this.unstart(r, "away");
      r.starting = true;
    } else return false;
    this.commit(r, []);
    return true;
  }

  /** Deals and begins. [together]: with the opening that all of them see at the same moment, if everybody is at the table. */
  private begin(r: Room, together: boolean): void {
    // Hushword: four words, unless the host chose the one word or somebody's app does not know them.
    r.play = r.kind === "words" && r.four && knowFour(r.seats) ? FOUR : "";
    r.game = newGame(r.play || r.kind, r.seats.length, cryptoRNG, r.twist, r.play === FOUR && knowTurns(r.seats), r.kind === "words" ? this.before(r) : undefined);
    r.nth = -1;
    r.told = [];
    r.lengths = r.game.secrets?.().map((w) => w.length).join("") ?? "";
    r.status = "playing";
    r.starting = false;
    r.stopped = "";
    const all = this.gathered(r);
    r.opens = together && all ? (r.again ? this.h.cfg.openingAgainMs : this.h.cfg.openingMs) : 0;
    // An app from before the opening starts with a timer and everybody at the table: a short count-in together, then the first turn and
    // its time. Four words are a race from the first second: there the count-in comes without a timer too.
    const count = all && (r.clock > 0 || r.play === FOUR) ? this.h.cfg.countInMs : 0;
    r.begins = r.opens + count > 0 ? Date.now() + (r.opens || count) : 0;
  }

  /** The words that somebody at this table has met, and those of other games that they are in the middle of. */
  private before(r: Room): Before {
    const people = r.seats.flatMap((s) => (s.account && !s.left ? [s.account] : []));
    const open = this.all().filter((x) => x !== r && x.kind === "words" && x.status === "playing" && people.some((a) => x.seatOf(a) >= 0)).flatMap((x) => x.game?.secrets?.() ?? []);
    return { met: people.map((a) => new Met(this.h.store.setting(`words:${a}`))), open: new Set(open), stock: this.stock, ...(r.letters === 5 ? { only: 5 as const } : {}), last: r.lengths };
  }

  // ---- the stock of words of Hushword, which grows by itself (games/wordstock.ts). Kept when a game ends and once a day.

  private stockNow: Stock | null = null;
  private get stock(): Stock {
    return (this.stockNow ??= new Stock(this.h.store.setting("words")));
  }

  /** A game of Hushword is over: what people typed themselves, and which words were found, is counted for the words, and for nothing else. */
  private learn(r: Room): void {
    const sum = r.game?.sum?.();
    if (!sum) return;
    for (const { seat, word } of sum.typed) if (!r.seats[seat]?.bot && !r.typed.includes(word) && this.stock.typed(word)) r.typed.push(word);
    for (const { word, found } of sum.played) this.stock.played(word, found);
    this.h.store.setSetting("words", this.stock.bytes());
  }

  /** Once a day, with the other upkeep. */
  wordsDay(now: number): void {
    this.stock.day(now);
    this.h.store.setSetting("words", this.stock.bytes());
  }
  wordSums(now: number): { open: number; waiting: number; opened: number } {
    return this.stock.sums(now);
  }

  /** Whoever was just shown a hidden word does not meet it again for long. Written down only then: a word that was never shown is not used up. */
  private remember(r: Room): void {
    if (!r.game?.told) return;
    r.seats.forEach((s, i) => {
      if (!s.account || s.left) return;
      const words = r.game!.told!(i);
      if (words.length <= (r.told[i] ?? 0)) return;
      const met = new Met(this.h.store.setting(`words:${s.account}`));
      if (words.slice(r.told[i] ?? 0).map((w) => met.add(w, this.stock)).includes(true)) {
        this.h.store.setSetting(`words:${s.account}`, met.bytes());
        this.stock.met(met);
      }
      r.told[i] = words.length;
    });
  }

  /** The seconds of a turn in what is played now. Alone at Hushword nobody waits: there is no turn, and no time for it. */
  private seconds(r: Room): number {
    return r.kind === "words" && r.game && r.seats.length === 1 ? 0 : r.clock;
  }

  /** Refreshes the online marks of the rooms this account plays in. */
  presence(account: string): void {
    for (const r of this.all()) {
      if (r.status === "done" || r.seatOf(account) < 0) continue;
      if (this.gather(r)) continue;
      const before = JSON.stringify([r.ends, r.at, r.away, r.key, r.turns]);
      r.events = [];
      this.schedule(r, -2);
      this.announce(r);
      if (before !== JSON.stringify([r.ends, r.at, r.away, r.key, r.turns])) this.save(r);
    }
  }

  /** The account is deleted: it leaves its tables, and no table remembers whose seat that was. */
  leaveAll(account: string): void {
    for (const r of this.all()) {
      if (r.seatOf(account) >= 0) {
        try {
          this.leave(r, account);
        } catch (e) {
          fault("leave room", e);
        }
      }
      // also where it had left before: a game that ends later must not write its score again
      if (!r.gone && r.seats.some((s) => s.account === account)) {
        for (const s of r.seats) if (s.account === account) {
          s.left = true;
          delete s.account;
        }
        this.save(r);
      }
    }
  }

  private remove(r: Room): void {
    r.gone = true;
    r.due = 0;
    this.h.store.deleteRoom(r.id);
    this.m.delete(r.id);
    this.picked.delete(r.id);
  }

  private save(r: Room): void {
    this.h.store.saveRoom(
      r.id,
      JSON.stringify({
        id: r.id, kind: r.kind, secret: r.secret, host: r.host, status: r.status, seats: r.seats, rev: r.rev,
        updated: r.updated, due: r.due, twist: r.twist, four: r.four, play: r.play, nth: r.nth, told: r.told, letters: r.letters, lengths: r.lengths, typed: r.typed, clock: r.clock, quick: r.clock > 0, snapshot: r.snap,
        ends: r.ends, at: r.at, away: r.away, since: r.since, turns: r.turns, waits: r.waits, calls: r.calls, nudges: r.nudges, key: r.key, nudged: r.nudged, lastNudge: r.lastNudge, begins: r.begins, opens: r.opens, starting: r.starting, stopped: r.stopped, again: r.again, look: r.look, step: r.step,
      }),
    );
  }

  /** Saves the new state and tells everybody. [acted]: the seat that moved, -1 a change of the table, -2 nothing moved. */
  private commit(r: Room, ev: GameEvent[], acted = -1, nudged: number[] = []): void {
    r.rev++;
    r.updated = Date.now();
    r.events = ev;
    if (r.game) {
      r.snap = r.game.snapshot();
      const end = r.game.result();
      if (end !== null) {
        if (r.status === "playing") {
          this.count(r, end.winners ?? (end.winner >= 0 ? [end.winner] : []));
          this.learn(r);
        }
        r.status = "done";
      }
      this.remember(r);
    }
    const before = r.turns;
    this.schedule(r, acted);
    this.save(r);
    this.announce(r);
    // Only what happened here wakes a phone, and only once: never that somebody connects, looks, or goes away.
    const news = new Set<number>();
    // it has just become their turn (a drawn card that lies there for some seconds is no news for a phone that is away)
    if (!(r.look > 0 && r.game?.offers?.())) r.turns.forEach((t, i) => { if (t > 0 && !((before[i] ?? 0) > 0) && i !== acted && !this.passes(r, i)) news.add(i); });
    if (r.game?.waiting && ev.some((e) => e.type === "found" || e.type === "missed" || e.type === "stopped")) r.turns.forEach((t, i) => { if (t > 0) news.add(i); }); // somebody is done and waits
    for (const e of ev) {
      if (e.type === "call") news.add((e.data as { to: number }).to);
      if (e.type === "nudge") for (const i of nudged) news.add(i);
    }
    for (const i of news) {
      const s = r.seats[i];
      if (s?.account && !s.left) this.h.wakeFor(s.account, r.id);
    }
  }

  /** One guesses after the other, and this person has missed so many turns that theirs are passed over: none of them is news. */
  private passes(r: Room, i: number): boolean {
    return (r.game?.nth?.() ?? -1) >= 0 && this.seconds(r) > 0 && (r.seats[i]?.missed ?? 0) >= missesOf(r.game);
  }

  /** Head to head: whoever won has beaten everybody who did not. Two winners, or a table without one, are a draw between them. */
  private count(r: Room, winners: number[]): void {
    const people = r.seats.flatMap((s, i) => (s.account ? [i] : []));
    for (const a of people) {
      for (const b of people) {
        if (a >= b) continue;
        const [x, y] = [winners.includes(a), winners.includes(b)];
        if (x || y || winners.length === 0) this.h.store.addDuel(r.seats[a]!.account!, r.seats[b]!.account!, r.kind, x === y ? "d" : x ? "w" : "l");
      }
    }
  }

  /**
   * Arms the clocks of the seats that have to act. Computers move after a short while. A person has a timer when the host
   * switched it on, also alone with computers: its time starts after a moment in which the last move is shown, and a move that
   * comes within a little grace after the end still counts. A person whose phone is away when the turn starts gets the time when
   * it is back, or is played for after a while. Going away during the turn changes nothing: the service keeps the time, not the
   * phone. Only alone with computers nobody waits: there the time stops while the phone is away, and nothing is played for them.
   * [acted]: the seat that just moved gets fresh time (in a turn game every step does); -2: nothing moved, every time stays.
   */
  private schedule(r: Room, acted = -1): void {
    const now = Date.now();
    const cfg = this.h.cfg;
    const was = { ends: r.ends, at: r.at, away: r.away };
    const n = r.seats.length;
    r.ends = new Array<number>(n).fill(0);
    r.at = new Array<number>(n).fill(0);
    r.away = new Array<number>(n).fill(0);
    r.due = 0;
    if (r.status !== "playing" || !r.game || r.gone) {
      r.look = 0;
      r.key = "";
      r.turns = [];
      r.waits = [];
      r.nudges = [];
      return;
    }
    const all = r.game.waiting?.();
    const turn = r.game.turn();
    const draws = r.game.offers?.() === false && r.game.settling!(); // the table does this turn itself: it is nobody's news
    const on = all ?? (turn >= 0 && !draws ? [turn] : []);
    const person = (i: number): boolean => !r.seats[i]!.bot && !r.seats[i]!.left;
    const people = r.seats.filter((x) => !x.bot && !x.left).length;
    const key = on.filter(person).join(",");
    const same = key === r.key; // for tables from before each seat had its own time
    const on1 = (i: number): boolean => on.includes(i) && person(i);
    r.waits = r.seats.map((_, i) => (!on1(i) ? 0 : i === acted ? now : (r.turns[i] ?? 0) > 0 ? r.waits[i] || now : same ? r.since : now));
    r.turns = r.seats.map((_, i) => (!on1(i) ? 0 : r.turns[i] || (same ? r.since : now)));
    r.nudges = r.seats.map((_, i) => (on1(i) && i !== acted ? r.nudges[i] ?? 0 : 0));
    if (key !== r.key) {
      r.key = key;
      r.since = now;
      r.nudged = 0;
    }
    // What the last move set going may take longer to watch than the usual moment (a shot that runs over the whole board).
    let watch = (acted >= 0 || (acted === -1 && r.game.step)) && cfg.clockAllowanceMs > 0 ? r.game.shown?.() ?? 0 : 0;
    // The table is about to do something itself: that has its moment, whatever else happens meanwhile, and no clock runs.
    // Some moments are longer than the usual one: a whole word is looked at before the next begins.
    const step = r.game.step?.() ?? 0;
    if (r.game.step) {
      if (step === 0 && r.opens > 0) watch = Math.max(0, watch - SET_OUT);
      watch *= cfg.lookMs / 1900; // tests shorten all that the table does by itself with LOOK_MS
    }
    if (step !== r.step) r.look = 0;
    r.step = step;
    const own = this.own(r, watch);
    r.look = own > 0 ? r.look || Math.max(now, r.begins) + own : 0;
    if (r.look > 0) {
      r.at[turn] = r.due = r.look;
      this.h.wantAlarm(r.due);
      return;
    }
    const slow = on.filter(person).length;
    // A turn that goes on (the lamp was lit, somebody else has stopped) keeps its time; a new one has its own, whoever had the one before.
    const nth = r.game.nth?.() ?? -1;
    const goesOn = nth >= 0 && nth === r.nth;
    r.nth = nth;
    const most = missesOf(r.game);
    const clock = this.seconds(r);
    // Everybody the app plays for, nobody else: the table rests (no moves, no alarm) until one of them is back.
    if (this.resting(r)) return;
    const bots = on.length - slow;
    for (const i of on) {
      const s = r.seats[i]!;
      const keep = nth >= 0 ? goesOn : acted === -2 || (all !== undefined && acted >= 0 && acted !== i);
      const old = was.at[i] ?? 0;
      if (!person(i)) {
        // computers think for a while so that nobody feels hurried; once only they are left they finish quickly
        const watched = all ? slow > 0 : nth >= 0 && r.game.still!().some(person);
        const next = Math.max(now, r.begins) + (watched ? (cfg.botDelayMs * (r.game.pace?.() ?? 15)) / bots : cfg.botDelayMs + watch);
        r.at[i] = keep && old > 0 ? (slow > 0 ? old : Math.min(old, next)) : next;
        continue;
      }
      if (clock === 0) continue; // no timer: nobody is hurried
      if ((s.missed ?? 0) >= most) {
        // Nobody is guessed for. Where one follows the other, the turn passes at once; where all guess at once there is nothing to do.
        if (r.game.own && all && !this.givesUp(r, i)) continue;
        r.at[i] = keep && old > 0 ? old : now + cfg.botDelayMs + watch;
        continue;
      }
      // A turn that passes costs nothing: between people its time runs whether a phone is connected or not, and nobody waits longer.
      const here = this.h.online(s.account ?? "") || (nth >= 0 && people >= 2);
      if (keep && (was.ends[i] ?? 0) > 0 && (here || people >= 2)) {
        r.ends[i] = was.ends[i]!;
        r.at[i] = old;
        continue;
      }
      if (!here) {
        const gone = keep && (was.away[i] ?? 0) > 0 ? was.away[i]! : now;
        r.away[i] = gone;
        if (people >= 2) r.at[i] = gone + cfg.absentMs;
        continue;
      }
      // Where the turn is handed on by a word, the next one's time begins at that moment.
      r.ends[i] = Math.max(now, r.begins) + (nth >= 0 ? 0 : Math.max(cfg.clockAllowanceMs, watch)) + clock * cfg.clockSecondMs;
      r.at[i] = r.ends[i]! + cfg.clockGraceMs;
    }
    // Without a timer the table is told when the others may nudge (again): nobody would ask by themselves.
    if (clock === 0 && slow > 0 && people >= 2) {
      for (const w of r.waits) {
        const next = w > 0 ? Math.max(w, r.lastNudge) + cfg.nudgeAfterMs : 0;
        if (next > now && (r.due === 0 || next < r.due)) r.due = next;
      }
    }
    for (const t of r.at) if (t > 0 && (r.due === 0 || t < r.due)) r.due = t;
    if (r.due > 0) this.h.wantAlarm(r.due);
  }

  /** A timed table at which the app would play for every person who still sits: it waits instead, at no cost. */
  private resting(r: Room): boolean {
    const people = r.seats.filter((x) => !x.bot && !x.left);
    if (r.status !== "playing" || !r.game || this.seconds(r) === 0 || people.length === 0 || r.game.settling?.()) return false;
    const away = (x: Seat): boolean => (x.missed ?? 0) >= missesOf(r.game);
    // a computer on turn still makes its move: the table rests on a person's turn, so that an older app gets back in by a move
    const on = r.game.waiting?.() ?? [r.game.turn()];
    if (!on.every((i) => i >= 0 && !r.seats[i]!.bot)) return false;
    // Where nobody is guessed for, only those count who still look for a word.
    if (r.game.own) return r.game.still!().every((i) => r.seats[i]!.bot || away(r.seats[i]!)) && !on.some((i) => this.givesUp(r, i));
    return people.every(away);
  }

  /** The people the table waits for, other than [seat], once they have been waited for long enough (only without a timer). */
  private slowOnes(r: Room, seat: number): number[] {
    if (r.status !== "playing" || r.clock !== 0 || r.key === "" || (r.waits[seat] ?? 0) > 0 || r.look > 0) return [];
    return r.waits.flatMap((w, i) => (w > 0 && Date.now() - w >= this.h.cfg.nudgeAfterMs ? [i] : []));
  }

  view(r: Room, account: string): Record<string, unknown> {
    const k = kindOf(r.kind);
    const you = r.seatOf(account);
    const clock = this.seconds(r);
    // An app from before says of a turn that was missed that the app has guessed: it is not told, for nobody did.
    const says = !r.game?.own || !!r.seats[you]?.turns;
    const v: Record<string, unknown> = {
      id: r.id, kind: r.play === FOUR && r.seats.length === 1 ? FOUR_ALONE : r.play || r.kind, secret: r.secret, host: r.seatOf(r.host), status: r.status, rev: r.rev,
      // played: how many turns in a row the app has played for this person, so that every phone can say it, also later
      // auto: the app plays for this person at once, until they are back (a touch of the table, or a move)
      seats: r.seats.map(({ missed, last: _, rang: __, ...s }) => ({ ...s, online: !!s.bot || (!s.left && this.h.online(s.account ?? "")), ...(missed && says ? { played: missed } : {}), ...(clock > 0 && (missed ?? 0) >= missesOf(r.game) ? { auto: true } : {}) })),
      you, minSeats: k.minSeats, maxSeats: k.maxSeats,
    };
    if (k.twist) v.twist = r.twist;
    if (r.kind === "words") v.four = r.four; // what is played when the apps of all who sit here know it
    if (r.kind === "words") v.letters = r.letters; // what the host chose: 5, every word has five letters; 0, they are mixed
    v.clock = clock;
    if (this.resting(r)) v.resting = true;
    // who has this table open right now, so that the others see who plays along live
    v.here = r.seats.flatMap((s, i) => (s.account && !s.left && this.h.here(s.account, r.id) ? [i] : []));
    // two cards that differ fold back then, the next word begins, or a drawn card is kept (a touch that is on its way then still counts)
    if (r.look > 0) v.settlesIn = Math.max(1, Math.round(r.look - Date.now() - (r.game?.offers?.() ? this.h.cfg.clockGraceMs : 0)));
    if (r.status === "playing" && r.begins > Date.now()) {
      v.startsIn = r.begins - Date.now();
      v.beginsAt = r.begins; // the same moment for all phones, however long this was on its way
      if (r.opens > 0) v.opens = r.opens;
    }
    if (r.status === "lobby" && r.starting) v.gathers = true; // it begins when everybody is in `here`
    if (r.status === "lobby" && r.stopped) v.stopped = r.stopped;
    v.quick = clock > 0; // for older apps
    v.until = this.until(r);
    // The time of the one on turn; where all play at once, the reader's own.
    const t = r.status === "playing" && r.game ? (r.game.waiting ? you : r.game.turn()) : -1;
    if (t >= 0) {
      const left = (r.ends[t] ?? 0) - Date.now();
      if (left > 0) v.timeLeft = left;
      if ((r.away[t] ?? 0) > 0) v.away = true; // the time starts when that phone is back
    }
    if (you >= 0 && this.slowOnes(r, you).length > 0) {
      if (Date.now() - r.lastNudge >= this.h.cfg.nudgeAfterMs) v.canNudge = true;
      if (r.host === account) v.canPlayFor = true;
    }
    if (r.nudged > 0) v.nudged = r.nudged;
    // By these a phone tells news from what it has said already, also after the app was ended: since when it is this person's
    // turn, when the last nudge was, and when somebody called them back (for an hour, or until they come).
    if (you >= 0) {
      if (r.status === "playing" && (r.turns[you] ?? 0) > 0 && !this.passes(r, you)) v.turnAt = r.turns[you];
      if ((r.nudges[you] ?? 0) > 0) v.nudgeAt = r.nudges[you];
      if ((r.calls[you] ?? 0) > Date.now() - CALL_LIFE) v.calledAt = r.calls[you];
    }
    if (r.game) v.game = r.game.view(you);
    const events = says ? r.events : r.events.filter((e) => e.type !== "played_for");
    if (events.length > 0) v.events = events;
    // The score so far, for each other person at the table: before the start and at the end, when somebody looks at it.
    if (r.status !== "playing" && you >= 0) v.duels = r.seats.flatMap((s) => (s.account && s.account !== account ? (this.h.store.duel(account, s.account, r.kind) ?? []) : []));
    return v;
  }

  private announce(r: Room): void {
    for (const s of r.seats) {
      if (s.account && !s.left) this.h.pushRoom(s.account, this.view(r, s.account));
    }
  }

  /** [device]: the phone it was done on, which knows it already; the others of this person are told. */
  private leave(r: Room, account: string, device = 0): void {
    const i = r.seatOf(account);
    if (i < 0) throw errNotFound();
    let ev: GameEvent[] = [];
    if (this.opening(r)) { // nothing was played yet: nobody loses, and the host starts it again
      this.unstart(r, "left");
      r.starting = false;
    }
    if (r.status === "lobby") {
      r.seats.splice(i, 1);
      if (r.seats.length < kindOf(r.kind).minSeats || r.seats.filter((x) => !x.bot).length < 2) r.starting = false;
    } else {
      r.seats[i]!.left = true;
      if (r.status === "playing" && r.game) ev = r.game.forfeit(i);
    }
    let people = 0;
    for (const s of r.seats) {
      if (s.account && !s.left) {
        if (people === 0 && r.host === account) r.host = s.account;
        people++;
      }
    }
    r.calls = [];
    this.h.pushRoom(account, { ...this.view(r, account), left: true }, device);
    if (people === 0) {
      this.remove(r);
      return;
    }
    if (!this.gather(r)) this.commit(r, ev); // the one it waited for has gone: it begins without them
  }

  // ---- requests

  list(account: string): Record<string, unknown> {
    const out = this.all()
      .filter((r) => r.seatOf(account) >= 0 && !r.gone)
      .sort((a, b) => (a.id < b.id ? -1 : a.id > b.id ? 1 : 0))
      .map((r) => {
        this.settle(r);
        return this.view(r, account);
      });
    return { rooms: out, kinds: Kinds };
  }

  /** [four]: the app that asks knows four words, [alone]: also for one person (see [Seat.four]), [turns]: as they are played today. */
  create(account: string, kind: string, clock: unknown = 0, four = false, alone = false, turns = false, letters: unknown = 0): Record<string, unknown> {
    if (kindOf(kind).id === "") throw bad("game_unknown");
    if (clock !== 0 && !CLOCKS.includes(clock as number)) throw bad("clock");
    const mine = this.all().filter((r) => r.host === account && r.status !== "done").length;
    if (mine >= 10) throw conflict("too_many_rooms");
    const r = new Room();
    r.id = randomId(12);
    r.kind = kind;
    r.clock = clock as number;
    r.twist = kind !== "vannam"; // Shades is played with the cards that everybody knows, unless the host adds the new ones
    r.letters = lettersOf(letters);
    r.secret = randomId(16);
    r.host = account;
    r.seats = [{ account, ...(four && kind === "words" ? { four, ...(alone ? { alone } : {}), ...(turns ? { turns } : {}) } : {}) }];
    this.m.set(r.id, r);
    this.commit(r, []);
    return this.view(r, account);
  }

  private find(id: string): Room {
    const r = this.all().find((x) => x.id === id);
    if (!r || r.gone) throw errNotFound();
    this.settle(r);
    return r;
  }

  get(account: string, id: string): Record<string, unknown> {
    const r = this.find(id);
    if (r.seatOf(account) < 0) throw errNotFound();
    return this.view(r, account);
  }

  op(account: string, id: string, op: string, q: Obj, device = 0): Record<string, unknown> | Record<string, never> {
    const rm = this.find(id);
    const me = rm.seatOf(account);
    const k = kindOf(rm.kind);
    const finish = (ev: GameEvent[], acted = -1, nudged: number[] = []): Record<string, unknown> => {
      this.commit(rm, ev, acted, nudged);
      return this.view(rm, account);
    };
    if (op === "join") {
      if (!equalBytes(utf8(q.str("secret")), utf8(rm.secret)) || q.str("secret").length !== rm.secret.length) throw errNotFound();
      const knows = rm.kind === "words" && q.has("four") && q.bool("four");
      const alone = knows && q.has("alone") && q.bool("alone");
      const turns = knows && q.has("turns") && q.bool("turns");
      if (me >= 0) { // joining twice is a reconnect
        if (!knows || (rm.seats[me]!.four && (rm.seats[me]!.alone || !alone) && (rm.seats[me]!.turns || !turns)) || rm.status === "playing") return this.view(rm, account);
        rm.seats[me]!.four = true; // the app was updated meanwhile
        if (alone) rm.seats[me]!.alone = true;
        if (turns) rm.seats[me]!.turns = true;
        return finish([], -2);
      }
      if (rm.status !== "lobby") throw conflict("game_started");
      if (rm.seats.length >= k.maxSeats) throw conflict("room_full");
      rm.stopped = "";
      rm.seats.push({ account, ...(knows ? { four: true, ...(alone ? { alone } : {}), ...(turns ? { turns } : {}) } : {}) });
      return finish([]);
    }
    if (me < 0) throw errNotFound();
    const host = rm.host === account;
    switch (op) {
      case "leave":
        this.leave(rm, account, device);
        return {};
      case "again": // anybody may ask for another round; it changes nothing but the wish
        if (rm.status !== "done") throw conflict("not_done");
        if (rm.seats[me]!.again) return this.view(rm, account);
        rm.seats[me]!.again = true;
        return finish([{ type: "again", seat: me, data: null }], -2);
      case "nudge": { // once a day the others may remind the person the table waits for
        const slow = this.slowOnes(rm, me);
        if (slow.length === 0 || Date.now() - rm.lastNudge < this.h.cfg.nudgeAfterMs) throw conflict("too_soon");
        rm.nudged++;
        rm.lastNudge = Date.now();
        rm.nudges = rm.seats.map((_, i) => (slow.includes(i) ? rm.lastNudge : rm.nudges[i] ?? 0));
        return finish([{ type: "nudge", seat: me, data: null }], -2, slow);
      }
      case "action": {
        if (rm.status !== "playing" || !rm.game) throw conflict("not_playing");
        if (Date.now() < rm.begins) throw conflict("not_yet");
        const v = q.value("action");
        const key = q.has("key") ? q.str("key") : "";
        if (key.length > 40) throw bad("key");
        if (key !== "" && rm.seats[me]!.last === key) return this.view(rm, account); // sent again: it counted already
        let ev: GameEvent[];
        try {
          ev = rm.game.apply(me, v === undefined ? null : JSON.stringify(v));
          delete rm.seats[me]!.missed;
          if (key !== "") rm.seats[me]!.last = key;
        } catch (e) {
          if (e instanceof GameError) throw conflict(e.code);
          throw conflict("illegal_action");
        }
        return finish(ev, me);
      }
      case "back": { // the person the app played for is back: their own time again, if it is their turn, and the table goes on
        const s = rm.seats[me]!;
        if (!s.missed || rm.status !== "playing") return this.view(rm, account); // nothing to do: sent twice, or never away
        delete s.missed;
        // on their own turn (or in a game where all play at once) a full, fresh time; somebody else's time stays as it is
        const mine = !!rm.game && (rm.game.waiting ? rm.game.waiting().includes(me) : rm.game.turn() === me);
        if (mine) rm.nth = -1; // their time begins anew; somebody else's goes on
        return finish([{ type: "back", seat: me, data: null }], mine ? me : -2);
      }
      case "call": { // somebody is not at the table: their phones are told that the others are waiting (once a minute)
        const to = q.int("seat");
        const s = rm.seats[to];
        if (!s || s.bot || s.left || !s.account || to === me || rm.status === "done") throw bad("seat");
        if (this.h.here(s.account, rm.id)) throw conflict("is_here");
        if (Date.now() - (s.rang ?? 0) < 60000) throw conflict("too_soon");
        s.rang = Date.now();
        rm.calls = rm.seats.map((x, i) => (i === to ? x.rang! : rm.calls[i] ?? 0)); // kept: their phone may be asleep
        return finish([{ type: "call", seat: me, data: { to } }], -2);
      }
      case "playFor": { // the host lets the app play the turn of somebody the table has waited for too long
        if (!host) throw new Fail(403, "host_only");
        const slow = this.slowOnes(rm, me);
        if (slow.length === 0 || !rm.game) throw conflict("too_soon");
        const words = !!rm.game.waiting;
        // Where a word is everybody's own, nothing is guessed: the turn passes.
        const ev = slow.flatMap((i) => [...this.playedFor(rm, i), ...(words ? rm.game!.apply(i, '{"type":"stop"}') : rm.game!.own ? rm.game!.late!(i) : rm.game!.apply(i, rm.game!.auto(i, true)))]);
        if (rm.game.offers?.() && rm.game.turn() === slow[0]) ev.push(...rm.game.settle!()); // it drew for them: the turn does not wait another day for that card
        return finish(ev, words ? -1 : slow[0]!);
      }
      case "addBot":
      case "removeBot":
      case "start":
      case "rematch":
      case "set":
        if (!host) throw new Fail(403, "host_only");
        break;
      default:
        throw errNotFound();
    }
    switch (op) {
      case "addBot":
        if (rm.status !== "lobby" || rm.seats.length >= k.maxSeats) throw conflict("room_full");
        rm.seats.push({ bot: true });
        break;
      case "removeBot": {
        const seat = q.int("seat");
        if (rm.status !== "lobby" || seat < 0 || seat >= rm.seats.length || !rm.seats[seat]!.bot) throw bad("seat");
        rm.seats.splice(seat, 1);
        break;
      }
      case "set":
        if (rm.status !== "lobby") throw conflict("game_started");
        if (q.has("clock")) {
          const c = q.value("clock");
          if (c !== 0 && !CLOCKS.includes(c as number)) throw bad("clock");
          rm.clock = c as number;
        } else if (q.has("quick")) rm.clock = q.bool("quick") ? 60 : 0; // older apps
        else if (rm.kind === "words" && q.has("four")) rm.four = q.bool("four");
        else if (rm.kind === "words" && q.has("letters")) rm.letters = lettersOf(q.value("letters"));
        else if (!k.twist || !q.has("twist")) throw bad("twist");
        if (k.twist && q.has("twist")) rm.twist = q.bool("twist");
        break;
      case "start":
        if (rm.status !== "lobby") throw conflict("game_started");
        if (rm.seats.length < k.minSeats) throw conflict("need_players");
        // The app of today asks for the common opening: the table waits until everybody who sits here is at it. Without that word it begins
        // at once, as it does for older apps and for a host who does not want to wait. With computers alone there is nobody to wait for.
        if (q.has("together") && q.bool("together") && rm.seats.filter((x) => !x.bot).length >= 2 && !this.gathered(rm)) {
          if (rm.starting) return this.view(rm, account); // it waits already
          rm.starting = true;
          rm.stopped = "";
          if (!q.has("call") || !q.bool("call")) return finish([]);
          const absent = rm.seats.flatMap((x, i) => (x.account && i !== me && !this.h.here(x.account, rm.id) && Date.now() - (x.rang ?? 0) >= 60000 ? [i] : []));
          for (const i of absent) rm.seats[i]!.rang = Date.now();
          rm.calls = rm.seats.map((x, i) => (absent.includes(i) ? x.rang! : rm.calls[i] ?? 0));
          return finish(absent.map((to) => ({ type: "call", seat: me, data: { to } })));
        }
        this.begin(rm, q.has("together") && q.bool("together"));
        break;
      case "rematch":
        if (rm.status !== "done") throw conflict("not_done");
        rm.seats = rm.seats.filter((x) => !x.left);
        for (const s of rm.seats) {
          delete s.missed;
          delete s.again;
        }
        rm.seats.push(rm.seats.shift()!); // somebody else begins the next round
        rm.game = null;
        rm.play = "";
        rm.begins = rm.opens = 0;
        rm.again = true;
        rm.calls = [];
        rm.snap = "";
        rm.status = "lobby";
        break;
    }
    return finish([]);
  }
}
