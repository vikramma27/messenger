import { test } from "node:test";
import assert from "node:assert/strict";
import { OFFER_MS, VGame, newVannam, restoreVannam, validateVannam, vCards, vKind, vPlayableCards, vSuitNames, vTop, vTwistCards, vPace, vView } from "../src/games/vannam.ts";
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
function vSetup(seats: number, hands: number[][], top: number, suit: number, twist = false): VGame {
  const g = newVannam(seats, new Splitmix(1), twist) as VGame;
  const used = new Set<number>([top]);
  for (let i = 0; i < g.s.hands.length; i++) {
    g.s.hands[i] = [];
    if (i < hands.length) {
      g.s.hands[i] = [...hands[i]!];
      for (const c of hands[i]!) used.add(c);
    }
  }
  g.s.draw = [];
  for (let c = (twist ? vTwistCards : vCards) - 1; c >= 0; c--) {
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
  assert.ok(g.turn() === 1 && (g.s.hands[0]!.length as number) === 2, "an empty table: the turn goes on, nobody is stuck");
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
    for (const [viewer, c] of g.s.known ?? []) if (viewer === seat) own.add(c); // seen by an xray, or given away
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
  const used = new Map<string, number>();
  const check = (gm: Game): void => {
    const g = gm as VGame;
    const all = g.s.twist ? vTwistCards : vCards;
    for (const e of g.ev) used.set(e.type, (used.get(e.type) ?? 0) + 1);
    const seen: boolean[] = new Array<boolean>(all).fill(false);
    let n = 0;
    const add = (l: number[]): void => {
      for (const c of l) {
        if (c < 0 || c >= all || seen[c]) assert.fail(`card ${c} duplicated or out of range`);
        seen[c] = true;
        n++;
      }
    };
    for (const h of g.s.hands) add(h);
    add(g.s.draw);
    add(g.s.disc);
    assert.equal(n, all, `${n} cards`);
    validateVannam(g.s);
  };
  for (let seats = 2; seats <= 6; seats++) {
    simulate("vannam", seats, 200, 20000, check, vannamSecrecy);
    simulate("vannam", seats, 100, 20000, check, vannamSecrecy, false);
  }
  for (const k of ["xray", "gift", "trade"]) assert.ok((used.get(k) ?? 0) > 500, `${k} was played ${used.get(k)} times`);
});

const redXray = 108;
const redXray2 = 109;
const yelXray = 110;
const redGift = 116;
const redTrade = 120;
type Seen = { open: { id: number }[]; count: number }[];
const open = (g: VGame, viewer: number, seat: number): number[] => (g.view(viewer)["players"] as Seen)[seat]!.open.map((c) => c.id).sort((a, b) => a - b);
const move = (g: VGame, seat: number): Record<string, unknown>[] => g.legal(seat).filter((x) => x["type"] === "play");

test("the deck with the twist has 16 more coloured cards", () => {
  const kinds = new Map<string, number>();
  for (let id = vCards; id < vTwistCards; id++) {
    const v = vView(id);
    kinds.set(`${v.kind} ${v.suit}`, (kinds.get(`${v.kind} ${v.suit}`) ?? 0) + 1);
  }
  for (const s of vSuitNames) assert.deepEqual(["xray", "gift", "trade"].map((k) => kinds.get(`${k} ${s}`)), [2, 1, 1], s);
  for (let m = 0; m < 50; m++) {
    const g = newVannam(2 + (m % 5), new Splitmix(m), true) as VGame;
    assert.ok(vTop(g.s) < 100, "a match begins with a plain card");
    validateVannam(g.s);
  }
  // an xray lies on its colour and on every other xray
  assert.deepEqual(vPlayableCards(vSetup(2, [[yelXray, redXray, yel5], [red7]], red0, 0, true).s, 0), [redXray]);
  assert.deepEqual(vPlayableCards(vSetup(2, [[yelXray, yel5], [red7]], redXray, 0, true).s, 0), [yelXray]);
});

