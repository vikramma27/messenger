// The shots by which the phone's simulation is compared with the service's: made here, by the service's own code, and kept in
// carrom-shots.json. The app's test (RosewoodSimTest) plays them all and must come to the same numbers, bit for bit.
// To write the file anew after a change of the simulation:  node cloud/test/carromshots.ts
import { readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { BASE, LONGEST, REACH, WIDEST, newCarrom, onBoard, rose, type CarromGame } from "../src/games/carrom.ts";
import { COINS, simulate, type Shot } from "../src/games/carromsim.ts";
import { Splitmix } from "./gamehelp.ts";

export const SHOTS = join(dirname(fileURLToPath(import.meta.url)), "carrom-shots.json");

/** One line of the file: the shot, and what the service made of it. */
interface Line {
  name: string;
  xy: number[];
  on: string;
  shot: number[]; // x, y, dx, dy, power, powder (1 or 0)
  end: number[];
  left: string;
  fell: number[];
  first: number;
  steps: number;
  /** All places of all discs after every step, to the last bit, in one number. */
  sum: string;
}

const bits = (on: readonly boolean[]): string => on.map((x) => (x ? "1" : "0")).join("");

/** Every place of every disc after every step: the 64 bits of each number go into one of 32 (FNV-1a over words). */
export function played(name: string, s: Shot): Line {
  const words = new DataView(new ArrayBuffer(8));
  let h = 0x811c9dc5 | 0;
  const add = (v: number): void => {
    words.setFloat64(0, v + 0); // no zero with a sign
    h = Math.imul(h ^ words.getInt32(0), 16777619);
    h = Math.imul(h ^ words.getInt32(4), 16777619);
  };
  const r = simulate(s, (x, y) => {
    for (let i = 0; i < x.length; i++) {
      add(x[i]!);
      add(y[i]!);
    }
  });
  return {
    name, xy: [...s.xy], on: bits(s.on), shot: [s.x, s.y, s.dx, s.dy, s.power, s.powder ? 1 : 0],
    end: r.xy, left: bits(r.on), fell: r.fell, first: r.first, steps: r.steps, sum: (h >>> 0).toString(16).padStart(8, "0"),
  };
}

export function shots(): Line[] {
  const out: Line[] = [];
  const all = new Array<boolean>(COINS).fill(true);
  const from = (side: number, place: number, dx: number, dy: number, power: number, powder = false): Omit<Shot, "xy" | "on"> => {
    const [x, y] = onBoard(side, place, -BASE);
    const [ax, ay] = onBoard(side, dx, dy);
    return { x, y, dx: ax, dy: ay, power, powder };
  };
  // The opening rose from all four sides, soft and hard, straight and as wide as allowed, plain and with powder.
  for (const side of [0, 1, 2, 3]) for (const power of [1, 45, 100]) out.push(played(`rose side ${side} power ${power}`, { xy: rose(side * 7), on: all, ...from(side, 900 * side - 1200, 1200 - 900 * side, BASE, power) }));
  for (const [place, dx] of [[-REACH, WIDEST], [REACH, -WIDEST], [-REACH, 0], [REACH, 1]] as const) out.push(played(`edge ${place} ${dx}`, { xy: rose(11), on: all, ...from(0, place, dx, 1, 80) }));
  for (const power of [30, 70, 100]) out.push(played(`powder ${power}`, { xy: rose(3), on: all, ...from(2, 500, -500, BASE, power, true) }));
  // An empty board, one coin, and the striker into a pocket by itself.
  const none = new Array<boolean>(COINS).fill(false);
  const empty = new Array<number>(2 * COINS).fill(0);
  out.push(played("nothing on the board", { xy: empty, on: none, ...from(0, 0, 7, 9, 100, true) }));
  out.push(played("the striker into the corner", { xy: empty, on: none, ...from(0, 0, 34775, 60035, 60) }));
  const one = [...empty];
  one[2] = 32000;
  one[3] = -32000;
  out.push(played("one coin before the pocket", { xy: one, on: none.map((_, i) => i === 1), ...from(0, 0, 32000, 57260, 40) }));
  // A striker that stands in a coin (the whole line was blocked), and two coins in each other by a hair.
  const tight = [...empty];
  tight[2] = 100;
  tight[3] = BASE - 1000;
  tight[4] = 100;
  tight[5] = BASE - 1000 - 3179;
  out.push(played("the striker in a coin", { xy: tight, on: none.map((_, i) => i === 1 || i === 2), ...from(0, 0, 0, 1, 50) }));
  // Four whole games as they are really played, one shot in three of each.
  for (const [seats, seed] of [[2, 21], [3, 22], [4, 23], [2, 24]] as const) {
    const g = newCarrom(seats, new Splitmix(seed)) as CarromGame;
    for (let k = 0; g.result() === null; k++) {
      const seat = g.turn();
      const raw = g.auto(seat)!;
      if (k % 3 === 0) {
        const a = JSON.parse(raw) as { place: number; dx: number; dy: number; power: number; powder?: boolean };
        out.push(played(`game ${seed} shot ${k}`, { xy: [...g.s.xy], on: g.s.at.map((x) => x === -1), ...from(seats === 2 ? 2 * seat : seat, a.place, a.dx, a.dy, a.power, a.powder ?? false) }));
      }
      g.apply(seat, raw);
    }
  }
  // Any place, any direction, any strength.
  const r = new Splitmix(77);
  let g = newCarrom(4, r) as CarromGame;
  for (let k = 0; k < 24; k++) {
    const dy = 1 + r.intn(LONGEST);
    const shot = { xy: [...g.s.xy], on: g.s.at.map((x) => x === -1), ...from(r.intn(4), r.intn(2 * REACH + 1) - REACH, r.intn(2 * WIDEST * dy + 1) - WIDEST * dy, dy, 1 + r.intn(100), r.intn(3) === 0) };
    out.push(played(`any ${k}`, shot));
    if (g.result() !== null) g = newCarrom(4, r) as CarromGame;
    g.apply(g.turn(), g.auto(g.turn()));
  }
  return out;
}

export const written = (list: Line[]): string => `[\n${list.map((x) => JSON.stringify(x)).join(",\n")}\n]\n`;
export const kept = (): string => readFileSync(SHOTS, "utf8").replaceAll("\r\n", "\n");

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  const list = shots();
  writeFileSync(SHOTS, written(list));
  console.log(`${list.length} shots written`);
}
