// Nobody but a computer player is ever guessed for. The table of the service itself, with a clock that the test moves, goes through every
// way on which the service acts for a person who sits at Hushword: afterwards every word on the rows is one that this person sent, or
// belongs to a seat with a computer player.
import { test } from "node:test";
import assert from "node:assert/strict";
import { DAY, Table, cryptoRNG, plain, type App } from "./roomhelp.ts";
import { Splitmix } from "./gamehelp.ts";

const games: [string, App, boolean][] = [["the one word", "one", false], ["four words, all at once, as older apps know them", "atOnce", true], ["four words, one after the other", "turns", true]];
/** The ways on which the service acts for somebody who does nothing. The first one plays, the last one is silent. */
const ways: [string, (t: Table) => void, { clock?: number; bots?: number }?][] = [
  ["the time is up once", (t) => t.pass(20_000)],
  ["the time is up again and again", (t) => t.pass(600_000)],
  ["the first one plays on, the other one never answers", (t) => { for (let i = 0; i < 6; i++) { t.pass(17_500); t.guess(t.people[0]!, i); t.check(); } }],
  ["the phone is away", (t) => { const p = t.people.at(-1)!; t.h.off.add(p); t.rooms.presence(p); t.pass(400_000); t.h.off.delete(p); t.rooms.presence(p); t.pass(60_000); }],
  ["the host lets the table go on after a day", (t) => {
    const [a, b] = t.people as [string, string];
    t.pass(10_000); // the count-in
    assert.ok(t.guess(a, 0));
    if (t.room.game.turn() === 0) t.op(a, "action", { action: { type: "stop" } }); // all at once: whoever still guesses waits for nobody
    t.pass(DAY + 1000);
    assert.equal(t.rooms.get(a, t.id).canPlayFor, true);
    t.op(a, "playFor");
    t.check();
    assert.ok(b);
  }, { clock: 0 }],
  ["a plan stands for the person in an old snapshot", (t) => { t.restart((s) => { if (s.plans) s.plans = s.plans.map(() => "crane"); }); t.pass(120_000); }],
  ["the service starts anew in the middle", (t) => { t.pass(9_000); t.restart(); t.pass(120_000); }],
  ["the alarm comes an hour late", (t) => t.pass(3_600_000, true)],
  ["a computer player sits there too", (t) => t.pass(900_000), { bots: 1 }],
  ["back at the table, and silent again", (t) => { t.pass(200_000); for (const p of t.people) t.may(p, "back"); t.pass(200_000); }],
];

for (const [game, app, four] of games) for (const [way, go, o] of ways) {
  test(`${game}: ${way}: no word that nobody typed`, () => {
    const t = new Table(["first", "second"].map((x) => `${x}-account`), app, o?.bots ?? 0, o?.clock ?? 15, four);
    t.start();
    go(t);
    t.check();
    assert.ok(!t.words().some(([seat]) => !t.room.seats[seat].bot && t.room.seats[seat].account === "second-account"), "the silent one has no word");
  });
}

test("alone with a timer from an older app, away for an hour: no word", () => {
  for (const app of ["one", "atOnce", "turns"] as App[]) {
    const t = new Table(["first-account"], app, 0, 15);
    t.start();
    t.pass(3_600_000);
    assert.deepEqual(t.words(), []);
  }
});

test("whatever people do at any table, in any order: rows carry only their own words and those of computer players, and no table acts without end", () => {
  const seen = { missed: 0, playFor: 0, resting: 0, plans: 0, bots: 0, own: 0, done: 0 };
  for (let m = 0; m < 260; m++) {
    const r = new Splitmix(m * 101 + 7);
    cryptoRNG.intn = (n: number) => r.intn(n);
    const n = 1 + r.intn(4);
    const people = Array.from({ length: n }, (_, i) => `person-${i}`);
    const kinds: App[] = ["one", "atOnce", "turns"];
    const all = kinds[r.intn(3)]!;
    const t = new Table(people, people.map(() => (r.intn(6) === 0 ? kinds[r.intn(3)]! : all)), r.intn(3), [0, 10, 15, 15, 30, 60][r.intn(6)]!, r.intn(5) > 0);
    if (r.intn(4) === 0) t.may(people[0]!, "set", { twist: false });
    t.start();
    for (let i = 0; i < 90 && t.room; i++) {
      const who = people[r.intn(n)]!;
      const what = r.intn(20);
      if (what < 7) { if (t.room.seats.some((s: any) => s.account === who && !s.left) && t.guess(who, r.intn(900))) seen.own++; }
      else if (what < 11) t.pass(500 + r.intn(40_000));
      else if (what === 11) t.may(who, "back");
      else if (what === 12) { t.h.off.has(who) ? t.h.off.delete(who) : t.h.off.add(who); t.rooms.presence(who); }
      else if (what === 13) { t.h.away.has(who) ? t.h.away.delete(who) : t.h.away.add(who); t.rooms.seen(who, [t.id]); }
      else if (what === 14) { // hours or a whole day; after that the host may let the table go on, and often does
        t.pass(r.intn(3) ? DAY + 1000 : 7_000_000, r.intn(2) === 0);
        if (r.intn(3) && t.may(t.room.host, "playFor")) seen.playFor++;
      }
      else if (what === 15) { if (t.may(people.find((p) => t.room.host === p)!, "playFor")) seen.playFor++; }
      else if (what === 16) t.may(who, "action", { action: { type: "lamp", cloth: t.room.game?.s?.at ?? 0 } });
      else if (what === 17) t.restart(r.intn(2) ? (s) => { if (s.plans && !s.over) { s.plans = s.plans.map(() => plain[5]![r.intn(900)]); seen.plans++; } } : undefined);
      else if (what === 18 && r.intn(5) === 0) t.may(who, r.intn(3) ? "action" : "leave", { action: { type: "stop" } });
      else t.may(who, "nudge");
      if (!t.room) break;
      t.check();
      if (t.room.seats.some((s: any) => s.missed)) seen.missed++;
      if (t.rooms.view(t.room, who).resting) seen.resting++;
      if (t.words().some(([seat]) => t.room.seats[seat].bot)) seen.bots++;
      if (t.room.status === "done") { seen.done++; if (!t.may(t.room.host, "rematch") || !t.may(t.room.host, "start")) break; t.sent.clear(); }
    }
  }
  assert.ok(seen.missed > 200 && seen.playFor > 5 && seen.resting > 50 && seen.plans > 50 && seen.bots > 200 && seen.own > 500 && seen.done > 20, `every way was gone: ${JSON.stringify(seen)}`);
});
