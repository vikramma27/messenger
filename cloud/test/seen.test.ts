// When somebody was last here: exactly when the app left the screen, only for the contacts who may know, and never because a phone
// fetched or confirmed a message by itself.
import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { Phone, Server, joined } from "./harness.ts";

const pause = (ms: number) => new Promise((r) => setTimeout(r, ms));
const say = (p: Phone, f: unknown) => p.ws!.send(JSON.stringify(f));
const online = async (p: Phone) => { p.eager = true; await p.connect(); await p.next("idle"); };
/** The app comes on the screen; what the service knows of the others. */
const comes = async (p: Phone, ...to: Phone[]): Promise<Record<string, number>> => { say(p, { t: "seen", on: true, to: to.map((x) => x.account) }); return (await p.next("last")).raw.of; };
const leaves = async (p: Phone) => { say(p, { t: "seen", on: false }); await pause(150); };
const near = (at: number | undefined, t: number, slack = 1_500) => assert.ok(at !== undefined && Math.abs(at - t) < slack, `${at} is not near ${t}`);

async function three(): Promise<{ s: Server; a: Phone; b: Phone; c: Phone }> {
  const s = await Server.start();
  return { s, a: await joined(s, "guest_one"), b: await joined(s, "guest_two"), c: await joined(s, "guest_three") };
}

describe("last here", () => {
  it("is the moment the app was left, also when a message woke the phone much later", async () => {
    const { s, a, b, c } = await three();
    try {
      await online(b);
      assert.deepEqual(await comes(b, a), {}, "nothing is known at first");
      const left = Date.now();
      await leaves(b);
      b.ws!.close();
      await pause(2_500);
      // The phone comes on the line by itself, takes a message and confirms it: nobody looked at it.
      await online(a);
      await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("guid-seen-1", b, "hello")] }));
      await online(b);
      await pause(300);
      b.ws!.close();
      await pause(300);
      near((await comes(a, b))[b.account], left);
      // Somebody who was not named learns nothing, and who names nobody neither.
      await online(c);
      assert.deepEqual(await comes(c, a, b), {});
    } finally {
      await s.stop();
    }
  });

  it("who has the app open is left out, and a line that breaks counts as leaving", async () => {
    const { s, a, b } = await three();
    try {
      await online(a);
      await online(b);
      await comes(b, a);
      assert.deepEqual(await comes(a, b), {});
      const broke = Date.now();
      b.ws!.close();
      await pause(400);
      near((await comes(a, b))[b.account], broke);
    } finally {
      await s.stop();
    }
  });

  it("hidden means that nothing is kept, and one who hides hears nothing", async () => {
    const { s, a, b } = await three();
    try {
      await online(a);
      await online(b);
      await comes(b, a);
      await leaves(b);
      near((await comes(a, b))[b.account], Date.now());
      assert.deepEqual(await comes(b), {}); // names nobody
      await leaves(b);
      assert.deepEqual(await comes(a, b), {});
    } finally {
      await s.stop();
    }
  });

  it("costs one row for each time somebody was here", async () => {
    const { s, a, b } = await three();
    try {
      await online(a);
      await comes(a, b);
      await leaves(a);
      await s.resetMeter();
      for (let i = 0; i < 5; i++) { await comes(a, b); await leaves(a); }
      assert.ok((await s.meter()).rowsWritten <= 5, JSON.stringify(await s.meter()));
    } finally {
      await s.stop();
    }
  });

  it("nonsense does no harm", async () => {
    const { s, a, b } = await three();
    try {
      await online(a);
      for (const f of [{ t: "seen" }, { t: "seen", on: 1, to: [] }, { t: "seen", on: true }, { t: "seen", on: true, to: "x" }, { t: "seen", on: true, to: ["a b"] }, { t: "seen", on: true, to: Array(1_001).fill("x") }, { t: "seen", on: false }]) say(a, f);
      assert.deepEqual(await comes(a, b), {});
      await a.want(200, a.do("DELETE", "/v1/accounts/me"));
    } finally {
      await s.stop();
    }
  });
});

describe("in another call", () => {
  const calls = (p: Phone, n: number) => say(p, { t: "busy", for: n });
  const heard = async (p: Phone): Promise<Record<string, number>> => (await p.next("busy")).raw.of;

  it("is said at once to those who may know, and to who comes later", async () => {
    const { s, a, b, c } = await three();
    try {
      for (const p of [a, b, c]) await online(p);
      await comes(a, b);
      await comes(c, b);
      await comes(b, a); // only the first may know
      await leaves(b); // the phone is at the ear, or in the pocket
      calls(b, 60);
      const left = (await heard(a))[b.account]!;
      assert.ok(left > 55_000 && left <= 60_000, `${left}`);
      say(c, { t: "seen", on: true, to: [b.account, a.account] });
      await c.next("last");
      calls(b, 0);
      assert.equal((await heard(a))[b.account], 0);
      calls(b, 90);
      await heard(a);
      await leaves(a);
      assert.deepEqual(await comes(a, b).then(() => heard(a)).then((x) => Object.keys(x)), [b.account], "who comes later hears it as well");
      assert.deepEqual(c.take("busy"), [], "nobody else learns it");
    } finally {
      await s.stop();
    }
  });

  it("runs out by itself, and hidden means that nothing is kept", async () => {
    const { s, a, b } = await three();
    try {
      await online(a);
      await online(b);
      await comes(b, a);
      await comes(a);
      calls(b, 1);
      await pause(1_300);
      say(a, { t: "seen", on: true, to: [b.account] });
      await a.next("last");
      await pause(200);
      assert.deepEqual(a.take("busy"), [], "it is over");
      calls(b, 60);
      await heard(a);
      calls(b, -1);
      assert.equal((await heard(a))[b.account], 0, "taken back: the call is no longer known");
      await comes(b); // names nobody
      calls(b, 60);
      await pause(200);
      await comes(a, b);
      await pause(200);
      assert.deepEqual(a.take("busy"), [], "hidden");
      for (const n of [-2, 1.5, 7201, "60", null, undefined]) say(b, { t: "busy", for: n });
      await pause(200);
      assert.deepEqual(await comes(b, a), {}, "nonsense does no harm");
    } finally {
      await s.stop();
    }
  });
});
