import { test } from "node:test";
import assert from "node:assert/strict";
import { LudoGame, ludoMoves, ludoSafe, newLudo, restoreLudo, validateLudo } from "../src/games/ludo.ts";
import { ErrBadAction, ErrIllegal, ErrNotYourTurn } from "../src/games/types.ts";
import type { Game, RNG } from "../src/games/types.ts";
import { Splitmix, apply, dice, evTypes, hasEvent, midGame, reject, simulate, snap } from "./gamehelp.ts";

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
  assert.ok(hasEvent(ev, "capture") && g.s.tok[1]![0] === -1 && g.turn() === 1 && g.s.phase === "roll", `capture expected, and no extra roll: ${evTypes(ev)} ${JSON.stringify(g.s.tok)}`);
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

test("TestLudoOnlyASingleTokenIsCaught", () => {
  // two of one seat: landing beside them or passing them is allowed and sends nobody back
  for (const [d, turn] of [[4, 1], [5, 1]] as const) {
    const g = newL(4, null);
    g.s.tok[0]![0] = 10;
    g.s.tok[1]![0] = g.s.tok[1]![1] = 1; // ring 14, two tokens
    g.s.phase = "move";
    g.s.dice = d;
    const ev = apply(g, 0, '{"type":"move","token":0}');
    assert.ok(!hasEvent(ev, "capture") && g.s.tok[0]![0] === 10 + d && g.s.tok[1]![0] === 1 && g.s.tok[1]![1] === 1 && g.turn() === turn, evTypes(ev));
  }
  // one each of two seats: again two tokens
  let g = newL(4, null);
  g.s.tok[0]![0] = 10;
  g.s.tok[1]![0] = 1;
  g.s.tok[2]![0] = 40; // ring 26 + 40 = 14
  g.s.phase = "move";
  g.s.dice = 4;
  assert.ok(!hasEvent(apply(g, 0, '{"type":"move","token":0}'), "capture"));
  // a base can always be left with a six
  g = newL(4, null);
  g.s.tok[1]![0] = g.s.tok[1]![1] = 39; // ring 0
  g.s.phase = "move";
  g.s.dice = 6;
  apply(g, 0, '{"type":"move","token":0}');
  assert.equal(g.s.tok[0]![0], 0);
});

test("TestLudoOnlyASixRollsAgain", () => {
  for (const d of [1, 2, 3, 4, 5, 6]) {
    const g = newL(4, null);
    g.s.tok[0] = [56 - d, 1, -1, -1];
    g.s.tok[2]![0] = 27 + d; // ring 26 + 27 + d = 1 + d: stands where token 1 lands
    for (const token of [0, 1]) {
      const c = restoreLudo(JSON.stringify({ ...g.s, phase: "move", dice: d }), null) as LudoGame;
      const ev = apply(c, 0, `{"type":"move","token":${token}}`);
      assert.ok(hasEvent(ev, token === 0 ? "home" : "capture"), `${d}/${token}: ${evTypes(ev)}`);
      assert.equal(c.turn(), d === 6 ? 0 : 1, `die ${d}`);
    }
  }
});

test("TestLudoPatience", () => {
  const g = newL(2, dice(1, 1, 2, 2, 3, 3));
  for (let i = 1; i <= 3; i++) {
    for (const seat of [0, 1]) {
      reject(g, seat, '{"type":"choose","dice":6}', ErrIllegal);
      const ev = apply(g, seat, '{"type":"roll"}');
      assert.ok(hasEvent(ev, "stitch") && g.s.stitches[seat] === i, evTypes(ev));
    }
  }
  assert.deepEqual(g.legal(0), [{ type: "roll" }, { type: "choose", dice: 6 }], "in base only a six moves something");
  reject(g, 0, '{"type":"choose","dice":5}', ErrIllegal);
  reject(g, 0, '{"type":"choose"}', ErrIllegal);
  const ev = apply(g, 0, '{"type":"choose","dice":6}');
  assert.ok(evTypes(ev) === "choose,roll" && g.s.stitches[0] === 0 && g.s.phase === "move" && g.s.sixes === 1, evTypes(ev));
  // never more than three, and a six that would end the turn is not offered
  const h = newL(2, dice(1));
  h.s.stitches[0] = 3;
  assert.ok(!hasEvent(apply(h, 0, '{"type":"roll"}'), "stitch") && h.s.stitches[0] === 3);
  h.s.turn = 0;
  h.s.sixes = 2;
  h.s.tok[0]![0] = 5;
  assert.deepEqual(h.legal(0).map((x) => x.dice), [undefined, 1, 2, 3, 4, 5]);
  // the plain rules know nothing of it
  const p = newLudo(2, dice(1), false) as LudoGame;
  assert.ok(evTypes(apply(p, 0, '{"type":"roll"}')) === "roll,noMove" && p.s.stitches[0] === 0);
  p.s.turn = 0;
  p.s.stitches[0] = 3;
  assert.deepEqual(p.legal(0), [{ type: "roll" }]);
});

