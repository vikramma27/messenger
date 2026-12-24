import { test } from "node:test";
import assert from "node:assert/strict";
import { BeadsGame, COLS, LINES, ROWS, fours, landing, newBeads, pulled } from "../src/games/beads.ts";
import { ErrBadAction, ErrIllegal, ErrNotYourTurn, ErrOver } from "../src/games/types.ts";
import { Splitmix, apply, evTypes, hasEvent, legalAccepted, reject, simulate, snap } from "./gamehelp.ts";

const fresh = (twist = true): BeadsGame => newBeads(2, new Splitmix(1), twist) as BeadsGame;
/** Both players in turn, one digit per column. */
function play(g: BeadsGame, cols: string): string {
  let ev = "";
  for (const c of cols) ev = evTypes(apply(g, g.turn(), `{"type":"drop","col":${c}}`));
  return ev;
}

test("sixty-nine lines, and the middle thread is in fifty-one of them", () => {
  assert.equal(LINES.length, 69);
  const step = (l: number[]): number => l[1]! - l[0]!;
  assert.equal(LINES.filter((l) => step(l) === 1).length, 24);
  assert.equal(LINES.filter((l) => step(l) === COLS).length, 21);
  assert.equal(LINES.filter((l) => Math.abs(step(l)) !== 1 && step(l) !== COLS).length, 24);
  assert.equal(LINES.filter((l) => l.some((i) => i % COLS === 3)).length, 51);
  assert.equal(new Set(LINES.map(String)).size, 69);
  for (const l of LINES) for (const i of l) assert.ok(i >= 0 && i < 42);
});

test("a bead falls to the lowest free place, and a full thread takes no more", () => {
  const g = fresh();
  for (let r = 0; r < ROWS; r++) {
    assert.equal(landing(g.s.cells, 3), r * COLS + 3);
    play(g, "3");
    assert.deepEqual([g.s.last, g.s.cells[r * COLS + 3]], [r * COLS + 3, r % 2]);
  }
  assert.equal(g.turn(), 0);
  reject(g, 0, '{"type":"drop","col":3}', ErrIllegal);
  reject(g, 0, '{"type":"drop","col":7}', ErrIllegal);
  reject(g, 0, '{"type":"drop","col":-1}', ErrIllegal);
  reject(g, 0, '{"type":"drop"}', ErrBadAction);
  reject(g, 0, '{"type":"drop","col":"3"}', ErrBadAction);
  reject(g, 0, '{"type":"roll","col":3}', ErrBadAction);
  reject(g, 1, '{"type":"drop","col":2}', ErrNotYourTurn);
});

test("four in every direction wins at once", () => {
  for (const [how, moves, line, winner] of [
    ["level", "0011223", [0, 1, 2, 3], 0],
    ["upright", "3434343", [3, 10, 17, 24], 0],
    ["rising", "01123223633", [0, 8, 16, 24], 0],
    ["falling", "65543443033", [6, 12, 18, 24], 0],
    ["for the second player", "01210121", [1, 8, 15, 22], 1],
  ] as const) {
    const g = fresh(false);
    const ev = play(g, moves);
    assert.ok(ev === "drop,four,gameOver", `${how}: ${ev}`);
    assert.deepEqual([g.s.line, g.result()!.winner, g.result()!.winners], [line, winner, [winner]], how);
    reject(g, 0, '{"type":"drop","col":6}', ErrOver);
  }
});

test("five, six and seven in a line count too", () => {
  const g = fresh(false);
  play(g, "00112244556636".slice(0, 12));
  assert.equal(g.result(), null, "three and three with a gap");
  play(g, "3");
  assert.deepEqual(g.s.line, [0, 1, 2, 3, 4, 5, 6]);
  assert.equal(fours(g.s.cells, 1).length, 0);
});

test("forty-two beads without four are a draw, and the last one is the second player's", () => {
  let full = 0;
  for (let n = 0; n < 400 && full < 5; n++) {
    const r = new Splitmix(n);
    const g = newBeads(2, r, false) as BeadsGame;
    let ev = "";
    for (;;) { // both avoid four as long as they can
      const quiet = g.legal(g.turn()).filter((m) => { const c = new BeadsGame(JSON.parse(snap(g)), r); apply(c, g.turn(), JSON.stringify(m)); return !(c.result()?.winner! >= 0); });
      if (quiet.length === 0) break;
      ev = evTypes(apply(g, g.turn(), JSON.stringify(quiet[r.intn(quiet.length)])));
      if (g.result()) break;
    }
    if (g.result() === null) continue;
    full++;
    assert.equal(ev, "drop,full,gameOver");
    assert.deepEqual(g.result(), { winner: -1, ranks: [0, 1], places: [1, 1], winners: [] });
    assert.ok(g.s.cells[g.s.last] === 1 && g.s.cells.filter((x) => x === 0).length === 21 && !g.s.cells.includes(-1));
  }
  assert.equal(full, 5, "not enough draws found");
});

test("one bead a game may be pulled out from below, and all above come down", () => {
  const g = fresh();
  play(g, "3334");
  assert.deepEqual([3, 10, 17].map((i) => g.s.cells[i]), [0, 1, 0]);
  reject(g, 0, '{"type":"pull","col":4}', ErrIllegal); // not one's own
  reject(g, 0, '{"type":"pull","col":0}', ErrIllegal); // nothing there
  assert.equal(evTypes(apply(g, 0, '{"type":"pull","col":3}')), "pull");
  assert.deepEqual([3, 10, 17].map((i) => g.s.cells[i]), [1, 0, -1]);
  assert.deepEqual((g.view(0).players as { pull: boolean }[]).map((p) => p.pull), [false, true]);
  play(g, "00");
  g.s.cells[1] = 0;
  g.s.turn = 0;
  reject(g, 0, '{"type":"pull","col":1}', ErrIllegal); // only once
  const p = fresh(false);
  play(p, "01");
  reject(p, 0, '{"type":"pull","col":0}', ErrIllegal); // not in the plain rules
});

