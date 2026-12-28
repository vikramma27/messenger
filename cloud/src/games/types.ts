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
  /** By seat, 1 is the best; equal places are shared. Only where a draw or a tie is possible. */
  places?: number[];
  /** Everybody on the first place who has really won; empty for a draw. */
  winners?: number[];
}

export type GameCode = "not_your_turn" | "illegal_action" | "game_over" | "bad_action" | "unknown_word" | "word_closed" | "already_tried";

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
export const ErrUnknownWord = new GameError("unknown_word");
/** Four words: somebody else found the word, or used its last row, before this guess came. */
export const ErrClosed = new GameError("word_closed");
/** Four words: this guess stands on this word already, by whomever. */
export const ErrTried = new GameError("already_tried");

/**
 * One running match. Actions are raw JSON text,
 * so malformed input is rejected inside the engine exactly as before.
 */
export interface Game {
  /** Validate and perform an action. On error the state is unchanged. Throws GameError. */
  apply(seat: number, raw: string | null | undefined): GameEvent[];
  /** What this seat may see. Seat -1 is a spectator. Never leaks hidden information. */
  view(seat: number): Record<string, unknown>;
  /** The seat that must act now, or -1 when the game is over. */
  turn(): number;
  /** Only in games where everybody plays at the same time: all seats that can act now. */
  readonly waiting?: () => number[];
  /**
   * Only where what somebody does is their own word (Hushword): the app never makes a move for a person, however long they are silent.
   * A turn whose time is up passes ([late]), and [still] says who has not finished yet.
   */
  readonly own?: boolean;
  still?(): number[];
  /** Only where a move does not always end the turn: the number of this turn, -1 when nobody has one. While it stays, the same time runs on. */
  nth?(): number;
  /** Only where words are hidden: those that this seat has been shown by now, in the order of the game. */
  told?(seat: number): string[];
  /** Only where words are hidden: all of them. Never for a phone. */
  secrets?(): string[];
  /** Only where words are hidden, for the stock of words: which were played to their end, whether each was found, and what each seat has typed. */
  sum?(): { played: { word: string; found: boolean }[]; typed: { seat: number; word: string }[] };
  /** Only where letters are seen while they are typed: the largest number that they have at this table. */
  drafts?(): number;
  /** Only in games in which a move takes its time to watch: how many ms the last one needs. The next turn's time starts after it. */
  shown?(): number;
  /** A sensible legal action (raw JSON text) for computer players and timeouts, or null. [late]: for a person whose time is up. */
  auto(seat: number, late?: boolean): string | null;
  /**
   * Only where a turn whose time is up goes to the next one without a move: what happens then. Without it [auto] moves for them.
   * Throws when it is not their turn.
   */
  late?(seat: number): GameEvent[];
  /** Only where typing is seen: a computer player starts to type what auto will then send; the number of the sign, or null if it does already. */
  prepare?(seat: number): number | null;
  /** What a computer player is typing right now (the number of the sign), or null. */
  typing?(seat: number): number | null;
  /** How long a computer player thinks while people still play, in units of the shortest pause; without it the usual time. */
  pace?(): number;
  /** Only where the table itself does something after a moment (two cards that differ fold back, the next word begins): whether it is waiting for that. Nobody acts until then. */
  settling?(): boolean;
  /** What the table does when that moment is over. */
  settle?(): GameEvent[];
  /** How long that moment is, in units of the usual one; without it one. */
  moments?(): number;
  /** Only where the table finishes turns by itself: true while that moment belongs to the one on turn, who can still act in it (a drawn card that fits). False: they can only watch. */
  offers?(): boolean;
  /** Only where one such moment can follow another: a number that is another one in every step, so that each has its whole time. */
  step?(): number;
  /** The app never moves for somebody who has the table open: each time their turn is up it calls [late], also after many in a row. */
  readonly keeps?: boolean;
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
  /** The table can be set to the plain rules or to the rules with helpers and a twist. */
  twist?: boolean;
}
