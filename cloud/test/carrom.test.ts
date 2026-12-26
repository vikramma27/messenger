import { describe, it, test } from "node:test";
import assert from "node:assert/strict";
import { BASE, CarromGame, QUEEN, QUIET, REACH, WIDEST, fromSide, newCarrom, onBoard, restoreCarrom, sideOf, type CarromState } from "../src/games/carrom.ts";
import { COIN, COINS, DISC, HALF, HOLE, IN_COIN, IN_DISC, POCKET, STRIKER, simulate } from "../src/games/carromsim.ts";
import { ErrBadAction, ErrIllegal, ErrNotYourTurn, ErrOver } from "../src/games/types.ts";
import type { GameEvent } from "../src/games/types.ts";
import { kept, shots, written } from "./carromshots.ts";
import { keptTables, seedsOf, tables, writtenTables } from "./carromtables.ts";
import { Phone, Server, joined } from "./harness.ts";
import { Splitmix, apply, evTypes, hasEvent, legalAccepted, reject, simulate as simulateGames, snap } from "./gamehelp.ts";

/** A board as it is needed: only the coins named lie on it, the others hang in the net of whoever owns them (3 and 4 people: seat 3 or the last). */
function board(coins: Record<number, readonly [number, number]>, more: Partial<CarromState> = {}, seats = 2): CarromGame {
  const xy = new Array<number>(2 * COINS).fill(0);
  const at = Array.from({ length: COINS }, (_, i) => (seats === 2 ? (i === 0 ? 0 : i < 10 ? 0 : 1) : seats - 1));
  for (const [i, [x, y]] of Object.entries(coins)) {
    at[+i] = -1;
    xy[2 * +i] = x;
    xy[2 * +i + 1] = y;
  }
  const no = () => new Array<boolean>(seats).fill(false);
  const s: CarromState = {
    twist: true, xy, at, covered: !(QUEEN in coins), turn: 0, used: no(), out: no(), owed: new Array<number>(seats).fill(0),
    low: Object.keys(coins).length, quiet: 0, shown: 0, over: false, ...more,
  };
  return restoreCarrom(JSON.stringify(s), new Splitmix(9)) as CarromGame;
}

/** Looks for a shot of the seat on turn after which exactly these discs have fallen, and plays it. The board decides what is possible, not the test. */
function pocket(g: CarromGame, want: readonly number[], powder = false): GameEvent[] {
  const seat = g.turn();
  const side = sideOf(seat, g.s.out.length);
  const on = g.s.at.map((a) => a === -1);
  const goal = [...want].sort((a, b) => a - b).join();
  const free = g.free(seat);
  const stands = (p: number) => free.some((a, i) => i % 2 === 0 && p >= a && p <= free[i + 1]!);
  for (let n = 0; n < 30_000; n++) {
    const place = ((n * 7919) % (2 * REACH + 1)) - REACH;
    if (!stands(place)) continue;
    const aims = want.length > 0 && !(want.length === 1 && want[0] === STRIKER) ? want.filter((i) => i !== STRIKER) : [];
    let [tx, ty] = [HOLE * (n % 2 === 0 ? 1 : -1), HOLE];
    if (aims.length > 0) {
      const i = aims[n % aims.length]!;
      [tx, ty] = fromSide(side, g.s.xy[2 * i]!, g.s.xy[2 * i + 1]!);
      tx += ((n * 31) % 5001) - 2500;
    }
    const dy = ty + BASE;
    const dx = tx - place;
    if (dy < 1 || Math.abs(dx) > WIDEST * dy) continue;
    const k = Math.max(1, dy / 9000);
    const f = { place, dx: Math.round(dx / k), dy: Math.round(dy / k), power: 5 + ((n * 13) % 96) };
    if (f.dy < 1 || Math.abs(f.dx) > WIDEST * f.dy) continue;
    const [x, y] = onBoard(side, f.place, -BASE);
    const [ax, ay] = onBoard(side, f.dx, f.dy);
    const r = simulate({ xy: g.s.xy, on, x, y, dx: ax, dy: ay, power: f.power, powder });
    if ([...r.fell].sort((a, b) => a - b).join() === goal) return apply(g, seat, JSON.stringify({ type: "shoot", ...f, ...(powder ? { powder } : {}) }));
  }
  assert.fail(`no shot pockets ${goal}`);
}
/** Straight ahead along the cushion with next to no strength: nothing is touched. */
const idle = (g: CarromGame): GameEvent[] => apply(g, g.turn(), `{"type":"shoot","place":${REACH},"dx":0,"dy":1,"power":1}`);
const data = (ev: GameEvent[], type: string) => ev.filter((e) => e.type === type).map((e) => e.data as Record<string, any>);

// Near a corner each, so that they are easy to pocket for a seat across from them.
const NE = [31000, -31000] as const;
const NW = [-31000, -31000] as const;
const BY = [27500, -31000] as const; // beside the one in the corner
const MID = [0, -8000] as const;
const FAR = [9000, 0] as const;

