// Hemline: the rules by themselves, and at a table of the service (the rare cases: docs/audits/EDGES-HEMLINE.md).
import { describe, it, test } from "node:test";
import assert from "node:assert/strict";
import { BoxesGame, CLOTHS, GOLD, newBoxes, restoreBoxes, sizeFor } from "../src/games/boxes.ts";
import type { BoxesState, Cloth } from "../src/games/boxes.ts";
import { Kinds, newGame, restoreGame } from "../src/games/index.ts";
import { ErrBadAction, ErrIllegal, ErrNotYourTurn, ErrOver } from "../src/games/types.ts";
import type { GameEvent } from "../src/games/types.ts";
import { Splitmix, apply, evTypes, legalAccepted, legalOf, reject, simulate, snap, tryApply, viewJSON } from "./gamehelp.ts";
import { Server, joined } from "./harness.ts";
import type { Phone } from "./harness.ts";

const fresh = (seats = 2, twist = false, seed = 1): BoxesGame => newBoxes(seats, new Splitmix(seed), twist) as BoxesGame;
const cloth = (g: BoxesGame): Cloth => CLOTHS[sizeFor(g.s.out.length)]!;
const act = (edge: number): string => `{"type":"line","edge":${edge}}`;
const line = (g: BoxesGame, edge: number): GameEvent[] => apply(g, g.turn(), act(edge));
const state = (g: BoxesGame): BoxesState => JSON.parse(snap(g)) as BoxesState;
/** The names of the four sides of a patch. */
const side = (g: BoxesGame, row: number, col: number, which: "top" | "right" | "bottom" | "left"): number =>
  cloth(g).sides[row * cloth(g).size + col]![["top", "right", "bottom", "left"].indexOf(which)]!;

/** A cloth on which every line is stitched except these; the patches with four sides belong to `owner`. */
function nearlyDone(open: number[], seats = 2, owner = 0, twist = false): BoxesGame {
  const g = fresh(seats, twist);
  const s = g.s;
  const c = cloth(g);
  s.edges = s.edges.map((_, e) => (open.includes(e) ? -1 : owner));
  s.boxes = c.sides.map((four) => (four.some((e) => open.includes(e)) ? -1 : owner));
  s.last = s.edges.findIndex((x) => x >= 0);
  restoreBoxes(snap(g), null); // it is a state that can be
  return g;
}

test("the cloth has five by five patches for two and six by six for more, and every inner line lies between two of them", () => {
  for (const [seats, size, lines, inner] of [[2, 5, 60, 40], [3, 6, 84, 60], [4, 6, 84, 60]] as const) {
    const g = fresh(seats);
    const c = cloth(g);
    assert.deepEqual([c.size, c.lines, g.s.edges.length, g.s.boxes.length], [size, lines, lines, size * size]);
    assert.equal(c.beside.filter((b) => b.length === 2).length, inner);
    assert.ok(c.beside.every((b) => b.length === 1 || b.length === 2));
    c.sides.forEach((four, b) => {
      assert.equal(new Set(four).size, 4);
      for (const e of four) assert.ok(c.beside[e]!.includes(b));
    });
    // a patch shares its right side with the one to its right, and its bottom with the one below
    assert.equal(side(g, 2, 1, "right"), side(g, 2, 2, "left"));
    assert.equal(side(g, 2, 1, "bottom"), side(g, 3, 1, "top"));
  }
});

test("a line passes the turn on when it closes nothing", () => {
  const g = fresh(3);
  assert.equal(evTypes(line(g, 0)), "line");
  assert.deepEqual([g.turn(), g.s.last, g.s.edges[0], g.s.run], [1, 0, 0, []]);
  line(g, 1);
  line(g, 2);
  assert.equal(g.turn(), 0, "after the last one the first one again");
  assert.deepEqual(g.s.edges.slice(0, 4), [0, 1, 2, -1]);
});

test("the fourth side closes the patch, whoever stitched the other three, and gives another turn", () => {
  const g = fresh();
  for (const w of ["top", "right", "bottom"] as const) line(g, side(g, 1, 1, w));
  assert.equal(g.turn(), 1);
  const ev = line(g, side(g, 1, 1, "left"));
  assert.deepEqual(ev, [
    { type: "line", seat: 1, data: { edge: side(g, 1, 1, "left") } },
    { type: "close", seat: 1, data: { box: 6, points: 1, run: 1 } },
  ]);
  assert.deepEqual([g.turn(), g.s.boxes[6], g.s.run], [1, 1, [6]]);
  assert.deepEqual((g.view(0).players as { points: number }[]).map((p) => p.points), [0, 1]);
  line(g, 0);
  assert.deepEqual([g.turn(), g.s.run], [0, []], "the next line closes nothing, so the turn goes on");
});

