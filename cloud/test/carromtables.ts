// Writes tables of Rosewood as the service really sends them, one for each thing that can happen: the phone's tests draw them,
// touch them and measure by them how long an answer takes to be seen. Run after a change of the rules: node cloud/test/carromtables.ts
import { readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { type CarromGame, newCarrom } from "../src/games/carrom.ts";
import { Splitmix } from "./gamehelp.ts";
import type { GameEvent } from "../src/games/types.ts";

const FILE = join(dirname(fileURLToPath(import.meta.url)), "carrom-tables.json");
interface Sheet { name: string; seed: number; seats: number; you: number; done: boolean; shown: number; before: unknown; view: unknown; events: GameEvent[] }
type Moment = { ev: GameEvent[]; g: CarromGame; seat: number; seats: number };
const has = (m: Moment, type: string, why?: string): boolean => m.ev.some((e) => e.type === type && (why === undefined || (e.data as { why?: string } | undefined)?.why === why));
const fell = (m: Moment): number => m.ev.filter((e) => e.type === "pocket").length;
const runOf = (m: Moment): number => (m.ev.find((e) => e.type === "run")?.data as { count: number } | undefined)?.count ?? 0;
const inNets = (m: Moment): number => m.g.s.at.filter((a) => a !== -1).length;

/** What is looked for: how many sit there, from whose place it is seen ("me": who shot; "next": who is on turn; or a seat), and when it is that. */
const WANTED: [string, number, "me" | "next" | "other" | number, (m: Moment) => boolean][] = [
  ["middle", 2, "next", (m) => has(m, "miss") === false && fell(m) === 0 && inNets(m) >= 7 && inNets(m) <= 10 && m.g.turn() === 0],
  ["far-side", 2, "next", (m) => fell(m) === 0 && inNets(m) >= 5 && m.g.turn() === 1],
  ["theirs", 2, "me", (m) => fell(m) === 0 && inNets(m) >= 4 && m.seat === 0],
  ["again", 2, "me", (m) => fell(m) === 1 && m.g.turn() === m.seat && m.seat === 0 && inNets(m) >= 4 && !has(m, "covered") && m.g.s.at[0] === -1],
  ["two-in", 2, "other", (m) => fell(m) >= 2 && !has(m, "foul") && m.seat === 1 && !has(m, "covered")],
  ["foul", 2, "other", (m) => has(m, "back", "fine") && m.seat === 1 && fell(m) >= 1],
  ["owes", 2, "me", (m) => has(m, "owes") && m.seat === 0],
  ["debt", 2, "me", (m) => has(m, "back", "debt") && m.seat === 0],
  ["queen", 2, "me", (m) => m.g.s.at[0] === 0 && !m.g.s.covered && m.seat === 0 && m.g.turn() === 0 && !m.g.s.over],
  ["covered", 2, "me", (m) => has(m, "covered") && m.seat === 0 && !m.g.s.over],
  ["covered-by-other", 2, "other", (m) => has(m, "covered") && m.seat === 1 && !m.g.s.over],
  ["uncovered", 2, "other", (m) => has(m, "back", "queen") && !has(m, "foul") && m.seat === 1],
  ["last", 2, "me", (m) => has(m, "back", "last") && m.seat === 0],
  ["run-2", 2, "me", (m) => runOf(m) === 2 && m.seat === 0 && !m.g.s.over && !has(m, "covered")],
  ["run-3-by-other", 2, "other", (m) => runOf(m) === 3 && m.seat === 1 && !m.g.s.over],
  ["run-5", 2, "me", (m) => runOf(m) >= 5 && m.seat === 0 && !m.g.s.over],
  ["powder", 2, "me", (m) => (m.ev[0]!.data as { powder: boolean }).powder && m.seat === 0 && inNets(m) >= 2],
  ["powder-by-other", 2, "other", (m) => (m.ev[0]!.data as { powder: boolean }).powder && m.seat === 1],
  ["won", 2, 0, (m) => m.g.s.over && m.g.s.result!.winner === 0],
  ["lost", 2, 0, (m) => m.g.s.over && m.g.s.result!.winner === 1],
  ["three", 3, "next", (m) => inNets(m) >= 6 && fell(m) === 0 && m.g.turn() === 0],
  ["four", 4, "next", (m) => inNets(m) >= 8 && m.g.turn() === 2 && m.seat !== 2 && m.g.s.covered],
  ["four-over", 4, 0, (m) => m.g.s.over],
];

/** [seeds]: where each was found the last time; without it every game is searched again. */
export function tables(seeds: Record<string, number> = {}): Sheet[] {
  const out: Sheet[] = [];
  const add = (name: string, g: CarromGame, you: number, before: unknown, events: GameEvent[], seed = 0): void => {
    out.push({ name, seed, seats: g.s.out.length, you, done: g.s.over, shown: events.length > 0 ? g.shown() : 0, before, view: g.view(you), events });
  };
  for (const seats of [2, 3, 4]) add(`start-${seats}`, newCarrom(seats, new Splitmix(seats)) as CarromGame, 0, null, []);
  for (const [name, seats, who, is] of WANTED) {
    let found = false;
    for (let seed = seeds[name] ?? 1; !found && seed < 4000; seed++) {
      const g = newCarrom(seats, new Splitmix(seed)) as CarromGame;
      while (!found && !g.s.over) {
        const seat = g.turn();
        const before = [0, 1, 2, 3].slice(0, seats).map((s) => g.view(s));
        const ev = g.apply(seat, g.auto(seat));
        if (!is({ ev, g, seat, seats })) continue;
        found = true;
        const you = who === "me" ? seat : who === "next" ? g.turn() : who === "other" ? (seat + 1) % seats : who;
        add(name, g, you, before[you], ev, seed);
      }
    }
    if (!found) throw new Error(`no game shows "${name}"`);
  }
  // Shots that touch nothing new: few are left, then none, and the points decide.
  const soft = JSON.stringify({ type: "shoot", place: 0, dx: 0, dy: 1, power: 1 });
  for (const seats of [2, 3]) {
    const g = newCarrom(seats, new Splitmix(9)) as CarromGame;
    if (seats === 3) while (g.s.at.filter((a) => a !== -1).length < 7) g.apply(g.turn(), g.auto(g.turn()));
    let before = g.view(0);
    let ev: GameEvent[] = [];
    while (g.left() > 4 || g.turn() !== 0) { before = g.view(0); ev = g.apply(g.turn(), shootFrom(g, soft)); }
    if (seats === 2) add("few-shots", g, 0, before, ev);
    while (!g.s.over) { before = g.view(0); ev = g.apply(g.turn(), shootFrom(g, soft)); }
    add(seats === 2 ? "draw" : "points", g, 0, before, ev);
  }
  const g = newCarrom(3, new Splitmix(5)) as CarromGame;
  while (g.turn() !== 1 || g.s.quiet > 3) g.apply(g.turn(), g.auto(g.turn()));
  const before = g.view(0);
  add("left", g, 0, before, g.forfeit(1));
  return out;
}
/** The soft shot from the first place that is free. */
function shootFrom(g: CarromGame, raw: string): string {
  const f = g.free(g.turn());
  return JSON.stringify({ ...JSON.parse(raw), place: f[0]! });
}

export const writtenTables = (list: Sheet[]): string => `[\n${list.map((x) => JSON.stringify(x)).join(",\n")}\n]\n`;
export const seedsOf = (text: string): Record<string, number> => Object.fromEntries((JSON.parse(text) as Sheet[]).map((x) => [x.name, x.seed]));
export const keptTables = (): string => readFileSync(FILE, "utf8").replaceAll("\r\n", "\n");

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  const list = tables();
  writeFileSync(FILE, writtenTables(list));
  console.log(list.map((x) => `${x.name} you ${x.you} shown ${x.shown} ${x.events.map((e) => e.type + ((e.data as { why?: string } | undefined)?.why ? ":" + (e.data as { why?: string }).why : "")).join(" ")}`).join("\n"));
}