describe("the board", () => {
  test("the rose: nineteen coins, the queen in the middle, none in another, turned differently from game to game", () => {
    const seen = new Set<string>();
    for (let seed = 0; seed < 40; seed++) {
      const g = newCarrom(2, new Splitmix(seed)) as CarromGame;
      seen.add(g.s.xy.join());
      assert.deepEqual(g.s.xy.slice(0, 2), [0, 0]);
      for (let i = 0; i < COINS; i++) for (let j = 0; j < i; j++) {
        const d = Math.hypot(g.s.xy[2 * i]! - g.s.xy[2 * j]!, g.s.xy[2 * i + 1]! - g.s.xy[2 * j + 1]!);
        assert.ok(d >= 2 * COIN && Math.hypot(g.s.xy[2 * i]!, g.s.xy[2 * i + 1]!) < 6500, `${i} ${j} ${d}`);
      }
    }
    assert.ok(seen.size > 20);
    const v = newCarrom(4, new Splitmix(1)).view(2) as any;
    assert.deepEqual([v.kind, v.turn, v.phase, v.seat, v.twist, v.cover, v.left, v.lying.length], ["carrom", 0, "play", 2, true, -1, 80, 57]);
    assert.deepEqual(v.players.map((p: any) => [p.side, p.points, p.coins.length, p.powder]), [[0, 0, 0, true], [1, 0, 0, true], [2, 0, 0, true], [3, 0, 0, true]]);
    assert.deepEqual((newCarrom(2, new Splitmix(1)).view(1) as any).players.map((p: any) => p.side), [0, 2], "two people sit across");
  });

  test("a disc is in when 60 of 100 parts of its area lie over the pocket", () => {
    const over = (d: number, r: number): number => { // the area that two circles share, as a part of the smaller
      const [a, b] = [r * r * Math.acos((d * d + r * r - POCKET * POCKET) / (2 * d * r)), POCKET * POCKET * Math.acos((d * d + POCKET * POCKET - r * r) / (2 * d * POCKET))];
      return (a + b - 0.5 * Math.sqrt((POCKET + r - d) * (d + r - POCKET) * (d - r + POCKET) * (d + r + POCKET))) / (Math.PI * r * r);
    };
    assert.ok(Math.abs(over(IN_COIN, COIN) - 0.6) < 0.0005 && Math.abs(over(IN_DISC, DISC) - 0.6) < 0.0005, `${over(IN_COIN, COIN)} ${over(IN_DISC, DISC)}`);
  });

  test("the same shot from every side does the same", () => {
    const r = new Splitmix(4);
    for (let n = 0; n < 60; n++) {
      const g = newCarrom(4, new Splitmix(n)) as CarromGame;
      const [place, dy, power] = [r.intn(2 * REACH + 1) - REACH, 1 + r.intn(9000), 1 + r.intn(100)];
      const dx = r.intn(2 * WIDEST * dy + 1) - WIDEST * dy;
      const ends = [0, 1, 2, 3].map((side) => {
        const xy = Array.from({ length: COINS }, (_, i) => onBoard(side, g.s.xy[2 * i]!, g.s.xy[2 * i + 1]!)).flat();
        const [x, y] = onBoard(side, place, -BASE);
        const [ax, ay] = onBoard(side, dx, dy);
        const e = simulate({ xy, on: new Array<boolean>(COINS).fill(true), x, y, dx: ax, dy: ay, power, powder: n % 5 === 0 });
        return { fell: e.fell, steps: e.steps, first: e.first, back: Array.from({ length: COINS }, (_, i) => (e.on[i] ? fromSide(side, e.xy[2 * i]!, e.xy[2 * i + 1]!) : [0, 0])) };
      });
      for (const e of ends) {
        assert.deepEqual([e.fell, e.steps, e.first], [ends[0]!.fell, ends[0]!.steps, ends[0]!.first]);
        e.back.forEach((p, i) => assert.ok(Math.abs(p[0]! - ends[0]!.back[i]![0]!) <= 1 && Math.abs(p[1]! - ends[0]!.back[i]![1]!) <= 1));
      }
    }
  });

  test("whatever is played, nothing leaves the board, nothing lies in another, and it comes to rest", () => {
    const r = new Splitmix(8);
    let longest = 0;
    for (let n = 0; n < 1500; n++) {
      const g = newCarrom(4, new Splitmix(n)) as CarromGame;
      const dy = 1 + r.intn(10000);
      const [x, y] = onBoard(n % 4, r.intn(2 * REACH + 1) - REACH, -BASE);
      const [dx, dv] = onBoard(n % 4, r.intn(2 * WIDEST * dy + 1) - WIDEST * dy, dy);
      const e = simulate({ xy: g.s.xy, on: new Array<boolean>(COINS).fill(true), x, y, dx, dy: dv, power: 1 + r.intn(100), powder: n % 3 === 0 });
      longest = Math.max(longest, e.steps);
      for (let i = 0; i < COINS; i++) {
        assert.equal(e.on[i], !e.fell.includes(i));
        if (!e.on[i]) continue;
        assert.ok(Math.max(Math.abs(e.xy[2 * i]!), Math.abs(e.xy[2 * i + 1]!)) <= HALF - COIN, `shot ${n}: coin ${i} over the edge`);
        for (let j = 0; j < i; j++) if (e.on[j]) assert.ok(Math.hypot(e.xy[2 * i]! - e.xy[2 * j]!, e.xy[2 * i + 1]! - e.xy[2 * j + 1]!) > 2 * COIN - 20, `shot ${n}: ${i} in ${j}`);
      }
    }
    assert.ok(longest < 512 * 7, `the longest took ${longest / 512} s`);
  });

  test("the phone's simulation is measured by a file of shots made by this very code", () => {
    const now = shots();
    assert.ok(now.length >= 60 && now.some((x) => x.fell.length > 1) && now.some((x) => x.fell.includes(STRIKER)) && now.some((x) => x.shot[5] === 1));
    assert.equal(kept(), written(now), "after a change of the simulation: node cloud/test/carromshots.ts, and the same change in RosewoodSim.kt");
  });

  test("the tables the phone's tests draw are the service's own", () => {
    const now = keptTables();
    assert.equal(now, writtenTables(tables(seedsOf(now))), "after a change of the rules: node cloud/test/carromtables.ts");
  });
});

