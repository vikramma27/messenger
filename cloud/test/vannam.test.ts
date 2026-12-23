import { test } from "node:test";
import assert from "node:assert/strict";
import { VGame, newVannam, validateVannam, vCards, vKind, vPlayableCards, vSuitNames, vTop, vView } from "../src/games/vannam.ts";
import { ErrBadAction, ErrIllegal, ErrNotYourTurn, ErrOver } from "../src/games/types.ts";
import type { Game, GameEvent } from "../src/games/types.ts";
import { Splitmix, apply, hasEvent, reject, simulate, viewJSON } from "./gamehelp.ts";

// Card ids used below (see vannam.ts): kaavi 0-24, manjal 25-49, pachai 50-74, neelam 75-99.
// number n copy c of suit s: s*25 + 1 + (n-1)*2 + c; pause +19; turn +21; take2 +23.
const red0 = 0;
const red5 = 9;
const red7 = 13;
const redPause = 19;
const redTurn = 21;
const redTake2 = 23;
const yel5 = 25 + 9;
const yel7 = 25 + 13;
const yel3 = 25 + 5;
const blu9 = 75 + 17;
const any1 = 100;
const any2 = 101;
const four1 = 104;

/** Build a game whose hands and top card are fixed; remaining cards form the draw pile. */
function vSetup(seats: number, hands: number[][], top: number, suit: number): VGame {
  const g = newVannam(seats, new Splitmix(1)) as VGame;
  const used = new Set<number>([top]);
  for (let i = 0; i < g.s.hands.length; i++) {
    g.s.hands[i] = [];
    if (i < hands.length) {
      g.s.hands[i] = [...hands[i]!];
      for (const c of hands[i]!) used.add(c);
    }
  }
  g.s.draw = [];
  for (let c = vCards - 1; c >= 0; c--) {
    if (!used.has(c)) g.s.draw.push(c);
  }
  g.s.disc = [top];
  g.s.suit = suit;
  g.s.turn = 0;
  g.s.dir = 1;
  g.s.phase = "play";
  g.s.drawn = -1;
  g.s.catch = -1;
  return g;
}

const play = (c: number, extra: string): string => `{"type":"play","card":${c}${extra}}`;

test("TestVannamDeck", () => {
  const kinds = new Map<string, number>();
  const suits = new Map<string, number>();
  const inc = (m: Map<string, number>, k: string): void => void m.set(k, (m.get(k) ?? 0) + 1);
  for (let id = 0; id < vCards; id++) {
    const [k, v] = vKind(id);
    inc(kinds, k === "num" ? `num${v}` : k);
    inc(suits, vView(id).suit);
  }
  const kc = (k: string): number => kinds.get(k) ?? 0;
  assert.ok(kc("num0") === 4 && kc("pause") === 8 && kc("turn") === 8 && kc("take2") === 8 && kc("any") === 4 && kc("any4") === 4, `composition ${JSON.stringify([...kinds])}`);
  for (let n = 1; n <= 9; n++) assert.equal(kc(`num${n}`), 8, `number ${n}`);
  for (const s of vSuitNames) assert.equal(suits.get(s), 25, `suit ${s}`);
  for (let seats = 2; seats <= 6; seats++) {
    for (let seed = 0; seed < 300; seed++) {
      const g = newVannam(seats, new Splitmix(seed)) as VGame;
      assert.ok(vTop(g.s) < 100, "first card must not be a wild");
      for (const h of g.s.hands) assert.equal(h.length, 7, "deal 7");
      assert.equal(g.s.draw.length + g.s.disc.length + 7 * seats, vCards, "card count");
    }
  }
});

test("TestVannamMatching", () => {
  let g = vSetup(3, [[red7, yel5, yel7, blu9], [80], [81]], red5, 0);
  g.s.hands[0] = [red7, yel5, yel7, blu9];
  const legal = vPlayableCards(g.s, 0);
  const want = new Set([red7, yel5]);
  assert.ok(legal.length === 2 && want.has(legal[0]!) && want.has(legal[1]!), `playable ${legal}`);
  reject(g, 0, play(yel7, ""), ErrIllegal);
  reject(g, 0, play(blu9, ""), ErrIllegal);
  reject(g, 0, play(999, ""), ErrIllegal);
  reject(g, 1, play(red5, ""), ErrNotYourTurn);
  apply(g, 0, play(yel5, "")); // same number, other colour: colour in force changes
  assert.ok(g.s.suit === 1 && g.turn() === 1 && vTop(g.s) === yel5, String(g.s.suit));
  // zero matches zero of another suit; action matches same action
  g = vSetup(2, [[25, redTake2, 99], [80, 81]], red0, 0);
  assert.equal(vPlayableCards(g.s, 0).length, 2, `zero face: ${vPlayableCards(g.s, 0)}`); // 25 (yellow zero) and red take2 (colour)
});