test("one line can close two patches, and that is still one more turn", () => {
  const g0 = fresh();
  const g = nearlyDone([side(g0, 0, 0, "right"), side(g0, 4, 4, "bottom")]); // the first two patches miss only the line between them
  const ev = line(g, side(g, 0, 0, "right"));
  assert.equal(evTypes(ev), "line,close,close");
  assert.deepEqual(ev.slice(1).map((e) => (e.data as { box: number; run: number })), [{ box: 0, points: 1, run: 1 }, { box: 1, points: 1, run: 2 }]);
  assert.equal(g.turn(), 0);
  assert.equal(evTypes(line(g, side(g, 4, 4, "bottom"))), "line,close,gameOver");
  assert.deepEqual(g.s.run, [0, 1, 24], "a run is all the patches of one turn, in their order");
});

test("a line that is there, a line that is not on the cloth, the wrong seat and nonsense are refused", () => {
  for (const seats of [2, 4]) {
    const g = fresh(seats);
    const n = cloth(g).lines;
    line(g, 7);
    reject(g, 1, act(7), ErrIllegal);
    reject(g, 1, act(-1), ErrIllegal);
    reject(g, 1, act(n), ErrIllegal);
    reject(g, 1, act(1e9), ErrIllegal);
    reject(g, 0, act(8), ErrNotYourTurn);
    reject(g, -1, act(8), ErrNotYourTurn);
    reject(g, seats, act(8), ErrNotYourTurn);
    for (const raw of ["", "null", "[]", "8", '"line"', "{}", '{"type":"line"}', '{"edge":8}', '{"type":"line","edge":null}', '{"type":"line","edge":"8"}', '{"type":"line","edge":8.5}',
      '{"type":"line","edge":true}', '{"type":"line","edge":[8]}', '{"type":"line","edge":{}}', '{"type":"drop","edge":8}', '{"type":"LINE","edge":8}', '{"type":["line"],"edge":8}', '{"type":"line","edge":8}x'])
      reject(g, 1, raw, ErrBadAction);
    assert.equal(evTypes(apply(g, 1, act(n - 1))), "line");
  }
  assert.throws(() => fresh().apply(0, null), (e) => e === ErrBadAction);
});

test("the game ends when no line is left, and most points win", () => {
  const g0 = fresh();
  const g = nearlyDone([side(g0, 4, 4, "right")]);
  const ev = line(g, side(g, 4, 4, "right"));
  assert.equal(evTypes(ev), "line,close,gameOver");
  assert.deepEqual(ev[2], { type: "gameOver", seat: 0, data: { ranks: [0, 1], scores: [25, 0] } });
  assert.deepEqual(g.result(), { winner: 0, ranks: [0, 1], scores: [25, 0], places: [1, 2], winners: [0] });
  assert.equal(g.turn(), -1);
  assert.deepEqual(g.legal(0), []);
  assert.equal(g.auto(0), null);
  reject(g, 0, act(0), ErrOver);
  reject(g, 0, "nonsense", ErrOver);
});

test("equal points are a draw for two, and a shared place for more", () => {
  const share = (seats: number, count: number[]): BoxesGame => {
    const g0 = fresh(seats);
    const open = side(g0, cloth(g0).size - 1, cloth(g0).size - 1, "right");
    const g = nearlyDone([open], seats);
    let b = 0;
    count.forEach((n, i) => { for (let k = 0; k < n; k++) g.s.boxes[b++] = i; });
    // every patch needs a side of its owner
    for (let k = 0; k < b; k++) g.s.edges[cloth(g).sides[k]![0]!] = g.s.boxes[k]!;
    g.s.turn = 0;
    g.s.last = open - 1;
    restoreBoxes(snap(g), null);
    line(g, open);
    return g;
  };
  assert.deepEqual(share(3, [11, 12, 12]).result(), { winner: -1, ranks: [0, 1, 2], scores: [12, 12, 12], places: [1, 1, 1], winners: [] });
  assert.deepEqual(share(3, [15, 16, 4]).result(), { winner: 0, ranks: [0, 1, 2], scores: [16, 16, 4], places: [1, 1, 3], winners: [0, 1] });
  assert.deepEqual(share(4, [5, 12, 6, 12]).result(), { winner: 1, ranks: [1, 3, 0, 2], scores: [6, 12, 6, 12], places: [3, 1, 3, 1], winners: [1, 3] });
  assert.deepEqual(share(4, [8, 9, 9, 9]).result()!.winners, [], "everybody even is a draw");
});

test("two people can never end even: the points are always odd", () => {
  for (const twist of [false, true]) {
    const g = fresh(2, twist);
    const all = g.s.boxes.reduce((n, _, b) => n + (g.s.gold.includes(b) ? GOLD : 1), 0);
    assert.equal(all % 2, 1, `${all}`);
  }
});