test("xray: one card turns its face to the player alone", () => {
  const g = vSetup(3, [[redXray, redXray2, red5, yel5], [blu9, yel7], [red7, yel3]], red0, 0, true);
  assert.deepEqual(move(g, 0)[1]!["targets"], [1, 2]);
  const ev = apply(g, 0, play(redXray, `,"target":2`));
  assert.ok(hasEvent(ev, "xray"));
  assert.deepEqual(ev.find((e) => e.type === "xray")!.data, { target: 2 }, "nobody else learns which card it was");
  const seen = open(g, 0, 2);
  assert.equal(seen.length, 1);
  assert.deepEqual([open(g, 1, 2), open(g, 0, 1), open(g, -1, 2)], [[], [], []]);
  assert.deepEqual(g.view(2)["seenBy"], { [seen[0]!]: [0] }, "its owner knows who has seen it");
  assert.equal(g.turn(), 1);
  // stored and read again, it is still known
  assert.deepEqual(open(restoreVannam(g.snapshot(), null) as VGame, 0, 2), seen);
  // the second one shows the other card
  g.s.turn = 0;
  apply(g, 0, play(redXray2, `,"target":2`));
  assert.deepEqual(open(g, 0, 2), [red7, yel3].sort((a, b) => a - b));
  // a card that is played is no secret any more
  g.s.turn = 2;
  apply(g, 2, play(red7, `,"last":true`));
  assert.deepEqual(open(g, 0, 2), [yel3]);
  validateVannam(g.s);
});

test("xray, gift and trade: nobody absent, not oneself; without a word the next one", () => {
  const g = vSetup(3, [[redXray, red5, yel5], [blu9, yel7], [red7, yel3]], red0, 0, true);
  for (const t of [0, 3, -1]) reject(g, 0, play(redXray, `,"target":${t}`), ErrIllegal);
  g.forfeit(1);
  reject(g, 0, play(redXray, `,"target":1`), ErrIllegal);
  apply(g, 0, play(redXray, ""));
  assert.equal(open(g, 0, 2).length, 1);
});

test("gift: a card changes hands, and only the two know which", () => {
  const g = vSetup(3, [[redGift, red5, yel5, any1], [blu9, yel7], [red7, yel3]], red0, 0, true);
  assert.deepEqual(move(g, 0).find((x) => x["card"] === redGift)!["gives"], [red5, yel5, any1]);
  reject(g, 0, play(redGift, `,"target":1`), ErrBadAction);
  reject(g, 0, play(redGift, `,"target":1,"give":${blu9}`), ErrIllegal);
  reject(g, 0, play(redGift, `,"target":1,"give":${redGift}`), ErrIllegal);
  const ev = apply(g, 0, play(redGift, `,"target":1,"give":${yel5}`));
  assert.ok(!JSON.stringify(ev).includes(`"id":${yel5}`), "the others see only a back");
  assert.deepEqual(g.s.hands[1], [blu9, yel7, yel5]);
  assert.deepEqual(open(g, 0, 1), [yel5]);
  assert.deepEqual(open(g, 2, 1), []);
  validateVannam(g.s);
  // three cards: after the gift one is left, and that has to be said
  const h = vSetup(2, [[redGift, red5, yel5], [blu9, yel7]], red0, 0, true);
  assert.equal(move(h, 0)[1]!["leavesOne"], true);
  apply(h, 0, play(redGift, `,"give":${red5}`));
  assert.equal(h.s.catch, 0);
  // two cards: the last one cannot be given away
  const k = vSetup(2, [[redGift, yel5], [blu9, yel7]], red0, 0, true);
  assert.deepEqual(move(k, 0)[0]!["gives"], []);
  assert.ok(!hasEvent(apply(k, 0, play(redGift, `,"last":true`)), "gift"));
  assert.deepEqual(k.s.hands, [[yel5], [blu9, yel7]]);
});

test("trade: both hands change places, what was seen stays seen", () => {
  const g = vSetup(3, [[redTrade, red5, yel5, any1], [blu9], [red7, yel3]], red0, 0, true);
  g.s.known = [[0, blu9], [2, blu9], [1, yel5], [2, yel5]];
  const ev = apply(g, 0, play(redTrade, `,"target":1`));
  assert.deepEqual([g.s.hands[0], g.s.hands[1]], [[blu9], [red5, yel5, any1]]);
  assert.ok(ev.some((e) => e.type === "last" && e.seat === 0), "the app says it for the player");
  assert.equal(g.s.catch, -1);
  assert.deepEqual([open(g, 2, 0), open(g, 2, 1), open(g, 0, 1), open(g, 1, 0)], [[blu9], [yel5], [], []]);
  validateVannam(g.s);
  // the last card of a hand simply ends the round
  const h = vSetup(2, [[redTrade], [blu9, yel7]], red0, 0, true);
  assert.deepEqual(move(h, 0)[0]!["targets"], []);
  const end = apply(h, 0, play(redTrade, ""));
  assert.ok(hasEvent(end, "gameOver") && !hasEvent(end, "trade"));
  assert.equal(h.result()!.winner, 0);
});

