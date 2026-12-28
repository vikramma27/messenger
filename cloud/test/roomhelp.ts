// A table of the service itself for tests of Hushword, without a network: the real Rooms, a store in memory, and a clock that the test moves.
import assert from "node:assert/strict";
import { build } from "esbuild";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { STOCK } from "../src/games/wordlist.ts";

const src = join(dirname(fileURLToPath(import.meta.url)), "..", "src");
const made = await build({
  stdin: { contents: 'export * from "./rooms.ts"; export { Obj } from "./body.ts"; export { loadConfig } from "./config.ts";', resolveDir: src, loader: "ts" },
  bundle: true, write: false, format: "esm", platform: "neutral", target: "es2022", external: ["cloudflare:*"],
});
export const { Rooms, Obj, loadConfig, cryptoRNG } = (await import(`data:text/javascript;base64,${Buffer.from(made.outputFiles[0]!.text).toString("base64")}`)) as any;

/** Words that can be guessed and are never hidden, by their length. */
export const plain = Object.fromEntries(([4, 5, 6] as const).map((n) => [n, STOCK[n].more.match(new RegExp(`.{${n}}`, "g"))!]));
export const DAY = 86400000;
/** The moment it is, for the service too: each test file has a process of its own. */
export const time = { now: Date.UTC(2027, 0, 1) };
Date.now = () => time.now;

/** What the apps of the people at a table say when they sit down. */
const APPS = { one: {}, atOnce: { four: true, alone: true }, turns: { four: true, alone: true, turns: true } };
export type App = keyof typeof APPS;

export class Host {
  readonly saved = new Map<string, string>();
  readonly kept = new Map<string, Uint8Array>();
  readonly store = {
    rooms: () => [...this.saved.values()], saveRoom: (id: string, text: string) => this.saved.set(id, text), deleteRoom: (id: string) => this.saved.delete(id),
    addDuel: () => {}, duel: () => null, duels: () => [], setting: (k: string) => this.kept.get(k), setSetting: (k: string, v: Uint8Array) => this.kept.set(k, v),
  };
  readonly cfg = loadConfig({});
  readonly off = new Set<string>(); // phones without a connection
  readonly away = new Set<string>(); // connected, but the table is not open there
  online(a: string): boolean { return !this.off.has(a); }
  here(a: string): boolean { return !this.off.has(a) && !this.away.has(a); }
  pushRoom(): void {}
  pushLive(): void {}
  readonly woken: string[] = [];
  wakeFor(a: string): void { this.woken.push(a); }
  wantAlarm(): void {}
}

export class Table {
  readonly h: Host;
  rooms: any;
  id = "";
  /** What each person has sent in this round, by account. */
  sent = new Map<string, Set<string>>();
  readonly people: string[];
  constructor(people: string[], app: App | App[], bots: number, clockSeconds: number, four = true, host = new Host(), rooms: any = new Rooms(host)) {
    this.h = host;
    this.rooms = rooms;
    this.people = people;
    const says = (i: number) => APPS[Array.isArray(app) ? app[i]! : app] as any;
    const v = this.rooms.create(people[0], "words", clockSeconds, !!says(0).four, !!says(0).alone, !!says(0).turns);
    this.id = v.id;
    people.slice(1).forEach((p, i) => this.op(p, "join", { secret: v.secret, ...says(i + 1) }));
    for (let i = 0; i < bots; i++) this.op(people[0]!, "addBot");
    if (!four) this.op(people[0]!, "set", { four: false });
  }
  get room(): any { return this.rooms.all().find((r: any) => r.id === this.id); }
  op(who: string, op: string, body: object = {}): any { return this.rooms.op(who, this.id, op, Obj.from(body)); }
  may(who: string, op: string, body: object = {}): boolean { try { this.op(who, op, body); return true; } catch { return false; } }
  start(): void { this.sent.clear(); this.op(this.room.host, "start"); }
  /** [what]: a word, or a number for one that nobody looks for. */
  guess(who: string, what: string | number): boolean {
    const game = this.rooms.get(who, this.id).game;
    const words = plain[game.letters?.[game.at] ?? 5]!;
    const word = typeof what === "string" ? what : words[what % words.length]!;
    if (!this.sent.has(who)) this.sent.set(who, new Set());
    this.sent.get(who)!.add(word);
    return this.may(who, "action", { action: { type: "guess", word, ...(game.kind === "words4" ? { cloth: game.at } : {}) } });
  }
  /** Time goes on, and the alarm rings whenever something is due. False: it never came to rest. */
  pass(ms: number, late = false): void {
    const end = time.now + ms;
    if (late) time.now = end;
    for (let n = 0; ; n++) {
      const due = this.rooms.nextDue();
      if (due === 0 || due > end) break;
      assert.ok(n < 5000, "the table acts without end");
      time.now = Math.max(time.now, due);
      this.rooms.runDue(time.now);
      this.check();
    }
    time.now = end;
  }
  restart(change?: (snapshot: any) => void): void {
    if (change) {
      const o = JSON.parse(this.h.saved.get(this.id)!);
      if (o.snapshot) { const s = JSON.parse(o.snapshot); change(s); o.snapshot = JSON.stringify(s); }
      this.h.saved.set(this.id, JSON.stringify(o));
    }
    this.rooms = new Rooms(this.h);
    assert.ok(this.room, "the table is still there");
  }
  /** Every word on the rows, with the seat it stands for. */
  words(): [number, string][] {
    const r = this.room;
    if (!r?.snap) return [];
    const rows = JSON.parse(r.snap).rows as any[][];
    return r.play === "words4" ? rows.flat().filter((x) => x.word).map((x) => [x.by, x.word]) : rows.flatMap((a, seat) => a.filter((x) => x.word).map((x): [number, string] => [seat, x.word]));
  }
  check(): void {
    const seats = this.room?.seats ?? [];
    for (const [seat, word] of this.words()) assert.ok(seats[seat].bot || this.sent.get(seats[seat].account)?.has(word), `nobody wrote ${word}: it stands for seat ${seat} at ${this.room.play || "words"}`);
  }
}