test("gold thread marks three patches that count three; without the twist there are none", () => {
  const seen = new Set<number>();
  for (let n = 0; n < 200; n++) {
    const g = fresh(2, true, n);
    assert.equal(g.s.gold.length, 3);
    assert.equal(new Set(g.s.gold).size, 3);
    assert.ok(g.s.gold.every((b) => b >= 0 && b < 25));
    g.s.gold.forEach((b) => seen.add(b));
    for (const seat of [-1, 0, 1]) assert.deepEqual(g.view(seat).gold, g.s.gold, "everybody sees them from the start");
  }
  assert.equal(seen.size, 25, "every patch can be gold");
  assert.deepEqual(fresh(4, false).s.gold, []);
  const g0 = fresh();
  const g = nearlyDone([side(g0, 4, 3, "right")], 2, 0, false);
  g.s.twist = true;
  g.s.gold = [0, 1, 24];
  g.s.edges[side(g, 0, 1, "top")] = 1;
  g.s.boxes[1] = 1;
  const ev = line(g, side(g, 4, 3, "right"));
  assert.deepEqual(ev.slice(1, 3).map((e) => (e.data as { points: number }).points), [1, 3]);
  assert.deepEqual(g.result()!.scores, [28, 3]);
});

test("who leaves keeps the patches, and the others play on", () => {
  const g = fresh(4);
  for (const w of ["top", "right", "bottom", "left"] as const) line(g, side(g, 0, 0, w));
  assert.deepEqual([g.s.boxes[0], g.turn()], [3, 3]);
  assert.deepEqual(g.forfeit(3), [{ type: "forfeit", seat: 3 }]);
  assert.deepEqual([g.turn(), g.s.run, g.s.boxes[0]], [0, [], 3], "the turn goes to the next one");
  assert.deepEqual((g.view(0).players as { out: boolean; points: number }[])[3], { seat: 3, out: true, boxes: 1, points: 1 });
  assert.deepEqual(g.forfeit(1), [{ type: "forfeit", seat: 1 }]);
  assert.equal(g.turn(), 0, "somebody else leaving does not move the turn");
  line(g, side(g, 5, 5, "right"));
  assert.equal(g.turn(), 2, "the empty places are passed over");
  line(g, side(g, 5, 0, "left"));
  assert.equal(g.turn(), 0);
  for (const n of [1, 3, -1, 4, 1.5, NaN]) assert.deepEqual(g.forfeit(n), [], `${n}`);
  reject(g, 1, act(side(g, 3, 3, "top")), ErrNotYourTurn);
  assert.equal(evTypes(g.forfeit(0)), "forfeit,gameOver");
  // whoever stayed is before everybody who left, also with fewer patches; those who left stand by their points
  assert.deepEqual(g.result(), { winner: 2, ranks: [2, 3, 0, 1], scores: [0, 0, 0, 1], places: [3, 3, 1, 2], winners: [2] });
});

test("somebody who left is behind at the end of a full game too", () => {
  const g0 = fresh(3);
  const open = side(g0, 0, 0, "top");
  const g = nearlyDone([open, side(g0, 5, 5, "bottom")], 3, 2);
  g.forfeit(2);
  line(g, open);
  line(g, side(g, 5, 5, "bottom"));
  assert.deepEqual(g.result(), { winner: 0, ranks: [0, 1, 2], scores: [2, 0, 34], places: [1, 2, 3], winners: [0] });
});

test("giving up between two ends the game for the other", () => {
  for (const who of [0, 1]) {
    const g = fresh();
    line(g, 3);
    assert.equal(evTypes(g.forfeit(who)), "forfeit,gameOver");
    assert.deepEqual([g.result()!.winner, g.result()!.places, g.turn()], [1 - who, who === 0 ? [2, 1] : [1, 2], -1]);
    assert.deepEqual(g.forfeit(1 - who), []);
    restoreBoxes(snap(g), null);
  }
});

test("the legal list is every open line, says what it closes and what it gives away, and is empty for the others", () => {
  for (let n = 0; n < 12; n++) {
    const seats = 2 + (n % 3);
    const g = fresh(seats, n % 2 === 0, n);
    const r = new Splitmix(n);
    while (g.result() === null) {
      const legal = g.legal(g.turn());
      assert.deepEqual(legal.map((m) => m.edge), g.s.edges.flatMap((x, e) => (x < 0 ? [e] : [])));
      for (const m of legal) {
        const c = new BoxesGame(state(g), r);
        const threes = (x: BoxesGame): number[] => cloth(x).sides.flatMap((four, b) => (four.filter((e) => x.s.edges[e]! >= 0).length === 3 ? [b] : []));
        const before = threes(c);
        const ev = apply(c, g.turn(), JSON.stringify(m));
        assert.equal(m.closes, ev.filter((e) => e.type === "close").length);
        assert.equal(m.risk, threes(c).some((b) => !before.includes(b)));
      }
      for (let s = -1; s <= seats; s++) if (s !== g.turn()) assert.deepEqual(g.legal(s), []);
      apply(g, g.turn(), JSON.stringify(legal[r.intn(legal.length)]));
    }
  }
});

test("everybody sees the same cloth, and the view and the answers are copies", () => {
  const g = fresh(4, true);
  for (let i = 0; i < 30; i++) apply(g, g.turn(), g.auto(g.turn())!);
  const strip = (seat: number): string => { const { seat: _, legal: __, ...v } = g.view(seat); return JSON.stringify(v); };
  for (let s = 0; s < 4; s++) assert.equal(strip(s), strip(-1));
  const before = snap(g);
  const v = g.view(0) as { edges: number[]; boxes: number[]; gold: number[]; run: number[]; players: { points: number }[] };
  v.edges[0] = 9; v.boxes[0] = 9; v.gold.push(1); v.run.push(1); v.players[0]!.points = 99;
  assert.equal(snap(g), before);
});