test("computer players use the new cards with sense", () => {
  const act = (g: VGame): Record<string, unknown> => JSON.parse(g.auto(0)!) as Record<string, unknown>;
  const few = act(vSetup(3, [[redTrade, red5, yel5, any1], [blu9, yel7, yel3], [red7]], red0, 0, true));
  assert.deepEqual([few["card"], few["target"]], [redTrade, 2]);
  assert.equal(act(vSetup(2, [[redTrade, yel5], [blu9, yel7, yel3]], red0, 0, true))["type"], "draw", "no trade for a larger hand");
  const gift = act(vSetup(2, [[redGift, yel3, yel7, any1], [blu9, red7]], red0, 0, true));
  assert.deepEqual([gift["card"], gift["give"]], [redGift, yel7], "not the wild card");
});

test("tables from before the twist go on with their deck", () => {
  const old = JSON.parse(newVannam(3, new Splitmix(4)).snapshot()) as Record<string, unknown>;
  assert.ok(!("twist" in old));
  const g = restoreVannam(JSON.stringify(old), null) as VGame;
  assert.equal(g.view(0)["twist"], false);
  assert.ok(!("open" in (g.view(0)["players"] as object[])[0]!));
  assert.throws(() => restoreVannam(JSON.stringify({ ...old, twist: true }), null), /invalid/);
  const now = JSON.parse(newVannam(3, new Splitmix(4), true).snapshot()) as Record<string, unknown>;
  for (const known of [[[0]], [[9, 1]], [["a", 1]], 5, [[0, (now["hands"] as number[][])[0]![0]]], [[0, 999]]]) assert.throws(() => restoreVannam(JSON.stringify({ ...now, known }), null), /invalid/);
});

// ---- turns that run by themselves

const soon = (g: VGame): [string, boolean, boolean] => [g.soon(), g.settling(), g.offers()];
const types = (ev: GameEvent[]): string[] => ev.map((e) => { const d = (e.data ?? {}) as { auto?: string }; return e.type + (d.auto ? `:${d.auto}` : ""); });

