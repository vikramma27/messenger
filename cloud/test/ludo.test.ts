import { test } from "node:test";
import assert from "node:assert/strict";
import { LudoGame, ludoMoves, ludoRingOf, ludoSafe, newLudo, validateLudo } from "../src/games/ludo.ts";
import { ErrBadAction, ErrIllegal, ErrNotYourTurn } from "../src/games/types.ts";
import type { Game, RNG } from "../src/games/types.ts";
import { apply, dice, evTypes, hasEvent, reject, simulate } from "./gamehelp.ts";

function newL(seats: number, rng: RNG | null): LudoGame {
  return newLudo(seats, rng) as LudoGame;
}

test("TestLudoSetup", () => {
  let g = newL(2, null);
  assert.ok(g.s.corner[0] === 0 && g.s.corner[1] === 2, `2 seats must use opposite corners: ${g.s.corner}`);
  g = newL(4, null);
  assert.equal(g.s.corner[3], 3);
  for (const p of g.s.tok) {
    for (const x of p) assert.equal(x, -1, "tokens start in base");
  }
  for (const sq of [0, 8, 13, 21, 26, 34, 39, 47]) {
    assert.ok(ludoSafe(sq), `${sq} must be safe`);
  }
  let n = 0;
  for (let sq = 0; sq < 52; sq++) {
    if (ludoSafe(sq)) n++;
  }
  assert.equal(n, 8, `${n} safe squares`);
});

test("TestLudoNeedSixToLeave", () => {
  const g = newL(4, dice(3, 6));
  const ev = apply(g, 0, '{"type":"roll"}');
  assert.ok(hasEvent(ev, "noMove") && g.turn() === 1, `expected pass, got ${evTypes(ev)} turn ${g.turn()}`);
  apply(g, 1, '{"type":"roll"}');
  assert.ok(g.s.phase === "move" && ludoMoves(g.s, 1, 6).length === 4, "a six must offer all four tokens");
  apply(g, 1, '{"type":"move","token":2}');
  assert.ok(g.s.tok[1]![2] === 0 && g.turn() === 1 && (g.s.phase as string) === "roll", `token must enter and the six gives an extra roll: ${JSON.stringify(g.s)}`);
});

test("TestLudoTripleSix", () => {
  const g = newL(3, dice(6, 6, 6));
  apply(g, 0, '{"type":"roll"}');
  apply(g, 0, '{"type":"move","token":0}');
  apply(g, 0, '{"type":"roll"}');
  apply(g, 0, '{"type":"move","token":1}');
  const ev = apply(g, 0, '{"type":"roll"}');
  assert.ok(hasEvent(ev, "tripleSix") && g.turn() === 1 && g.s.phase === "roll", `third six must forfeit the turn: ${evTypes(ev)}`);
});

test("TestLudoSixesResetByOtherRoll", () => {
  const g = newL(2, dice(6, 6, 2, 6, 6));
  apply(g, 0, '{"type":"roll"}');
  apply(g, 0, '{"type":"move","token":0}');
  apply(g, 0, '{"type":"roll"}');
  apply(g, 0, '{"type":"move","token":0}'); // 6 -> 6
  apply(g, 0, '{"type":"roll"}'); // 2
  apply(g, 0, '{"type":"move","token":0}');
  assert.equal(g.turn(), 1, "a plain roll ends the chain");
});

test("TestLudoCapture", () => {
  const g = newL(4, dice(4));
  g.s.tok[0]![0] = 10;
  g.s.tok[1]![0] = 1; // both on ring 14
  apply(g, 0, '{"type":"roll"}');
  const ev = apply(g, 0, '{"type":"move","token":0}');
  assert.ok(hasEvent(ev, "capture") && g.s.tok[1]![0] === -1 && g.turn() === 0 && g.s.phase === "roll", `capture + extra roll expected: ${evTypes(ev)} ${JSON.stringify(g.s.tok)}`);
});

test("TestLudoSafeSquareNoCapture", () => {
  let g = newL(4, dice(3));
  g.s.tok[0]![0] = 5;
  g.s.tok[1]![0] = 47; // seat 1 progress 47 = ring 8 (a star)
  apply(g, 0, '{"type":"roll"}');
  const ev = apply(g, 0, '{"type":"move","token":0}');
  assert.ok(!hasEvent(ev, "capture") && g.s.tok[1]![0] === 47 && g.turn() === 1, `no capture on a safe square: ${evTypes(ev)}`);
  // entering on an occupied start square does not capture either
  g = newL(4, dice(6));
  g.s.tok[1]![0] = 39; // ring 13+39=52%52=0 = seat 0's start
  apply(g, 0, '{"type":"roll"}');
  apply(g, 0, '{"type":"move","token":0}');
  assert.ok(g.s.tok[1]![0] === 39 && g.s.tok[0]![0] === 0, "start squares are safe");
});