describe("a shot", () => {
  test("only what a hand could do: on the line, forwards, not in a coin, not stronger than 100", () => {
    const g = newCarrom(2, new Splitmix(1)) as CarromGame;
    const act = (o: object) => JSON.stringify({ type: "shoot", place: 0, dx: 0, dy: 100, power: 50, ...o });
    for (const o of [{ place: REACH + 1 }, { place: -REACH - 1 }, { dy: 0 }, { dy: -5 }, { dx: 301 }, { dx: -301 }, { dy: 10001 }, { dx: 1e30, dy: 1e30 }, { power: 0 }, { power: 101 }, { power: -1 }]) reject(g, 0, act(o), ErrIllegal);
    for (const o of [{ place: "0" }, { place: 1.5 }, { place: null }, { dx: [1] }, { dy: undefined }, { power: true }, { power: {} }, { powder: "yes" }, { powder: 1 }, { type: "roll" }, { type: 5 }, { type: undefined }]) reject(g, 0, act(o), ErrBadAction);
    for (const raw of ["", "[]", "null", "7", "{", '"shoot"']) reject(g, 0, raw, ErrBadAction);
    reject(g, 1, act({}), ErrNotYourTurn);
    reject(g, -1, act({}), ErrNotYourTurn);
    reject(g, 7, act({}), ErrNotYourTurn);
    legalAccepted(g, "carrom", 0);
    assert.deepEqual(g.legal(1), []);
    assert.deepEqual(g.legal(-1), []);
    apply(g, 0, act({ dx: 300 })); // just as wide as the arrows
  });

  test("the striker may not stand in a coin; between two coins it may, if there is room", () => {
    const g = board({ 1: [-5000, BASE], 2: [0, BASE + 3000], 11: [12000, BASE - 3655], 12: [15000, BASE - 3654] });
    const free = g.free(0);
    assert.deepEqual(free, [-REACH, -5000 - COIN - DISC, 2088, 14914, 15086, REACH], "the first two shut one stretch together, the third is only touched, the fourth shuts a gap of its own");
    const act = (place: number) => JSON.stringify({ type: "shoot", place, dx: 0, dy: 1, power: 5 });
    for (const [a, b] of [[free[1]! + 1, free[2]! - 1], [free[3]! + 1, free[4]! - 1]]) for (const p of [a!, b!]) reject(g, 0, act(p), ErrIllegal);
    assert.deepEqual((g.view(0).legal as any)[0].free, free);
    apply(g, 0, act(free[1]!));
  });

  test("a line that is full of coins does not end the game: then the striker may stand anywhere", () => {
    const row: Record<number, readonly [number, number]> = { 11: FAR };
    for (let i = 0; i < 9; i++) row[i + 1] = [-20800 + i * 5200, BASE];
    const g = board(row);
    assert.deepEqual(g.free(0), [-REACH, REACH]);
    apply(g, 0, g.auto(0)!);
  });

  test("nothing touched: the turn is over, nothing else", () => {
    const g = board({ 1: MID, 11: FAR });
    const ev = idle(g);
    assert.equal(evTypes(ev), "shot,miss");
    assert.deepEqual([g.turn(), g.points(0), g.s.owed], [1, 8 * 10 + 30, [0, 0]]);
    const [shot] = data(ev, "shot");
    assert.deepEqual([shot!.from, shot!.side, shot!.powder], [[1, 0, -8000, 11, 9000, 0], 0, false]);
    assert.ok(shot!.ms > 200 && shot!.ms < 1500 && g.shown() >= shot!.ms + 1000);
  });

  test("a coin of one's own: ten points and another turn; one of the other's counts for them and the turn is over", () => {
    let g = board({ 1: NE, 2: MID, 11: FAR });
    let ev = pocket(g, [1]);
    assert.equal(evTypes(ev), "shot,pocket");
    assert.deepEqual([data(ev, "pocket")[0], g.turn(), g.points(0)], [{ coin: 1, to: 0 }, 0, 8 * 10 + 30]);
    g = board({ 1: MID, 11: NE, 12: FAR });
    ev = pocket(g, [11]);
    assert.deepEqual([data(ev, "pocket")[0], g.turn(), g.points(1)], [{ coin: 11, to: 1 }, 1, 8 * 10]);
    g = board({ 1: NE, 2: MID, 11: BY, 12: FAR });
    ev = pocket(g, [1, 11]);
    assert.deepEqual([g.turn(), g.points(0), g.points(1)], [0, 110, 80], "one of each: both count, and the shooter goes on");
  });

  test("powder: once a game, for one's own shot, and the board is three times as smooth", () => {
    const far = (powder: boolean) => {
      const g = board({ 1: [0, -2000], 11: FAR });
      apply(g, 0, JSON.stringify({ type: "shoot", place: 0, dx: 0, dy: 1, power: 8, powder }));
      return g;
    };
    const [plain, smooth] = [far(false), far(true)];
    assert.ok(smooth.s.xy[3]! < plain.s.xy[3]! - 2000, `${plain.s.xy[3]} ${smooth.s.xy[3]}`);
    assert.deepEqual([plain.s.used, smooth.s.used], [[false, false], [true, false]]);
    assert.deepEqual((smooth.view(0) as any).players.map((p: any) => p.powder), [false, true]);
    idle(smooth);
    assert.equal(smooth.turn(), 0);
    assert.equal((smooth.legal(0)[0] as any).powder, false);
    reject(smooth, 0, `{"type":"shoot","place":${REACH},"dx":0,"dy":1,"power":1,"powder":true}`, ErrIllegal);
    const classic = newCarrom(2, new Splitmix(1), false) as CarromGame;
    assert.equal((classic.legal(0)[0] as any).powder, false);
    reject(classic, 0, '{"type":"shoot","place":0,"dx":0,"dy":1,"power":50,"powder":true}', ErrIllegal);
    apply(classic, 0, '{"type":"shoot","place":0,"dx":0,"dy":1,"power":50,"powder":false}');
  });
});

