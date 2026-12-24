// Game rooms. Every state change happens here, is saved before it is announced, and reaches
// each player as their own view. Computer moves and timeouts run from one alarm, never a timer.
import { Kinds, newGame, restoreGame, type Game, type GameEvent, type Kind, type RNG } from "./games/index.ts";
import { GameError } from "./games/types.ts";
import { bad, conflict, errNotFound, Fail } from "./errors.ts";
import { randomId, equalBytes, utf8 } from "./util.ts";
import type { Obj } from "./body.ts";
import type { Config } from "./config.ts";
import type { Store } from "./store.ts";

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
}

/** Whoever misses so many turns in a row at the calm pace has left the game: nobody should wait for days on end. */
const MISSES = 3;
const DAY = 86400000;

export interface RoomHost {
  readonly store: Store;
  readonly cfg: Config;
  online(account: string): boolean;
  /** Sends a {"t":"room"} frame to every connected device of the account. */
  pushRoom(account: string, room: unknown): void;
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
  deadline = 0; // shown to players; 0 for a computer's turn
  due = 0; // when the alarm must act for the seat on turn
  snap = "";
  game: Game | null = null;
  events: GameEvent[] = [];
  gone = false;
  quick = false; // a minute for a turn, or a day
  twist = true; // helpers and a twist, or the plain rules; only for kinds that have both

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
        r.deadline = Number(o.deadline ?? 0);
        r.due = Number(o.due ?? 0);
        r.twist = o.twist !== false;
        r.quick = o.quick === true;
        r.snap = typeof o.snapshot === "string" ? o.snapshot : "";
        if (r.snap) r.game = restoreGame(r.kind, r.snap, cryptoRNG);
        this.m.set(r.id, r);
      } catch (e) {
        console.error("skip unreadable game room", String(e));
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

  /** Acts for every seat whose time has come: a computer move, or the timeout of a person. */
  runDue(now: number): void {
    for (const r of this.all()) {
      if (r.gone || r.due === 0 || r.due > now || r.status !== "playing" || !r.game) continue;
      let seat = r.game.turn();
      let ev: GameEvent[];
      let out = ""; // the person the app took out of the game: their phone is told once more
      try {
        const all = r.game.waiting?.();
        if (all && r.deadline > 0 && r.deadline <= now) {
          // the time is up for everybody who has kept the others waiting
          ev = all.flatMap((i) => [...this.playedFor(r, i), ...r.game!.apply((seat = i), '{"type":"stop"}')]);
        } else {
          const bots = all?.filter((i) => r.seats[i]!.bot);
          if (bots?.length) seat = bots[r.rev % bots.length]!;
          else if (!r.quick && r.deadline > now) {
            this.schedule(r, true); // an hour before the end of a day: the phone of the person on turn reminds them
            this.save(r);
            this.announce(r);
            continue;
          }
          ev = [...this.playedFor(r, seat), ...r.game.apply(seat, r.game.auto(seat))];
          if (!r.quick && (r.seats[seat]!.missed ?? 0) >= MISSES && r.game.result() === null) {
            r.seats[seat]!.left = true;
            out = r.seats[seat]!.account ?? "";
            ev.push(...r.game.forfeit(seat));
            if (!r.seats.some((s) => s.account && !s.left)) {
              if (out) this.h.pushRoom(out, { ...this.view(r, out), events: ev });
              this.remove(r);
              continue;
            }
            if (r.host === r.seats[seat]!.account) r.host = r.seats.find((s) => s.account && !s.left)!.account!;
          }
        }
      } catch (e) {
        console.error("automatic move failed", r.kind, String(e));
        ev = r.game.forfeit(seat); // never leave a table stuck
      }
      try {
        this.commit(r, ev);
        if (out) this.h.pushRoom(out, this.view(r, out));
      } catch (e) {
        console.error("save game", String(e));
      }
    }
  }

  /** Says honestly that a move was not made by the person. */
  private playedFor(r: Room, seat: number): GameEvent[] {
    const s = r.seats[seat]!;
    if (s.bot || s.left) return [];
    s.missed = (s.missed ?? 0) + 1;
    return [{ type: "played_for", seat, data: { missed: s.missed, left: !r.quick && s.missed >= MISSES } }];
  }

  /** A game that somebody plays alone waits for a month, everything else goes after a week without a move. Players see the day. */
  private until(r: Room): number {
    return r.updated + (r.status === "playing" ? 30 : 7) * DAY;
  }

  expire(now = Date.now()): void {
    for (const r of this.all()) if (now > this.until(r)) this.remove(r);
  }

  /** Refreshes the online marks of the rooms this account plays in. */
  presence(account: string): void {
    for (const r of this.all()) {
      if (r.status === "done" || r.seatOf(account) < 0) continue;
      const before = `${r.deadline}|${r.due}`;
      r.events = [];
      this.schedule(r, true);
      this.announce(r);
      if (before !== `${r.deadline}|${r.due}`) this.save(r);
    }
  }

  leaveAll(account: string): void {
    for (const r of this.all()) {
      if (r.seatOf(account) >= 0) {
        try {
          this.leave(r, account);
        } catch (e) {
          console.error("leave room", String(e));
        }
      }
    }
  }

  private remove(r: Room): void {
    r.gone = true;
    r.due = 0;
    this.h.store.deleteRoom(r.id);
    this.m.delete(r.id);
  }

  private save(r: Room): void {
    this.h.store.saveRoom(
      r.id,
      JSON.stringify({
        id: r.id, kind: r.kind, secret: r.secret, host: r.host, status: r.status, seats: r.seats, rev: r.rev,
        updated: r.updated, deadline: r.deadline, due: r.due, twist: r.twist, quick: r.quick, snapshot: r.snap,
      }),
    );
  }

  /** Saves the new state and tells everybody. */
  private commit(r: Room, ev: GameEvent[]): void {
    r.rev++;
    r.updated = Date.now();
    r.events = ev;
    if (r.game) {
      r.snap = r.game.snapshot();
      const end = r.game.result();
      if (end !== null) {
        if (r.status === "playing") this.count(r, end.winners ?? (end.winner >= 0 ? [end.winner] : []));
        r.status = "done";
      }
    }
    this.schedule(r);
    this.save(r);
    this.announce(r);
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
   * Arms the clock for the seat that has to act: quick for computers, short for people offline, the full time for the rest.
   * A person who plays only against computers keeps nobody waiting, so the game waits for them.
   * Where everybody plays at the same time there is no clock until somebody has finished; then the others get ten turns' time.
   * At the calm pace a turn takes up to a day, online or not. [same]: nobody has moved, so that day does not begin again.
   */
  private schedule(r: Room, same = false): void {
    const before = r.deadline;
    r.due = 0;
    r.deadline = 0;
    if (r.status !== "playing" || !r.game || r.gone) return;
    const all = r.game.waiting?.();
    if (all) {
      const person = (i: number): boolean => !r.seats[i]!.bot && !r.seats[i]!.left;
      const people = r.seats.flatMap((_, i) => (person(i) ? [i] : []));
      const slow = all.filter(person);
      const bots = all.length - slow.length;
      if (slow.length > 0 && slow.length < people.length) r.deadline = before || Date.now() + (r.quick ? this.h.cfg.turnTimeoutMs * 10 : this.h.cfg.calmTimeoutMs);
      // computers think for a while so that nobody feels hurried; once only they are left they finish quickly
      if (bots > 0) r.due = Date.now() + (slow.length > 0 ? (this.h.cfg.botDelayMs * 15) / bots : this.h.cfg.botDelayMs);
      if (r.deadline > 0 && (r.due === 0 || r.deadline < r.due)) r.due = r.deadline;
      if (r.due > 0) this.h.wantAlarm(r.due);
      return;
    }
    const t = r.game.turn();
    if (t < 0) return;
    const cfg = this.h.cfg;
    let wait = cfg.turnTimeoutMs;
    const s = r.seats[t]!;
    if (s.bot || s.left) wait = cfg.botDelayMs;
    else if (r.seats.filter((x) => !x.bot && !x.left).length === 1) return;
    else if (!r.quick) {
      r.deadline = same && before > 0 ? before : Date.now() + cfg.calmTimeoutMs;
      const soon = r.deadline - cfg.calmTimeoutMs / 24;
      r.due = soon > Date.now() ? soon : r.deadline;
      this.h.wantAlarm(r.due);
      return;
    }
    else if (!this.h.online(s.account ?? "")) wait = cfg.awayTimeoutMs;
    if (!s.bot) r.deadline = Date.now() + wait;
    r.due = Date.now() + wait;
    this.h.wantAlarm(r.due);
  }

  view(r: Room, account: string): Record<string, unknown> {
    const k = kindOf(r.kind);
    const you = r.seatOf(account);
    const v: Record<string, unknown> = {
      id: r.id, kind: r.kind, secret: r.secret, host: r.seatOf(r.host), status: r.status, rev: r.rev,
      // played: how many turns in a row the app has played for this person, so that every phone can say it, also later
      seats: r.seats.map(({ missed, ...s }) => ({ ...s, online: !!s.bot || (!s.left && this.h.online(s.account ?? "")), ...(missed ? { played: missed } : {}) })),
      you, minSeats: k.minSeats, maxSeats: k.maxSeats,
    };
    if (k.twist) v.twist = r.twist;
    v.quick = r.quick;
    v.until = this.until(r);
    if (r.deadline > 0) {
      const left = Math.max(0, r.deadline - Date.now());
      if (left > 0) v.timeLeft = left;
    }
    if (r.game) v.game = r.game.view(you);
    if (r.events.length > 0) v.events = r.events;
    // The score so far, for each other person at the table: before the start and at the end, when somebody looks at it.
    if (r.status !== "playing" && you >= 0) v.duels = r.seats.flatMap((s) => (s.account && s.account !== account ? (this.h.store.duel(account, s.account, r.kind) ?? []) : []));
    return v;
  }

  private announce(r: Room): void {
    for (const s of r.seats) {
      if (s.account && !s.left) this.h.pushRoom(s.account, this.view(r, s.account));
    }
  }

  private leave(r: Room, account: string): void {
    const i = r.seatOf(account);
    if (i < 0) throw errNotFound();
    let ev: GameEvent[] = [];
    if (r.status === "lobby") {
      r.seats.splice(i, 1);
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
    if (people === 0) {
      this.remove(r);
      return;
    }
    this.commit(r, ev);
  }

  // ---- requests

  list(account: string): Record<string, unknown> {
    const out = this.all()
      .filter((r) => r.seatOf(account) >= 0 && !r.gone)
      .sort((a, b) => (a.id < b.id ? -1 : a.id > b.id ? 1 : 0))
      .map((r) => this.view(r, account));
    return { rooms: out, kinds: Kinds };
  }

  create(account: string, kind: string, quick = false): Record<string, unknown> {
    if (kindOf(kind).id === "") throw bad("game_unknown");
    const mine = this.all().filter((r) => r.host === account && r.status !== "done").length;
    if (mine >= 10) throw conflict("too_many_rooms");
    const r = new Room();
    r.id = randomId(12);
    r.kind = kind;
    r.quick = quick;
    r.secret = randomId(16);
    r.host = account;
    r.seats = [{ account }];
    this.m.set(r.id, r);
    this.commit(r, []);
    return this.view(r, account);
  }

  private find(id: string): Room {
    const r = this.all().find((x) => x.id === id);
    if (!r || r.gone) throw errNotFound();
    return r;
  }

  get(account: string, id: string): Record<string, unknown> {
    const r = this.find(id);
    if (r.seatOf(account) < 0) throw errNotFound();
    return this.view(r, account);
  }

  op(account: string, id: string, op: string, q: Obj): Record<string, unknown> | Record<string, never> {
    const rm = this.find(id);
    const me = rm.seatOf(account);
    const k = kindOf(rm.kind);
    const finish = (ev: GameEvent[]): Record<string, unknown> => {
      this.commit(rm, ev);
      return this.view(rm, account);
    };
    if (op === "join") {
      if (!equalBytes(utf8(q.str("secret")), utf8(rm.secret)) || q.str("secret").length !== rm.secret.length) throw errNotFound();
      if (me >= 0) return this.view(rm, account); // joining twice is a reconnect
      if (rm.status !== "lobby") throw conflict("game_started");
      if (rm.seats.length >= k.maxSeats) throw conflict("room_full");
      rm.seats.push({ account });
      return finish([]);
    }
    if (me < 0) throw errNotFound();
    const host = rm.host === account;
    switch (op) {
      case "leave":
        this.leave(rm, account);
        return {};
      case "again": // anybody may ask for another round; it changes nothing but the wish
        if (rm.status !== "done") throw conflict("not_done");
        if (rm.seats[me]!.again) return this.view(rm, account);
        rm.seats[me]!.again = true;
        return finish([{ type: "again", seat: me, data: null }]);
      case "action": {
        if (rm.status !== "playing" || !rm.game) throw conflict("not_playing");
        const v = q.value("action");
        let ev: GameEvent[];
        try {
          ev = rm.game.apply(me, v === undefined ? null : JSON.stringify(v));
          delete rm.seats[me]!.missed;
        } catch (e) {
          if (e instanceof GameError) throw conflict(e.code);
          throw conflict("illegal_action");
        }
        return finish(ev);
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
        if (q.has("quick")) rm.quick = q.bool("quick");
        else if (!k.twist || !q.has("twist")) throw bad("twist");
        if (k.twist && q.has("twist")) rm.twist = q.bool("twist");
        break;
      case "start":
        if (rm.status !== "lobby") throw conflict("game_started");
        if (rm.seats.length < k.minSeats) throw conflict("need_players");
        rm.game = newGame(rm.kind, rm.seats.length, cryptoRNG, rm.twist);
        rm.status = "playing";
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
        rm.snap = "";
        rm.status = "lobby";
        break;
    }
    return finish([]);
  }
}
