// The authoritative rules engines. The server is the only place where a game
// state changes: clients send intentions and receive a view.
import { newLudo, restoreLudo } from "./ludo.ts";
import { newSanthai, restoreSanthai } from "./santhai.ts";
import { newVannam, restoreVannam } from "./vannam.ts";
import type { Game, Kind, RNG } from "./types.ts";

export * from "./types.ts";

export const Kinds: Kind[] = [
  { id: "ludo", minSeats: 2, maxSeats: 4 },
  { id: "vannam", minSeats: 2, maxSeats: 6 },
  { id: "santhai", minSeats: 2, maxSeats: 6 },
];

/** Start a match. Throws a plain Error for a wrong seat count or an unknown kind. */
export function newGame(kind: string, seats: number, rng: RNG | null): Game {
  for (const k of Kinds) {
    if (k.id === kind && (seats < k.minSeats || seats > k.maxSeats)) {
      throw new Error(`${kind} needs ${k.minSeats} to ${k.maxSeats} players`);
    }
  }
  switch (kind) {
    case "ludo":
      return newLudo(seats, rng);
    case "vannam":
      return newVannam(seats, rng);
    case "santhai":
      return newSanthai(seats, rng);
  }
  throw new Error(`unknown game "${kind}"`);
}

/** Resume a match from snapshot(). Throws on anything unreadable or inconsistent. */
export function restoreGame(kind: string, snapshot: string, rng: RNG | null): Game {
  switch (kind) {
    case "ludo":
      return restoreLudo(snapshot, rng);
    case "vannam":
      return restoreVannam(snapshot, rng);
    case "santhai":
      return restoreSanthai(snapshot, rng);
  }
  throw new Error(`unknown game "${kind}"`);
}
