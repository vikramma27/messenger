// The board of Rosewood in motion. The service simulates every shot here and is the referee; the phone runs the very same
// steps (games/RosewoodSim.kt) only to show them. So that both come to the same end bit for bit there is nothing in here but
// + - * / and the square root on 64-bit numbers, comparisons and one rounding down: no sine, no random number, no clock.
// Whoever changes a number or the order of two lines changes both files and writes cloud/test/carrom-shots.json anew.
//
// Lengths are hundredths of a millimetre from the middle of the board, x to the right and y down as the first seat sees it;
// speeds are hundredths of a millimetre a second. Discs 0 to 18 are the coins (0 the queen), 19 is the striker.

export const COINS = 19;
export const STRIKER = 19;
const DISCS = 20;
/** Half the board: 740 mm from cushion to cushion. */
export const HALF = 37000;
export const COIN = 1590; // radius: 31.8 mm across
export const DISC = 2065; // radius of the striker: 41.3 mm across
export const POCKET = 2225; // radius: 44.5 mm across
/** The middle of a pocket: it touches both cushions of its corner. */
export const HOLE = HALF - POCKET;
/** A disc is in when 60 of 100 parts of its own area lie over the pocket: its middle is this near to the pocket's, or nearer. */
export const IN_COIN = 1768.3;
export const IN_DISC = 1524.1;

/** Steps a second, a power of two so that a step is an exact number. */
export const RATE = 512;
const DT = 1 / 512;
/** However odd a shot: after this many steps everything is stopped (12 seconds). */
export const MOST_STEPS = 6144;
/** Linear drag: the share of its speed that a disc loses in a second; and the dry rubbing that lets it really stop. */
export const DRAG = 0.65;
export const RUB = 36000;
/** How much of the speed of a hit is given back: disc on disc, and off a cushion (across it, and along it). */
const BOUNCE = 0.94;
const CUSHION = 0.78;
const ALONG = 0.97;
const COIN_SHARE = 1 / 5.5; // one over the weight in grams
const DISC_SHARE = 1 / 15;
/** The striker's speed for a strength of 1 to 100. */
export const SLOWEST = 34000;
export const FASTER = 2360;

export interface Shot {
  /** Where the coins lie, x and y one after the other; what is not on the board has [on] false. */
  xy: readonly number[];
  on: readonly boolean[];
  /** The striker's place, the direction as a vector of any length, the strength 1 to 100. */
  x: number;
  y: number;
  dx: number;
  dy: number;
  power: number;
  powder: boolean;
}

export interface Outcome {
  /** Where the coins lie at the end, whole numbers; meaningless for those that fell. */
  xy: number[];
  on: boolean[];
  /** Discs that fell into a pocket, in that order (19 is the striker). */
  fell: number[];
  /** The step in which the last of them fell; 0: none did. */
  last: number;
  /** The first coin the striker touched, or -1. */
  first: number;
  steps: number;
}