/** What the helper says about a move is what really can happen on the next roll. */
test("TestLudoDangerIsTrue", () => {
  const r = new Splitmix(5);
  let seen = 0;
  for (let n = 0; n < 400; n++) {
    const g = midGame("ludo", 2 + (n % 3), 60 + (n % 90), n) as LudoGame;
    if (g.s.over || g.s.phase !== "move") continue;
    const seat = g.turn();
    for (const m of g.legal(seat)) {
      const c = restoreLudo(snap(g), r) as LudoGame;
      const ev = apply(c, seat, JSON.stringify(m));
      const hit = ev.find((e) => e.type === "capture")?.data as { victim: number } | undefined;
      assert.equal(m.catches, hit ? hit.victim : -1);
      if (c.s.over) continue;
      const dice = new Set<number>();
      for (let o = 0; o < c.s.seats; o++) {
        if (o === seat || c.s.out[o]) continue;
        for (let d = 1; d <= 6; d++) {
          for (const token of ludoMoves(c.s, o, d)) {
            if (c.s.tok[o]![token] === -1) continue;
            const x = restoreLudo(JSON.stringify({ ...c.s, turn: o, phase: "move", dice: d }), r) as LudoGame;
            const got = apply(x, o, JSON.stringify({ type: "move", token })).filter((e) => e.type === "capture").map((e) => e.data as { victim: number; token: number });
            if (got.some((y) => y.victim === seat && y.token === m.token)) dice.add(d);
          }
        }
      }
      assert.deepEqual(m.danger, [...dice].sort(), `match ${n}`);
      if (dice.size > 0) seen++;
    }
  }
  assert.ok(seen > 20, `only ${seen} dangerous moves seen`);
});

test("TestLudoHomeColumnAndExactFinish", () => {
  const g = newL(3, null);
  g.s.tok[0]![0] = 54;
  g.s.phase = "move";
  g.s.dice = 3;
  reject(g, 0, '{"type":"move","token":0}', ErrIllegal);
  g.s.dice = 2;
  const ev = apply(g, 0, '{"type":"move","token":0}');
  assert.ok(hasEvent(ev, "home") && g.s.tok[0]![0] === 56 && g.turn() === 1, `home, and no extra roll: ${evTypes(ev)}`);
  g.s.turn = 0;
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
    g.s.tok.forEach((toks, seat) => {
      for (const p of toks) {
        assert.ok(p >= -1 && p <= 56, `token out of bounds ${p}`);
        if (g.s.out[seat] && p !== -1) assert.fail("forfeited seat keeps tokens");
      }
    });
  };
  for (let seats = 2; seats <= 4; seats++) {
    simulate("ludo", seats, 300, 30000, check, null);
  }
});

/** Hints are each person's own choice on their phone: the facts come in the plain rules too. */
test("TestLudoPlainRulesKeepTheHints", () => {
  let dangerous = 0;
  for (let n = 0; n < 40; n++) {
    const g = newLudo(2 + (n % 3), new Splitmix(100 + n), false) as LudoGame;
    for (let k = 0; k < 400 && g.result() === null; k++) {
      const seat = g.turn();
      const legal = g.legal(seat);
      for (const m of legal.filter((x) => x.type === "move")) {
        assert.ok(typeof m.catches === "number" && Array.isArray(m.danger), JSON.stringify(m));
        if ((m.danger as number[]).length > 0) dangerous++;
      }
      assert.ok(!legal.some((x) => x.type === "choose"), "no chosen numbers in the plain rules");
      const a = legal.length > 0 ? legal[k % legal.length]! : null;
      if (a === null) break;
      apply(g, seat, JSON.stringify(a));
    }
  }
  assert.ok(dangerous > 20, `only ${dangerous} dangerous moves seen`);
});