describe("the striker in a pocket", () => {
  test("costs ten points: a coin goes back to the middle, and the turn is over", () => {
    const g = board({ 1: MID, 11: FAR });
    const ev = pocket(g, [STRIKER]);
    assert.equal(evTypes(ev), "shot,foul,back");
    assert.deepEqual(data(ev, "back")[0], { coin: 9, x: 0, y: 0, why: "fine" });
    assert.deepEqual([g.turn(), g.points(0), g.s.at[9], g.s.xy.slice(18, 20)], [1, 7 * 10 + 30, -1, [0, 0]]);
  });

  test("what fell with it comes back too, and lies beside what is there already", () => {
    const g = board({ 1: NE, 2: MID, 11: [0, 0] });
    const ev = pocket(g, [1, STRIKER]);
    assert.deepEqual(data(ev, "back").map((x) => [x.coin, x.why]), [[1, "foul"], [9, "fine"]]);
    for (const a of [1, 9, 11, 2]) for (const b of [1, 9, 11, 2]) if (a < b) assert.ok(Math.hypot(g.s.xy[2 * a]! - g.s.xy[2 * b]!, g.s.xy[2 * a + 1]! - g.s.xy[2 * b + 1]!) >= 2 * COIN);
    assert.deepEqual([g.turn(), g.points(0)], [1, 6 * 10 + 30]);
  });

  test("a coin of the other's that fell with it stays theirs", () => {
    const g = board({ 1: MID, 11: NE, 12: FAR });
    pocket(g, [11, STRIKER]);
    assert.deepEqual([g.s.at[11], g.points(0), g.points(1)], [1, 7 * 10 + 30, 8 * 10]);
  });

  test("who has none owes it: the next one that falls goes back, and still gives another turn", () => {
    const coins: Record<number, readonly [number, number]> = { 0: [0, 0], 1: NE, 2: NW, 11: FAR };
    for (let i = 3; i < 10; i++) coins[i] = [-24000 + i * 3400, -12000];
    const g = board(coins);
    const ev = pocket(g, [STRIKER]);
    assert.equal(evTypes(ev), "shot,foul,owes");
    assert.deepEqual([g.points(0), (g.view(1) as any).players[0].owes, g.turn()], [-10, 1, 1]);
    idle(g);
    const next = pocket(g, [1]);
    assert.equal(evTypes(next), "shot,pocket,back");
    assert.deepEqual([data(next, "back")[0]!.why, g.s.owed[0], g.points(0), g.turn(), g.s.at[1]], ["debt", 0, 0, 0, -1]);
  });
});

describe("the queen", () => {
  test("in and covered by the same shot: thirty points at once", () => {
    const g = board({ 0: NE, 1: BY, 2: MID, 11: FAR });
    const ev = pocket(g, [0, 1]);
    assert.ok(hasEvent(ev, "covered"));
    assert.deepEqual([g.s.covered, g.points(0), g.turn(), (g.view(1) as any).players[0].queen], [true, 8 * 10 + 30, 0, true]);
  });

  test("covered by the next shot; until then she is nobody's", () => {
    const g = board({ 0: NE, 1: NW, 2: MID, 11: FAR });
    const ev = pocket(g, [0]);
    assert.equal(evTypes(ev), "shot,pocket");
    assert.deepEqual([g.turn(), (g.view(1) as any).cover, g.points(0), g.s.covered], [0, 0, 7 * 10, false]);
    assert.equal(evTypes(pocket(g, [1])), "shot,pocket,covered,run");
    assert.deepEqual([g.turn(), (g.view(1) as any).cover, g.points(0)], [0, -1, 8 * 10 + 30]);
  });

  test("not covered: back to the middle, for a miss, for a coin of the other's only, and for a foul", () => {
    for (const [want, points] of [[[], 70], [[11], 70], [[STRIKER], 60]] as const) {
      const g = board({ 0: NE, 1: MID, 2: FAR, 11: NW, 12: [0, 6000] });
      pocket(g, [0]);
      const ev = want.length > 0 ? pocket(g, want) : idle(g);
      assert.deepEqual([data(ev, "back")[0]!.coin, data(ev, "back")[0]!.why, g.s.at[QUEEN], g.turn(), g.points(0)], [QUEEN, "queen", -1, 1, points], want.join());
    }
  });

  test("queen and striker together: she comes back at once", () => {
    const g = board({ 0: NE, 1: MID, 11: FAR });
    const ev = pocket(g, [0, STRIKER]);
    assert.deepEqual(data(ev, "back").map((x) => x.why), ["queen", "fine"]);
    assert.deepEqual([g.s.at[QUEEN], g.turn()], [-1, 1]);
  });

  test("the last coin does not count before she is in and covered: it comes back, and the turn is over", () => {
    const g = board({ 0: FAR, 1: NE, 11: MID, 12: [0, 6000] });
    const ev = pocket(g, [1]);
    assert.deepEqual([data(ev, "back")[0]!.why, g.s.at[1], g.turn(), g.result()], ["last", -1, 1, null]);
    const h = board({ 0: FAR, 1: MID, 11: NE });
    const evh = pocket(h, [11]);
    assert.deepEqual([data(evh, "back")[0], h.s.at[11], h.turn(), h.result()], [{ coin: 11, x: 0, y: 0, why: "last" }, -1, 1, null], "nor the other's last one");
  });

  test("the last coin covers her: won", () => {
    const g = board({ 0: NE, 1: NW, 11: FAR, 12: MID });
    pocket(g, [0]);
    const ev = pocket(g, [1]);
    assert.equal(evTypes(ev), "shot,pocket,covered,run,gameOver");
    assert.deepEqual(g.result(), { winner: 0, ranks: [0, 1], scores: [120, 70], places: [1, 2], winners: [0] });
  });
});