test("TestVannamWild", () => {
  let g = vSetup(3, [[any1, yel3, blu9], [80, 81], [82, 83]], red5, 0);
  reject(g, 0, play(any1, ""), ErrBadAction);
  reject(g, 0, play(any1, ',"suit":"purple"'), ErrBadAction);
  apply(g, 0, play(any1, ',"suit":"pachai"'));
  assert.ok(g.s.suit === 2 && g.turn() === 1, `wild suit ${g.s.suit}`);
  // any4: refused while the hand holds the current suit, allowed otherwise, next draws 4 and is skipped
  g = vSetup(3, [[four1, red7, blu9], [80, 81], [82, 83]], red5, 0);
  reject(g, 0, play(four1, ',"suit":"neelam"'), ErrIllegal);
  g = vSetup(3, [[four1, yel7, blu9], [80, 81], [82, 83]], red5, 0);
  apply(g, 0, play(four1, ',"suit":"neelam"'));
  assert.ok(g.s.hands[1]!.length === 6 && g.turn() === 2 && g.s.suit === 3, `any4: hand1=${g.s.hands[1]!.length} turn=${g.turn()}`);
  // a wild does not count as "a card of the current suit"
  g = vSetup(2, [[four1, any2, yel7], [80, 81]], red5, 0);
  apply(g, 0, play(four1, ',"suit":"kaavi"'));
});

test("TestVannamActions", () => {
  // pause: next seat skipped
  let g = vSetup(4, [[redPause, yel7, blu9], [80, 81], [82, 83], [84, 85]], red5, 0);
  apply(g, 0, play(redPause, ""));
  assert.equal(g.turn(), 2, `pause: ${g.turn()}`);
  // take2: next draws two and is skipped
  g = vSetup(4, [[redTake2, yel7, blu9], [80, 81], [82, 83], [84, 85]], red5, 0);
  const ev = apply(g, 0, play(redTake2, ""));
  assert.ok(g.s.hands[1]!.length === 4 && g.turn() === 2 && hasEvent(ev, "penalty"), `take2: ${g.s.hands[1]!.length} ${g.turn()}`);
  // turn: reverses with 3+ seats
  g = vSetup(4, [[redTurn, yel7, blu9], [80, 81], [82, 83], [84, 85]], red5, 0);
  apply(g, 0, play(redTurn, ""));
  assert.ok(g.turn() === 3 && g.s.dir === -1, `turn: ${g.turn()} dir ${g.s.dir}`);
  // turn with two seats acts as a skip
  g = vSetup(2, [[redTurn, yel7, blu9], [80, 81]], red5, 0);
  apply(g, 0, play(redTurn, ""));
  assert.equal(g.turn(), 0, `turn with 2 seats must skip: ${g.turn()}`);
  // wrap-around in reverse
  g = vSetup(3, [[redTurn, yel7], [80, 81], [82, 83]], red5, 0);
  apply(g, 0, play(redTurn, ""));
  assert.equal(g.turn(), 2, `reverse wraps: ${g.turn()}`);
});

test("TestVannamDrawPass", () => {
  let g = vSetup(3, [[yel7, blu9], [80, 81], [82, 83]], red5, 0);
  reject(g, 0, '{"type":"pass"}', ErrIllegal); // only after drawing
  const n = g.s.draw.length;
  const ev = apply(g, 0, '{"type":"draw"}');
  assert.ok(!JSON.stringify(ev).includes(`"id":${g.s.drawn}`), "draw event must not reveal the card");
  assert.ok(g.s.hands[0]!.length === 3 && g.s.draw.length === n - 1 && g.s.phase === "drawn" && g.turn() === 0, "draw one, same player");
  reject(g, 0, '{"type":"draw"}', ErrIllegal);
  reject(g, 0, play(blu9, ""), ErrIllegal); // only the drawn card may be played
  apply(g, 0, '{"type":"pass"}');
  assert.ok(g.turn() === 1 && (g.s.phase as string) === "play", "pass moves on");
  // drawn card playable: set the draw pile so the next card is red 7
  g = vSetup(2, [[yel7, blu9], [80, 81]], red5, 0);
  g.s.draw.push(red7);
  apply(g, 0, '{"type":"draw"}');
  reject(g, 0, play(yel7, ""), ErrIllegal);
  apply(g, 0, play(red7, ""));
  assert.ok(g.turn() === 1 && vTop(g.s) === red7, "play drawn card");
});

test("TestVannamReshuffle", () => {
  let g = vSetup(2, [[yel7, blu9], [80, 81]], red5, 0);
  g.s.disc = [...g.s.draw];
  g.s.disc.push(red5);
  g.s.draw = [];
  const total = g.s.disc.length;
  apply(g, 0, '{"type":"draw"}');
  assert.ok(vTop(g.s) === red5 && g.s.disc.length === 1 && g.s.draw.length === total - 2 && g.s.hands[0]!.length === 3, `reshuffle: disc ${g.s.disc.length} draw ${g.s.draw.length}`);
  // nothing left at all: draw yields nothing, player must pass
  g = vSetup(2, [[yel7, blu9], [80, 81]], red5, 0);
  g.s.draw = [];
  apply(g, 0, '{"type":"draw"}');
  assert.ok(g.s.phase === "drawn" && g.s.drawn === -1, "empty draw");
  apply(g, 0, '{"type":"pass"}');
});

