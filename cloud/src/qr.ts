// A QR code for a short text, drawn by our own code (ISO/IEC 18004: byte mode, error correction M, up to 180 characters).
// Only recovery.mjs uses it, on the owner's computer; the service does not.

/** For each version from 1: the check words of a block, and the data words of its blocks. */
const BLOCKS: [number, number[]][] = [
  [10, [16]], [16, [28]], [26, [44]], [18, [32, 32]], [24, [43, 43]], [16, [27, 27, 27, 27]], [18, [31, 31, 31, 31]], [22, [38, 38, 39, 39]], [22, [36, 36, 36, 37, 37]],
];
const ALIGN = [[], [6, 18], [6, 22], [6, 26], [6, 30], [6, 34], [6, 22, 38], [6, 24, 42], [6, 26, 46]];

const EXP = new Uint8Array(512), LOG = new Uint8Array(256);
for (let i = 0, x = 1; i < 255; i++) {
  EXP[i] = EXP[i + 255] = x;
  LOG[x] = i;
  x = x & 128 ? (x << 1) ^ 0x11d : x << 1;
}
const mul = (a: number, b: number): number => (a && b ? EXP[LOG[a]! + LOG[b]!]! : 0);

/** The check words of one block (Reed-Solomon). */
export function checkWords(data: number[], n: number): number[] {
  let gen = [1];
  for (let i = 0; i < n; i++) {
    const next = new Array<number>(gen.length + 1).fill(0);
    gen.forEach((g, k) => {
      next[k]! ^= g;
      next[k + 1]! ^= mul(g, EXP[i]!);
    });
    gen = next;
  }
  const rest = [...data, ...new Array<number>(n).fill(0)];
  for (let i = 0; i < data.length; i++) {
    const f = rest[i]!;
    if (f) gen.forEach((g, k) => { rest[i + k]! ^= mul(g, f); });
  }
  return rest.slice(data.length);
}

/** [value] followed by the remainder of its division by [poly], as the format and version words want it. */
function withRest(value: number, bits: number, poly: number): number {
  let r = value << bits;
  for (let i = 31 - Math.clz32(r); i >= bits; i = 31 - Math.clz32(r)) r ^= poly << (i - bits);
  return (value << bits) | r;
}

export const MASKS: ((x: number, y: number) => boolean)[] = [
  (x, y) => (x + y) % 2 === 0, (_, y) => y % 2 === 0, (x) => x % 3 === 0, (x, y) => (x + y) % 3 === 0,
  (x, y) => (Math.floor(x / 3) + Math.floor(y / 2)) % 2 === 0, (x, y) => ((x * y) % 2) + ((x * y) % 3) === 0,
  (x, y) => (((x * y) % 2) + ((x * y) % 3)) % 2 === 0, (x, y) => (((x + y) % 2) + ((x * y) % 3)) % 2 === 0,
];

/** How hard a pattern is to read; the mask with the least is taken. */
function penalty(m: boolean[][]): number {
  const n = m.length;
  let p = 0, dark = 0;
  const lines = [...m, ...m.map((_, x) => m.map((row) => row[x]!))];
  for (const l of lines) {
    for (let i = 0, run = 0; i < n; i++) {
      run = i > 0 && l[i] === l[i - 1] ? run + 1 : 1;
      if (run === 5) p += 3;
      else if (run > 5) p++;
    }
    const s = l.map((d) => (d ? "1" : "0")).join("");
    for (let i = 0; i + 11 <= n; i++) if (s.startsWith("10111010000", i) || s.startsWith("00001011101", i)) p += 40;
  }
  for (let y = 0; y < n; y++) {
    for (let x = 0; x < n; x++) {
      if (m[y]![x]) dark++;
      if (x && y && m[y]![x] === m[y]![x - 1] && m[y]![x] === m[y - 1]![x] && m[y]![x] === m[y - 1]![x - 1]) p += 3;
    }
  }
  return p + 10 * Math.floor(Math.abs((dark * 20) / (n * n) - 10));
}