describe("the end", () => {
  test("two people: all nine in wins, however many points the other has; also by the other's hand", () => {
    const g = board({ 1: NE, 11: MID });
    pocket(g, [1]);
    assert.deepEqual([g.result()!.winner, g.turn(), g.view(1).phase, (g.view(1) as any).legal, (g.view(1) as any).left], [0, -1, "over", [], 0]);
    reject(g, 0, g.snapshot(), ErrOver);
    reject(g, 1, '{"type":"shoot","place":0,"dx":0,"dy":1,"power":50}', ErrOver);
    assert.equal(g.auto(0), null);
    const h = board({ 1: MID, 11: NE });
    pocket(h, [11]);
    assert.deepEqual([h.result()!.winner, h.result()!.ranks, h.result()!.scores], [1, [1, 0], [110, 90]], "the queen's thirty do not save who is slower");
    const both = board({ 1: NE, 11: BY });
    pocket(both, [1, 11]);
    assert.equal(both.result()!.winner, 0, "both last coins in one shot: whoever shot");
  });

  test("three and four: a coin is whoever's who pockets it, and the most points win when the board is empty", () => {
    const at = [1, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 2, 2, 2, 2];
    const xy = new Array<number>(2 * COINS).fill(0);
    at[18] = -1;
    [xy[36], xy[37]] = [NE[0], NE[1]];
    const g = board({}, { at, xy, covered: true, low: 1 }, 3);
    assert.deepEqual([0, 1, 2].map((i) => g.points(i)), [60, 70, 70]);
    const ev = pocket(g, [18]);
    assert.ok(hasEvent(ev, "gameOver"));
    assert.deepEqual(g.result(), { winner: -1, ranks: [0, 1, 2], scores: [70, 70, 70], places: [1, 1, 1], winners: [] }, "all the same: a draw");
    at[1] = 2;
    const h = board({}, { at, xy, covered: true, low: 1 }, 3);
    pocket(h, [18]);
    assert.deepEqual(h.result(), { winner: 2, ranks: [2, 1, 0], scores: [60, 70, 80], places: [3, 2, 1], winners: [2] });
  });

  test("four: the last coin waits for the queen there too", () => {
    const g = board({ 0: MID, 5: NE }, {}, 4);
    const ev = pocket(g, [5]);
    assert.deepEqual([data(ev, "back")[0]!.why, g.turn()], ["last", 1]);
    const h = board({ 0: NE, 5: NW }, {}, 4);
    pocket(h, [0]);
    pocket(h, [5]);
    assert.deepEqual([h.result()!.scores, h.result()!.winner], [[40, 0, 0, 170], 3]);
  });

  test("a game that does not get on ends: so many shots without fewer coins, then the points decide", () => {
    for (const seats of [2, 3, 4]) {
      const g = board({ 1: MID, 11: FAR }, seats === 2 ? {} : { covered: true }, seats);
      let ev: GameEvent[] = [];
      for (let i = 0; i < QUIET * seats; i++) {
        assert.equal(g.result(), null);
        assert.equal((g.view(0) as any).left, QUIET * seats - i);
        ev = idle(g);
      }
      assert.ok(evTypes(ev).endsWith("quiet,gameOver"));
      assert.equal(g.result()!.winner, seats === 2 ? 0 : seats - 1);
    }
  });

  test("the count begins again only when fewer coins lie there than ever: coins that come and go do not keep a game alive", () => {
    const g = board({ 1: NE, 2: MID, 3: [6000, 6000], 11: FAR }, { quiet: 30 });
    pocket(g, [1]);
    assert.deepEqual([g.s.quiet, g.s.low], [0, 3]);
    pocket(g, [STRIKER]); // one comes back
    assert.deepEqual([g.s.quiet, g.s.low, g.s.at.filter((a) => a === -1).length], [1, 3, 4]);
    const back = board({ 1: NE, 2: MID, 11: FAR, 12: [6000, 6000] }, { quiet: 5, low: 3 });
    pocket(back, [1]);
    assert.deepEqual([back.s.quiet, back.s.low], [6, 3], "as few as before is not fewer");
  });

  test("equal points when the shots run out are a draw", () => {
    const g = board({ 0: MID, 1: FAR, 11: [-9000, 0] }, { quiet: 39 });
    idle(g);
    assert.deepEqual(g.result(), { winner: -1, ranks: [0, 1], scores: [80, 80], places: [1, 1], winners: [] });
  });

  test("leaving: with two the other has won; with more the others play on, the queen that waited comes back, who left is last", () => {
    const g = newCarrom(2, new Splitmix(1));
    assert.equal(evTypes(g.forfeit(0)), "forfeit,gameOver");
    assert.deepEqual([g.result()!.winner, g.result()!.ranks, g.result()!.winners], [1, [1, 0], [1]]);
    assert.deepEqual(g.forfeit(1), []);

    const h = board({ 0: NE, 1: MID, 11: FAR, 12: [0, 6000] }, {}, 4);
    pocket(h, [0]);
    const ev = h.forfeit(0);
    assert.equal(evTypes(ev), "forfeit,back");
    assert.deepEqual([h.turn(), h.s.at[QUEEN], h.shown()], [1, -1, 0]);
    assert.deepEqual(h.forfeit(0), [], "only once");
    for (const odd of [-1, 4, 1.5, Number.NaN]) assert.deepEqual(h.forfeit(odd), []);
    h.forfeit(2);
    assert.equal(h.result(), null);
    idle(h);
    assert.equal(h.turn(), 3, "who left is passed over");
    h.forfeit(3);
    assert.deepEqual([h.result()!.winner, h.result()!.ranks[0], h.result()!.places![1]], [1, 1, 1], "the last one at the table has won, however many points somebody else had");
  });

  test("somebody leaves when the shots are nearly used up: there is still one", () => {
    const g = board({ 1: MID, 11: FAR }, { quiet: 70, covered: true }, 4);
    g.forfeit(2);
    assert.equal(g.left(), 1);
    restoreCarrom(g.snapshot(), null);
    idle(g);
    assert.ok(g.result());
  });
});

