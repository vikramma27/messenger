// The authoritative rules engines. The server is the only place where a game
// state changes: clients send intentions and receive a view.
import { newBeads, restoreBeads } from "./beads.ts";
import { newCarrom, restoreCarrom } from "./carrom.ts";
import { newBoxes, restoreBoxes } from "./boxes.ts";
import { newLudo, restoreLudo } from "./ludo.ts";
import { newPairs, restorePairs } from "./pairs.ts";
import { newVannam, restoreVannam } from "./vannam.ts";
import { newWords, restoreWords } from "./words.ts";
import type { Game, Kind, RNG } from "./types.ts";

export * from "./types.ts";

export const Kinds: Kind[] = [
  { id: "ludo", minSeats: 2, maxSeats: 4, twist: true },
  { id: "words", minSeats: 1, maxSeats: 6, twist: true },
  { id: "beads", minSeats: 2, maxSeats: 2, twist: true },
  { id: "vannam", minSeats: 2, maxSeats: 6, twist: true },
  { id: "carrom", minSeats: 2, maxSeats: 4, twist: true },
  { id: "pairs", minSeats: 1, maxSeats: 6, twist: true },
  { id: "boxes", minSeats: 2, maxSeats: 4, twist: true },
];

/** Start a match. Throws a plain Error for a wrong seat count or an unknown kind. */
export function newGame(kind: string, seats: number, rng: RNG | null, twist = true): Game {
  for (const k of Kinds) {
    if (k.id === kind && (seats < k.minSeats || seats > k.maxSeats)) {
      throw new Error(`${kind} needs ${k.minSeats} to ${k.maxSeats} players`);
    }
  }
  switch (kind) {
    case "ludo":
      return newLudo(seats, rng, twist);
    case "words":
      return newWords(seats, rng, twist);
    case "beads":
      return newBeads(seats, rng, twist);
    case "vannam":
      return newVannam(seats, rng, twist);
    case "carrom":
      return newCarrom(seats, rng, twist);
    case "pairs":
      return newPairs(seats, rng, twist);
    case "boxes":
      return newBoxes(seats, rng, twist);
  }
  throw new Error(`unknown game "${kind}"`);
}

/** Resume a match from snapshot(). Throws on anything unreadable or inconsistent. */
export function restoreGame(kind: string, snapshot: string, rng: RNG | null): Game {
  switch (kind) {
    case "ludo":
      return restoreLudo(snapshot, rng);
    case "words":
      return restoreWords(snapshot, rng);
    case "beads":
      return restoreBeads(snapshot, rng);
    case "vannam":
      return restoreVannam(snapshot, rng);
    case "carrom":
      return restoreCarrom(snapshot, rng);
    case "pairs":
      return restorePairs(snapshot, rng);
    case "boxes":
      return restoreBoxes(snapshot, rng);
  }
  throw new Error(`unknown game "${kind}"`);
}
