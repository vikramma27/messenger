import { test } from "node:test";
import assert from "node:assert/strict";
import { CALM, PATTERNS, PairsGame, newPairs, restorePairs, sizeOf } from "../src/games/pairs.ts";
import type { PairsState } from "../src/games/pairs.ts";
import { ErrBadAction, ErrIllegal, ErrNotYourTurn, ErrOver } from "../src/games/types.ts";
import type { GameEvent } from "../src/games/types.ts";
import { Script, Splitmix, apply, evTypes, legalAccepted, reject, setRNG, simulate, snap, step, viewJSON } from "./gamehelp.ts";

const fresh = (seats = 2, twist = true, seed = 1): PairsGame => newPairs(seats, new Splitmix(seed), twist) as PairsGame;
/** Two of each pattern side by side: places 0 and 1 belong together, 2 and 3, and so on. */
const tidy = (seats = 2, twist = true): PairsGame => {
  const g = fresh(seats, twist);
  g.s.cards = g.s.cards.map((_, i) => i >> 1);
  return g;
};
const turn = (g: PairsGame, cell: number): GameEvent[] => apply(g, g.turn(), JSON.stringify({ type: "turn", cell }));
const pair = (g: PairsGame, n: number): GameEvent[] => (turn(g, 2 * n), turn(g, 2 * n + 1));
/** Turns two that differ and lets them fold back. */
const miss = (g: PairsGame, a: number, b: number): GameEvent[] => (turn(g, a), turn(g, b), g.settle());
const hiddenOf = (g: PairsGame): number[] => g.s.found.flatMap((x, i) => (x === -1 && !g.s.open.includes(i) ? [i] : []));

test("twenty cloths for one or two people, twenty-four for more, two of each pattern, and never the same tray", () => {
  const seenTrays = new Set<string>();
  const firsts = new Array<number>(PATTERNS).fill(0);
  for (let seats = 1; seats <= 6; seats++) {
    for (let n = 0; n < 200; n++) {
      const g = fresh(seats, true, n * 13 + seats);
      assert.equal(g.s.cards.length, seats <= 2 ? 20 : 24);
      assert.equal(sizeOf(seats), g.s.cards.length);
      for (const p of g.s.cards) assert.ok(p >= 0 && p < PATTERNS && g.s.cards.filter((x) => x === p).length === 2);
      seenTrays.add(g.s.cards.join());
      firsts[g.s.cards[0]!]!++;
    }
  }
  assert.equal(seenTrays.size, 1200);
  assert.ok(firsts.every((x) => x > 15 && x < 100), `every pattern comes to every place: ${firsts}`);
});

test("a card is hidden, turned or found; two that belong together are kept and give another turn", () => {
  const g = tidy(3);
  assert.deepEqual([g.view(0).phase, g.turn(), (g.view(0).legal as unknown[]).length], ["one", 0, 24]);
  assert.deepEqual(turn(g, 5), [{ type: "turn", seat: 0, data: { cell: 5, card: 2 } }]);
  let v = g.view(1);
  assert.deepEqual([v.phase, v.open, (v.cards as number[]).filter((x) => x >= 0), (v.cards as number[])[5]], ["two", [5], [2], 2]);
  assert.deepEqual([(v.legal as unknown[]).length, (g.view(0).legal as { cell: number }[]).some((m) => m.cell === 5), g.view(0).legal instanceof Array && (g.view(0).legal as unknown[]).length], [0, false, 23]);
  assert.deepEqual(turn(g, 4), [{ type: "turn", seat: 0, data: { cell: 4, card: 2 } }, { type: "pair", seat: 0, data: { cells: [5, 4], card: 2 } }]);
  v = g.view(-1);
  assert.deepEqual([v.phase, v.turn, v.open, (v.found as number[]).slice(3, 7), (v.cards as number[]).slice(3, 7)], ["one", 0, [], [-1, 0, 0, -1], [-1, 2, 2, -1]]);
  assert.deepEqual((v.players as object[])[0], { seat: 0, out: false, pairs: 1, tries: 1, pile: [2] });
  assert.equal(g.settling(), false);
  assert.deepEqual(g.settle(), [], "nothing to fold");
});