describe("snapshots", () => {
  test("every state comes back as it was", () => {
    const at = [board({ 0: NE, 1: NW, 2: MID, 11: FAR }), board({ 1: MID, 11: FAR }), board({ 0: NE, 1: MID, 11: FAR }, {}, 3)];
    pocket(at[0]!, [0]); // the queen waits for her cover
    pocket(at[1]!, [STRIKER]);
    at[2]!.forfeit(1);
    const over = newCarrom(3, new Splitmix(1));
    over.forfeit(0);
    over.forfeit(1);
    for (const g of [...at, over, newCarrom(4, new Splitmix(3), false)]) {
      const r = restoreCarrom(g.snapshot(), null);
      assert.equal(r.snapshot(), g.snapshot());
      for (const seat of [-1, 0, 1]) assert.deepEqual(r.view(seat), g.view(seat));
      assert.equal(r.shown!(), g.shown!());
    }
  });

  test("a state that cannot be is refused", () => {
    const g = board({ 0: NE, 1: NW, 2: MID, 11: FAR });
    const good = JSON.parse(g.snapshot());
    restoreCarrom(JSON.stringify(good), null);
    const done = newCarrom(2, new Splitmix(1));
    done.forfeit(0);
    const over = JSON.parse(done.snapshot());
    const with1 = (list: unknown[], i: number, x: unknown) => list.map((v, k) => (k === i ? x : v));
    const cases: [string, object][] = [
      ["one seat", { out: [false], used: [false], owed: [0] }], ["five seats", { out: Array(5).fill(false), used: Array(5).fill(false), owed: Array(5).fill(0) }],
      ["lists of different length", { used: [false] }], ["a debt below nothing", { owed: [-1, 0] }], ["a net that is nobody's", { at: with1(good.at, 5, 2) }],
      ["a pale coin in the dark net", { at: with1(good.at, 5, 1) }], ["eighteen coins", { at: good.at.slice(1) }], ["a coin outside", { xy: with1(good.xy, 4, 36000) }],
      ["a coin in another", { xy: with1(with1(good.xy, 4, FAR[0] + 100), 5, FAR[1]) }], ["half a unit", { xy: with1(good.xy, 4, 0.5) }], ["a coin in a net that has a place", { xy: with1(good.xy, 10, 5) }],
      ["a turn that is nobody's", { turn: 2 }], ["who left is on turn", { out: [true, false] }], ["more coins than there were", { low: 9 }], ["covered on the board", { covered: true }],
      ["the queen waits for somebody else", { at: with1(good.at, 0, 1), xy: with1(with1(good.xy, 0, 0), 1, 0), low: 3 }], ["no shots left", { quiet: 40 }], ["quiet below nothing", { quiet: -1 }],
      ["over without a result", { over: true }], ["a result without an end", { result: over.result }], ["words", { twist: "yes" }], ["a game that is won", { covered: true, at: Array(19).fill(0).map((_, i) => (i < 10 ? 0 : 1)), xy: Array(38).fill(0), low: 0 }],
      ["an hour to watch", { shown: 3600000 }],
    ];
    for (const [what, change] of cases) assert.throws(() => restoreCarrom(JSON.stringify({ ...good, ...change }), null), /invalid state/, what);
    for (const [what, result] of [["nobody's rank", { ...over.result, ranks: [0, 0] }], ["a winner from elsewhere", { ...over.result, winner: 5 }], ["no result", null], ["too few ranks", { ...over.result, ranks: [0] }]] as const) {
      assert.throws(() => restoreCarrom(JSON.stringify({ ...over, result }), null), /invalid state/, what);
    }
    for (const raw of ["", "null", "[]", "{}", "7", '"x"', "{"]) assert.throws(() => restoreCarrom(raw, null));
  });
});

/** What holds after every shot of every game. */
function sound(g: CarromGame): void {
  const s = g.s;
  const seats = s.out.length;
  const lying = s.at.filter((a) => a === -1).length;
  const nets = s.out.reduce((n, _, i) => n + s.at.filter((a) => a === i).length, 0);
  assert.equal(lying + nets, COINS, "no coin is lost or made");
  assert.ok(s.low <= lying && s.quiet < QUIET * seats + 1);
  let points = 0;
  for (let i = 0; i < seats; i++) points += g.points(i) + 10 * s.owed[i]!;
  const caught = s.at.filter((a, i) => a !== -1 && i !== QUEEN).length;
  assert.equal(points, 10 * caught + (s.covered ? 30 : 0), "the points add up");
  for (let i = 0; i < COINS; i++) if (s.at[i] === -1) for (let j = 0; j < i; j++) if (s.at[j] === -1) {
    const [dx, dy] = [s.xy[2 * i]! - s.xy[2 * j]!, s.xy[2 * i + 1]! - s.xy[2 * j + 1]!];
    assert.ok(dx * dx + dy * dy > (2 * COIN - 20) ** 2, "one coin lies in another");
  }
  const seen = JSON.stringify({ ...g.view(0), seat: 0, legal: 0 });
  for (let i = -1; i < seats; i++) assert.equal(JSON.stringify({ ...g.view(i), seat: 0, legal: 0 }), seen, "everybody sees the same board");
}