test("the computer closes what can be closed and never gives a patch away while a safe line is left", () => {
  let safe = 0;
  let closed = 0;
  for (let n = 0; n < 60; n++) {
    const seats = 2 + (n % 3);
    const g = fresh(seats, n % 2 === 0, n);
    const r = new Splitmix(n + 7);
    while (g.result() === null) {
      const legal = g.legal(g.turn());
      const choice = g.auto(g.turn());
      const mine = legal.find((m) => act(m.edge as number) === choice);
      assert.ok(mine, "auto is one of the legal lines");
      const canClose = legal.some((m) => (m.closes as number) > 0);
      const calm = legal.some((m) => !m.risk && m.closes === 0);
      if (canClose && calm) { assert.ok((mine.closes as number) > 0); closed++; }
      else if (calm) { assert.equal(mine.risk, false); safe++; }
      const next = r.intn(3) === 0 ? legal[r.intn(legal.length)]! : mine; // now and then somebody plays anything
      apply(g, g.turn(), JSON.stringify(next));
    }
  }
  assert.ok(safe > 300 && closed > 100, `${safe} ${closed}`);
});

test("the computer opens the shortest row, and gives two patches with the line between them", () => {
  // the top row of patches is one long row, the bottom left pair a short one
  const g0 = fresh();
  const top = [0, 1, 2, 3].map((c) => side(g0, 0, c, "right"));
  const three = [side(g0, 4, 0, "left"), side(g0, 4, 0, "right"), side(g0, 4, 1, "right"), side(g0, 4, 2, "bottom")];
  const pair = [side(g0, 4, 0, "left"), side(g0, 4, 0, "right"), side(g0, 4, 1, "bottom")];
  const g = nearlyDone([side(g0, 0, 0, "left"), ...top, side(g0, 0, 4, "right"), ...three]);
  assert.ok(g.legal(0).every((m) => m.closes === 0 && m.risk), "no safe line is left, and nothing to close");
  const lower = new Set(three); // any line of the row of three is right
  for (let n = 0; n < 10; n++) assert.ok(lower.has((JSON.parse(new BoxesGame(state(g), new Splitmix(n)).auto(0)!) as { edge: number }).edge));
  const h = nearlyDone([side(g0, 0, 0, "left"), ...top, side(g0, 0, 4, "right"), ...pair]);
  for (let n = 0; n < 10; n++) assert.equal(new BoxesGame(state(h), new Splitmix(n)).auto(0), act(side(g0, 4, 0, "right")));
});

test("the computer keeps the turn at the end: it leaves the last two of a long row when the rest is worth more", () => {
  const g0 = fresh();
  const rowOf = (r: number): number[] => [side(g0, r, 0, "left"), ...[0, 1, 2, 3, 4].map((c) => side(g0, r, c, "right"))];
  // two rows of five; the first one is already begun from the left
  const two = nearlyDone([...rowOf(0).slice(1), ...rowOf(2)], 2, 1);
  const auto = (g: BoxesGame): string => { const a = g.auto(g.turn())!; return evTypes(apply(g, g.turn(), a)); };
  assert.deepEqual([auto(two), auto(two), auto(two)], ["line,close", "line,close", "line,close"]);
  assert.equal(two.turn(), 0);
  assert.equal(two.auto(0), act(side(g0, 0, 4, "right")), "the far end of the last two");
  assert.equal(auto(two), "line");
  // the other one takes the two and has to open the last row; then everything is taken
  assert.equal(auto(two), "line,close,close");
  assert.equal(auto(two), "line");
  assert.equal(two.turn(), 0);
  while (two.result() === null) assert.match(auto(two), /^line,close/);
  assert.equal(two.s.boxes.filter((o) => o === 0).length, 8);
  // with nothing else on the cloth it takes everything
  const one = nearlyDone(rowOf(0).slice(1), 2, 1);
  while (one.result() === null) assert.match(auto(one), /^line,close/);
  // between three there is nobody to pass the turn back to
  const g3 = fresh(3);
  const long = (r: number): number[] => [side(g3, r, 0, "left"), ...[0, 1, 2, 3, 4, 5].map((c) => side(g3, r, c, "right"))];
  const three = nearlyDone([...long(0).slice(1), ...long(2)], 3, 1);
  for (let i = 0; i < 6; i++) assert.match(auto(three), /^line,close/);
});