test("TestVannamLastCard", () => {
  // declared: no penalty window
  let g = vSetup(3, [[red7, yel7], [80, 81, 82], [83, 84]], red5, 0);
  apply(g, 0, play(red7, ',"last":true'));
  assert.equal(g.s.catch, -1, "declared");
  reject(g, 1, '{"type":"catch","seat":0}', ErrIllegal);
  // undeclared: anybody may catch, even out of turn
  g = vSetup(3, [[red7, yel7], [80, 81, 82], [83, 84]], red5, 0);
  apply(g, 0, play(red7, ""));
  assert.equal(g.s.catch, 0, "window open");
  reject(g, 0, '{"type":"catch","seat":0}', ErrIllegal);
  reject(g, 1, '{"type":"catch","seat":2}', ErrIllegal);
  reject(g, 1, '{"type":"call"}', ErrIllegal);
  const ev = apply(g, 2, '{"type":"catch","seat":0}'); // seat 2 is not on turn
  assert.ok(g.s.hands[0]!.length === 3 && hasEvent(ev, "catch") && (g.s.catch as number) === -1 && g.turn() === 1, "caught");
  // late call by the holder, until the next player acts
  g = vSetup(3, [[red7, yel7], [80, 81, 82], [83, 84]], red5, 0);
  apply(g, 0, play(red7, ""));
  apply(g, 0, '{"type":"call"}');
  reject(g, 1, '{"type":"catch","seat":0}', ErrIllegal);
  // too late once the next player acts
  g = vSetup(3, [[red7, yel7], [80, 81, 82], [83, 84]], red5, 0);
  apply(g, 0, play(red7, ""));
  apply(g, 1, '{"type":"draw"}');
  reject(g, 2, '{"type":"catch","seat":0}', ErrIllegal);
  reject(g, 0, '{"type":"call"}', ErrIllegal);
  reject(g, 2, '{"type":"catch"}', ErrBadAction);
});

test("TestVannamEnd", () => {
  let g = vSetup(3, [[red7], [80, redTake2, any1], [yel3, 81]], red5, 0);
  const ev = apply(g, 0, play(red7, ""));
  const r = g.result();
  assert.ok(r !== null && r.winner === 0 && hasEvent(ev, "gameOver") && g.turn() === -1, "round over");
  // scores: numbers face value, actions 20, wild 50
  assert.ok(r.scores![1] === 3 + 20 + 50 && r.scores![2] === 3 + 3 && r.scores![0] === 0, `scores ${r.scores}`);
  assert.equal(JSON.stringify(r.ranks), "[0,2,1]", `ranks ${r.ranks}`);
  // last card is take2: the victim still draws before scoring
  g = vSetup(2, [[redTake2], [80, 81]], red5, 0);
  apply(g, 0, play(redTake2, ""));
  assert.ok(g.s.hands[1]!.length === 4 && g.result() !== null, "penalty applies at the end");
  reject(g, 1, '{"type":"draw"}', ErrOver);
});

/** A seat's view and the events never reveal cards the seat cannot know. */
function vannamSecrecy(gm: Game, ev: GameEvent[]): void {
  const g = gm as VGame;
  const pat = (c: number): string => `"id":${c},`;
  for (const seat of [-1, g.s.turn, (g.s.turn + 1) % g.s.seats]) {
    const v = viewJSON(gm, seat);
    const own = new Set<number>([vTop(g.s)]);
    if (seat >= 0) for (const c of g.s.hands[seat]!) own.add(c);
    const hidden: number[] = [];
    g.s.hands.forEach((h, o) => {
      if (o !== seat) hidden.push(...h);
    });
    hidden.push(...g.s.draw);
    for (const c of hidden) {
      if (!own.has(c) && v.includes(pat(c))) assert.fail(`seat ${seat} view leaks card ${c}: ${v}`);
    }
    if (v.includes('"draw":[') || v.includes('"hands"')) assert.fail("view carries raw piles");
  }
  const evj = JSON.stringify(ev);
  for (const h of g.s.hands) {
    for (const c of h) {
      if (evj.includes(pat(c))) assert.fail(`event leaks card ${c}: ${evj}`);
    }
  }
  for (const c of g.s.draw) {
    if (evj.includes(pat(c))) assert.fail(`event leaks draw pile card ${c}`);
  }
}

test("TestVannamSimulation", () => {
  const check = (gm: Game): void => {
    const g = gm as VGame;
    const seen: boolean[] = new Array<boolean>(vCards).fill(false);
    let n = 0;
    const add = (l: number[]): void => {
      for (const c of l) {
        if (c < 0 || c >= vCards || seen[c]) assert.fail(`card ${c} duplicated or out of range`);
        seen[c] = true;
        n++;
      }
    };
    for (const h of g.s.hands) add(h);
    add(g.s.draw);
    add(g.s.disc);
    assert.equal(n, vCards, `${n} cards`);
    validateVannam(g.s);
  };
  for (let seats = 2; seats <= 6; seats++) {
    simulate("vannam", seats, 300, 20000, check, vannamSecrecy);
  }
});