test("two that differ: nothing moves until they fold back, then the next person has the turn", () => {
  const g = tidy(3);
  turn(g, 0);
  assert.deepEqual(turn(g, 7), [{ type: "turn", seat: 0, data: { cell: 7, card: 3 } }, { type: "miss", seat: 0, data: { cells: [0, 7] } }]);
  assert.ok(g.settling() && g.turn() === 0 && g.auto(0) === null && g.auto(0, true) === null && g.auto(1) === null);
  for (let seat = -1; seat < 3; seat++) {
    const v = g.view(seat); // also whoever opens the page only now sees both
    assert.deepEqual([v.phase, v.open, v.legal, (v.cards as number[])[0], (v.cards as number[])[7]], ["look", [0, 7], [], 0, 3]);
  }
  for (const cell of [1, 0, 7, 12]) {
    reject(g, 0, JSON.stringify({ type: "turn", cell }), ErrIllegal);
    reject(g, 1, JSON.stringify({ type: "turn", cell }), ErrNotYourTurn);
  }
  reject(g, 0, '{"type":"fold"}', ErrBadAction); // nobody can fold them earlier than the table does
  assert.deepEqual(g.settle(), [{ type: "fold", seat: 0, data: { cells: [0, 7] } }]);
  const v = g.view(0);
  assert.deepEqual([v.phase, v.turn, v.open, v.seen, (v.cards as number[]).every((x) => x === -1)], ["one", 1, [], [0, 7], true]);
  assert.deepEqual((v.players as { tries: number }[]).map((p) => p.tries), [1, 0, 0]);
  miss(g, 1, 2);
  g.forfeit(0);
  miss(g, 1, 2);
  assert.equal(g.turn(), 1, "whoever has left is passed over");
});

test("what is refused, with every wrong type, changes nothing", () => {
  const g = tidy(2);
  pair(g, 0);
  turn(g, 9);
  for (const cell of [9, 0, 1, 20, 24, -1, 1e9]) reject(g, 0, JSON.stringify({ type: "turn", cell }), ErrIllegal);
  for (const raw of ['{"type":"turn"}', '{"type":"turn","cell":null}', '{"type":"turn","cell":"3"}', '{"type":"turn","cell":1.5}', '{"type":"turn","cell":[3]}', '{"type":"turn","cell":true}', '{"cell":3}', '{"type":3,"cell":3}',
    '{"type":"","cell":3}', '{"type":"drop","cell":3}', '{"type":"turn","col":3}', "[]", "null", '"turn"', "", "{", '{"type":"turn","cell":3}x']) reject(g, 0, raw, ErrBadAction);
  for (const seat of [1, -1, 2, 99]) reject(g, seat, '{"type":"turn","cell":3}', ErrNotYourTurn);
  assert.equal(evTypes(turn(g, 8)), "turn,pair");
});

test("a pattern under a folded cloth is in no view, no event and no list, whatever happens", () => {
  let looks = 0;
  for (let seats = 1; seats <= 6; seats++) {
    for (let n = 0; n < 25; n++) {
      const g = fresh(seats, n % 2 === 0, n * 31 + seats);
      const r = new Splitmix(n);
      while (g.result() === null) {
        // The same table with everything under the folded cloths exchanged, also for patterns that are not in this game at all:
        // nobody may be able to tell the two apart.
        const other = JSON.parse(snap(g)) as PairsState;
        const free = hiddenOf(g).filter((i) => g.s.open.every((o) => g.s.cards[o] !== g.s.cards[i]));
        const used = new Set(g.s.cards);
        const spare = Array.from({ length: PATTERNS }, (_, i) => i).filter((p) => !used.has(p));
        const names = new Map<number, number>();
        for (const p of new Set(free.map((i) => g.s.cards[i]!))) names.set(p, spare.length > 0 && r.intn(2) === 0 ? spare.splice(r.intn(spare.length), 1)[0]! : p);
        const values = free.map((i) => names.get(g.s.cards[i]!)!);
        for (let i = values.length - 1; i > 0; i--) { const j = r.intn(i + 1); [values[i], values[j]] = [values[j]!, values[i]!]; }
        free.forEach((i, k) => { other.cards[i] = values[k]!; });
        const twin = restorePairs(JSON.stringify(other), new Splitmix(9)) as PairsGame;
        for (let seat = -1; seat < seats; seat++) {
          assert.ok(viewJSON(g, seat) === viewJSON(twin, seat), `seat ${seat} of ${seats} can tell what is hidden`);
          const v = g.view(seat);
          (v.cards as number[]).forEach((p, i) => assert.equal(p, g.s.found[i] !== -1 || g.s.open.includes(i) ? g.s.cards[i] : -1));
          for (const m of v.legal as object[]) assert.deepEqual(Object.keys(m), ["type", "cell"]);
        }
        const before = hiddenOf(g);
        const ev = step(g);
        for (const e of ev) {
          const d = (e.data ?? {}) as Record<string, unknown>;
          if (e.type === "turn") assert.ok(before.includes(d.cell as number) && d.card === g.s.cards[d.cell as number]);
          else if (e.type === "pair") assert.ok((d.cells as number[]).every((i) => g.s.cards[i] === d.card));
          else if (e.type === "gameOver") assert.deepEqual(Object.keys(d), ["ranks"]);
          else assert.deepEqual(Object.keys(d), ["cells"], e.type); // miss, fold, draught: only the places
        }
        looks++;
      }
    }
  }
  assert.ok(looks > 3000, `${looks}`);
});

