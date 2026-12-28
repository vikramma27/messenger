// Shared helpers for the game engine tests (a port of the helpers in games_test.go).
import assert from "node:assert/strict";
import { newGame, restoreGame } from "../src/games/index.ts";
import { ErrOver, GameError } from "../src/games/types.ts";
import type { Game, GameEvent, RNG } from "../src/games/types.ts";

const M64 = (1n << 64n) - 1n;

/** A small deterministic RNG (splitmix64). */
export class Splitmix implements RNG {
  s: bigint;
  constructor(seed: number | bigint) {
    this.s = BigInt.asUintN(64, BigInt(seed));
  }
  intn(n: number): number {
    this.s = (this.s + 0x9e3779b97f4a7c15n) & M64;
    let z = this.s;
    z = ((z ^ (z >> 30n)) * 0xbf58476d1ce4e5b9n) & M64;
    z = ((z ^ (z >> 27n)) * 0x94d049bb133111ebn) & M64;
    z ^= z >> 31n;
    return Number(z % BigInt(n));
  }
}

/** Returns the given values (taken modulo n) in order, then zeros. */
export class Script implements RNG {
  v: number[] = [];
  i = 0;
  intn(n: number): number {
    if (this.i >= this.v.length) return 0;
    const x = this.v[this.i]! % n;
    this.i++;
    return x;
  }
}

/** Die faces as the script values consumed by pick(rng,6)+1. */
export function dice(...faces: number[]): Script {
  const s = new Script();
  for (const f of faces) s.v.push(f - 1);
  return s;
}

export function snap(g: Game): string {
  return g.snapshot();
}

export function apply(g: Game, seat: number, a: string): GameEvent[] {
  try {
    return g.apply(seat, a);
  } catch (e) {
    if (e instanceof GameError) assert.fail(`seat ${seat} ${a}: unexpected error ${e.code}`);
    throw e;
  }
}

/** Assert that the action fails with want and leaves the state untouched. */
export function reject(g: Game, seat: number, a: string, want: GameError): void {
  const before = snap(g);
  let err: unknown = undefined;
  try {
    g.apply(seat, a);
  } catch (e) {
    err = e;
  }
  assert.ok(err === want, `seat ${seat} ${a}: got ${err instanceof GameError ? err.code : String(err)} want ${want.code}`);
  assert.ok(before === snap(g), `seat ${seat} ${a}: state changed by a rejected action`);
}

/** Apply and return the GameError thrown, or null on success (other errors are rethrown). */
export function tryApply(g: Game, seat: number, raw: string | null): { ev: GameEvent[] | null; err: GameError | null } {
  try {
    return { ev: g.apply(seat, raw), err: null };
  } catch (e) {
    if (e instanceof GameError) return { ev: null, err: e };
    throw e;
  }
}

export function evTypes(ev: GameEvent[]): string {
  return ev.map((e) => e.type).join(",");
}

export function hasEvent(ev: GameEvent[], typ: string): boolean {
  return ev.some((e) => e.type === typ);
}

export function viewJSON(g: Game, seat: number): string {
  return JSON.stringify(g.view(seat));
}

export function viewMap(g: Game, seat: number): Record<string, unknown> {
  return JSON.parse(viewJSON(g, seat)) as Record<string, unknown>;
}

export interface Legaler {
  legal(seat: number): Record<string, unknown>[];
}

export function legalOf(g: Game, seat: number): Record<string, unknown>[] {
  return (g as unknown as Legaler).legal(seat);
}

const str = (x: unknown): string => (Array.isArray(x) ? `[${x.map(str).join(" ")}]` : String(x));

/** What happens next by itself: the table's own step where it waits for one, else the move of the computer player on turn. */
export function step(g: Game): GameEvent[] {
  if (g.settling?.()) return g.settle!();
  return g.apply(g.turn(), g.auto(g.turn()));
}

/** Check that an action produced by auto is offered in the seat's legal list. */
export function inLegal(g: Game, seat: number, act: string): void {
  let a: Record<string, unknown>;
  try {
    a = JSON.parse(act) as Record<string, unknown>;
  } catch {
    assert.fail(`auto returned bad json ${act}`);
  }
  const legal = legalOf(g, seat);
  for (const e of legal) {
    if (e["type"] !== a["type"]) continue;
    if (a["type"] === "shoot") { // a shot is anywhere within what is offered, not one of a list
      const [free, place, dx, dy, power] = [e["free"] as number[], a["place"] as number, a["dx"] as number, a["dy"] as number, a["power"] as number];
      if (free.some((x, i) => i % 2 === 0 && place >= x && place <= free[i + 1]!) && dy > 0 && Math.abs(dx) <= (e["widest"] as number) * dy && power >= 1 && power <= 100 && (a["powder"] !== true || e["powder"] === true)) return;
      continue;
    }
    let ok = true;
    for (const [k, v] of Object.entries(a)) {
      switch (k) {
        case "type":
        case "last":
        case "suit":
        case "word":
          break;
        case "target":
          ok = ok && (e["targets"] as number[]).includes(v as number);
          break;
        case "give":
          ok = ok && (e["gives"] as number[]).includes(v as number);
          break;
        default:
          ok = ok && str(e[k]) === str(v);
      }
    }
    if (ok) return;
  }
  assert.fail(`seat ${seat} auto action ${act} not in legal list ${JSON.stringify(legal)}`);
}