test("a pull can finish four; if it gives both four, the one who pulled wins; if only the other, the other wins", () => {
  const E = -1;
  const board = (...rows: number[][]): number[] => [...rows.flat(), ...new Array<number>(42 - rows.length * 7).fill(E)];
  const h = fresh();
  h.s.cells = board([1, 1, 1, 0, E, E, E], [E, E, E, 1, E, E, E]);
  apply(h, 0, '{"type":"pull","col":3}');
  assert.deepEqual([h.result()!.winner, h.s.line], [1, [0, 1, 2, 3]]);
  // both at once: seat 0 pulls in column 0 and rows 0 and 1 become complete
  const g = fresh();
  g.s.cells = board([0, 1, 1, 1, E, E, E], [1, 0, 0, 0, E, E, E], [0, E, E, E, E, E, E]);
  apply(g, 0, '{"type":"pull","col":0}');
  assert.deepEqual([g.result()!.winner, g.s.line], [0, [7, 8, 9, 10]]);
});

test("the second look warns exactly when the other could finish four at once", () => {
  let warned = 0;
  for (let n = 0; n < 60; n++) {
    const r = new Splitmix(n);
    const g = newBeads(2, r) as BeadsGame;
    while (g.result() === null) {
      const seat = g.turn();
      const legal = g.legal(seat);
      const truth = legal.map((m) => {
        const c = new BeadsGame(JSON.parse(snap(g)), r);
        apply(c, seat, JSON.stringify(m));
        if (c.s.over) return c.result()!.winner === 1 - seat;
        return c.legal(1 - seat).some((x) => {
          const d = new BeadsGame(JSON.parse(snap(c)), r);
          apply(d, 1 - seat, JSON.stringify(x));
          return d.s.over && d.result()!.winner === 1 - seat;
        });
      });
      const all = truth.every(Boolean);
      legal.forEach((m, i) => assert.equal(m.risk, truth[i]! && !all, `match ${n}: ${JSON.stringify(m)}`));
      if (truth.some(Boolean) && !all) warned++;
      const m = legal[r.intn(legal.length)]!;
      apply(g, seat, JSON.stringify(m));
    }
  }
  assert.ok(warned > 50, `${warned}`);
  const p = fresh(false);
  play(p, "0011");
  assert.ok(p.legal(0).every((m) => m.risk === false), "no warnings in the plain rules");
});

test("the computer takes a win, stops a loss and answers quickly", () => {
  for (let n = 0; n < 20; n++) {
    let g = newBeads(2, new Splitmix(n)) as BeadsGame;
    play(g, "001122");
    assert.equal(g.auto(0), '{"type":"drop","col":3}');
    g = newBeads(2, new Splitmix(n), false) as BeadsGame;
    play(g, "00112");
    assert.equal(g.auto(1), '{"type":"drop","col":3}');
  }
  let worst = 0;
  let steps = 0;
  const t = performance.now();
  for (let n = 0; n < 6; n++) {
    const g = newBeads(2, new Splitmix(n)) as BeadsGame;
    while (g.result() === null) {
      const at = performance.now();
      apply(g, g.turn(), g.auto(g.turn())!);
      worst = Math.max(worst, performance.now() - at);
      steps++;
    }
  }
  console.log(`beads: a computer move takes ${((performance.now() - t) / steps).toFixed(1)} ms, at most ${worst.toFixed(1)} ms`);
  // against somebody who drops anywhere it practically always wins
  let won = 0;
  for (let n = 0; n < 30; n++) {
    const r = new Splitmix(n + 50);
    const g = newBeads(2, r) as BeadsGame;
    while (g.result() === null) {
      const l = g.legal(g.turn());
      apply(g, g.turn(), g.turn() === 1 ? g.auto(1)! : JSON.stringify(l[r.intn(l.length)]));
    }
    if (g.result()!.winner === 1) won++;
  }
  assert.ok(won >= 28, `${won} of 30`);
});

test("whole matches keep the board sound", () => {
  simulate("beads", 2, 40, 60, (gm) => {
    const g = gm as BeadsGame;
    for (let i = COLS; i < 42; i++) assert.ok(g.s.cells[i] === -1 || g.s.cells[i - COLS] !== -1, "a bead hangs in the air");
    assert.deepEqual(pulled(g.s.cells, 0).length, 42);
    if (!g.s.over) legalAccepted(g, "beads", g.turn());
  }, null);
});

/** Hints are each person's own choice on their phone: the facts come in the plain rules too. */
test("the plain rules still say which drop lets the other finish four", () => {
  const g = fresh(false);
  play(g, "606152"); // the other one has three on the floor, the fourth place is free
  const legal = g.legal(0);
  assert.ok(legal.every((m) => m.type === "drop"), "no pull in the plain rules");
  assert.equal(legal.find((m) => m.col === 3)!.risk, false, "blocking is safe");
  assert.equal(legal.find((m) => m.col === 4)!.risk, true, "anything else lets them finish");
});