test("the computer leaves four of a ring in two pairs", () => {
  const g0 = fresh();
  // the ring of the four patches top left has one side stitched between two of them; far away a long row waits
  const ring = [side(g0, 0, 0, "bottom"), side(g0, 1, 0, "right"), side(g0, 0, 1, "bottom")];
  const row = [side(g0, 4, 0, "left"), ...[0, 1, 2, 3, 4].map((c) => side(g0, 4, c, "right"))];
  const g = nearlyDone([...ring, ...row, ...[0, 1, 2, 3, 4].map((c) => side(g0, 2, c, "right")), side(g0, 2, 0, "left")], 2, 1);
  assert.equal(g.auto(0), act(side(g0, 1, 0, "right")), "the middle of the ring");
  assert.equal(evTypes(apply(g, 0, g.auto(0)!)), "line");
  assert.equal(evTypes(apply(g, 1, g.auto(1)!)), "line,close,close");
});

test("the computer plays well and answers quickly", () => {
  let worst = 0;
  let steps = 0;
  const t = performance.now();
  for (let n = 0; n < 40; n++) {
    const g = fresh(2 + (n % 3), n % 2 === 0, n);
    while (g.result() === null) {
      const at = performance.now();
      const a = g.auto(g.turn())!;
      if (n > 4) worst = Math.max(worst, performance.now() - at); // the first games warm the engine up
      apply(g, g.turn(), a);
      steps++;
    }
  }
  console.log(`boxes: a computer line takes ${((performance.now() - t) / steps).toFixed(2)} ms, at most ${worst.toFixed(2)} ms`);
  let won = 0;
  for (let n = 0; n < 60; n++) { // against somebody who stitches anywhere
    const r = new Splitmix(n + 50);
    const g = newBoxes(2, r) as BoxesGame;
    while (g.result() === null) {
      const l = g.legal(g.turn());
      apply(g, g.turn(), g.turn() === 1 ? g.auto(1)! : JSON.stringify(l[r.intn(l.length)]));
    }
    if (g.result()!.winner === 1) won++;
  }
  assert.ok(won >= 58, `${won} of 60`);
});

/** Everything that must be true of a cloth at any moment. */
function sound(g: BoxesGame): void {
  const s = g.s;
  const c = cloth(g);
  c.sides.forEach((four, b) => assert.equal(s.boxes[b]! >= 0, four.every((e) => s.edges[e]! >= 0), `patch ${b}`));
  const v = g.view(0) as { players: { boxes: number; points: number }[]; left: number; result: unknown };
  assert.equal(v.players.reduce((n, p) => n + p.boxes, 0), s.boxes.filter((o) => o >= 0).length);
  const closed = s.boxes.flatMap((o, b) => (o >= 0 ? [b] : []));
  assert.equal(v.players.reduce((n, p) => n + p.points, 0), closed.length + 2 * closed.filter((b) => s.gold.includes(b)).length);
  assert.equal(v.left, s.edges.filter((e) => e < 0).length);
  assert.equal(g.result() !== null, v.left === 0);
}

for (const seats of [2, 3, 4]) {
  test(`three hundred whole games for ${seats} end, and the points add up`, () => {
    let turns = 0;
    for (const twist of [true, false]) {
      simulate("boxes", seats, 150, cloth(fresh(seats)).lines, (gm) => { sound(gm as BoxesGame); turns++; }, (gm) => {
        const b = snap(gm);
        const r = restoreGame("boxes", b, new Splitmix(1));
        assert.equal(snap(r), b);
        for (let s = -1; s < seats; s++) assert.equal(viewJSON(r, s), viewJSON(gm, s));
      }, twist);
    }
    assert.ok(turns >= 300 * cloth(fresh(seats)).lines, `${turns}`);
  });
}

test("any lines, anybody leaving at any time: the game still ends", () => {
  for (let n = 0; n < 200; n++) {
    const r = new Splitmix(n);
    const seats = 2 + r.intn(3);
    const g = fresh(seats, r.intn(2) === 0, n);
    for (let i = 0; g.result() === null; i++) {
      assert.ok(i < 90);
      if (r.intn(40) === 0) { g.forfeit(r.intn(seats)); restoreBoxes(snap(g), null); continue; }
      const l = g.legal(g.turn());
      assert.ok(l.length > 0 && !g.s.out[g.turn()]);
      apply(g, g.turn(), JSON.stringify(l[r.intn(l.length)]));
      if (i % 9 === 0 && !g.s.over) legalAccepted(g, "boxes", g.turn());
    }
    const res = g.result()!;
    assert.deepEqual(res.ranks.slice().sort(), g.s.out.map((_, i) => i));
    assert.equal(res.winners!.length === 0 ? -1 : res.winners![0], res.winner);
    assert.ok(res.winners!.every((w) => !g.s.out[w] && res.places![w] === 1));
    restoreBoxes(snap(g), null);
  }
});

test("a saved game goes on exactly where it was: at the start, in a run, after somebody left and at the end", () => {
  const same = (g: BoxesGame): void => {
    const b = snap(g);
    const r = restoreBoxes(b, new Splitmix(3)) as BoxesGame;
    assert.equal(snap(r), b);
    assert.equal(r.turn(), g.turn());
    assert.deepEqual(r.result(), g.result());
    for (let s = -1; s < g.s.out.length; s++) assert.equal(viewJSON(r, s), viewJSON(g, s));
    assert.deepEqual(legalOf(r, r.turn()), legalOf(g, g.turn()));
  };
  const g = fresh(3, true);
  same(g);
  for (const w of ["top", "right", "bottom", "left"] as const) { line(g, side(g, 2, 2, w)); same(g); }
  assert.deepEqual(g.s.run, [14]);
  g.forfeit(1);
  same(g);
  assert.deepEqual(g.s.run, [14], "somebody else leaving does not end the run");
  while (g.result() === null) apply(g, g.turn(), g.auto(g.turn())!);
  same(g);
  const two = fresh();
  two.forfeit(0);
  same(two);
});