test("a computer player knows only what was shown: exchanging what it has not seen or has forgotten changes nothing it does", () => {
  let steps = 0;
  for (let n = 0; n < 60; n++) {
    const g = fresh(1 + (n % 6), true, n);
    const r = new Splitmix(n + 7);
    while (g.result() === null) {
      if (!g.settling()) {
        const seat = g.turn();
        const mate = g.s.open.map((o) => g.s.cards[o]);
        const free = hiddenOf(g).filter((i) => !g.s.mind[seat]!.includes(i) && !g.s.mind[seat]!.some((m) => g.s.cards[m] === g.s.cards[i]) && !mate.includes(g.s.cards[i]));
        const values = free.map((i) => g.s.cards[i]!);
        for (let i = values.length - 1; i > 0; i--) { const j = r.intn(i + 1); [values[i], values[j]] = [values[j]!, values[i]!]; }
        const other = JSON.parse(snap(g)) as PairsState;
        free.forEach((i, k) => { other.cards[i] = values[k]!; });
        const twin = restorePairs(JSON.stringify(other), null) as PairsGame;
        setRNG(g, new Splitmix(steps));
        setRNG(twin, new Splitmix(steps));
        assert.equal(g.auto(seat), twin.auto(seat));
        assert.ok(g.s.mind.every((m) => m.every((i) => g.s.seen[i])), "nobody remembers what was never shown");
        steps++;
      }
      step(g);
    }
  }
  assert.ok(steps > 1500, `${steps}`);
});

test("the draught: after three misses in a row two folded cloths change places before everybody's eyes", () => {
  const g = tidy(3);
  for (const [a, b] of [[0, 2], [4, 6]] as const) assert.equal(evTypes(miss(g, a, b)), "fold");
  assert.equal(g.view(0).misses, 2);
  turn(g, 8);
  turn(g, 10);
  const was = JSON.parse(snap(g)) as PairsState;
  const ev = g.settle();
  assert.equal(evTypes(ev), "fold,draught");
  const [a, b] = (ev[1]!.data as { cells: number[] }).cells as [number, number];
  assert.ok(a < b && Object.keys(ev[1]!.data as object).length === 1 && ev[1]!.seat === -1, "only the places are told, in their order on the tray");
  const want = was.cards.slice();
  [want[a], want[b]] = [want[b]!, want[a]!];
  const seen = was.seen.slice();
  [seen[a], seen[b]] = [seen[b]!, seen[a]!];
  assert.deepEqual([g.s.cards, g.s.seen, g.view(0).misses, g.turn()], [want, seen, 0, 0]);
  // a pair in between begins the count anew
  miss(g, 0, 2);
  const h = tidy(1);
  miss(h, 0, 2);
  miss(h, 0, 2);
  pair(h, 5);
  assert.equal(h.view(0).misses, 0);
  assert.ok(evTypes(miss(h, 0, 2)) === "fold" && evTypes(miss(h, 0, 2)) === "fold" && evTypes(miss(h, 0, 2)) === "fold,draught", "also for somebody who plays alone");
  // the plain rules have none
  const p = tidy(2, false);
  for (let i = 0; i < 9; i++) assert.equal(evTypes(miss(p, 0, 2)), "fold");
  assert.ok(!("misses" in p.view(0)));
});

