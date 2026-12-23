// Shared types of the rules engines. The engines are plain TypeScript with no
// Workers API, so they run and test under plain Node.

export interface RNG {
  /** A uniform whole number in [0, n). */
  intn(n: number): number;
}

/** One thing that happened, in order, so clients can animate it. data never holds hidden information. */
export interface GameEvent {
  type: string;
  seat: number;
  data?: unknown;
}

export interface Result {
  winner: number;
  ranks: number[];
  scores?: number[];
}

export type GameCode = "not_your_turn" | "illegal_action" | "game_over" | "bad_action";

/** An error a client may see: the code is the API error code. */
export class GameError extends Error {
  readonly code: GameCode;
  constructor(code: GameCode) {
    super(code);
    this.code = code;
  }
}

export const ErrNotYourTurn = new GameError("not_your_turn");
export const ErrIllegal = new GameError("illegal_action");
export const ErrOver = new GameError("game_over");
export const ErrBadAction = new GameError("bad_action");

/**
 * One running match. Actions are raw JSON text (as the Go engines took raw bytes),
 * so malformed input is rejected inside the engine exactly as before.
 */
export interface Game {
  /** Validate and perform an action. On error the state is unchanged. Throws GameError. */
  apply(seat: number, raw: string | null | undefined): GameEvent[];
  /** What this seat may see. Seat -1 is a spectator. Never leaks hidden information. */
  view(seat: number): Record<string, unknown>;
  /** The seat that must act now, or -1 when the game is over. */
  turn(): number;
  /** A sensible legal action (raw JSON text) for computer players and timeouts, or null. */
  auto(seat: number): string | null;
  /** Remove a seat that left for good. */
  forfeit(seat: number): GameEvent[];
  /** null while the game is running. */
  result(): Result | null;
  /** The full state as JSON text; restoreGame resumes it exactly. */
  snapshot(): string;
}

export interface Kind {
  id: string;
  minSeats: number;
  maxSeats: number;
}