test("a saved game that contradicts itself is refused", () => {
  const mid = fresh(3, true);
  for (const w of ["top", "right", "bottom", "left"] as const) line(mid, side(mid, 2, 2, w));
  const base = snap(mid);
  const done = fresh(2, true);
  while (done.result() === null) apply(done, done.turn(), done.auto(done.turn())!);
  const change = (from: string, f: (s: Record<string, any>) => void): string => { const o = JSON.parse(from); f(o); return JSON.stringify(o); };
  restoreBoxes(base, null);
  restoreBoxes(snap(done), null);
  const wrong: [string, string][] = [
    ["not an object", "[]"], ["nothing", "null"], ["a number", "7"], ["empty", "{}"],
    ["no twist", change(base, (s) => { delete s.twist; })],
    ["a line of nobody", change(base, (s) => { s.edges[20] = 3; })],
    ["a line below nobody", change(base, (s) => { s.edges[20] = -2; })],
    ["too few lines", change(base, (s) => { s.edges.pop(); })],
    ["too many patches", change(base, (s) => { s.boxes.push(-1); })],
    ["half a line", change(base, (s) => { s.edges[20] = 0.5; })],
    ["a closed patch of nobody", change(base, (s) => { s.boxes[14] = -1; })],
    ["an open patch of somebody", change(base, (s) => { s.boxes[0] = 1; })],
    ["a patch of somebody who stitched none of its sides", change(base, (s) => { for (const e of CLOTHS[6]!.sides[14]!) s.edges[e] = 1; s.run = []; })],
    ["a turn of nobody", change(base, (s) => { s.turn = 3; })],
    ["a turn that is no number", change(base, (s) => { s.turn = "0"; })],
    ["the turn of somebody who left", change(base, (s) => { s.out[s.turn] = true; })],
    ["a run longer than the patches", change(base, (s) => { s.run = [14, 15]; })],
    ["a run that is a number", change(base, (s) => { s.run = 1; })],
    ["the same patch twice in a run", change(base, (s) => { s.run = [14, 14]; })],
    ["a run beyond the cloth", change(base, (s) => { s.run = [36]; })],
    ["a run far from the newest line", change(base, (s) => { for (const e of CLOTHS[6]!.sides[0]!) s.edges[e] = 0; s.boxes[0] = 0; s.run = [14, 0]; })],
    ["a run of somebody else's line", change(base, (s) => { s.edges[s.last] = 1; s.boxes[14] = 0; s.turn = 0; })],
    ["a newest line that is not there", change(base, (s) => { s.last = 83; })],
    ["a newest line beyond the cloth", change(base, (s) => { s.last = 84; })],
    ["lines without a newest one", change(base, (s) => { s.last = -1; })],
    ["a newest line without lines", change(snap(fresh()), (s) => { s.last = 0; })],
    ["two gold patches", change(base, (s) => { s.gold.pop(); })],
    ["the same gold twice", change(base, (s) => { s.gold = [4, 4, 9]; })],
    ["gold beyond the cloth", change(base, (s) => { s.gold[2] = 36; })],
    ["gold in the plain rules", change(base, (s) => { s.twist = false; })],
    ["one seat", change(base, (s) => { s.out = [false]; })],
    ["five seats", change(base, (s) => { s.out = [false, false, false, false, false]; })],
    ["a cloth of the wrong size", change(base, (s) => { s.out = [false, false]; })],
    ["everybody gone", change(base, (s) => { s.out = [true, true, true]; })],
    ["over while lines are open", change(base, (s) => { s.over = true; })],
    ["a result while it runs", change(base, (s) => { s.result = { winner: 0, ranks: [0, 1, 2] }; })],
    ["over without a result", change(snap(done), (s) => { delete s.result; })],
    ["another winner", change(snap(done), (s) => { s.result.winner = 1 - s.result.winner; })],
    ["other points", change(snap(done), (s) => { s.result.scores[0]++; })],
    ["not over with a full cloth", change(snap(done), (s) => { s.over = false; delete s.result; })],
  ];
  for (const [what, text] of wrong) assert.throws(() => restoreBoxes(text, null), (e) => e instanceof Error && !(e instanceof TypeError) && !(e instanceof RangeError), what);
});