test("TestLudoBlock", () => {
  for (const d of [4, 5]) {
    // land on the block / pass over it
    const g = newL(4, null);
    g.s.tok[0]![0] = 10;
    g.s.tok[1]![0] = 1;
    g.s.tok[1]![1] = 1; // ring 14, two tokens
    g.s.phase = "move";
    g.s.dice = d;
    reject(g, 0, '{"type":"move","token":0}', ErrIllegal);
  }
  // a single token is not a block
  let g = newL(4, null);
  g.s.tok[0]![0] = 10;
  g.s.tok[1]![0] = 1;
  g.s.phase = "move";
  g.s.dice = 5;
  apply(g, 0, '{"type":"move","token":0}');
  // own block does not stop its owner
  g = newL(4, null);
  g.s.tok[0]![0] = 10;
  g.s.tok[0]![1] = 12;
  g.s.tok[0]![2] = 12;
  g.s.phase = "move";
  g.s.dice = 4;
  apply(g, 0, '{"type":"move","token":0}');
  // entering a start square held by an opposing block is refused
  g = newL(4, null);
  g.s.tok[1]![0] = 39;
  g.s.tok[1]![1] = 39; // ring 0
  g.s.phase = "move";
  g.s.dice = 6;
  reject(g, 0, '{"type":"move","token":0}', ErrIllegal);
  // the block rule is for the ring only: home column squares are never blocked
  g = newL(4, null);
  g.s.tok[0]![0] = 49;
  g.s.tok[0]![1] = 52;
  g.s.tok[0]![2] = 52;
  g.s.phase = "move";
  g.s.dice = 4;
  apply(g, 0, '{"type":"move","token":0}');
});

test("TestLudoHomeColumnAndExactFinish", () => {
  const g = newL(3, null);
  g.s.tok[0]![0] = 54;
  g.s.phase = "move";
  g.s.dice = 3;
  reject(g, 0, '{"type":"move","token":0}', ErrIllegal);
  g.s.dice = 2;
  const ev = apply(g, 0, '{"type":"move","token":0}');
  assert.ok(hasEvent(ev, "home") && g.s.tok[0]![0] === 56 && g.turn() === 0, `home gives an extra roll: ${evTypes(ev)}`);
  g.s.tok[0]![0] = 50;
  g.s.phase = "move";
  g.s.dice = 3;
  apply(g, 0, '{"type":"move","token":0}');
  assert.equal(g.s.tok[0]![0], 53, "ring to column");
  // a token at home cannot move again
  g.s.phase = "move";
  g.s.dice = 1;
  g.s.turn = 0;
  g.s.tok[0]![1] = 56;
  reject(g, 0, '{"type":"move","token":1}', ErrIllegal);
});

test("TestLudoRanksAndEnd", () => {
  const g = newL(3, null);
  g.s.tok[0] = [56, 56, 56, 55];
  g.s.phase = "move";
  g.s.dice = 1;
  apply(g, 0, '{"type":"move","token":3}');
  assert.ok(g.result() === null && g.s.ranks.length === 1 && g.turn() === 1, "one finisher out of three: game goes on");
  g.s.tok[1] = [56, 56, 56, 55];
  g.s.phase = "move";
  g.s.dice = 1;
  apply(g, 1, '{"type":"move","token":3}');
  const r = g.result();
  assert.ok(r !== null && r.winner === 0 && r.ranks.length === 3 && r.ranks[0] === 0 && r.ranks[1] === 1 && r.ranks[2] === 2, `result ${JSON.stringify(r)}`);
  assert.equal(g.view(2)["phase"], "over", "view phase");
});

test("TestLudoIllegal", () => {
  const g = newL(3, dice(6));
  reject(g, 1, '{"type":"roll"}', ErrNotYourTurn);
  reject(g, -1, '{"type":"roll"}', ErrNotYourTurn);
  reject(g, 0, '{"type":"move","token":0}', ErrIllegal); // must roll first
  reject(g, 0, '{"type":"fly"}', ErrBadAction);
  reject(g, 0, "garbage", ErrBadAction);
  apply(g, 0, '{"type":"roll"}');
  reject(g, 0, '{"type":"roll"}', ErrIllegal); // must move
  reject(g, 0, '{"type":"move","token":4}', ErrIllegal);
  reject(g, 0, '{"type":"move","token":-1}', ErrIllegal);
  reject(g, 0, '{"type":"move","token":"a"}', ErrBadAction);
  reject(g, 0, '{"type":"move"}', ErrBadAction);
  g.s.tok[0]![1] = 56; // a finished token cannot move
  reject(g, 0, '{"type":"move","token":1}', ErrIllegal);
});

test("TestLudoSimulation", () => {
  let n = 0;
  const check = (gm: Game): void => {
    const g = gm as LudoGame;
    n++;
    if (n % 8 === 0 || g.s.over) validateLudo(g.s);
    const at = new Map<number, number>(); // ring square -> seat owning it
    g.s.tok.forEach((toks, seat) => {
      for (const p of toks) {
        assert.ok(p >= -1 && p <= 56, `token out of bounds ${p}`);
        if (g.s.out[seat] && p !== -1) assert.fail("forfeited seat keeps tokens");
        const sq = ludoRingOf(g.s, seat, p);
        if (sq >= 0 && !ludoSafe(sq)) {
          const o = at.get(sq);
          if (o !== undefined && o !== seat) assert.fail(`two seats share non-safe square ${sq}`);
          at.set(sq, seat);
        }
      }
    });
  };
  for (let seats = 2; seats <= 4; seats++) {
    simulate("ludo", seats, 300, 30000, check, null);
  }
});
