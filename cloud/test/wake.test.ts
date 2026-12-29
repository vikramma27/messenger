// Wake-up signals through Google, with a stand-in for Google (test/standin.ts): when a phone is woken and when not,
// what Google learns, dead addresses, storms, order, and that a message still waits when Google refuses or is down.
import { describe, it, mock } from "node:test";
import assert from "node:assert/strict";
import { Phone, Server, joined } from "./harness.ts";
import { standInGoogle } from "./standin.ts";
import { SENDER_URGENT, SENDER_WAKES, Waker, pause } from "../src/wake.ts";
import type { Store } from "../src/store.ts";

async function world(vars: Record<string, string> = {}, withKey = true) {
  const g = standInGoogle();
  const s = await Server.start({ vars, secrets: withKey ? { FCM_KEY: g.key } : {}, outbound: (r) => g.outbound(r) });
  const a = await joined(s, "host_one");
  const b = await joined(s, "guest_one");
  return { g, s, a, b };
}

const send = (from: Phone, to: Phone, guid: string, extra: Record<string, unknown> = {}) =>
  from.want(200, from.do("POST", "/v1/messages", { envelopes: [from.env(guid, to, `text ${guid}`, extra)] }));

const settle = () => new Promise((r) => setTimeout(r, 150));

describe("wake-ups through Google", () => {
  it("a sleeping phone is woken once, and Google learns nothing but that", async () => {
    const { g, s, a, b } = await world();
    try {
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-0001" }));
      assert.deepEqual(g.checks, ["address-of-b-0001"]); // checked with Google first, without waking anybody
      assert.equal(g.wakes.length, 0);
      for (let i = 1; i <= 5; i++) await send(a, b, `message-${i}-guid`);
      await settle();
      assert.equal(g.wakes.length, 1, "one wake-up for five messages");
      const w = g.wakes[0]!;
      assert.equal(w.address, "address-of-b-0001");
      assert.deepEqual(w.body.message.data, { w: "1" });
      assert.deepEqual(w.body.message.android, { priority: "HIGH", ttl: "86400s" }); // no collapse_key: Google holds such signals back after 20
      const said = JSON.stringify(w.body);
      for (const secret of [a.account, b.account, "message-1-guid", "text"]) assert.ok(!said.includes(secret), "Google must not learn " + secret);
      // The phone comes: it is told that it can be woken, and gets everything, in order.
      b.eager = true;
      await b.connect();
      assert.equal((await b.next("wake")).raw.known, true);
      const got: string[] = [];
      while (got.length < 5) for (const m of (await b.next("msgs")).msgs) got.push(Buffer.from(m.body, "base64").toString());
      assert.deepEqual(got, [1, 2, 3, 4, 5].map((i) => `text message-${i}-guid`));
      assert.equal(g.wakes.length, 1);
    } finally {
      await s.stop();
    }
  });

  it("one sender cannot empty somebody's battery, and keeps nobody else from waking the phone", () => {
    mock.timers.enable({ apis: ["Date"], now: 1_800_000_000_000 });
    try {
      let sent = 0;
      const w = new Waker({ project: "p", email: "e", pem: "k", tokenUri: "https://localhost" }, { wakeAddress: () => "address", dropWake: () => undefined, setting: () => undefined, setSetting: () => undefined } as unknown as Store, () => undefined);
      w.send = async () => { sent++; return "sent"; };
      for (let i = 0; i < 200; i++) { w.want("person", 1, 1, "stranger"); w.came("person", 1); }
      assert.equal(sent, SENDER_WAKES);
      w.want("person", 1, 1, "friend");
      assert.equal(sent, SENDER_WAKES + 1, "a friend's message wakes it as ever");
      w.came("person", 1);
      mock.timers.tick(5 * 60_000);
      for (let i = 0; i < 20; i++) { w.want("person", 1, 1, "stranger"); w.came("person", 1); }
      assert.equal(sent, SENDER_WAKES + 6, "one a minute after that");
      // Calls to a phone that does not come: every half a minute at first, then no oftener than a message.
      sent = 0;
      for (let i = 0; i < 120; i++) { w.want("other", 1, 2, "stranger"); mock.timers.tick(31_000); }
      assert.ok(sent >= SENDER_URGENT && sent < 40, `${sent} of 120`);
    } finally {
      mock.timers.reset();
    }
  });

  it("a phone that does not come is woken at growing intervals, and for a call soon", () => {
    assert.deepEqual([1, 2, 3, 4, 5, 60].map((n) => pause(n, 1) / 60_000), [10, 20, 40, 60, 60, 60]);
    assert.deepEqual([1, 9].map((n) => pause(n, 2)), [30_000, 30_000]);
    let kept = 0; // what lies ready at Google, which keeps a day, when a phone was off that long and somebody writes all the time
    for (let t = 0; t < 86_400_000; t += pause(kept, 1)) kept++;
    assert.ok(kept < 30, `${kept}: far from the 100 after which Google throws all of them away`);
  });

  it("never while the line is open; again only after the phone has come", async () => {
    const { g, s, a, b } = await world();
    try {
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-0002" }));
      b.eager = true;
      await b.connect();
      await send(a, b, "while-open-guid");
      await b.next("msgs");
      await settle();
      assert.equal(g.wakes.length, 0);
      b.close();
      await b.closed().catch(() => undefined);
      await settle();
      await send(a, b, "after-close-1");
      await send(a, b, "after-close-2");
      await settle();
      assert.equal(g.wakes.length, 1);
      await b.connect(); // it came
      b.close();
      await settle();
      await send(a, b, "after-came-guid");
      await settle();
      assert.equal(g.wakes.length, 2);
    } finally {
      await s.stop();
    }
  });

  it("signals that show nothing never wake; calls do, and older apps' messages do", async () => {
    const { g, s, a, b } = await world();
    try {
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-0003" }));
      await send(a, b, "read-mark-guid", { wake: 0 });
      await send(a, b, "typing-guid", { ephemeral: true });
      await settle();
      assert.equal(g.wakes.length, 0, "read marks, typing, status: nothing");
      await send(a, b, "old-app-guid"); // says nothing about waking: as a message
      await settle();
      assert.equal(g.wakes.length, 1);
      await send(a, b, "ring-guid", { wake: 2 }); // a call just after: the phone is on its way already
      await settle();
      assert.equal(g.wakes.length, 1, "no storm, also for a call");
    } finally {
      await s.stop();
    }
  });

  it("a call wakes a phone that was not woken", async () => {
    const { g, s, a, b } = await world();
    try {
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-0004" }));
      await send(a, b, "ring-guid", { wake: 2 });
      await settle();
      assert.equal(g.wakes.length, 1);
    } finally {
      await s.stop();
    }
  });

  it("a line that is open but does not answer: the phone is woken", async () => {
    const { g, s, a, b } = await world();
    try {
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-0005" }));
      await b.connect(); // confirms nothing: a phone whose network went away without a word
      await send(a, b, "to-silent-guid");
      await settle();
      assert.equal(g.wakes.length, 1);
      await send(a, b, "to-silent-again");
      await settle();
      assert.equal(g.wakes.length, 1);
    } finally {
      await s.stop();
    }
  });

  it("a dead address is forgotten; the message still waits and the phone learns it must keep its own line", async () => {
    const { g, s, a, b } = await world();
    try {
      await b.fails(400, "address", "PUT", "/v1/wake", { address: "dead-from-the-start" });
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-0006" }));
      assert.equal((await s.stats() as any).wakePhones, 1);
      g.dead.add("address-of-b-0006");
      await send(a, b, "to-dead-guid");
      await settle();
      assert.equal((await s.stats() as any).wakePhones, 0);
      b.eager = true;
      await b.connect();
      assert.equal((await b.next("wake")).raw.known, false);
      assert.deepEqual((await b.next("msgs")).msgs.map((m: any) => m.guid), ["to-dead-guid"]);
    } finally {
      await s.stop();
    }
  });

  it("Google down: the address stays, the message waits", async () => {
    const { g, s, a, b } = await world();
    try {
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-0007" }));
      g.down = true;
      await send(a, b, "while-down-guid");
      await settle();
      const st = (await s.stats()) as any;
      assert.equal(st.wakePhones, 1);
      assert.equal(st.wakeLast, "later");
      b.eager = true;
      await b.connect();
      assert.deepEqual((await b.next("msgs")).msgs.map((m: any) => m.guid), ["while-down-guid"]);
    } finally {
      await s.stop();
    }
  });

  it("every no of Google is understood: a sign-in that ran out, too many, another project's address, a wrong one", async () => {
    const { g, s, a, b } = await world();
    try {
      const put = (n: number) => b.want(200, b.do("PUT", "/v1/wake", { address: `address-of-b-010${n}` }));
      const phones = async () => ((await s.stats()) as any).wakePhones;
      const come = async () => { b.eager = true; await b.connect(); await b.next("msgs"); await settle(); b.close(); await b.closed(); await settle(); };
      await put(1);
      const signIns = g.tokens;
      g.answers.push({ status: 401 }); // the hour of the access token is over: a new one, and once more
      await send(a, b, "token-ran-out-1");
      await settle();
      assert.deepEqual([g.wakes.length, g.tokens], [1, signIns + 1]);
      await come();
      g.answers.push({ status: 429 }); // too many for the moment: a little later, and the address stays
      await send(a, b, "too-many-now-1");
      await settle();
      assert.deepEqual([g.wakes.length, await phones()], [1, 1]);
      await new Promise((r) => setTimeout(r, 2_500));
      assert.equal(g.wakes.length, 2);
      await come();
      let n = 1;
      for (const no of [{ status: 403, body: { error: { status: "PERMISSION_DENIED", details: [{ errorCode: "SENDER_ID_MISMATCH" }] } } }, { status: 400, body: { error: { status: "INVALID_ARGUMENT" } } }]) {
        g.answers.push(no);
        await send(a, b, `not-for-us-${n}-guid`);
        await settle();
        assert.equal(await phones(), 0, `an address that can never work is forgotten (${no.status})`);
        await come();
        await put(++n);
      }
      g.answers.push({ status: 403, body: { error: { status: "PERMISSION_DENIED" } } }); // the key, not the address
      await send(a, b, "key-no-more-guid");
      await settle();
      assert.equal(await phones(), 1);
      b.eager = false;
      await b.connect();
      assert.equal((await b.next("wake")).raw.known, false, "the phone keeps its own line");
    } finally {
      await s.stop();
    }
  });

  it("Google was not reached for a moment: the wake-up is tried again by itself", async () => {
    const { g, s, a, b } = await world();
    try {
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-0014" }));
      g.down = true;
      await send(a, b, "in-a-bad-moment");
      await settle();
      assert.equal(g.wakes.length, 0);
      g.down = false;
      await new Promise((r) => setTimeout(r, 2_500));
      assert.deepEqual(g.wakes.map((w) => w.address), ["address-of-b-0014"]);
      await send(a, b, "a-moment-later-1");
      await settle();
      assert.equal(g.wakes.length, 1, "and still only once until the phone comes");
    } finally {
      await s.stop();
    }
  });

  it("a call after wake-ups that never left is not held back by them", async () => {
    const { g, s, a, b } = await world();
    try {
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-0015" }));
      g.down = true;
      await send(a, b, "before-the-call-1");
      await new Promise((r) => setTimeout(r, 11_000)); // all tries have failed
      g.down = false;
      await send(a, b, "the-call-itself-1", { wake: 2 });
      await settle();
      assert.equal(g.wakes.length, 1);
    } finally {
      await s.stop();
    }
  });

  it("without the key: nothing is woken and the phones keep their own line", async () => {
    const { g, s, a, b } = await world({}, false);
    try {
      await b.fails(409, "wake_off", "PUT", "/v1/wake", { address: "address-of-b-0008" });
      await b.connect();
      assert.equal((await b.next("wake")).raw.known, false);
      await send(a, b, "no-key-guid");
      assert.equal(g.wakes.length + g.checks.length, 0);
    } finally {
      await s.stop();
    }
  });

  it("a key Google refuses is said so, and the phone keeps its own line", async () => {
    const { g, s, b } = await world();
    try {
      g.refuseKey = true;
      await b.fails(503, "wake_refused", "PUT", "/v1/wake", { address: "address-of-b-0009" });
      assert.equal((await s.stats() as any).wakePhones, 0);
    } finally {
      await s.stop();
    }
  });

  it("the address is replaced, removed with the phone, the account, or on request; writes only when it changes", async () => {
    const { s, a, b } = await world();
    try {
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-0010" }));
      await s.resetMeter();
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-0010" }));
      assert.equal((await s.meter()).rowsWritten, 0, "the same address again writes nothing");
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-0011" }));
      assert.equal((await s.stats() as any).wakePhones, 1);
      await b.want(200, b.do("DELETE", "/v1/wake"));
      assert.equal((await s.stats() as any).wakePhones, 0);
      await a.want(200, a.do("PUT", "/v1/wake", { address: "address-of-a-0012" }));
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-0013" }));
      await a.want(200, a.do("DELETE", "/v1/accounts/me"));
      assert.equal((await s.stats() as any).wakePhones, 1);
      const second = new Phone(s);
      await second.want(200, second.addTo(b.account, false, b.recovery));
      await second.want(200, second.do("PUT", "/v1/wake", { address: "address-of-b2-0014" }));
      await b.want(200, b.do("DELETE", `/v1/devices/${second.device}`));
      assert.equal((await s.stats() as any).wakePhones, 1);
    } finally {
      await s.stop();
    }
  });

  it("a game: the person on turn is woken, the others' live signs never", async () => {
    const { g, s, a, b } = await world();
    try {
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-0016" }));
      const made = (await a.do("POST", "/v1/rooms", { kind: "beads" })).json;
      const path = `/v1/rooms/${made.id}`;
      await b.want(200, b.do("POST", `${path}/join`, { secret: made.secret }));
      await settle();
      assert.equal(g.wakes.length, 0, "joining is no turn");
      let v = (await a.do("POST", `${path}/start`, {})).json;
      if (v.game?.turn === v.you) v = (await a.do("POST", `${path}/action`, { action: { type: "drop", col: 3 } })).json;
      await settle();
      assert.equal(g.wakes.length, 1, "woken for the turn: " + JSON.stringify(v.game?.turn));
    } finally {
      await s.stop();
    }
  });

  it("a game: connecting, looking and going away wake nobody; only what happens at the table does", async () => {
    const { g, s, a, b } = await world();
    try {
      for (const [p, n] of [[a, 1], [b, 2]] as const) await p.want(200, p.do("PUT", "/v1/wake", { address: `address-of-game-000${n}` }));
      const made = (await a.do("POST", "/v1/rooms", { kind: "beads" })).json;
      const path = `/v1/rooms/${made.id}`;
      await b.want(200, b.do("POST", `${path}/join`, { secret: made.secret }));
      let v = (await a.do("POST", `${path}/start`, {})).json;
      const [on, other] = v.game.turn === v.you ? [a, b] : [b, a];
      await settle();
      const first = g.wakes.length;
      assert.ok(first <= 1, "for the start: whoever begins");
      // The one on turn comes, looks at something else and goes, again and again; so does the other.
      for (const p of [on, other, on, other]) {
        await p.connect();
        await p.next("room");
        p.frame({ t: "at", room: made.id });
        await p.next("room");
        p.close();
        await p.closed();
        await settle();
      }
      assert.equal(g.wakes.length, first, "nobody is woken because somebody came or went");
      await on.want(200, on.do("POST", `${path}/action`, { action: { type: "drop", col: 3 } }));
      await settle();
      assert.equal(g.wakes.length, first + 1, "the turn went over: that is news");
      v = (await other.do("GET", path)).json;
      assert.ok(v.turnAt > 0 && v.game.turn === v.you, "since when, so that a phone says each turn once");
      assert.equal((await other.do("GET", path)).json.turnAt, v.turnAt);
      // The table is open on the phone of the one whose turn comes: no wake-up.
      await on.connect();
      on.frame({ t: "at", room: made.id });
      await on.next("room");
      await other.want(200, other.do("POST", `${path}/action`, { action: { type: "drop", col: 3 } }));
      await settle();
      assert.equal(g.wakes.length, first + 1);
    } finally {
      await s.stop();
    }
  });

  it("called back to the table while the phone sleeps: it is woken, and hears of it until the person comes", async () => {
    const { g, s, a, b } = await world();
    try {
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-0017" }));
      const made = (await a.do("POST", "/v1/rooms", { kind: "words" })).json;
      const path = `/v1/rooms/${made.id}`;
      await b.want(200, b.do("POST", `${path}/join`, { secret: made.secret }));
      await settle();
      assert.equal(g.wakes.length, 0);
      await a.want(200, a.do("POST", `${path}/call`, { seat: 1 }));
      await a.fails(409, "too_soon", "POST", `${path}/call`, { seat: 1 });
      await settle();
      assert.equal(g.wakes.length, 1);
      await b.connect();
      const at = (await b.next("room")).room.calledAt;
      assert.ok(at > 0, "told after the wake-up");
      assert.equal((await b.do("GET", path)).json.calledAt, at, "until they come");
      assert.equal((await a.do("GET", path)).json.calledAt, undefined, "only to whom it is about");
      b.frame({ t: "at", room: made.id });
      await b.next("room");
      assert.equal((await b.do("GET", path)).json.calledAt, undefined);
    } finally {
      await s.stop();
    }
  });

  it("my turn comes while the app shows something else: the phone is woken, its line may be dead", async () => {
    const { g, s, a, b } = await world();
    try {
      for (const [p, n] of [[a, 1], [b, 2]] as const) await p.want(200, p.do("PUT", "/v1/wake", { address: `address-of-look-000${n}` }));
      const made = (await a.do("POST", "/v1/rooms", { kind: "beads" })).json;
      const path = `/v1/rooms/${made.id}`;
      await b.want(200, b.do("POST", `${path}/join`, { secret: made.secret }));
      const v = (await a.do("POST", `${path}/start`, {})).json;
      const [on, other] = v.game.turn === v.you ? [a, b] : [b, a];
      await settle();
      await other.connect(); // connected, and nobody looks at the table
      await other.next("room");
      await settle();
      const before = g.wakes.length;
      await on.want(200, on.do("POST", `${path}/action`, { action: { type: "drop", col: 3 } }));
      await settle();
      assert.equal(g.wakes.length, before + 1);
    } finally {
      await s.stop();
    }
  });

  it("the line dies while waiting messages are handed out: the next one wakes the phone", async () => {
    const { g, s, a, b } = await world({ HAND_MS: "300" });
    try {
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-0018" }));
      await send(a, b, "waits-before-1");
      await settle();
      assert.equal(g.wakes.length, 1);
      await b.connect(); // takes what waited and never says another word
      await b.next("msgs");
      await new Promise((r) => setTimeout(r, 600));
      await send(a, b, "ring-later-guid", { wake: 2 });
      await settle();
      assert.equal(g.wakes.length, 2);
    } finally {
      await s.stop();
    }
  });

  it("a wake-up over a line that was only slow does not hold back the next one", async () => {
    const { g, s, a, b } = await world({ HAND_MS: "200" });
    try {
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-0019" }));
      await b.connect();
      await send(a, b, "slow-line-guid"); // not confirmed in time: woken
      await settle();
      assert.equal(g.wakes.length, 1);
      b.ack((await b.next("msgs")).msgs);
      await settle();
      b.close(); // the app is put away
      await b.closed();
      await settle();
      await send(a, b, "after-slow-guid");
      await settle();
      assert.equal(g.wakes.length, 2);
    } finally {
      await s.stop();
    }
  });

  it("Google's sign-in is away for a moment: nothing is forgotten, and the wake-up is tried again", async () => {
    const { g, s, a, b } = await world();
    try {
      g.signInDown = true;
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-0020" })); // not "refused": the phone keeps Google
      await send(a, b, "sign-in-down-guid");
      await settle();
      assert.equal(g.wakes.length, 0);
      g.signInDown = false;
      await new Promise((r) => setTimeout(r, 2_500));
      assert.equal(g.wakes.length, 1);
    } finally {
      await s.stop();
    }
  });

  it("a key that Google takes back later: the phones hear it and keep their own line, until it works again", async () => {
    const { g, s, a, b } = await world();
    const known = async () => { await b.connect(); const k = (await b.next("wake")).raw.known; b.close(); await b.closed(); return k; };
    try {
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-0021" }));
      assert.equal(await known(), true);
      g.refuseKey = true;
      await s.admin("POST", "/admin/test/forget"); // the access token of the hour is gone
      await send(a, b, "key-taken-back");
      await settle();
      assert.equal(await known(), false);
      await s.admin("POST", "/admin/test/forget");
      assert.equal(await known(), false, "also after the service forgot its memory");
      g.refuseKey = false;
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-0021" }));
      assert.equal(await known(), true);
    } finally {
      await s.stop();
    }
  });

  it("an account deleted while Google is still asked about its phone leaves no address behind", async () => {
    const { g, s, b } = await world();
    try {
      g.slow = 700;
      const asked = b.do("PUT", "/v1/wake", { address: "address-of-b-0022" });
      await new Promise((r) => setTimeout(r, 250));
      await b.want(200, b.do("DELETE", "/v1/accounts/me"));
      await asked;
      assert.equal((await s.stats() as any).wakePhones, 0);
    } finally {
      await s.stop();
    }
  });

  it("whether somebody is in a call: asked without haste, only for who may know, and only a phone that says such things", async () => {
    const { g, s, a, b } = await world();
    const say = (p: Phone, f: unknown) => p.ws!.send(JSON.stringify(f));
    try {
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-0001" }));
      a.eager = b.eager = true;
      await a.connect();
      await b.connect();
      say(a, { t: "seen", on: true, to: [b.account] });
      await a.next("last");
      say(a, { t: "ask", who: b.account });
      await settle();
      b.ws!.close();
      await settle();
      say(a, { t: "ask", who: b.account });
      await settle();
      assert.equal(g.wakes.length, 0, "a phone that never spoke of calls is left alone");
      await b.connect();
      say(b, { t: "busy", for: 0 });
      await settle();
      b.ws!.close();
      await settle();
      say(a, { t: "ask", who: b.account });
      await settle();
      assert.equal(g.wakes.length, 0, "who may not know gets nothing and wakes nobody");
      await b.connect();
      say(b, { t: "seen", on: true, to: [a.account] });
      await b.next("last");
      say(a, { t: "ask", who: b.account });
      await settle();
      assert.equal(g.wakes.length, 0, "its line is open: it says so itself");
      b.ws!.close();
      await settle();
      for (let i = 0; i < 3; i++) say(a, { t: "ask", who: b.account });
      await settle();
      assert.equal(g.wakes.length, 1, "asked once");
      assert.deepEqual(g.wakes[0]!.body.message.android, { priority: "NORMAL", ttl: "20s" });
      assert.deepEqual(g.wakes[0]!.body.message.data, { w: "1" });
      await b.connect();
      say(b, { t: "busy", for: 60 });
      const left = (await a.next("busy")).raw.of[b.account];
      assert.ok(left > 55_000 && left <= 60_000, `${left}`);
      b.ws!.close();
      await settle();
      say(a, { t: "ask", who: b.account });
      assert.ok((await a.next("busy")).raw.of[b.account] > 0, "what is known is said at once");
      // The quiet question holds back no message.
      await send(a, b, "after-the-question");
      await settle();
      assert.equal(g.wakes.length, 2);
      assert.equal(g.wakes[1]!.body.message.android.priority, "HIGH");
    } finally {
      await s.stop();
    }
  });

  it("costs: one request to Google per wake-up, one sign-in an hour, no write for waking", async () => {
    const { g, s, a, b } = await world();
    try {
      await b.want(200, b.do("PUT", "/v1/wake", { address: "address-of-b-0015" }));
      await send(a, b, "warm-up-guid");
      await settle();
      const c = new Phone(s);
      await c.want(200, c.register("guest_two"));
      await s.resetMeter();
      await send(a, c, "no-address-guid"); // a phone that cannot be woken: as before
      const plain = (await s.meter()).rowsWritten;
      await s.admin("POST", "/admin/test/forget"); // as if the object was evicted: waking may happen once more
      await s.resetMeter();
      await send(a, b, "after-eviction-guid");
      await settle();
      assert.equal((await s.meter()).rowsWritten, plain, "waking writes nothing");
      assert.equal(g.wakes.length, 2);
      assert.equal(g.tokens, 2, "one sign-in at Google, again only after the eviction");
    } finally {
      await s.stop();
    }
  });
});
