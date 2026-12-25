import { test } from "node:test";
import assert from "node:assert/strict";
import { Kinds, newGame, restoreGame } from "../src/games/index.ts";
import { Splitmix, hostile, midGame, setRNG, snap, step, tryApply, viewJSON, viewMap } from "./gamehelp.ts";

// The shared helpers (splitmix and script RNGs, simulate, hostile, inLegal, legalAccepted, ...)
// live in gamehelp.ts. The engine-specific tests are in ludo/vannam.test.ts.

test("TestNewAndKinds", () => {
  for (const k of Kinds) {
    for (let s = k.minSeats; s <= k.maxSeats; s++) {
      const g = newGame(k.id, s, new Splitmix(1));
      assert.ok(g.turn() === 0 && g.result() === null, `${k.id}/${s}`);
      assert.throws(() => newGame(k.id, k.maxSeats + 1, new Splitmix(1)), "too many seats accepted");
      for (let seat = -1; seat < s; seat++) {
        const m = viewMap(g, seat);
        for (const key of ["kind", "turn", "phase", "seat", "players", "legal", "result"]) {
          assert.ok(key in m, `${k.id} view missing "${key}"`);
        }
        assert.ok(m["kind"] === k.id && m["seat"] === seat, `${k.id} view header wrong`);
        for (const p of m["players"] as Record<string, unknown>[]) {
          assert.ok("out" in p, `${k.id} player without out`);
        }
      }
    }
  }
  assert.throws(() => newGame("chess", 2, null), "unknown kind accepted");
  assert.throws(() => restoreGame("chess", "", null), "unknown kind restored");
});

// A restored game is indistinguishable, also after more play.
test("TestSnapshotRestore", () => {
  for (const k of Kinds) {
    for (const seats of [k.minSeats, k.maxSeats]) {
      for (const n of [0, 1, 37, 150]) {
        const g = midGame(k.id, seats, n, n + seats);
        const b = snap(g);
        const r = restoreGame(k.id, b, new Splitmix(5));
        assert.ok(b === snap(r), `${k.id}: snapshot differs after restore`);
        for (let s = -1; s < seats; s++) {
          assert.ok(viewJSON(g, s) === viewJSON(r, s), `${k.id}: view differs for seat ${s}`);
        }
        // continue both with identical dice
        setRNG(g, new Splitmix(777));
        setRNG(r, new Splitmix(777));
        for (let i = 0; i < 60 && g.result() === null; i++) {
          if (g.settling?.()) {
            assert.ok(JSON.stringify(g.settle!()) === JSON.stringify(r.settle!()) && snap(g) === snap(r), `${k.id}: diverged when the table settled`);
            continue;
          }
          const seat = g.turn();
          const a = g.auto(seat);
          const c = r.auto(seat);
          assert.equal(a, c, `${k.id}: auto differs ${a} vs ${c}`);
          const x1 = tryApply(g, seat, a);
          const x2 = tryApply(r, seat, c);
          assert.ok(x1.err === null && x2.err === null, `${k.id}: ${x1.err?.code} ${x2.err?.code}`);
          assert.ok(JSON.stringify(x1.ev) === JSON.stringify(x2.ev) && snap(g) === snap(r), `${k.id}: diverged after restore`);
        }
      }
    }
  }
});

// Corrupted snapshots are rejected or yield a game that cannot crash.
test("TestRestoreHostile", () => {
  for (const k of Kinds) {
    const g = midGame(k.id, k.maxSeats, 80, 3);
    const b = snap(g);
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
      let x;
      try {
        x = restoreGame(k.id, c, new Splitmix(1));
      } catch (e) {
        assert.ok(e instanceof Error && !(e instanceof TypeError) && !(e instanceof RangeError), `${k.id}: restore leaked ${String(e)}`);
        rejected++;
        continue;
      }
      accepted++;
      for (let s = -1; s < k.maxSeats; s++) viewJSON(x, s);
      for (let j = 0; j < 20 && x.result() === null; j++) {
        if (x.settling?.()) x.settle!();
        else tryApply(x, x.turn(), x.auto(x.turn()));
        tryApply(x, r.intn(8) - 1, hostile(r));
      }
      x.forfeit(r.intn(8) - 1);
    }
    assert.ok(rejected > 0, `${k.id}: validation never rejected a corrupt snapshot`);
    console.log(`${k.id}: ${accepted} corrupt snapshots accepted (harmless), ${rejected} rejected`);
  }
  for (const bad of ["", "null", "[]", "{}", '{"seats":99}', '"x"']) {
    for (const k of Kinds) {
      assert.throws(() => restoreGame(k.id, bad, null), `${k.id} accepted ${JSON.stringify(bad)}`);
    }
  }
});

// Forfeiting any seat at any point never breaks the game.
test("TestForfeitAnywhere", () => {
  for (const k of Kinds) {
    for (let seats = k.minSeats; seats <= k.maxSeats; seats++) {
      for (let n = 0; n < 120; n += 7) {
        for (let who = 0; who < seats; who++) {
          const g = midGame(k.id, seats, n, n * 31 + who);
          if (g.result() !== null) continue;
          g.forfeit(who);
          for (let i = 0; i < 400 && g.result() === null; i++) {
            const seat = g.turn();
            assert.notEqual(seat, who, `${k.id}: turn still with forfeited seat`);
            if (g.settling?.()) {
              step(g);
              continue;
            }
            const a = g.auto(seat);
            assert.ok(a !== null, `${k.id}: no auto after forfeit`);
            const x = tryApply(g, seat, a);
            assert.ok(x.err === null, `${k.id}: ${x.err?.code} after forfeit`);
          }
          restoreGame(k.id, snap(g), null); // throws if the snapshot after forfeit is invalid
        }
      }
    }
  }
});

test("TestOnlyOneLeft", () => {
  for (const k of Kinds) {
    if (k.id === "words") continue; // whoever stays there may go on guessing
    const g = newGame(k.id, 2, new Splitmix(1));
    g.forfeit(0);
    const r = g.result();
    assert.ok(r !== null && r.winner === 1 && r.ranks.length === 2 && r.ranks[1] === 0, `${k.id}: result after forfeit ${JSON.stringify(r)}`);
    assert.equal(g.forfeit(1).length, 0, `${k.id}: forfeit after end must be a no-op`);
  }
});

// Random hostile JSON from every seat; errors never change state.
test("TestHostileMidGame", () => {
  for (const k of Kinds) {
    for (const seats of [k.minSeats, k.maxSeats]) {
      const g = midGame(k.id, seats, 40, seats);
      const r = new Splitmix(seats * 31);
      for (let i = 0; i < 6000 && g.result() === null; i++) {
        const before = snap(g);
        const seat = r.intn(seats + 3) - 2;
        const x = tryApply(g, seat, hostile(r));
        if (x.err !== null && before !== snap(g)) assert.fail(`${k.id}: state changed on error ${x.err.code}`);
        if (i % 9 === 0 && g.result() === null) {
          step(g);
        }
      }
    }
  }
});