test("nonsense from every seat changes nothing", () => {
  const vals = ["-1", "0", "1", "7", "59", "60", "83", "84", "1e30", "2.5", '"3"', "null", "true", "[]", "[4]", "{}"];
  const types = ["line", "line", "line", "Line", "close", "drop", "", "forfeit"];
  const keys = ["edge", "edge", "edge", "EDGE", "box", "seat", "turn", "run"];
  let took = 0;
  for (const seats of [2, 3, 4]) {
    const g = fresh(seats, true);
    const r = new Splitmix(seats);
    for (let i = 0; i < 4000 && g.result() === null; i++) {
      let raw = `{"type":${JSON.stringify(types[r.intn(types.length)])}`;
      for (let k = r.intn(3); k >= 0; k--) raw += `,${JSON.stringify(keys[r.intn(keys.length)])}:${vals[r.intn(vals.length)]}`;
      const before = snap(g);
      const seat = r.intn(seats + 2) - 1;
      const open = g.turn();
      const x = tryApply(g, seat, `${raw}}`);
      if (x.err !== null) assert.equal(snap(g), before);
      else { assert.equal(seat, open); took++; }
      sound(g);
    }
  }
  assert.ok(took > 5, `${took}`);
});

test("the list of games has it, for two to four, with the choice of the twist", () => {
  assert.deepEqual(Kinds.find((k) => k.id === "boxes"), { id: "boxes", minSeats: 2, maxSeats: 4, twist: true });
  assert.throws(() => newGame("boxes", 1, null));
  assert.throws(() => newGame("boxes", 5, null));
  for (const twist of [true, false]) assert.equal((newGame("boxes", 4, new Splitmix(1), twist).view(0) as { gold: number[] }).gold.length, twist ? 3 : 0);
  assert.equal(newGame("boxes", 2, null).turn(), 0);
});