for (const seats of [2, 3, 6]) {
  /** The first hand as given, everybody else holds four cards that say nothing. */
  const table = (hand: number[], next: number): VGame => {
    const rest = [80, 81, 82, 83, 84, 85, 86, 87, 88, 89, 90, 91, 93, 94, 95, 96, 97, 98, 99, 78];
    const g = vSetup(seats, [hand, ...Array.from({ length: seats - 1 }, (_, i) => rest.slice(i * 4, i * 4 + 4))], red5, 0);
    g.s.draw = [...g.s.draw.filter((c) => c !== next), next];
    return g;
  };

  test(`${seats} people: nothing fits, the table draws; what does not fit either ends the turn in the same step`, () => {
    const g = table([yel7, blu9], yel3);
    assert.deepEqual(soon(g), ["draw", true, false]);
    assert.ok(Math.abs(g.moments() * 1900 - 450) < 1, "a short moment that shows why");
    for (let i = 0; i < seats; i++) assert.equal(g.view(i)["soon"], "draw", "everybody sees it");
    const step = g.step();
    const ev = g.settle();
    assert.deepEqual(types(ev), ["draw:none", "pass:none"]);
    assert.ok(!JSON.stringify(ev).includes(`"id"`), "nobody learns which card it was");
    assert.deepEqual([g.turn(), g.s.phase, g.s.hands[0]], [1, "play", [yel7, blu9, yel3]]);
    assert.notEqual(g.step(), step, "the next one has a moment of their own");
    validateVannam(g.s);
  });

  test(`${seats} people: the drawn card fits: it is offered, a touch plays it, no touch keeps it`, () => {
    for (const touch of [true, false]) {
      const g = table([yel7, blu9], red7);
      const step = g.step();
      assert.deepEqual(types(g.settle()), ["draw:none"]);
      assert.deepEqual([g.turn(), g.s.phase, g.s.drawn], [0, "drawn", red7]);
      assert.deepEqual(soon(g), ["keep", true, true]);
      assert.ok(Math.abs(g.moments() * 1900 - OFFER_MS) < 1 && OFFER_MS === 5000);
      assert.notEqual(g.step(), step, "the five seconds are whole");
      if (touch) {
        apply(g, 0, play(red7, ""));
        assert.equal(vTop(g.s), red7);
      } else {
        assert.deepEqual(types(g.settle()), ["pass:kept"]);
        assert.ok(g.s.hands[0]!.includes(red7) && vTop(g.s) === red5, "it is never played for them");
      }
      assert.equal(g.turn(), 1);
      validateVannam(g.s);
    }
  });

  test(`${seats} people: something fits, but one would rather draw`, () => {
    let g = table([red7, blu9], yel3);
    assert.deepEqual(soon(g), ["", false, false], "the table waits for the person");
    assert.throws(() => g.settle(), (e) => e === ErrIllegal);
    assert.deepEqual(types(apply(g, 0, '{"type":"draw"}')), ["draw", "pass:none"], "what does not fit ends the turn at once");
    assert.equal(g.turn(), 1);
    g = table([red7, blu9], redPause);
    assert.deepEqual(types(apply(g, 0, '{"type":"draw"}')), ["draw"]);
    assert.deepEqual(soon(g), ["keep", true, true]);
    reject(g, 0, play(red7, ""), ErrIllegal); // only the drawn one
    apply(g, 0, '{"type":"pass"}'); // the button of an older app
    assert.equal(g.turn(), 1);
  });

  test(`${seats} people: the time is up: one card, kept, and never one played`, () => {
    for (const next of [red7, yel3]) {
      const g = table([red7 + 1, blu9], next);
      assert.deepEqual(types(g.late(0)), ["draw:time", "pass:time"]);
      assert.deepEqual([g.turn(), g.s.hands[0]!.length, vTop(g.s)], [1, 3, red5]);
    }
    const g = table([red7, blu9], redPause);
    apply(g, 0, '{"type":"draw"}');
    assert.deepEqual(types(g.late(0)), ["pass:kept"], "one card in a turn, not two");
    assert.equal(g.s.hands[0]!.length, 3);
    assert.throws(() => g.late(0), (e) => e === ErrNotYourTurn);
    assert.equal(g.keeps, true);
  });

  test(`${seats} people: every effect, and who is on turn after it`, () => {
    const at = (n: number): number => ((n % seats) + seats) % seats;
    const run = (card: number, extra = "", hand = [card, yel7, blu9]): [VGame, GameEvent[]] => {
      const g = table(hand, yel3);
      const before = g.s.hands.map((h) => h.length);
      const ev = apply(g, 0, play(card, extra));
      const took = g.s.hands.map((h, i) => h.length - before[i]!);
      const more = card === redTake2 ? 2 : card === four1 ? 4 : 0;
      assert.deepEqual(took, before.map((_, i) => (i === 0 ? -1 : i === at(1) ? more : 0)), "who takes how many");
      return [g, ev];
    };
    assert.equal(run(red7)[0].turn(), at(1));
    assert.equal(run(redPause)[0].turn(), at(2), "skip bars the next one");
    const [back, ev] = run(redTurn);
    assert.equal(back.turn(), seats === 2 ? 0 : at(-1), "with two, reverse is a skip");
    assert.ok(ev.some((e) => e.type === "reverse") || seats === 2, JSON.stringify(types(ev)));
    const [two, taken] = run(redTake2);
    assert.equal(two.turn(), at(2), "who takes two is passed over");
    assert.ok(taken.some((e) => e.type === "penalty" && e.seat === at(1) && (e.data as { count: number }).count === 2));
    const [wild] = run(any1, ',"suit":"pachai"');
    assert.deepEqual([wild.turn(), wild.s.suit], [at(1), 2]);
    const [four] = run(four1, ',"suit":"neelam"');
    assert.deepEqual([four.turn(), four.s.suit], [at(2), 3]);
    reject(table([four1, red7, blu9], yel3), 0, play(four1, ',"suit":"neelam"'), ErrIllegal); // the known rule: not while the colour is in the hand
  });

  test(`${seats} people: an empty pile is turned, also when the table draws by itself`, () => {
    const g = table([yel7, blu9], yel3);
    g.s.disc = [...g.s.draw, red5];
    g.s.draw = [];
    const ev = g.settle();
    assert.equal(types(ev)[0], "reshuffle");
    assert.equal(types(ev)[1], "draw:none");
    assert.deepEqual([g.s.hands[0]!.length, g.s.disc], [3, [red5]]);
    validateVannam(g.s);
  });
}