describe("whole games", () => {
  for (const seats of [2, 3, 4]) {
    it(`two hundred with ${seats}: each ends, nothing is lost, the points add up`, () => {
      simulateGames("carrom", seats, 100, 700, (g) => sound(g as CarromGame), null, true);
      simulateGames("carrom", seats, 100, 700, (g) => sound(g as CarromGame), null, false);
    });
  }

  const USUAL = 4; // ms for the sum below, at GitHub (3.7 measured, with 0.5 ms for a move)

  /** How long this machine needs for the same small sum: the best of a few. A machine shared with others can be five times slower for minutes, and then so is everything on it. */
  function sum(): number {
    let best = Infinity;
    for (let i = 0; i < 5; i++) {
      const t = performance.now();
      let [x, y] = [1.5, 0];
      for (let k = 0; k < 400_000; k++) { x = Math.sqrt(x * x + k) + 0.25; y += x > 300 ? 1 : 0; }
      best = Math.min(best, performance.now() - t + (y < 0 ? 1 : 0));
    }
    return best;
  }

  it("the computer player: thinks for less than 10 ms, plays well enough and not perfectly", () => {
    let [shotsN, fell, slowest, all, sums, many] = [0, 0, 0, 0, 0, 0];
    for (let m = 0; m < 24; m++) {
      sums += sum(); many++;
      const g = newCarrom(2 + (m % 3), new Splitmix(m)) as CarromGame;
      while (g.result() === null) {
        const before = snap(g);
        let best = Infinity; // the computer that runs this test does other things too: the best of a few says what the code needs
        for (let i = 0; i < 6 && (i < 3 || best > 5); i++) {
          const h = restoreCarrom(before, new Splitmix(m));
          const t = performance.now();
          h.auto(h.turn());
          best = Math.min(best, performance.now() - t);
        }
        slowest = Math.max(slowest, best);
        all += best;
        shotsN++;
        const ev = apply(g, g.turn(), g.auto(g.turn())!);
        fell += ev.some((e) => e.type === "pocket") ? 1 : 0;
      }
    }
    const slow = Math.max(1, sums / many / USUAL); // how many times slower than usual this machine was meanwhile
    console.log(`carrom auto: ${(all / shotsN).toFixed(2)} ms, never more than ${slowest.toFixed(2)} ms; the small sum ${(sums / many).toFixed(2)} ms; a coin falls in ${Math.round((100 * fell) / shotsN)} of 100 shots`);
    assert.ok(slowest / slow < 10 && all / shotsN / slow < 4, `${slowest} ${all / shotsN}, a machine ${slow.toFixed(1)} times slower than usual`);
    assert.ok(fell / shotsN > 0.3 && fell / shotsN < 0.8);
  });
});