/** Plays one shot to its end. [watch] is called after every step (tests compare each of them with the phone's). */
export function simulate(s: Shot, watch?: (x: Float64Array, y: Float64Array) => void): Outcome {
  const x = new Float64Array(DISCS);
  const y = new Float64Array(DISCS);
  const vx = new Float64Array(DISCS);
  const vy = new Float64Array(DISCS);
  const on = new Uint8Array(DISCS);
  const moves = new Uint8Array(DISCS);
  const live: number[] = [];
  for (let i = 0; i < COINS; i++) {
    if (!s.on[i]) continue;
    x[i] = s.xy[2 * i]!;
    y[i] = s.xy[2 * i + 1]!;
    on[i] = 1;
    live.push(i);
  }
  x[STRIKER] = s.x;
  y[STRIKER] = s.y;
  on[STRIKER] = 1;
  live.push(STRIKER);
  const speed = (SLOWEST + FASTER * s.power) / Math.sqrt(s.dx * s.dx + s.dy * s.dy);
  vx[STRIKER] = s.dx * speed;
  vy[STRIKER] = s.dy * speed;
  moves[STRIKER] = 1;
  const keep = 1 - (s.powder ? DRAG / 3 : DRAG) * DT;
  const rub = (s.powder ? RUB / 3 : RUB) * DT;
  const fell: number[] = [];
  let last = 0;
  let first = -1;
  let steps = 0;
  let moving = 1;
  while (moving > 0 && steps < MOST_STEPS) {
    steps++;
    // Everything that moves goes on for one step, and comes back off the cushions.
    for (const i of live) {
      if (moves[i] === 0) continue;
      const lim = i === STRIKER ? HALF - DISC : HALF - COIN;
      let px = x[i]! + vx[i]! * DT;
      let py = y[i]! + vy[i]! * DT;
      if (px > lim || px < -lim) {
        px = (px > lim ? 2 * lim : -2 * lim) - px;
        vx[i] = -vx[i]! * CUSHION;
        vy[i] = vy[i]! * ALONG;
      }
      if (py > lim || py < -lim) {
        py = (py > lim ? 2 * lim : -2 * lim) - py;
        vy[i] = -vy[i]! * CUSHION;
        vx[i] = vx[i]! * ALONG;
      }
      x[i] = px;
      y[i] = py;
    }
    // Hits: each pair of which at least one moves.
    for (let a = 0; a < live.length; a++) {
      const i = live[a]!;
      for (let b = a + 1; b < live.length; b++) {
        const j = live[b]!;
        if (moves[i] === 0 && moves[j] === 0) continue;
        const reach = j === STRIKER ? COIN + DISC : COIN + COIN;
        const dx = x[j]! - x[i]!;
        if (dx >= reach || dx <= -reach) continue;
        const dy = y[j]! - y[i]!;
        if (dy >= reach || dy <= -reach) continue;
        const far = dx * dx + dy * dy;
        const over = reach * reach - far;
        if (over <= 0) continue;
        const mi = COIN_SHARE; // the striker is always the later of the two
        const mj = j === STRIKER ? DISC_SHARE : COIN_SHARE;
        const wx = vx[j]! - vx[i]!;
        const wy = vy[j]! - vy[i]!;
        const near = dx * wx + dy * wy;
        if (near < 0) {
          // They meet: back to the moment they touched, the blow, and on again for the rest of the step.
          const w = wx * wx + wy * wy;
          let t = (near + Math.sqrt(near * near + w * over)) / w;
          if (t > DT) t = DT;
          const nx = dx - wx * t;
          const ny = dy - wy * t;
          const d2 = nx * nx + ny * ny;
          const blow = (-(1 + BOUNCE) * (wx * nx + wy * ny)) / (d2 * (mi + mj));
          if (blow > 0) {
            const ix = blow * mi * nx;
            const iy = blow * mi * ny;
            const jx = blow * mj * nx;
            const jy = blow * mj * ny;
            vx[i] = vx[i]! - ix;
            vy[i] = vy[i]! - iy;
            vx[j] = vx[j]! + jx;
            vy[j] = vy[j]! + jy;
            x[i] = x[i]! - ix * t;
            y[i] = y[i]! - iy * t;
            x[j] = x[j]! + jx * t;
            y[j] = y[j]! + jy * t;
            moves[i] = 1;
            moves[j] = 1;
            if (j === STRIKER && first < 0) first = i;
          }
        } else {
          // Still in each other, but parting: only moved apart, each by its share.
          const d = Math.sqrt(far);
          const push = (reach - d) / (d > 0 ? d : 1);
          const ux = d > 0 ? dx : 1;
          const uy = dy;
          const si = mi / (mi + mj);
          x[i] = x[i]! - ux * push * si;
          y[i] = y[i]! - uy * push * si;
          x[j] = x[j]! + ux * push * (1 - si);
          y[j] = y[j]! + uy * push * (1 - si);
        }
      }
    }
    // Pockets, then the board takes some of the speed.
    moving = 0;
    for (let a = 0; a < live.length; a++) {
      const i = live[a]!;
      if (moves[i] === 0) continue;
      if (falls(x[i]!, y[i]!, i === STRIKER ? IN_DISC : IN_COIN)) {
        on[i] = 0;
        moves[i] = 0;
        fell.push(i);
        last = steps;
        live.splice(a, 1);
        a--;
        continue;
      }
      const ax = vx[i]! * keep;
      const ay = vy[i]! * keep;
      const v = Math.sqrt(ax * ax + ay * ay);
      if (v <= rub) {
        vx[i] = 0;
        vy[i] = 0;
        moves[i] = 0;
      } else {
        const k = (v - rub) / v;
        vx[i] = ax * k;
        vy[i] = ay * k;
        moving++;
      }
    }
    watch?.(x, y);
  }
  // The striker is taken off the board; the coins that a blow left a hair's breadth in each other are moved apart.
  const at = live.indexOf(STRIKER);
  if (at >= 0) live.splice(at, 1);
  rest(live, x, y);
  for (let a = 0; a < live.length; a++) {
    const i = live[a]!;
    if (falls(x[i]!, y[i]!, IN_COIN)) {
      on[i] = 0;
      fell.push(i);
      last = steps;
      live.splice(a, 1);
      a--;
    }
  }
  const xy = new Array<number>(2 * COINS).fill(0);
  const left = new Array<boolean>(COINS).fill(false);
  for (const i of live) {
    xy[2 * i] = Math.floor(x[i]! + 0.5) + 0;
    xy[2 * i + 1] = Math.floor(y[i]! + 0.5) + 0;
    left[i] = true;
  }
  return { xy, on: left, fell, last, first, steps };
}

/** Is a disc here in one of the four pockets? */
function falls(x: number, y: number, near: number): boolean {
  const px = (x < 0 ? -x : x) - HOLE;
  const py = (y < 0 ? -y : y) - HOLE;
  return px * px + py * py <= near * near;
}

/** Up to forty times over all pairs: whoever still lies in another is moved out of it, half each, and stays on the board. */
function rest(live: readonly number[], x: Float64Array, y: Float64Array): void {
  const reach = COIN + COIN;
  const lim = HALF - COIN;
  for (let n = 0; n < 40; n++) {
    let calm = true;
    for (let a = 0; a < live.length; a++) {
      const i = live[a]!;
      for (let b = a + 1; b < live.length; b++) {
        const j = live[b]!;
        const dx = x[j]! - x[i]!;
        const dy = y[j]! - y[i]!;
        const far = dx * dx + dy * dy;
        if (far >= reach * reach - 3000) continue; // half a hundredth of a millimetre
        calm = false;
        const d = Math.sqrt(far);
        const push = (reach - d) / (2 * (d > 0 ? d : 1));
        const ux = d > 0 ? dx : 1;
        x[i] = inside(x[i]! - ux * push, lim);
        y[i] = inside(y[i]! - dy * push, lim);
        x[j] = inside(x[j]! + ux * push, lim);
        y[j] = inside(y[j]! + dy * push, lim);
      }
    }
    if (calm) return;
  }
}

const inside = (v: number, lim: number): number => (v > lim ? lim : v < -lim ? -lim : v);
