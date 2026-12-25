// Wake-up signals through Google, with a stand-in for Google (test/standin.ts): when a phone is woken and when not,
// what Google learns, dead addresses, storms, order, and that a message still waits when Google refuses or is down.
import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { Phone, Server, joined } from "./harness.ts";
import { standInGoogle } from "./standin.ts";

async function world(withKey = true) {
  const g = standInGoogle();
  const s = await Server.start({ secrets: withKey ? { FCM_KEY: g.key } : {}, outbound: (r) => g.outbound(r) });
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
      assert.equal(w.body.message.android.priority, "HIGH");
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
    const { g, s, a, b } = await world(false);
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