test("a draught takes any two folded cloths, also two of the same pattern: it tells nothing", () => {
  const count = new Map<string, number>();
  let same = 0;
  const rounds = 6000;
  for (let n = 0; n < rounds; n++) {
    const g = tidy(2);
    for (let i = 3; i < 10; i++) { const c = [2 * i, 2 * i + 1]; for (const k of c) { g.s.found[k] = 0; g.s.seen[k] = true; } g.s.piles[0]!.push(i); }
    g.s.tries[0] = 7;
    g.s.misses = 2;
    setRNG(g, new Splitmix(n));
    const cells = (miss(g, 0, 2)[1]!.data as { cells: number[] }).cells;
    count.set(cells.join(), (count.get(cells.join()) ?? 0) + 1);
    if (cells[0]! >> 1 === cells[1]! >> 1) same++;
  }
  assert.equal(count.size, 15, "every two of the six that are left");
  for (const [k, c] of count) assert.ok(Math.abs(c - rounds / 15) < 100, `${k}: ${c}`);
  assert.ok(Math.abs(same - rounds / 5) < 150, `${same}`);
});

test("all found: most pairs win, the same number shares the place, and everybody alike is a draw", () => {
  const share = (seats: number, counts: number[]): PairsGame => {
    const g = tidy(seats);
    let n = 0;
    counts.forEach((c, seat) => { for (let i = 0; i < c; i++) { g.s.turn = seat; pair(g, n++); } });
    return g;
  };
  let g = share(2, [6, 4]);
  assert.deepEqual(g.result(), { winner: 0, ranks: [0, 1], scores: [6, 4], places: [1, 2], winners: [0] });
  assert.ok(g.turn() === -1 && g.view(1).phase === "over" && (g.view(1).legal as unknown[]).length === 0 && !(g.view(0).cards as number[]).includes(-1));
  reject(g, 0, '{"type":"turn","cell":0}', ErrOver);
  assert.deepEqual([g.auto(0), g.settle(), g.forfeit(0), g.settling()], [null, [], [], false]);
  g = share(2, [5, 5]);
  assert.deepEqual(g.result(), { winner: -1, ranks: [0, 1], scores: [5, 5], places: [1, 1], winners: [] });
  g = share(4, [2, 4, 2, 4]);
  assert.deepEqual(g.result(), { winner: 1, ranks: [1, 3, 0, 2], scores: [2, 4, 2, 4], places: [3, 1, 3, 1], winners: [1, 3] });
  g = share(6, [2, 2, 2, 2, 2, 2]);
  assert.deepEqual([g.result()!.winners, g.result()!.places], [[], [1, 1, 1, 1, 1, 1]]);
  // alone: the number of tries is what counts
  g = tidy(1);
  miss(g, 0, 2);
  for (let n = 0; n < 10; n++) pair(g, n);
  assert.deepEqual([g.result(), (g.view(0).players as { tries: number }[])[0]!.tries], [{ winner: 0, ranks: [0], scores: [10], places: [1], winners: [0] }, 11]);
});

test("whoever leaves keeps the pairs, the others play on; who left stands behind everybody who stayed", () => {
  // while one is turned: it folds back, the next one has the turn
  let g = tidy(3);
  pair(g, 0);
  pair(g, 1);
  turn(g, 8);
  assert.deepEqual(g.forfeit(0), [{ type: "forfeit", seat: 0 }, { type: "fold", seat: 0, data: { cells: [8] } }]);
  assert.deepEqual([g.turn(), g.s.open, (g.view(1).cards as number[])[8], (g.view(1).players as { pile: number[] }[])[0]!.pile], [1, [], -1, [0, 1]]);
  pair(g, 2);
  assert.deepEqual(g.forfeit(0), [], "only once");
  // another one leaves while two that differ lie open: they stay open for their time
  turn(g, 8);
  turn(g, 10);
  g.forfeit(2);
  assert.deepEqual(g.result(), { winner: 1, ranks: [1, 0, 2], scores: [2, 1, 0], places: [2, 1, 3], winners: [1] }, "the last one at the table has won, also with fewer pairs");
  assert.ok(g.s.open.length === 0 && (g.view(1).cards as number[])[8] === -1, "what was not found stays folded for good");
  // the one who turned them leaves: they fold at once, and the third miss still brings its draught
  g = tidy(4);
  miss(g, 0, 2);
  miss(g, 0, 2);
  turn(g, 8);
  turn(g, 10);
  assert.equal(evTypes(g.forfeit(2)), "forfeit,fold,draught");
  assert.ok(g.turn() === 3 && !g.settling() && g.s.misses === 0);
  turn(g, 8);
  turn(g, hiddenOf(g).find((i) => g.s.cards[i] !== g.s.cards[8])!);
  assert.equal(evTypes(g.forfeit(0)), "forfeit");
  assert.ok(g.settling() && g.turn() === 3);
  g.settle();
  assert.equal(g.turn(), 1);
  // two people and one goes; one alone and gives up
  g = tidy(2);
  g.forfeit(0);
  assert.deepEqual(g.result(), { winner: 1, ranks: [1, 0], scores: [0, 0], places: [2, 1], winners: [1] });
  g = tidy(1);
  pair(g, 0);
  assert.equal(evTypes(g.forfeit(0)), "forfeit,gameOver");
  assert.deepEqual(g.result(), { winner: -1, ranks: [0], scores: [1], places: [1], winners: [] });
  for (const seat of [-1, 7, 0.5]) assert.deepEqual(tidy(2).forfeit(seat), []);
});

