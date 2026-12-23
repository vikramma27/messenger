import { test } from "node:test";
import assert from "node:assert/strict";
import { existsSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { containsInt, removeInt } from "../src/games/common.ts";
import { newSanthai, restoreSanthai, sRent, sValidate, SGame } from "../src/games/santhai.ts";
import {
  sBoard, sCustoms, sGroups, sMaxRounds, sNews, santhaiBoardJSON,
} from "../src/games/santhai_board.ts";
import { ErrBadAction, ErrIllegal, ErrNotYourTurn, ErrOver, GameError } from "../src/games/types.ts";
import type { Game, GameEvent, RNG } from "../src/games/types.ts";

// ---------- test helpers ----------

// Plain (non-narrowing) assertions, so repeated checks on a mutating state type-check.
function ok(c: unknown, m?: string): void {
  assert.ok(c, m);
}
function eq(a: unknown, b: unknown, m?: string): void {
  assert.equal(a, b, m);
}

const M64 = (1n << 64n) - 1n;

/** A small deterministic RNG (64-bit splitmix). */
class Splitmix implements RNG {
  s: bigint;
  constructor(seed: number | bigint) {
    this.s = BigInt(seed) & M64;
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
class Script implements RNG {
  v: number[];
  i = 0;
  constructor(v: number[]) {
    this.v = v;
  }
  intn(n: number): number {
    if (this.i >= this.v.length) return 0;
    const x = this.v[this.i]! % n;
    this.i++;
    return x;
  }
}

/** Turns die faces into the script values consumed by pick(rng,6)+1. */
function dice(...faces: number[]): Script {
  return new Script(faces.map((f) => f - 1));
}

function apply(g: Game, seat: number, a: string): GameEvent[] {
  try {
    return g.apply(seat, a);
  } catch (e) {
    assert.fail(`seat ${seat} ${a}: unexpected error ${String(e)}`);
  }
}

/** Asserts that the action fails with want and leaves the state untouched. */
function reject(g: Game, seat: number, a: string, want: GameError): void {
  const before = g.snapshot();
  let err: unknown = null;
  try {
    g.apply(seat, a);
  } catch (e) {
    err = e;
  }
  ok(err === want, `seat ${seat} ${a}: got ${String(err)} want ${want.code}`);
  eq(g.snapshot(), before, `seat ${seat} ${a}: state changed by a rejected action`);
}

const evTypes = (ev: GameEvent[]): string => ev.map((e) => e.type).join(",");
const hasEvent = (ev: GameEvent[], typ: string): boolean => ev.some((e) => e.type === typ);
const viewJSON = (g: Game, seat: number): string => JSON.stringify(g.view(seat));
const viewMap = (g: Game, seat: number): Record<string, any> => JSON.parse(viewJSON(g, seat));

/** Checks that an action produced by auto is offered in the seat's legal list. */
function inLegal(g: SGame, seat: number, act: string): void {
  const a = JSON.parse(act) as Record<string, unknown>;
  const legal = g.legal(seat);
  for (const e of legal) {
    if (e["type"] !== a["type"]) continue;
    let ok = true;
    for (const [k, v] of Object.entries(a)) {
      if (k === "type" || k === "last" || k === "suit") continue;
      if (k === "amount") {
        if (e["min"] !== undefined && e["min"] !== null) {
          ok = ok && (v as number) >= (e["min"] as number) && (v as number) <= (e["max"] as number);
        }
      } else {
        ok = ok && String(e[k]) === String(v);
      }
    }
    if (ok) return;
  }
  assert.fail(`seat ${seat} auto action ${act} not in legal list ${JSON.stringify(legal)}`);
}

/** Applies every legal entry on a restored copy and expects success. */
function legalAccepted(g: SGame, seat: number): void {
  const b = g.snapshot();
  for (const e of g.legal(seat)) {
    if (e["type"] === "offer") continue;
    const act: Record<string, unknown> = { ...e };
    if (e["type"] === "bid") act["amount"] = e["min"];
    const c = restoreSanthai(b, new Splitmix(1));
    const raw = JSON.stringify(act);
    try {
      c.apply(seat, raw);
    } catch (err) {
      assert.fail(`legal entry ${raw} rejected: ${String(err)}`);
    }
  }
}

function hostile(r: Splitmix): string {
  if (r.intn(25) === 0) {
    const odd = ["", "[]", "null", '"roll"', "123", '{"type":', '{"type":["roll"]}', '{"type":{"a":1}}', "true", '{"type":"roll"}x', "[".repeat(5000)];
    return odd[r.intn(odd.length)]!;
  }
  const types = ["roll", "move", "play", "draw", "pass", "call", "catch", "buy", "decline", "bid", "build", "sellBuilding",
    "mortgage", "redeem", "offer", "accept", "reject", "withdraw", "payHold", "useHoldPass", "endTurn", "bankrupt", "", "ROLL", "x"];
  const vals = ["-1", "0", "1", "2", "3", "5", "6", "9", "10", "35", "36", "99", "107", "108", "1000000", "-5", "1.5", "1e30",
    '"kaavi"', '"x"', "null", "true", "false", "[]", "[1,2]", "[0]", "{}", "[1,1]", '["a"]',
    "[1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1]"];
  const keys = ["card", "suit", "last", "seat", "token", "amount", "square", "to", "giveSquares", "giveCoins", "wantSquares", "wantCoins"];
  let sb = `{"type":${JSON.stringify(types[r.intn(types.length)])}`;
  for (let i = r.intn(4); i > 0; i--) {
    sb += `,${JSON.stringify(keys[r.intn(keys.length)])}:${vals[r.intn(vals.length)]}`;
  }
  return sb + "}";
}

/** Applies an action; a GameError is returned, anything else (a crash) is rethrown. */
function tryApply(g: Game, seat: number, raw: string): { err: GameError | null; ev: GameEvent[] } {
  try {
    return { err: null, ev: g.apply(seat, raw) };
  } catch (e) {
    if (e instanceof GameError) return { err: e, ev: [] };
    throw e;
  }
}

type Checker = (g: SGame) => void;
type Secrecy = (g: SGame, ev: GameEvent[]) => void;

function simulate(seats: number, matchesDefault: number, maxSteps: number, check: Checker, secrecy: Secrecy): void {
  const env = Number.parseInt(process.env["GAMES_SIM_MATCHES"] ?? "", 10);
  const matches = Number.isNaN(env) ? matchesDefault : env;
  for (let m = 0; m < matches; m++) {
    const g = newSanthai(seats, new Splitmix(m * 7919 + seats)) as SGame;
    const hr = new Splitmix(m + 99);
    let steps = 0;
    while (g.result() === null) {
      steps++;
      ok(steps <= maxSteps, `santhai/${seats} match ${m}: no end after ${maxSteps} steps`);
      let seat = g.turn();
      ok(seat >= 0, "turn -1 while running");
      let act = g.auto(seat);
      ok(act !== null, `santhai/${seats} match ${m} step ${steps}: auto returned null for turn seat ${seat}`);
      if (steps % 5 === 0) inLegal(g, seat, act!);
      if (steps % 131 === 0) legalAccepted(g, seat);
      if (steps % 61 === 0) { // hostile attempts must leave the state untouched
        let before = g.snapshot();
        for (let i = 0; i < 5; i++) {
          const h = hostile(hr);
          const hs = hr.intn(seats + 3) - 2;
          const { err } = tryApply(g, hs, h);
          if (err !== null) {
            eq(g.snapshot(), before, `hostile ${h} by ${hs} changed state on error ${err.code}`);
          } else {
            before = g.snapshot();
          }
        }
        if (g.result() !== null) break;
        seat = g.turn();
        act = g.auto(seat);
      }
      const ev = g.apply(seat, act!);
      check(g);
      if (steps % 31 === 0) secrecy(g, ev);
    }
    check(g);
    const r = g.result()!;
    ok(r.winner >= 0 && r.winner < seats && r.ranks.length > 0 && r.ranks[0] === r.winner, `santhai/${seats} match ${m}: bad result`);
    eq(g.turn(), -1, "turn must be -1 after the end");
    const { err } = tryApply(g, 0, '{"type":"roll"}');
    ok(err === ErrOver, "apply after end");
  }
}

/** Plays n auto steps. */
function midGame(seats: number, n: number, seed: number): SGame {
  const g = newSanthai(seats, new Splitmix(seed)) as SGame;
  for (let i = 0; i < n && g.result() === null; i++) {
    const seat = g.turn();
    g.apply(seat, g.auto(seat)!);
  }
  return g;
}

// ---------- santhai helpers ----------

function newS(seats: number, rng?: RNG | null): SGame {
  const g = newSanthai(seats, new Splitmix(3)) as SGame;
  if (rng) g.rng = rng;
  return g;
}

function sCheck(g: SGame): void {
  try {
    sValidate(g.s);
  } catch (e) {
    assert.fail(`invariant: ${String(e)}\n${JSON.stringify(g.s)}`);
  }
}

function setCash(g: SGame, seat: number, v: number): void {
  g.s.bank += g.s.cash[seat]! - v;
  g.s.cash[seat] = v;
}

function own(g: SGame, seat: number, ...sqs: number[]): void {
  for (const q of sqs) g.s.owner[q] = seat;
}

/** Moves News card id to the top of the deck (taking it from wherever it is). */
function topCard(g: SGame, id: number): void {
  g.s.deck = removeInt(g.s.deck, id);
  g.s.newsDisc = removeInt(g.s.newsDisc, id);
  g.s.deck = [id, ...g.s.deck];
}

function giveCard(g: SGame, seat: number, id: number): void {
  g.s.deck = removeInt(g.s.deck, id);
  g.s.newsDisc = removeInt(g.s.newsDisc, id);
  g.s.passes[seat]!.push(id);
}

function at(g: SGame, seat: number, pos: number): void {
  g.s.pos[seat] = pos;
}

// ---------- tests ----------

test("TestSanthaiBoardLayout", () => {
  const count: Record<string, number> = {};
  sBoard.forEach((q, i) => {
    ok(q.index === i && q.name !== "" && q.type !== "", `square ${i} malformed`);
    count[q.type] = (count[q.type] ?? 0) + 1;
  });
  const want = { start: 1, town: 22, ferry: 3, workshop: 2, news: 3, toll: 2, customs: 1, rest: 1, goCustoms: 1 };
  eq(sBoard.length, 36);
  assert.deepEqual(count, want);
  ok(sBoard[0]!.type === "start" && sBoard[sCustoms]!.type === "customs", "corners");
  sGroups.forEach((l, gi) => {
    ok(l.length >= 2 && l.length <= 3, `group ${gi} has ${l.length} towns`);
  });
  eq(sNews.length, 16);
  const kinds: Record<string, number> = {};
  sNews.forEach((c, i) => {
    ok(c.id === i && c.key !== "" && c.text !== "", `card ${i}`);
    kinds[c.kind] = (kinds[c.kind] ?? 0) + 1;
  });
  for (const k of ["collect", "pay", "perBuilding", "moveTo", "holdPass", "customs"]) {
    ok((kinds[k] ?? 0) > 0, `no ${k} card`);
  }
});

// docs/santhai-board.json must equal the engine's table (semantic equality).
test("TestSanthaiBoardFile", (t) => {
  const path = join(import.meta.dirname, "..", "..", "docs", "santhai-board.json");
  if (!existsSync(path)) {
    t.skip("no board file");
    return;
  }
  const got = JSON.parse(readFileSync(path, "utf-8"));
  const want = JSON.parse(santhaiBoardJSON());
  assert.deepEqual(got, want, "docs/santhai-board.json is out of date");
});

test("TestSanthaiPassStartAndBuyRent", () => {
  const g = newS(2, dice(1, 2, 2, 4, 2, 4));
  at(g, 0, 33);
  apply(g, 0, '{"type":"roll"}'); // 36 -> square 0
  ok(g.s.cash[0] === 1700 && g.s.pos[0] === 0 && g.s.phase === "act", `pass start: ${g.s.cash}`);
  sCheck(g);
  apply(g, 0, '{"type":"endTurn"}');
  at(g, 0, 0);
  setCash(g, 0, 1500);
  apply(g, 1, '{"type":"roll"}'); // 2+4 -> Thenmalai (100)
  eq(g.s.phase, "buy");
  reject(g, 0, '{"type":"buy"}', ErrNotYourTurn);
  apply(g, 1, '{"type":"buy"}');
  ok(g.s.owner[6] === 1 && g.s.cash[1] === 1400 && g.s.phase === "act", "buy");
  apply(g, 1, '{"type":"endTurn"}');
  apply(g, 0, '{"type":"roll"}');
  ok(g.s.cash[0] === 1495 && g.s.cash[1] === 1405, `rent 5: ${g.s.cash}`);
  sCheck(g);
});

test("TestSanthaiDoublesAndCustoms", () => {
  let g = newS(2, dice(3, 3, 1, 2));
  own(g, 0, 6);
  apply(g, 0, '{"type":"roll"}');
  ok(g.s.phase === "roll" && g.s.turn === 0 && g.s.doubles === 1, `doubles roll again: ${g.s.phase}`);
  apply(g, 0, '{"type":"roll"}'); // 3 -> news? pos 6+3=9 customs (visiting)
  ok(g.s.pos[0] === 9 && !g.s.held[0] && g.s.phase === "act", `visiting customs: ${g.s.pos}`);
  g = newS(2, dice(2, 2));
  g.s.doubles = 2;
  apply(g, 0, '{"type":"roll"}');
  ok(g.s.held[0] && g.s.pos[0] === 9 && g.s.phase === "act", "third double goes to customs");
  apply(g, 0, '{"type":"endTurn"}');
  ok(g.s.turn === 1 && g.s.doubles === 0, "turn passes");
  // Gate square
  g = newS(2, dice(4, 5));
  at(g, 0, 18); // 18+9 = 27
  const ev = apply(g, 0, '{"type":"roll"}');
  ok(hasEvent(ev, "customs") && g.s.held[0] && g.s.pos[0] === 9 && g.s.phase === "act", "customs gate");
});

test("TestSanthaiHeldRules", () => {
  const hold = (rng: RNG | null): SGame => {
    const g = newS(2, rng);
    g.s.held[0] = true;
    g.s.pos[0] = 9;
    return g;
  };
  let g = hold(dice(3, 3));
  apply(g, 0, '{"type":"roll"}');
  ok(!g.s.held[0] && g.s.pos[0] === 15 && g.s.phase === "buy", `a double frees and moves: ${g.s.pos}`);
  g = hold(null);
  apply(g, 0, '{"type":"payHold"}');
  ok(!g.s.held[0] && g.s.cash[0] === 1450 && g.s.phase === "roll" && g.s.bank === 50, "pay 50");
  reject(g, 0, '{"type":"payHold"}', ErrIllegal);
  g = hold(null);
  reject(g, 0, '{"type":"useHoldPass"}', ErrIllegal);
  giveCard(g, 0, 7);
  apply(g, 0, '{"type":"useHoldPass"}');
  ok(!g.s.held[0] && g.s.passes[0]!.length === 0 && g.s.cash[0] === 1500 && containsInt(g.s.newsDisc, 7), "pass card returns to the deck");
  sCheck(g);
  // three failed tries: forced payment, then the roll is played
  g = hold(dice(1, 2, 1, 2, 1, 2));
  apply(g, 0, '{"type":"roll"}');
  ok(g.s.held[0] && g.s.phase === "act" && g.s.tries[0] === 1, "first failure");
  g.s.phase = "roll";
  apply(g, 0, '{"type":"roll"}');
  g.s.phase = "roll";
  const ev = apply(g, 0, '{"type":"roll"}');
  ok(!g.s.held[0] && g.s.cash[0] === 1450 && g.s.pos[0] === 12 && hasEvent(ev, "holdFee"), `forced pay: ${g.s.cash} ${evTypes(ev)}`);
  // forced payment with no cash goes through the debt phase and then moves
  g = hold(dice(1, 2));
  g.s.tries[0] = 2;
  own(g, 0, 6);
  setCash(g, 0, 20);
  apply(g, 0, '{"type":"roll"}');
  ok(g.s.phase === "debt" && g.s.debt!.after === "move", `phase ${g.s.phase}`);
  apply(g, 0, '{"type":"mortgage","square":6}');
  ok(g.s.pos[0] === 12 && g.s.phase === "buy" && g.s.cash[0] === 20, `after debt: pos ${g.s.pos[0]} phase ${g.s.phase} cash ${g.s.cash[0]}`);
  sCheck(g);
});

test("TestSanthaiAuction", () => {
  let g = newS(3, null);
  at(g, 0, 6);
  g.s.phase = "buy";
  apply(g, 0, '{"type":"decline"}');
  ok(g.s.phase === "auction" && g.turn() === 1, `auction starts with the next seat: ${g.turn()}`);
  reject(g, 0, '{"type":"bid","amount":10}', ErrNotYourTurn);
  reject(g, 1, '{"type":"bid","amount":9}', ErrIllegal);
  reject(g, 1, '{"type":"bid","amount":99999}', ErrIllegal);
  reject(g, 1, '{"type":"bid"}', ErrIllegal);
  reject(g, 1, '{"type":"roll"}', ErrIllegal);
  apply(g, 1, '{"type":"bid","amount":10}');
  reject(g, 2, '{"type":"bid","amount":19}', ErrIllegal);
  apply(g, 2, '{"type":"bid","amount":25}');
  eq(g.turn(), 0, `decliner bids last: ${g.turn()}`);
  apply(g, 0, '{"type":"pass"}');
  reject(g, 1, '{"type":"bid","amount":34}', ErrIllegal);
  const ev = apply(g, 1, '{"type":"pass"}');
  ok(hasEvent(ev, "auctionEnd") && g.s.owner[6] === 2 && g.s.cash[2] === 1475 && g.s.phase === "act" && g.turn() === 0,
    `won: owner ${g.s.owner[6]} cash ${g.s.cash[2]} phase ${g.s.phase}`);
  sCheck(g);
  // nobody bids: lot stays with the bank
  g = newS(2, null);
  at(g, 0, 6);
  g.s.phase = "buy";
  apply(g, 0, '{"type":"decline"}');
  apply(g, 1, '{"type":"pass"}');
  apply(g, 0, '{"type":"pass"}');
  ok(g.s.owner[6] === -1 && g.s.phase === "act" && g.s.turn === 0, "unsold");
  // a seat that cannot afford the minimum step is skipped automatically
  g = newS(3, null);
  at(g, 0, 6);
  g.s.phase = "buy";
  setCash(g, 1, 5);
  apply(g, 0, '{"type":"decline"}');
  eq(g.turn(), 2, `broke seat skipped: ${g.turn()}`);
  // forfeit of the current bidder and of the high bidder
  apply(g, 2, '{"type":"bid","amount":50}');
  g.forfeit(2);
  ok(g.s.auction !== null && g.s.auction.highSeat === -1 && g.turn() === 0, `forfeit in auction: ${JSON.stringify(g.s.auction)}`);
  sCheck(g);
});

test("TestSanthaiBuild", () => {
  let g = newS(2, null);
  own(g, 0, 1);
  g.s.phase = "act";
  reject(g, 0, '{"type":"build","square":1}', ErrIllegal); // group incomplete
  own(g, 0, 2);
  reject(g, 0, '{"type":"build","square":0}', ErrIllegal);
  reject(g, 0, '{"type":"build","square":5}', ErrIllegal);
  reject(g, 0, '{"type":"build","square":99}', ErrBadAction);
  reject(g, 0, '{"type":"build"}', ErrBadAction);
  apply(g, 0, '{"type":"build","square":1}');
  ok(g.s.build[1] === 1 && g.s.cash[0] === 1450, "first stall");
  reject(g, 0, '{"type":"build","square":1}', ErrIllegal); // uneven
  reject(g, 0, '{"type":"mortgage","square":2}', ErrIllegal);
  apply(g, 0, '{"type":"build","square":2}');
  for (let lvl = 2; lvl <= 4; lvl++) {
    apply(g, 0, '{"type":"build","square":1}');
    apply(g, 0, '{"type":"build","square":2}');
  }
  ok(g.s.build[1] === 4 && g.s.build[2] === 4, "four stalls");
  apply(g, 0, '{"type":"build","square":1}'); // warehouse
  eq(g.s.build[1], 5, "warehouse");
  reject(g, 0, '{"type":"build","square":1}', ErrIllegal);
  reject(g, 0, '{"type":"sellBuilding","square":2}', ErrIllegal); // 2 is not the highest
  const c = g.s.cash[0]!;
  apply(g, 0, '{"type":"sellBuilding","square":1}');
  ok(g.s.build[1] === 4 && g.s.cash[0] === c + 25, "sell refunds half");
  sCheck(g);
  // mortgaged lot in the group blocks building; buildings need cash
  g = newS(2, null);
  own(g, 0, 1, 2);
  g.s.phase = "act";
  g.s.mort[2] = true;
  reject(g, 0, '{"type":"build","square":1}', ErrIllegal);
  g.s.mort[2] = false;
  setCash(g, 0, 40);
  reject(g, 0, '{"type":"build","square":1}', ErrIllegal);
  g.s.phase = "roll";
  reject(g, 0, '{"type":"mortgage","square":1}', ErrIllegal);
});

test("TestSanthaiMortgageRedeem", () => {
  const g = newS(2, null);
  own(g, 0, 6);
  g.s.phase = "act";
  apply(g, 0, '{"type":"mortgage","square":6}');
  ok(g.s.mort[6] && g.s.cash[0] === 1550, "mortgage value is half the price");
  reject(g, 0, '{"type":"mortgage","square":6}', ErrIllegal);
  reject(g, 0, '{"type":"redeem","square":7}', ErrIllegal);
  apply(g, 0, '{"type":"redeem","square":6}');
  ok(!g.s.mort[6] && g.s.cash[0] === 1550 - 55, `redeem cost: ${g.s.cash[0]}`); // 50 + 10% = 55
  // mortgaged lots collect no rent
  own(g, 0, 7);
  g.s.mort[7] = true;
  g.s.turn = 1;
  g.s.phase = "roll";
  g.s.dice = [1, 1];
  g.rng = dice(2, 3);
  at(g, 1, 2);
  apply(g, 1, '{"type":"roll"}'); // 2+5 -> 7
  eq(g.s.cash[1], 1500, "no rent on a mortgaged lot");
  sCheck(g);
});

test("TestSanthaiRents", () => {
  let g = newS(2, null);
  own(g, 0, 1);
  eq(sRent(g.s, 1), 2, `base rent ${sRent(g.s, 1)}`);
  own(g, 0, 2);
  eq(sRent(g.s, 1), 4, `unbuilt full group pays double: ${sRent(g.s, 1)}`);
  g.s.build[1] = 2;
  eq(sRent(g.s, 1), 20, `two stalls: ${sRent(g.s, 1)}`);
  g.s.build[1] = 5;
  eq(sRent(g.s, 1), 120, `warehouse: ${sRent(g.s, 1)}`);
  own(g, 1, 5);
  eq(sRent(g.s, 5), 25, "one ferry");
  own(g, 1, 14);
  eq(sRent(g.s, 5), 50, "two ferries");
  own(g, 1, 23);
  eq(sRent(g.s, 23), 100, "three ferries");
  g.s.dice = [3, 4];
  own(g, 0, 11);
  eq(sRent(g.s, 11), 28, `workshop x4: ${sRent(g.s, 11)}`);
  own(g, 0, 32);
  eq(sRent(g.s, 11), 70, `workshop x10: ${sRent(g.s, 11)}`);
  // a ferry mortgaged still counts towards the number owned; rent is paid in a real landing
  g = newS(2, dice(2, 3));
  own(g, 0, 5, 14);
  at(g, 1, 0);
  g.s.turn = 1;
  apply(g, 1, '{"type":"roll"}'); // 5 -> ferry
  ok(g.s.cash[1] === 1450 && g.s.cash[0] === 1550, `ferry rent paid: ${g.s.cash}`);
});

test("TestSanthaiDebtAndBankruptcy", () => {
  // toll with too little cash: raise it by mortgaging
  let g = newS(2, dice(1, 3));
  g.s.turn = 1;
  own(g, 1, 1, 2);
  setCash(g, 1, 100);
  apply(g, 1, '{"type":"roll"}'); // 4 = Harbour Toll 150
  ok(g.s.phase === "debt" && g.s.debt!.amount === 150, `phase ${g.s.phase}`);
  reject(g, 1, '{"type":"endTurn"}', ErrIllegal);
  reject(g, 1, '{"type":"build","square":1}', ErrIllegal);
  reject(g, 1, '{"type":"redeem","square":1}', ErrIllegal);
  apply(g, 1, '{"type":"mortgage","square":1}');
  eq(g.s.phase, "debt", "still short");
  apply(g, 1, '{"type":"mortgage","square":2}');
  ok(g.s.phase === "act" && g.s.cash[1] === 9, `paid: phase ${g.s.phase} cash ${g.s.cash}`);
  sCheck(g);
  // buildings must be sold before mortgaging, and selling can clear the debt
  g = newS(2, dice(1, 3));
  g.s.turn = 1;
  own(g, 1, 1, 2);
  g.s.build[1] = 3;
  g.s.build[2] = 3;
  setCash(g, 1, 0);
  apply(g, 1, '{"type":"roll"}');
  reject(g, 1, '{"type":"mortgage","square":1}', ErrIllegal);
  while (g.s.phase === "debt") {
    apply(g, 1, '{"type":"sellBuilding","square":1}');
    if (g.s.phase === "debt") apply(g, 1, '{"type":"sellBuilding","square":2}');
  }
  sCheck(g);
  // bankruptcy to a creditor: lots and cash move over, play continues
  g = newS(3, dice(2, 4));
  g.s.turn = 1;
  own(g, 0, 6);
  own(g, 1, 1);
  g.s.build[6] = 0;
  g.s.cash[0]! += 0;
  setCash(g, 1, 1);
  g.s.round = 3;
  apply(g, 1, '{"type":"roll"}'); // lands on 6, owned by 0, rent 5, cash 1
  ok(g.s.phase === "debt" && g.s.debt!.creditor === 0, "rent debt");
  let c0 = g.s.cash[0]!;
  apply(g, 1, '{"type":"mortgage","square":1}'); // +27 -> 28 >= 5: paid
  ok(g.s.phase === "act" && g.s.cash[0] === c0 + 5, `paid rent: ${g.s.cash[0]}`);
  g = newS(3, dice(2, 4));
  g.s.turn = 1;
  own(g, 0, 6);
  own(g, 1, 1);
  g.s.mort[1] = true;
  setCash(g, 1, 1);
  apply(g, 1, '{"type":"roll"}');
  eq(g.s.phase, "debt", "debt expected");
  reject(g, 1, '{"type":"mortgage","square":1}', ErrIllegal);
  c0 = g.s.cash[0]!;
  const ev = apply(g, 1, '{"type":"bankrupt"}');
  ok(hasEvent(ev, "bankrupt") && g.s.out[1] && g.s.owner[1] === 0 && g.s.mort[1] && g.s.cash[0] === c0 + 1 && g.s.cash[1] === 0,
    `bankruptcy transfer: owner ${g.s.owner[1]} cash ${g.s.cash}`);
  ok(g.result() === null && g.s.turn === 2 && g.s.phase === "roll", `play continues with seat 2: turn ${g.s.turn}`);
  sCheck(g);
  // bankruptcy to the bank frees the lots; with one seat left the game ends
  g = newS(2, dice(1, 3));
  own(g, 0, 1, 2);
  g.s.build[1] = 2;
  setCash(g, 0, 10);
  apply(g, 0, '{"type":"roll"}'); // toll 150, can raise 2*25 + 2*... via sale then mortgages
  while (g.s.phase === "debt") {
    ok(g.legal(0).length !== 0, "no legal action in debt");
    const a = g.auto(0);
    apply(g, 0, a!);
  }
  sCheck(g);
});

test("TestSanthaiBankruptToBank", () => {
  const g = newS(2, dice(1, 3));
  own(g, 0, 1);
  g.s.mort[1] = true;
  setCash(g, 0, 10);
  apply(g, 0, '{"type":"roll"}');
  apply(g, 0, '{"type":"bankrupt"}');
  const r = g.result();
  ok(r !== null && r.winner === 1 && JSON.stringify(r.ranks) === "[1,0]" && g.s.owner[1] === -1 && !g.s.mort[1],
    `result ${JSON.stringify(r)} owner ${g.s.owner[1]}`);
  eq(g.s.bank + g.s.cash[0]! + g.s.cash[1]!, 3000, "coins conserved");
});

test("TestSanthaiNews", () => {
  const land = (id: number, setup?: (g: SGame) => void): SGame => {
    const g = newS(2, dice(1, 2));
    topCard(g, id);
    if (setup) setup(g);
    const ev = apply(g, 0, '{"type":"roll"}'); // 0 -> 3 (News)
    sCheck(g);
    ok(hasEvent(ev, "news"), "no news event");
    return g;
  };
  let g = land(0);
  ok(g.s.cash[0] === 1620 && g.s.phase === "act", "collect");
  g = land(1);
  eq(g.s.cash[0], 1420, "pay");
  g = land(2); // advance to Threshold from 3: wraps -> +200
  ok(g.s.pos[0] === 0 && g.s.cash[0] === 1700, `harbour-run: pos ${g.s.pos[0]} cash ${g.s.cash[0]}`);
  g = land(3);
  ok(g.s.pos[0] === 5 && g.s.phase === "buy", "nearest ferry");
  g = land(4, (g) => {
    own(g, 0, 1, 2);
    g.s.build[1] = 2;
    g.s.build[2] = 5;
  });
  eq(g.s.cash[0], 1500 - 195, `per building: ${g.s.cash[0]}`);
  g = land(6);
  ok(g.s.pos[0] === 0 && g.s.cash[0] === 1500, "back 3 does not pay the start bonus");
  g = land(7);
  ok(g.s.passes[0]!.length === 1 && !containsInt(g.s.newsDisc, 7) && !containsInt(g.s.deck, 7), "hold pass kept");
  g = land(8);
  ok(g.s.held[0] && g.s.pos[0] === 9 && g.s.phase === "act", "go to customs");
  g = land(11);
  ok(g.s.pos[0] === 24 && g.s.cash[0] === 1500 && g.s.phase === "buy", "advance without wrapping");
  g = land(15);
  ok(g.s.pos[0] === 11 && g.s.phase === "buy", "nearest workshop");
  // drawing from an empty deck reshuffles the used cards
  g = newS(2, dice(1, 2));
  g.s.newsDisc = [...g.s.newsDisc, ...g.s.deck];
  g.s.deck = [];
  apply(g, 0, '{"type":"roll"}');
  ok(g.s.deck.length === 15 && g.s.newsDisc.length === 1, `reshuffle: deck ${g.s.deck.length} disc ${g.s.newsDisc.length}`);
  sCheck(g);
});

test("TestSanthaiTrade", () => {
  const setup = (): SGame => {
    const g = newS(3, null);
    own(g, 0, 1);
    own(g, 1, 2, 6);
    g.s.phase = "act";
    return g;
  };
  let g = setup();
  reject(g, 0, '{"type":"offer","to":0,"giveSquares":[1]}', ErrIllegal);
  reject(g, 0, '{"type":"offer","to":7,"giveSquares":[1]}', ErrIllegal);
  reject(g, 0, '{"type":"offer","to":1}', ErrIllegal);
  reject(g, 0, '{"type":"offer","to":1,"giveSquares":[2]}', ErrIllegal);
  reject(g, 0, '{"type":"offer","to":1,"giveSquares":[1,1]}', ErrIllegal);
  reject(g, 0, '{"type":"offer","to":1,"giveCoins":9999}', ErrIllegal);
  reject(g, 0, '{"type":"offer","to":1,"giveCoins":-5,"wantCoins":5}', ErrIllegal);
  reject(g, 0, '{"type":"offer","to":1,"wantSquares":[1]}', ErrIllegal);
  reject(g, 0, '{"type":"offer","to":1}', ErrIllegal);
  reject(g, 0, '{"type":"offer","to":1,"giveCoins":0}', ErrIllegal);
  reject(g, 1, '{"type":"offer","to":0,"giveCoins":5}', ErrNotYourTurn);
  g.s.build[2] = 1; // buildings in the group block a transfer
  reject(g, 0, '{"type":"offer","to":1,"giveSquares":[1],"wantSquares":[2]}', ErrIllegal);
  g.s.build[2] = 0;
  apply(g, 0, '{"type":"offer","to":1,"giveSquares":[1],"giveCoins":100,"wantSquares":[2]}');
  ok(g.s.phase === "trade" && g.turn() === 1, "target must answer");
  reject(g, 0, '{"type":"endTurn"}', ErrNotYourTurn);
  reject(g, 2, '{"type":"accept"}', ErrNotYourTurn);
  reject(g, 1, '{"type":"withdraw"}', ErrIllegal);
  reject(g, 1, '{"type":"endTurn"}', ErrIllegal);
  ok(viewMap(g, 0)["legal"].length === 1 && viewMap(g, 1)["legal"].length === 2 && viewMap(g, 2)["legal"].length === 0, "legal lists in trade");
  apply(g, 1, '{"type":"accept"}');
  ok(g.s.owner[1] === 1 && g.s.owner[2] === 0 && g.s.cash[0] === 1400 && g.s.cash[1] === 1600 && g.s.phase === "act" && g.s.offer === null,
    `trade result owners ${g.s.owner[1]} ${g.s.owner[2]} cash ${g.s.cash}`);
  sCheck(g);
  g = setup();
  apply(g, 0, '{"type":"offer","to":1,"giveCoins":10}');
  apply(g, 0, '{"type":"withdraw"}');
  ok(g.s.phase === "act" && g.turn() === 0, "withdraw");
  apply(g, 0, '{"type":"offer","to":1,"giveCoins":10}');
  apply(g, 1, '{"type":"reject"}');
  ok(g.s.phase === "act" && g.s.owner[1] === 0, "reject");
  // the target leaving cancels the offer; the proposer leaving too
  apply(g, 0, '{"type":"offer","to":1,"giveCoins":10}');
  g.forfeit(1);
  ok(g.s.phase === "act" && g.s.offer === null && g.turn() === 0, "target forfeits");
  g = setup();
  apply(g, 0, '{"type":"offer","to":1,"giveCoins":10}');
  g.forfeit(0);
  ok(g.s.offer === null && g.s.turn !== 0 && g.s.phase === "roll", "proposer forfeits");
  sCheck(g);
  // auto answers offers addressed to it
  g = setup();
  apply(g, 0, '{"type":"offer","to":1,"giveCoins":500}');
  eq(g.auto(1), '{"type":"accept"}', `free money is accepted: ${g.auto(1)}`);
  g = setup();
  apply(g, 0, '{"type":"offer","to":1,"giveCoins":10,"wantSquares":[6]}');
  eq(g.auto(1), '{"type":"reject"}', "a lowball is rejected");
  eq(g.auto(0), null, "proposer has nothing to do");
});

test("TestSanthaiRoundsAndEnd", () => {
  let g = newS(2, null);
  g.s.turn = 1;
  g.s.phase = "act";
  apply(g, 1, '{"type":"endTurn"}');
  ok(g.s.round === 2 && g.s.turn === 0, "round counter");
  g = newS(3, null);
  g.s.round = sMaxRounds;
  g.s.turn = 2;
  g.s.phase = "act";
  setCash(g, 0, 1000);
  own(g, 1, 35);
  setCash(g, 1, 1500);
  setCash(g, 2, 1200);
  const ev = apply(g, 2, '{"type":"endTurn"}');
  const r = g.result();
  ok(r !== null && hasEvent(ev, "gameOver") && r.winner === 1 && JSON.stringify(r.ranks) === "[1,2,0]" && r.scores![1] === 1900,
    `round limit: ${JSON.stringify(r)}`);
  ok(g.turn() === -1 && g.s.phase === "over", "over");
  sCheck(g);
  reject(g, 0, '{"type":"roll"}', ErrOver);
  for (let s = -1; s < 3; s++) {
    eq(viewMap(g, s)["legal"].length, 0, "no legal actions after the end");
  }
});

test("TestSanthaiIllegal", () => {
  const g = newS(3, dice(2, 4));
  for (const a of ['{"type":"buy"}', '{"type":"decline"}', '{"type":"endTurn"}', '{"type":"bid","amount":10}', '{"type":"pass"}',
    '{"type":"accept"}', '{"type":"reject"}', '{"type":"bankrupt"}', '{"type":"redeem","square":1}', '{"type":"payHold"}', '{"type":"useHoldPass"}']) {
    reject(g, 0, a, ErrIllegal);
  }
  reject(g, 1, '{"type":"roll"}', ErrNotYourTurn);
  reject(g, 3, '{"type":"roll"}', ErrIllegal);
  reject(g, -1, '{"type":"roll"}', ErrIllegal);
  reject(g, 0, '{"type":"teleport"}', ErrBadAction);
  apply(g, 0, '{"type":"roll"}');
  reject(g, 0, '{"type":"roll"}', ErrIllegal);
  reject(g, 0, '{"type":"buy","amount":"x"}', ErrBadAction);
  // not enough cash to buy
  setCash(g, 0, 50);
  reject(g, 0, '{"type":"buy"}', ErrIllegal);
  apply(g, 0, '{"type":"decline"}');
});

// Upcoming News cards never appear in any view or event; neither does a card order.
function santhaiSecrecy(g: SGame, ev: GameEvent[]): void {
  const evj = JSON.stringify(ev);
  for (const id of g.s.deck) {
    ok(!evj.includes(`"${sNews[id]!.key}"`), `event reveals upcoming card ${sNews[id]!.key}`);
  }
  for (const seat of [-1, g.s.turn, (g.s.turn + 1) % g.s.seats]) {
    const v = viewJSON(g, seat);
    for (const c of sNews) {
      ok(!v.includes(c.key), `seat ${seat} view contains news key ${c.key}`);
    }
    ok(!v.includes('"deck"'), "deck in view");
  }
}

test("TestSanthaiViewShape", () => {
  const g = midGame(4, 60, 11);
  for (let seat = -1; seat < 4; seat++) {
    const m = viewMap(g, seat);
    ok(m["lots"].length === 27 && m["players"].length === 4 && m["boardVersion"] === 1, "view shape");
    for (const k of ["auction", "offer", "debt", "result"]) ok(k in m, `view lacks ${k}`);
  }
});

test("TestSanthaiSimulation", () => {
  let n = 0;
  const check: Checker = (g) => {
    n++;
    if (n % 5 === 0 || g.s.over) sCheck(g);
    ok(!(g.s.over && g.s.round > sMaxRounds + 1), "round");
  };
  for (let seats = 2; seats <= 6; seats++) {
    simulate(seats, 300, 30000, check, santhaiSecrecy);
  }
});

// ---------- extra checks for the port ----------

test("snapshot round trip and view equality", () => {
  for (const seats of [2, 6]) {
    for (const n of [0, 1, 37, 150]) {
      const g = midGame(seats, n, n + seats);
      const b = g.snapshot();
      const r = restoreSanthai(b, new Splitmix(5)) as SGame;
      eq(r.snapshot(), b);
      for (let s = -1; s < seats; s++) eq(viewJSON(g, s), viewJSON(r, s));
      g.rng = new Splitmix(777);
      r.rng = new Splitmix(777);
      for (let i = 0; i < 60 && g.result() === null; i++) {
        const seat = g.turn();
        const a = g.auto(seat);
        eq(a, r.auto(seat));
        const e1 = g.apply(seat, a);
        const e2 = r.apply(seat, a);
        eq(JSON.stringify(e1), JSON.stringify(e2));
        eq(g.snapshot(), r.snapshot());
      }
    }
  }
});

test("hostile snapshots are rejected or harmless", () => {
  const g = midGame(6, 80, 3);
  const b = g.snapshot();
  const r = new Splitmix(42);
  let accepted = 0;
  let rejected = 0;
  for (let i = 0; i < 1500; i++) {
    let c = b;
    for (let j = r.intn(3) + 1; j > 0; j--) {
      const p = r.intn(c.length);
      switch (r.intn(3)) {
        case 0:
          c = c.slice(0, p) + String(r.intn(10)) + c.slice(p + 1);
          break;
        case 1:
          c = c.slice(0, p) + "-" + c.slice(p + 1);
          break;
        default:
          c = c.slice(0, p) + c.slice(Math.min(c.length, p + 1 + r.intn(4)));
      }
    }
    let x: Game;
    try {
      x = restoreSanthai(c, new Splitmix(1));
    } catch (e) {
      ok(e instanceof Error && !(e instanceof TypeError), String(e));
      rejected++;
      continue;
    }
    accepted++;
    // an accepted state must not crash any entry point
    for (let seat = -1; seat < 6; seat++) {
      x.view(seat);
      x.auto(seat);
    }
    for (let k = 0; k < 20 && x.result() === null; k++) {
      const seat = x.turn();
      const a = x.auto(seat);
      if (a === null) break;
      const { err } = tryApply(x, seat, a);
      if (err !== null) break;
    }
    x.snapshot();
  }
  ok(rejected > 0, "no corrupted snapshot was rejected");
  ok(accepted + rejected === 1500);
});

test("malformed snapshots throw plain errors", () => {
  const good = JSON.parse(newSanthai(3, new Splitmix(1)).snapshot());
  const cases: unknown[] = [
    "not json", "null", "[]", "{}", "7", '"x"',
    { ...good, cash: "x" }, { ...good, cash: [1500, 1500, "a"] }, { ...good, passes: [1, 2, 3] },
    { ...good, passes: [[], [], [0.5]] }, { ...good, auction: 5 }, { ...good, offer: [] }, { ...good, debt: { amount: "a" } },
    { ...good, result: 3 }, { ...good, phase: 7 }, { ...good, over: "no" }, { ...good, seats: "3" }, { ...good, dice: [1, null] },
  ];
  for (const c of cases) {
    const text = typeof c === "string" ? c : JSON.stringify(c);
    assert.throws(() => restoreSanthai(text, null), (e: unknown) => e instanceof Error && !(e instanceof TypeError));
  }
});