/** Apply every legal entry on a restored copy and expect success. */
export function legalAccepted(g: Game, kind: string, seat: number): void {
  const legal = legalOf(g, seat);
  const b = snap(g);
  for (let e of legal) {
    if (e["type"] === "play") {
      const last = (k: string): unknown => (e[k] as unknown[] | undefined)?.at(-1);
      e = { type: "play", card: e["card"], suit: last("suits"), target: last("targets"), give: last("gives") };
    }
    if (e["type"] === "shoot") e = { type: "shoot", place: (e["free"] as number[])[0], dx: e["widest"], dy: 1, power: 100, powder: e["powder"] };
    const c = restoreGame(kind, b, new Splitmix(1));
    const raw = JSON.stringify(e);
    const r = tryApply(c, seat, raw);
    if (r.err) assert.fail(`legal entry ${raw} rejected: ${r.err.code}`);
  }
}

// ---------- hostile input ----------

export function hostile(r: Splitmix): string {
  if (r.intn(25) === 0) {
    const odd = ["", "[]", "null", '"roll"', "123", '{"type":', '{"type":["roll"]}', '{"type":{"a":1}}', "true", '{"type":"roll"}x', "[".repeat(5000)];
    return odd[r.intn(odd.length)]!;
  }
  const types = ["roll", "move", "play", "draw", "pass", "call", "catch", "buy", "decline", "bid", "build", "sellBuilding",
    "mortgage", "redeem", "offer", "accept", "reject", "withdraw", "payHold", "useHoldPass", "endTurn", "bankrupt", "choose", "drop", "pull", "guess", "lamp", "stop", "turn", "fold", "", "ROLL", "x"];
  const vals = ["-1", "0", "1", "2", "3", "5", "6", "9", "10", "35", "36", "99", "107", "108", "1000000", "-5", "1.5", "1e30",
    '"kaavi"', '"x"', '"crane"', '"house"', '"zzzzz"', "null", "true", "false", "[]", "[1,2]", "[0]", "{}", "[1,1]", '["a"]', "[1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1]"];
  const keys = ["card", "suit", "last", "seat", "token", "amount", "square", "to", "giveSquares", "giveCoins", "wantSquares", "wantCoins", "dice", "col", "word", "cloth", "cell"];
  let sb = `{"type":${JSON.stringify(types[r.intn(types.length)])}`;
  for (let i = r.intn(4); i > 0; i--) {
    sb += `,${JSON.stringify(keys[r.intn(keys.length)])}:${vals[r.intn(vals.length)]}`;
  }
  return sb + "}";
}

// ---------- simulation ----------

export type Checker = (g: Game) => void;
export type Secrecy = (g: Game, ev: GameEvent[]) => void;

export function simulate(kind: string, seats: number, matches: number, maxSteps: number, check: Checker, secrecy: Secrecy | null, twist = true): void {
  const env = Number.parseInt(process.env["GAMES_SIM_MATCHES"] ?? "", 10);
  if (Number.isInteger(env)) matches = env; // development override; the default is the full 300
  for (let m = 0; m < matches; m++) {
    const g = newGame(kind, seats, new Splitmix(m * 7919 + seats), twist);
    const hr = new Splitmix(m + 99);
    let steps = 0;
    while (g.result() === null) {
      steps++;
      if (steps > maxSteps) assert.fail(`${kind}/${seats} match ${m}: no end after ${maxSteps} steps`);
      if (g.settling?.() && !(g.offers?.() && steps % 3 > 0)) { // a drawn card that is offered is mostly played
        const ev = g.settle!();
        check(g);
        secrecy?.(g, ev);
        continue;
      }
      let seat = g.turn();
      if (seat < 0) assert.fail("turn -1 while running");
      let act = g.auto(seat);
      if (act === null) assert.fail(`${kind}/${seats} match ${m} step ${steps}: auto returned nil for turn seat ${seat}`);
      if (steps % 5 === 0) inLegal(g, seat, act);
      if (steps % 131 === 0) legalAccepted(g, kind, seat);
      if (steps % 61 === 0) {
        // hostile attempts must leave the state untouched
        let before = snap(g);
        for (let i = 0; i < 5; i++) {
          const h = hostile(hr);
          const hs = hr.intn(seats + 3) - 2;
          const r = tryApply(g, hs, h);
          if (r.err !== null) {
            if (before !== snap(g)) assert.fail(`hostile ${h} by ${hs} changed state on error ${r.err.code}`);
          } else {
            before = snap(g);
          }
        }
        if (g.result() !== null) break;
        if (g.settling?.()) continue;
        seat = g.turn();
        const a2 = g.auto(seat);
        if (a2 === null) assert.fail("auto nil after hostile");
        act = a2;
      }
      const r = tryApply(g, seat, act);
      if (r.err) assert.fail(`${kind}/${seats} match ${m} step ${steps}: auto ${act} by ${seat} rejected: ${r.err.code}`);
      check(g);
      if (secrecy !== null && steps % 31 === 0) secrecy(g, r.ev!);
    }
    check(g);
    const r = g.result()!;
    const nobody = r.winner === -1 && r.winners?.length === 0; // a draw, or a word nobody found in time
    if (!nobody && (r.winner < 0 || r.winner >= seats || r.ranks.length === 0 || r.ranks[0] !== r.winner)) {
      assert.fail(`${kind}/${seats} match ${m}: bad result ${JSON.stringify(r)}`);
    }
    assert.equal(g.turn(), -1, "turn must be -1 after the end");
    const e = tryApply(g, 0, '{"type":"roll"}');
    assert.ok(e.err === ErrOver, `apply after end: ${e.err?.code}`);
  }
}

/** Play n auto steps. */
export function midGame(kind: string, seats: number, n: number, seed: number): Game {
  const g = newGame(kind, seats, new Splitmix(seed));
  for (let i = 0; i < n && g.result() === null; i++) {
    step(g);
  }
  return g;
}

/** Swap the RNG of a running game (the engine classes keep it in a public field). */
export function setRNG(g: Game, r: RNG): void {
  (g as unknown as { rng: RNG }).rng = r;
}