test("a snapshot goes on exactly where it was, in every phase", () => {
  for (let seats = 1; seats <= 6; seats++) {
    const phases = new Set<string>();
    const g = fresh(seats, true, seats);
    for (let n = 0; ; n++) { // another chance at every step: with always the same one the players would go round in circles
      assert.ok(n < 2000, "the game ends");
      phases.add(g.view(0).phase as string);
      const c = restorePairs(snap(g), new Splitmix(n)) as PairsGame;
      assert.equal(snap(c), snap(g));
      for (let seat = -1; seat < seats; seat++) assert.equal(viewJSON(c, seat), viewJSON(g, seat));
      if (g.result() !== null) break;
      setRNG(g, new Splitmix(n));
      assert.deepEqual(step(g), step(c));
      assert.equal(snap(c), snap(g));
    }
    assert.deepEqual([...phases].sort(), ["look", "one", "over", "two"]);
  }
});

test("a snapshot that does not fit together is refused", () => {
  const g = tidy(3);
  pair(g, 0);
  turn(g, 8);
  turn(g, 10);
  const good = snap(g);
  restorePairs(good, null);
  const bad = (what: string, change: (s: any) => void, from = good): void => {
    const s = JSON.parse(from);
    change(s);
    assert.throws(() => restorePairs(JSON.stringify(s), null), /invalid state/, what);
  };
  for (const key of Object.keys(JSON.parse(good))) {
    bad(`without ${key}`, (s) => { delete s[key]; });
    for (const x of [null, "x", {}, [], -5, 1.5, [null], [[1]], [1, 1], 99]) if (!(key === "open" && JSON.stringify(x) === "[]")) bad(`${key} = ${JSON.stringify(x)}`, (s) => { s[key] = x; });
  }
  bad("three of one pattern", (s) => { s.cards[4] = 0; });
  bad("an unknown pattern", (s) => { s.cards[4] = s.cards[5] = PATTERNS; });
  bad("one half of a pair found", (s) => { s.found[4] = 0; });
  bad("found by nobody at the table", (s) => { s.found[0] = s.found[1] = 3; });
  bad("found and not on the pile", (s) => { s.piles[0] = []; });
  bad("on the pile and not found", (s) => { s.piles[1] = [5]; });
  bad("twice on the pile", (s) => { s.piles[0] = [0, 0]; });
  bad("three lie open", (s) => { s.open.push(12); s.seen[12] = true; });
  bad("one lies open twice", (s) => { s.open = [8, 8]; });
  bad("a found one lies open", (s) => { s.open = [0, 8]; });
  bad("two that belong together lie open", (s) => { s.open = [8, 9]; s.seen[9] = true; });
  bad("open but never seen", (s) => { s.seen[8] = false; });
  bad("a memory of what was never shown", (s) => { s.mind[1] = [15]; });
  bad("a memory of what is gone", (s) => { s.mind[1] = [0]; });
  bad("three misses without a draught", (s) => { s.misses = CALM; });
  bad("a draught in the plain rules", (s) => { s.twist = false; s.misses = 1; });
  bad("fewer tries than pairs", (s) => { s.tries[0] = 0; });
  bad("the turn of somebody who left", (s) => { s.out[0] = true; });
  bad("over too early", (s) => { s.over = true; s.open = []; s.result = { winner: 0, ranks: [0, 1, 2], scores: [1, 0, 0], places: [1, 2, 2], winners: [0] }; });
  bad("not over with one person left", (s) => { s.out = [false, true, true]; });
  bad("a result while it is on", (s) => { s.result = { winner: 0 }; });
  while (g.result() === null) step(g);
  const done = snap(g);
  restorePairs(done, null);
  bad("over and not over", (s) => { s.over = false; }, done);
  bad("another winner", (s) => { s.result.winner = (s.result.winner + 2) % 3; }, done);
  bad("no result", (s) => { delete s.result; }, done);
  for (const raw of ["", "{", "null", "3", "[]", "{}"]) assert.throws(() => restorePairs(raw, null));
});