describe("Hemline at a table", () => {
  const none = {};
  let guests = 0;
  const pause = (ms: number) => new Promise((r) => setTimeout(r, ms));
  const FAST = { CLOCK_SECOND_MS: "50", CLOCK_ALLOWANCE_MS: "100", CLOCK_GRACE_MS: "200", BOT_DELAY_MS: "1" };
  const open = async (s: Server, people: number, o: { bots?: number; twist?: boolean; clock?: number } = {}) => {
    const all: Phone[] = [];
    for (let i = 0; i < people; i++) all.push(await joined(s, `guest_${++guests}`)); // a name is taken once on a service
    const rm = (await all[0]!.do("POST", "/v1/rooms", { kind: "boxes", clock: o.clock ?? 0 })).json;
    const path = `/v1/rooms/${rm.id}`;
    for (const x of all.slice(1)) await x.want(200, x.do("POST", `${path}/join`, { secret: rm.secret }));
    for (let i = 0; i < (o.bots ?? 0); i++) await all[0]!.want(200, all[0]!.do("POST", `${path}/addBot`, none));
    if (o.twist !== undefined) await all[0]!.want(200, all[0]!.do("POST", `${path}/set`, { twist: o.twist }));
    const see = async (i: number) => (await all[i]!.do("GET", path)).json;
    const stitch = (i: number, edge: number) => all[i]!.do("POST", `${path}/action`, { action: { type: "line", edge } });
    return { all, id: rm.id as string, path, see, stitch, op: (i: number, name: string, body: object = none) => all[i]!.do("POST", `${path}/${name}`, body) };
  };
  const top = CLOTHS[5]!.sides[0]!;

  it("a table for one, for five and with one phone more than there are places is refused", async () => {
    const s = await Server.start();
    try {
      const t = await open(s, 1);
      assert.equal((await t.op(0, "start")).status, 409);
      const full = await open(s, 1, { bots: 3 });
      assert.ok((await full.op(0, "addBot")).status >= 400, "four places");
      await full.all[0]!.want(200, full.op(0, "start"));
      const v = await full.see(0);
      assert.deepEqual([v.game.size, v.game.players.length, v.game.edges.length], [6, 4, 84]);
    } finally {
      await s.stop();
    }
  });

  it("a patch is closed, the service starts anew in the middle of the run, and the same person goes on", async () => {
    const s = await Server.start();
    try {
      const { all: [a, b], see, stitch, op, path } = await open(s, 2, { twist: false });
      await a!.want(200, op(0, "start"));
      for (const [i, e] of [[0, top[0]], [1, top[1]], [0, top[2]]] as const) await a!.want(200, stitch(i, e!));
      const r = await stitch(1, top[3]!);
      assert.deepEqual(r.json.events.map((e: any) => e.type), ["line", "close"]);
      await s.restart();
      const v = await see(1);
      assert.deepEqual([v.game.turn, v.game.boxes[0], v.game.run, v.game.players[1].points, v.game.twist, v.game.gold], [1, 1, [0], 1, false, []]);
      assert.equal((await stitch(0, 40)).json.error, "not_your_turn");
      assert.equal((await stitch(1, top[3]!)).json.error, "illegal_action");
      assert.equal((await b!.do("POST", `${path}/action`, { action: { type: "line" } })).json.error, "bad_action");
      await b!.want(200, stitch(1, 40));
      assert.equal((await see(0)).game.turn, 0);
      const seen = await see(0);
      assert.deepEqual([seen.game.legal.length, (await see(1)).game.legal.length], [55, 0], "only whoever is on turn is offered lines");
    } finally {
      await s.stop();
    }
  });

  it("a whole game with three computers ends with a result that the points agree with, and the next round starts with a fresh cloth", async () => {
    const s = await Server.start({ vars: { BOT_DELAY_MS: "1" } });
    try {
      const { all: [a], see, stitch, op } = await open(s, 1, { bots: 3 });
      await a!.want(200, op(0, "start"));
      let v = await see(0);
      const gold = v.game.gold;
      for (const end = Date.now() + 60_000; v.status === "playing"; v = await see(0)) {
        assert.ok(Date.now() < end, "the game does not end");
        assert.deepEqual(v.game.gold, gold);
        if (v.game.turn !== 0) { await pause(5); continue; }
        const legal = v.game.legal as { edge: number; closes: number; risk: boolean }[];
        await a!.want(200, stitch(0, (legal.find((m) => m.closes > 0) ?? legal.find((m) => !m.risk) ?? legal[0]!).edge));
      }
      const g = v.game;
      assert.deepEqual([g.left, g.edges.includes(-1), g.boxes.includes(-1), g.turn], [0, false, false, -1]);
      assert.deepEqual(g.result.scores, g.players.map((p: any) => p.points));
      assert.equal(g.result.scores.reduce((x: number, y: number) => x + y, 0), 36 + 6);
      assert.equal(Math.max(...g.result.scores), g.result.scores[g.result.ranks[0]]);
      await a!.want(200, op(0, "rematch"));
      await a!.want(200, op(0, "start"));
      v = await see(0);
      assert.ok(v.status === "playing" && v.game.players.every((p: any) => p.points === 0), "a fresh cloth");
    } finally {
      await s.stop();
    }
  });

  it("somebody leaves in the middle: the patches stay theirs and the others go on; the last one left has won", async () => {
    const s = await Server.start();
    try {
      const { all: [a, b, c], see, stitch, op } = await open(s, 3, { twist: false });
      await a!.want(200, op(0, "start"));
      const four = CLOTHS[6]!.sides[0]!;
      for (const [i, e] of [[0, four[0]], [1, four[1]], [2, four[2]], [0, four[3]]] as const) await a!.want(200, stitch(i, e!));
      await a!.want(200, op(0, "leave"));
      let v = await see(1);
      assert.deepEqual([v.status, v.game.turn, v.game.boxes[0], v.game.players[0]], ["playing", 1, 0, { seat: 0, out: true, boxes: 1, points: 1 }]);
      await b!.want(200, stitch(1, 40));
      await c!.want(200, op(2, "leave"));
      v = await see(1);
      assert.deepEqual([v.status, v.game.result.winner, v.game.result.places], ["done", 1, [2, 1, 3]]);
    } finally {
      await s.stop();
    }
  });

  it("the timer runs out in a run: the app stitches the next line of the same person, with the full time for each", async () => {
    const s = await Server.start({ vars: FAST });
    try {
      const { all: [a, b], see, stitch, op } = await open(s, 2, { clock: 10, twist: false });
      for (const p of [a!, b!]) { await p.connect(); await p.next("idle"); }
      await a!.want(200, op(0, "start"));
      // three sides of two patches beside each other: whoever gets the turn can close both, one after the other
      const [p, q] = [CLOTHS[5]!.sides[0]!, CLOTHS[5]!.sides[1]!];
      for (const [i, e] of [[0, p[0]], [1, p[3]], [0, q[0]], [1, q[2]]] as const) await a!.want(200, stitch(i, e!));
      await a!.want(200, stitch(0, p[2]!)); // the first patch misses only the line between them
      const seat = (await see(0)).game.turn;
      assert.equal(seat, 1);
      let two = false;
      for (const end = Date.now() + 15_000; Date.now() < end && !two; await pause(20)) {
        const v = await see(0);
        two = v.game.boxes[0] === 1 && v.game.boxes[1] === 1;
      }
      assert.ok(two, "the app closed both, line by line");
    } finally {
      await s.stop();
    }
  });

  it("where somebody holds the needle goes to the others at the table, and nothing else", async () => {
    const s = await Server.start();
    try {
      const { all: [a, b], id, op, path } = await open(s, 2);
      for (const p of [a!, b!]) { await p.connect(); await p.next("idle"); p.frame({ t: "at", room: id }); }
      await a!.want(200, op(0, "start"));
      await pause(200);
      a!.take("live");
      const tell = (value: unknown, what = "needle") => b!.frame({ t: "tell", room: id, what, value });
      tell(83);
      assert.deepEqual((await a!.next("live")).raw, { t: "live", id, seat: 1, what: "needle", value: 83 });
      tell(-1);
      assert.equal((await a!.next("live")).raw.value, -1, "the needle is taken away");
      await pause(1100);
      for (const v of [84, -2, 1.5, "7"]) tell(v);
      await pause(150);
      assert.equal(a!.take("live").length, 0);
      assert.ok(!JSON.stringify((await a!.do("GET", path)).json).includes("needle"), "nothing of it is kept");
    } finally {
      await s.stop();
    }
  });
});