/** The squares of the code, dark ones true, without the quiet edge around them. */
export function qr(text: string): boolean[][] {
  const bytes = [...new TextEncoder().encode(text)];
  const version = BLOCKS.findIndex(([, b]) => b.reduce((a, x) => a + x, 0) >= bytes.length + 2) + 1;
  if (version === 0) throw new Error("too long for this code");
  const [checks, sizes] = BLOCKS[version - 1]!;
  const room = sizes.reduce((a, x) => a + x, 0);

  // what it says: byte mode, the length, the bytes, an end, and filling
  const data: number[] = [];
  let half = 4; // the mode, four bits
  for (const b of [bytes.length, ...bytes]) {
    data.push((half << 4) | (b >> 4));
    half = b & 15;
  }
  data.push(half << 4);
  for (let fill = 0xec; data.length < room; fill ^= 0xec ^ 0x11) data.push(fill);

  // in blocks, each with its check words, and then one word of each block in turn
  let at = 0;
  const blocks = sizes.map((s) => data.slice(at, (at += s)));
  const extra = blocks.map((b) => checkWords(b, checks));
  const words: number[] = [];
  for (let i = 0; i < Math.max(...sizes); i++) for (const b of blocks) if (i < b.length) words.push(b[i]!);
  for (let i = 0; i < checks; i++) for (const e of extra) words.push(e[i]!);

  const n = 17 + 4 * version;
  const m: (boolean | null)[][] = Array.from({ length: n }, () => new Array<boolean | null>(n).fill(null));
  const set = (x: number, y: number, dark: boolean): void => { if (x >= 0 && y >= 0 && x < n && y < n) m[y]![x] = dark; };
  for (const [cx, cy] of [[3, 3], [n - 4, 3], [3, n - 4]] as const) {
    for (let dy = -4; dy <= 4; dy++) for (let dx = -4; dx <= 4; dx++) { const r = Math.max(Math.abs(dx), Math.abs(dy)); set(cx + dx, cy + dy, r !== 2 && r !== 4); }
  }
  const mid = ALIGN[version - 1]!, end = mid[mid.length - 1];
  for (const cy of mid) {
    for (const cx of mid) {
      if ((cx === 6 && cy === 6) || (cx === 6 && cy === end) || (cx === end && cy === 6)) continue;
      for (let dy = -2; dy <= 2; dy++) for (let dx = -2; dx <= 2; dx++) set(cx + dx, cy + dy, Math.max(Math.abs(dx), Math.abs(dy)) !== 1);
    }
  }
  for (let i = 8; i < n - 8; i++) {
    m[6]![i] ??= i % 2 === 0;
    m[i]![6] ??= i % 2 === 0;
  }
  if (version >= 7) {
    const v = withRest(version, 12, 0x1f25);
    for (let i = 0; i < 18; i++) {
      const dark = ((v >> i) & 1) === 1, a = n - 11 + (i % 3), b = Math.floor(i / 3);
      set(a, b, dark);
      set(b, a, dark);
    }
  }
  const format = (mask: number): void => {
    const f = withRest(mask, 10, 0x537) ^ 0x5412; // error correction M is 00
    for (let i = 0; i < 15; i++) {
      const dark = ((f >> i) & 1) === 1;
      if (i < 6) set(8, i, dark); else if (i < 8) set(8, i + 1, dark); else if (i === 8) set(7, 8, dark); else set(14 - i, 8, dark);
      if (i < 8) set(n - 1 - i, 8, dark); else set(8, n - 15 + i, dark);
    }
    set(8, n - 8, true);
  };
  format(0); // keeps the places free
  const fixed = m.map((row) => row.map((x) => x !== null));

  let bit = 0;
  for (let right = n - 1, up = true; right > 0; right -= 2, up = !up) {
    if (right === 6) right--;
    for (let k = 0; k < n; k++) {
      const y = up ? n - 1 - k : k;
      for (const x of [right, right - 1]) if (!fixed[y]![x]) m[y]![x] = ((words[bit >> 3] ?? 0) >> (7 - (bit++ & 7))) % 2 === 1;
    }
  }
  const plain = m as boolean[][];
  let best: boolean[][] = [], least = Infinity;
  MASKS.forEach((hit, k) => {
    format(k);
    const tried = plain.map((row, y) => row.map((d, x) => (fixed[y]![x] ? d : d !== hit(x, y))));
    const p = penalty(tried);
    if (p < least) [best, least] = [tried, p];
  });
  return best;
}

/** The code as a picture, dark on white with the quiet edge that cameras need. */
export function qrSvg(text: string): string {
  const m = qr(text), n = m.length + 8;
  const d = m.map((row, y) => row.map((dark, x) => (dark ? `M${x + 4} ${y + 4}h1v1h-1z` : "")).join("")).join("");
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${n} ${n}" shape-rendering="crispEdges" role="img" aria-label="Square code with the link"><path fill="#fff" d="M0 0h${n}v${n}H0z"/><path d="${d}"/></svg>`;
}