test("computer players remember like a person: better than chance, worse than perfect, and at a time-out it is any cloth", () => {
  const alone = (how: (g: PairsGame) => string): number => {
    let tries = 0;
    for (let n = 0; n < 300; n++) {
      const g = fresh(1, false, n);
      while (g.result() === null) { if (g.settling()) g.settle(); else apply(g, 0, how(g)); }
      tries += g.s.tries[0]!;
    }
    return tries / 300;
  };
  const mean = alone((g) => g.auto(0)!);
  const perfect = alone((g) => { g.s.mind[0] = g.s.seen.flatMap((x, i) => (x && g.s.found[i] === -1 ? [i] : [])); return g.auto(0)!; });
  const chance = alone((g) => g.auto(0, true)!);
  console.log(`pairs: a computer player needs ${mean.toFixed(1)} tries for ten pairs, a perfect memory ${perfect.toFixed(1)}, chance ${chance.toFixed(1)}`);
  assert.ok(mean > perfect + 1.5 && mean < chance / 2, `${perfect} ${mean} ${chance}`);
  // late: every folded cloth equally often, whatever is remembered
  const g = tidy(2);
  miss(g, 0, 2);
  miss(g, 1, 4);
  g.s.mind = [[0, 1, 2, 4], [0, 1, 2, 4]];
  const hit = new Array<number>(20).fill(0);
  setRNG(g, new Splitmix(5));
  for (let n = 0; n < 8000; n++) hit[JSON.parse(g.auto(0, true)!).cell]!++;
  assert.ok(hit.every((x) => x > 300 && x < 500), `${hit}`);
  assert.deepEqual([JSON.parse(g.auto(0)!).cell, g.auto(1)], [0, null], "in its own turn it takes the two it knows");
  turn(g, 0);
  assert.equal(JSON.parse(g.auto(0)!).cell, 1);
});

test("a misbehaving source of chance does no harm", () => {
  for (const intn of [() => 0, () => -7, () => 1e9, () => Number.NaN, (n: number) => n]) {
    const g = newPairs(4, { intn }) as PairsGame;
    for (let i = 0; i < 400 && g.result() === null; i++) step(g);
    restorePairs(snap(g), null);
  }
  assert.ok(new Script().intn(3) === 0);
});

test("whole games: they always end, the pairs add up, nothing is lost", () => {
  let worst = 0, sum = 0, steps = 0;
  for (let seats = 1; seats <= 6; seats++) {
    for (const twist of [true, false]) {
      simulate("pairs", seats, 150, 1500, (gm) => {
        const g = gm as PairsGame;
        const pairs = g.s.piles.flat();
        assert.equal(new Set(pairs).size, pairs.length);
        assert.equal(pairs.length * 2 + g.s.found.filter((x) => x === -1).length, sizeOf(seats));
        assert.ok(g.s.open.length <= 2 && g.s.misses < CALM);
        if (g.s.over && !g.s.out.includes(true)) assert.equal(g.result()!.scores!.reduce((a, b) => a + b, 0), sizeOf(seats) / 2);
      }, (g) => { if (g.result() === null && !g.settling?.()) legalAccepted(g, "pairs", g.turn()); }, twist);
    }
    const g = fresh(seats);
    while (g.result() === null) {
      if (!g.settling()) { const at = performance.now(); g.auto(g.turn()); const ms = performance.now() - at; worst = Math.max(worst, ms); sum += ms; steps++; }
      step(g);
    }
  }
  console.log(`pairs: a computer move takes ${(sum / steps).toFixed(3)} ms, at most ${worst.toFixed(2)} ms`);
  assert.ok(sum / steps < 1, "cheap");
});
