// The authoritative rules engines. The server is the only place where a game
// state changes: clients send intentions and receive a view.
import { newBeads, restoreBeads } from "./beads.ts";
import { newCarrom, restoreCarrom } from "./carrom.ts";
import { newBoxes, restoreBoxes } from "./boxes.ts";
import { newLudo, restoreLudo } from "./ludo.ts";
import { newPairs, restorePairs } from "./pairs.ts";
import { newVannam, restoreVannam } from "./vannam.ts";
import { newWords, restoreWords } from "./words.ts";
import { MOST_SEATS, newWords4, restoreWords4 } from "./words4.ts";
import type { Before } from "./wordstock.ts";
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

/**
 * What a table can play instead of the game it is for: Hushword for several plays four words, one after the other. It is no kind of
 * its own (nobody opens a table for it), but the table's view then names it as its kind, so that an app from before it says
 * "unknown game" instead of drawing it wrongly.
 */
export const FOUR = "words4";
/** What the view of a table calls it when one person plays it alone: the first apps with four words know them only for several, and would tell its end wrongly. */
export const FOUR_ALONE = "words4alone";

/**
 * Start a match. Throws a plain Error for a wrong seat count or an unknown kind. Only for Hushword: [turns], everybody's app knows words of
 * different lengths and guessing one after the other; [before], the words that somebody at the table has met already.
 */
export function newGame(kind: string, seats: number, rng: RNG | null, twist = true, turns = false, before?: Before): Game {
  for (const k of Kinds) {
    if (k.id === kind && (seats < k.minSeats || seats > k.maxSeats)) {
      throw new Error(`${kind} needs ${k.minSeats} to ${k.maxSeats} players`);
    }
  }
  if (kind === FOUR && (seats < 1 || seats > MOST_SEATS)) throw new Error("four words need 1 to 6 players");
  switch (kind) {
    case "ludo":
      return newLudo(seats, rng, twist);
    case "words":
      return newWords(seats, rng, twist, before);
    case FOUR:
      return newWords4(seats, rng, twist, turns, before);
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
    case FOUR:
      return restoreWords4(snapshot, rng);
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