test("the phones and the service count the same time for what is shown", () => {
  // the same numbers are asserted in the app's ShadesTest
  assert.deepEqual({ ...vPace }, { least: 850, deal: 3900, play: 660, skip: 360, wild: 240, reverse: 600, penalty: 460, card: 130, draw: 660, pass: 300, last: 600, caught: 820, shuffle: 520, person: 1300, left: 500 });
  const g = vSetup(3, [[four1, yel7, blu9], [80, 81], [82, 83]], red5, 0);
  g.s.n = 5;
  assert.equal(g.shown(), 0, "a table that was loaded shows nothing again");
  apply(g, 0, play(four1, ',"suit":"neelam"'));
  assert.equal(g.shown(), 660 + 240 + 460 + 4 * 130 + 650, "and the light goes to the next one");
  assert.equal(newVannam(3, new Splitmix(1)).shown!(), 3900 + 650, "the cards are dealt first");
});

test("tables that were running before turns ran by themselves go on, in every phase", () => {
  // written by the version before: one in the middle of a match with the new cards, one that had drawn a card that does not fit
  const olds = [
    '{"seats":3,"hands":[[56,44,41,121,111,58,74,70,34],[107,8,17],[0,123,12,40,109,84,67]],"draw":[114,71,50,29,88,78,13,38,39,112,7,30,120,53,33,92,18,26,65,122,68,57,102,89,72,113,82,83,45,101,4,54,27,117,31,36,47,63,81,43,73,11,3,62,42,69,5,16,110,66,21,98,59,91,37,24,23,28,76,52,22,99,108,85,118,46,10,95,9,2,32,87,1,77,51,60,25,79,97,116,64,86,61,20],"disc":[6,55,80,119,90,96,104,48,35,49,100,19,15,14,103,106,115,94,75,93,105],"suit":1,"turn":1,"dir":-1,"phase":"play","drawn":-1,"catch":-1,"out":[false,false,false],"over":false,"twist":true,"known":[[2,111],[2,17]]}',
    '{"seats":2,"hands":[[89,72],[15,34,8,91,55,84,7,36]],"draw":[9,3,14,104,70,62,23,46,85,19,13,17,102,56,1,31,105,35,21,83,45,5,27,66,43,6,29,81,52,33,11,37,42,41,54,49,92,63,50,59,57,74,38,86,106,2,67,61,51,76,98,12,44,73,75,40,25,16,30,103,53,95,58,71,100,4,69,79,20,93,77,97,87,82,47,28,78,10,65,64,24,94],"disc":[26,32,39,88,90,96,80,99,101,0,22,18,68,60,107,48],"suit":1,"turn":0,"dir":1,"phase":"drawn","drawn":72,"catch":-1,"out":[false,false],"over":false}',
  ];
  for (const [i, o] of olds.entries()) {
    const g = restoreVannam(o, new Splitmix(3)) as VGame;
    assert.equal(g.step(), 0);
    assert.equal(g.s.twist === true, i === 0, "a running table keeps its deck");
    if (i === 1) {
      assert.deepEqual([g.s.phase, ...soon(g)], ["drawn", "draw", true, false]);
      const n = g.s.hands[0]!.length;
      assert.deepEqual(types(g.settle()), ["pass:none"], "it has drawn already: no second card");
      assert.deepEqual([g.s.hands[0]!.length, g.turn()], [n, 1]);
    }
    for (let k = 0; k < 5000 && g.result() === null; k++) {
      if (g.settling() && !g.offers()) g.settle();
      else g.apply(g.turn(), g.auto(g.turn()));
      assert.equal((restoreVannam(g.snapshot(), null) as VGame).step(), g.step(), "the step is stored");
    }
    assert.ok(g.result() !== null);
  }
  for (const n of [-1, 1.5, "x"]) assert.throws(() => restoreVannam(JSON.stringify({ ...JSON.parse(olds[1]!), n }), null), /invalid/);
});