describe("at a table of the service", () => {
  it("shots in a row are counted: each that earns the next one, from the second on they are told, a miss ends it", () => {
    let runs = 0, longest = 0;
    for (let seed = 1; seed <= 25; seed++) {
      let g = newCarrom(2 + (seed % 3), new Splitmix(seed)) as CarromGame;
      const best = g.s.out.map(() => 0);
      let run = 0;
      while (g.turn() >= 0) {
        const seat = g.turn();
        const ev = g.apply(seat, g.auto(seat));
        const own = ev.some((e) => e.type === "pocket") && (g.turn() === seat || (g.s.over && !ev.some((e) => e.type === "quiet" || e.type === "foul") && g.s.at.some((_, i) => ev.some((e) => e.type === "pocket" && (e.data as any).coin === i && (e.data as any).to === seat))));
        run = own ? run + 1 : 0;
        best[seat] = Math.max(best[seat]!, run);
        const told = ev.filter((e) => e.type === "run");
        assert.deepEqual(told.map((e) => [e.seat, (e.data as any).count]), run >= 2 ? [[seat, run]] : [], `seed ${seed}`);
        const v = g.view(0) as any;
        assert.deepEqual([v.run, v.players.map((p: any) => p.best)], [run, best]);
        if (told.length) { runs++; longest = Math.max(longest, run); assert.ok(g.shown() >= (ev[0]!.data as any).ms + 1320); }
        g = restoreCarrom(g.snapshot(), new Splitmix(seed * 1000 + g.s.low)) as CarromGame; // the count outlives a restart of the service
      }
    }
    assert.ok(runs > 20 && longest >= 3, `${runs} ${longest}`);
  });

  it("a game from before the runs were counted goes on; a count that cannot be is refused", () => {
    const g = newCarrom(2, new Splitmix(1)) as CarromGame;
    const old = JSON.parse(g.snapshot());
    delete old.run;
    delete old.best;
    const v = restoreCarrom(JSON.stringify(old), null).view(0) as any;
    assert.deepEqual([v.run, v.players[0].best], [0, 0]);
    for (const bad of [{ run: -1 }, { run: 1.5 }, { run: "2" }, { run: 3 }, { best: [0] }, { best: [0, -1] }, { best: [0, "1"] }]) {
      assert.throws(() => restoreCarrom(JSON.stringify({ ...JSON.parse(g.snapshot()), ...bad }), null), JSON.stringify(bad));
    }
  });

  it("the time is up while the queen waits to be covered: she goes back, and the turn passes", () => {
    const g = newCarrom(2, null) as CarromGame;
    g.s.at[0] = 0; g.s.xy[0] = 0; g.s.xy[1] = 0; g.s.at[1] = 0; g.s.xy[2] = 0; g.s.xy[3] = 0; g.s.low = 17; g.s.shown = 5000;
    const ev = g.late!(0)!;
    assert.deepEqual(ev.map((e) => [e.type, e.seat]), [["time_up", 0], ["back", 0]]);
    assert.deepEqual([g.s.at[0], g.turn(), g.shown()], [-1, 1, 0]);
    assert.equal(g.s.at[1], 0, "what is in stays in");
    assert.throws(() => g.late!(0), "only whose turn it is");
    restoreCarrom(g.snapshot(), null);
  });

  it("the next turn's time and the computer's shot wait until the shot was seen; the live aim passes", async () => {
    const s = await Server.start({ vars: { CLOCK_SECOND_MS: "50", BOT_DELAY_MS: "1" } });
    try {
      const [a, b]: Phone[] = [await joined(s, "carrom_1"), await joined(s, "carrom_2")];
      for (const p of [a!, b!]) { await p.connect(); await p.next("idle"); }
      const rm = (await a!.do("POST", "/v1/rooms", { kind: "carrom", clock: 10 })).json;
      const path = `/v1/rooms/${rm.id}`;
      assert.deepEqual([rm.kind, rm.minSeats, rm.maxSeats, rm.twist], ["carrom", 2, 4, true]);
      await b!.want(200, b!.do("POST", `${path}/join`, { secret: rm.secret }));
      await a!.want(200, a!.do("POST", `${path}/start`, {}));
      const since = Date.now();
      const r = await a!.do("POST", `${path}/action`, { action: { type: "shoot", place: 0, dx: 0, dy: 1, power: 100, powder: true } });
      const shot = r.json.events[0];
      assert.equal(shot.type, "shot");
      const all = shot.data.ms + 700 + 620 + 120 + 650 + 500; // the hand, the powder, the shot, the turn passing on, and 10 seconds of 50 ms
      assert.ok(shot.data.ms > 2000 && r.json.timeLeft <= all + 3000 && r.json.timeLeft + (Date.now() - since) >= all - 5, `${shot.data.ms} ${r.json.timeLeft}`);
      for (const p of [a!, b!]) p.frame({ t: "at", room: rm.id });
      await new Promise((ok) => setTimeout(ok, 1100));
      a!.take("live");
      for (const v of [32767, -1, 32768, -2, 0.5]) b!.frame({ t: "tell", room: rm.id, what: "flick", value: v });
      await new Promise((ok) => setTimeout(ok, 200));
      assert.deepEqual(a!.take("live").map((f) => f.value), [32767, -1]);

      const alone = (await a!.do("POST", "/v1/rooms", { kind: "carrom" })).json;
      const own = `/v1/rooms/${alone.id}`;
      await a!.want(200, a!.do("POST", `${own}/addBot`, {}));
      await a!.want(200, a!.do("POST", `${own}/start`, {}));
      const from = Date.now();
      const mine = (await a!.do("POST", `${own}/action`, { action: { type: "shoot", place: 21900, dx: 0, dy: 1, power: 60, powder: true } })).json;
      assert.ok(mine.game.turn === 1 && mine.events[0].data.ms > 1000, JSON.stringify(mine.events));
      for (;;) {
        const v = (await a!.do("GET", own)).json;
        if (v.rev > mine.rev) break;
        assert.ok(Date.now() - from < 20_000, "the computer never shot");
        await new Promise((ok) => setTimeout(ok, 20));
      }
      assert.ok(Date.now() - from >= mine.events[0].data.ms + 2090 - 5, "the computer shot before the shot had been seen");
    } finally {
      await s.stop();
    }
  });

  it("when the time is up the turn goes to the next one at once, without a shot; who misses three in a row is played for", async () => {
    const s = await Server.start({ vars: { CLOCK_SECOND_MS: "50", CLOCK_GRACE_MS: "100", CLOCK_ALLOWANCE_MS: "100", BOT_DELAY_MS: "1" } });
    try {
      const [a, b]: Phone[] = [await joined(s, "carrom_3"), await joined(s, "carrom_4")];
      for (const p of [a!, b!]) { await p.connect(); await p.next("idle"); }
      const rm = (await a!.do("POST", "/v1/rooms", { kind: "carrom", clock: 10 })).json;
      const path = `/v1/rooms/${rm.id}`;
      await b!.want(200, b!.do("POST", `${path}/join`, { secret: rm.secret }));
      let v = (await a!.do("POST", `${path}/start`, {})).json;
      const lying = JSON.stringify(v.game.lying);
      const after = async (rev: number): Promise<any> => {
        const from = Date.now();
        for (;;) {
          const now = (await b!.do("GET", path)).json;
          if (now.rev > rev) return now;
          assert.ok(Date.now() - from < 10_000, "nothing happened");
          await new Promise((ok) => setTimeout(ok, 15));
        }
      };
      // both let their time pass twice: the turn goes to and fro, and no coin moves
      for (const [seat, missed] of [[0, 1], [1, 1], [0, 2], [1, 2]] as const) {
        v = await after(v.rev);
        assert.deepEqual(v.events.map((e: any) => [e.type, e.seat]), [["played_for", seat], ["time_up", seat]]);
        assert.deepEqual([v.game.turn, v.seats[seat].played, JSON.stringify(v.game.lying)], [1 - seat, missed, lying]);
        assert.ok(v.timeLeft <= 100 + 500, `the next one's time begins at once: ${v.timeLeft}`);
      }
      v = await after(v.rev);
      assert.deepEqual(v.events.slice(0, 2).map((e: any) => [e.type, e.seat]), [["played_for", 0], ["shot", 0]], "the third time the app plays");
      assert.equal(v.seats[0].auto, true);
    } finally {
      await s.stop();
    }
  });
});
