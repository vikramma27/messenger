// Messages that go straight from phone to phone, and files that leave the service once everybody
// has them. The point of most of these tests: nothing may be lost, whatever breaks in between.
import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { Phone, Server, joined, randomData } from "./harness.ts";

const pause = (ms: number) => new Promise((r) => setTimeout(r, ms));
const text = (m: any) => Buffer.from(m.body, "base64").toString();

async function pair(vars: Record<string, string> = {}): Promise<{ s: Server; a: Phone; b: Phone }> {
  const s = await Server.start({ vars });
  return { s, a: await joined(s, "guest_one"), b: await joined(s, "guest_two") };
}

async function online(p: Phone, eager = true): Promise<void> {
  p.eager = eager;
  await p.connect();
  await p.next("idle");
}

async function upload(p: Phone, size: number, extra: Record<string, unknown> = {}): Promise<string> {
  const r = await p.do("POST", "/v1/blobs", { size, ...extra });
  assert.equal(r.status, 200, r.bytes.toString());
  await p.want(200, p.raw("PATCH", `/v1/blobs/${r.json.id}`, randomData(size), { "Upload-Offset": "0" }));
  return r.json.id;
}

describe("straight to a connected phone", () => {
  it("is not stored, comes once, and works both ways at the same moment", async () => {
    const { s, a, b } = await pair({ HAND_MS: "6000" });
    try {
      await online(a);
      await online(b);
      await s.resetMeter();
      const t0 = Date.now();
      // Both wait for the other's confirmation on the connection they are sending on.
      const all = await Promise.all(Array.from({ length: 20 }, (_, i) => [a.live([a.env(`guid-a-${1000 + i}`, b, `a${i}`)]), b.live([b.env(`guid-b-${1000 + i}`, a, `b${i}`)])]).flat());
      assert.ok(all.every((f) => f.t === "sent" && f.ts > 0));
      assert.ok(Date.now() - t0 < 4000, "nobody had to wait for a timeout");
      assert.deepEqual(b.texts(), Array.from({ length: 20 }, (_, i) => `a${i}`));
      assert.deepEqual(a.texts(), Array.from({ length: 20 }, (_, i) => `b${i}`));
      assert.equal((await s.meter()).rowsWritten, 0);
      assert.equal((await s.stats()).queued, 0);
      // The answer was lost and the phone asks again, by either way: nothing new arrives.
      assert.equal((await a.live([a.env("guid-a-1003", b, "again")])).t, "sent");
      await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("guid-a-1003", b, "again")] }));
      await b.connect();
      await b.next("idle");
      assert.deepEqual(b.texts(), []);
    } finally {
      await s.stop();
    }
  });

  it("a phone that does not confirm gets the message stored, and only the first one waits for it", async () => {
    const { s, a, b } = await pair({ HAND_MS: "2500" });
    try {
      await online(b, false);
      await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("guid-slow-1", b, "one")] }));
      assert.equal((await s.stats()).queued, 1);
      const t0 = Date.now();
      await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("guid-slow-2", b, "two")] }));
      assert.ok(Date.now() - t0 < 1500, "a silent phone is not waited for again");
      const first = await b.next("msgs");
      const second = await b.next("msgs");
      assert.deepEqual([...first.msgs, ...second.msgs].map(text), ["one", "two"]);
      b.ack(first.msgs); // late, but it counts
      await pause(100);
      assert.equal((await s.stats()).queued, 1);
      await b.connect();
      const again = await b.next("msgs");
      assert.deepEqual(again.msgs.map(text), ["two"]);
      b.ack(again.msgs);
      await b.next("idle");
      assert.equal((await s.stats()).queued, 0);
    } finally {
      await s.stop();
    }
  });

  it("a connection that breaks in between loses nothing", async () => {
    const { s, a, b } = await pair({ HAND_MS: "6000" });
    try {
      await online(b, false);
      const t0 = Date.now();
      const sent = a.do("POST", "/v1/messages", { envelopes: [a.env("guid-break", b, "hello")] });
      await b.next("msgs");
      b.close(); // read, but never confirmed
      await a.want(200, sent);
      assert.ok(Date.now() - t0 < 4000, "stored as soon as the connection was gone");
      await b.connect();
      assert.deepEqual((await b.next("msgs")).msgs.map(text), ["hello"]);
      // The phone connects anew while a message is on its way over the old connection.
      const next = a.do("POST", "/v1/messages", { envelopes: [a.env("guid-anew", b, "and again")] });
      await pause(50);
      await b.connect();
      await a.want(200, next);
      const got: string[] = [];
      while (!got.includes("and again")) got.push(...(await b.next("msgs")).msgs.map(text));
      assert.deepEqual(got, ["hello", "and again"]);
    } finally {
      await s.stop();
    }
  });

  it("a restart of the service in between loses nothing", async () => {
    const { s, a, b } = await pair({ HAND_MS: "6000" });
    try {
      await online(b, false);
      const e = { envelopes: [a.env("guid-restart", b, "still here")] };
      const sent = a.do("POST", "/v1/messages", e).then((r) => r.status, () => 0);
      await b.next("msgs");
      await s.restart();
      assert.notEqual(await sent, 200, "the sender was never told that it arrived");
      await a.want(200, a.do("POST", "/v1/messages", e)); // so its app sends it again
      await b.connect();
      assert.deepEqual((await b.next("msgs")).msgs.map(text), ["still here"]);
    } finally {
      await s.stop();
    }
  });

  it("older messages come first", async () => {
    const { s, a, b } = await pair();
    try {
      for (let i = 0; i < 70; i++) await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env(`guid-old-${100 + i}`, b, String(i))] }));
      await b.connect();
      const got: string[] = [];
      const first = await b.next("msgs");
      const more = Promise.all([70, 71, 72].map((i) => a.do("POST", "/v1/messages", { envelopes: [a.env(`guid-old-${100 + i}`, b, String(i))] })));
      got.push(...first.msgs.map(text));
      await more;
      b.ack(first.msgs);
      while (got.length < 73) {
        const f = await b.next("msgs");
        got.push(...f.msgs.map(text));
        b.ack(f.msgs);
      }
      assert.deepEqual(got.slice(0, 70), Array.from({ length: 70 }, (_, i) => String(i)));
      assert.deepEqual(got.slice(70).sort(), ["70", "71", "72"]);
      await b.next("idle");
      assert.equal((await s.stats()).queued, 0);
    } finally {
      await s.stop();
    }
  });

  it("a group with one phone connected, one silent and one switched off", async () => {
    const { s, a, b } = await pair({ HAND_MS: "300" });
    try {
      const c = await joined(s, "guest_three");
      const d = await joined(s, "guest_four");
      await online(a);
      await online(b);
      await online(c, false);
      const f = await a.live([b, c, d].map((p) => a.env("guid-group", p, "all")));
      assert.equal(f.t, "sent");
      assert.deepEqual(b.texts(), ["all"]);
      assert.equal((await s.stats()).queued, 2);
      for (const p of [c, d]) {
        p.eager = false;
        await p.connect();
        const m = await p.next("msgs");
        assert.deepEqual(m.msgs.map(text), ["all"]);
        p.ack(m.msgs);
        await p.next("idle");
      }
      assert.equal((await s.stats()).queued, 0);
    } finally {
      await s.stop();
    }
  });

  it("a group at its limit of fifty: everybody gets everything once and in order, also who was away; who was removed gets nothing after that", async () => {
    const s = await Server.start({ vars: { HAND_MS: "6000" } });
    try {
      const all: Phone[] = [];
      for (let i = 0; i < 50; i += 10) await Promise.all([...Array(10).keys()].map(async (k) => { all[i + k] = await joined(s, `member_${i + k}`); }));
      const [a, ...others] = all as [Phone, ...Phone[]];
      const here = others.slice(0, 20), away = others.slice(20);
      const removed = away[0]!;
      await Promise.all([a, ...here].map((p) => online(p)));
      const first = others.map((p) => a.env("guid-of-the-first", p, "one"));
      assert.equal((await a.live(first)).t, "sent");
      assert.equal((await a.live(first)).t, "sent"); // sent again, as after a lost answer
      assert.equal((await s.stats()).queued, away.length);
      assert.equal((await a.live(others.filter((p) => p !== removed).map((p) => a.env("guid-of-the-second", p, "two")))).t, "sent");
      for (const p of here) assert.deepEqual(p.texts(), ["one", "two"]);
      for (const p of away) {
        p.eager = false;
        await p.connect();
        const m = await p.next("msgs");
        assert.deepEqual(m.msgs.map(text), p === removed ? ["one"] : ["one", "two"]);
        p.ack(m.msgs);
        await p.next("idle");
        p.close();
      }
      assert.deepEqual(a.texts(), [], "nothing comes back to who wrote it");
      assert.equal((await s.stats()).queued, 0);
    } finally {
      await s.stop();
    }
  });

  it("refusals over the live connection say the same as over a request", async () => {
    const { s, a, b } = await pair({ NO_LIMITS: "false", SENDER_PER_DAY: "2" });
    try {
      await online(a);
      await online(b);
      const wrong = await a.live([{ ...a.env("guid-wrong", b, "x"), registrationId: 5 }]);
      assert.equal(wrong.t, "no");
      assert.equal(wrong.status, 409);
      assert.equal(wrong.error, "device_mismatch");
      assert.deepEqual(wrong.detail, [{ account: b.account, stale: [1] }]);
      assert.deepEqual([(await a.live([])).status, (await a.live([a.env("short", b, "x")])).error], [400, "envelope"]);
      assert.equal((await a.live([a.env("guid-typing", b, "typing", { ephemeral: true })])).t, "sent");
      assert.deepEqual(b.texts(), ["typing"]);
      // One handed over counts a tenth of one stored: the allowance of two is twenty of them.
      for (let i = 0; i < 20; i++) assert.equal((await a.live([a.env(`guid-many-${i}`, b, "x")])).t, "sent", String(i));
      assert.equal((await a.live([a.env("guid-many-20", b, "x")])).status, 507);
      a.ws!.send(JSON.stringify({ t: "ack", ids: ["x".repeat(70_000)] }));
      assert.equal(await a.closed(), 1009);
    } finally {
      await s.stop();
    }
  });
});

describe("files leave once everybody has them", () => {
  it("not before, and then at once", async () => {
    const { s, a, b } = await pair();
    try {
      const c = await joined(s, "guest_three");
      for (const p of [a, b, c]) await online(p);
      const id = await upload(a, 700_000);
      assert.equal((await a.live([b, c].map((p) => a.env("guid-photo", p, "photo")), [id])).t, "sent");
      const got = async (p: Phone, ids: string[], drop: string[] = []) => {
        p.ws!.send(JSON.stringify({ t: "got", ids, drop }));
        assert.deepEqual((await p.next("got")).raw.ids, [...ids, ...drop]);
      };
      await b.want(200, b.raw("GET", `/v1/blobs/${id}`));
      await got(b, [id]);
      await got(b, [id]); // the same phone says it twice
      await got(b, ["unknown-file"], [id]); // only the owner may take a file back
      assert.equal((await s.stats()).blobs, 1);
      await c.want(200, c.raw("GET", `/v1/blobs/${id}`));
      await got(c, [id]);
      assert.deepEqual([(await s.stats()).blobs, (await s.stats()).blobBytes], [0, 0]);
      await pause(200);
      const f = await s.filesMeter();
      assert.deepEqual([f.blobs, f.chunks], [0, 0]);
      await c.want(404, c.raw("GET", `/v1/blobs/${id}`));

      // Sent again to one phone: only that one counts.
      const again = await upload(a, 1000, { to: b.account, device: b.device });
      await got(c, [again]);
      assert.equal((await s.stats()).blobs, 1);
      await got(b, [again]);
      assert.equal((await s.stats()).blobs, 0);
      // A picture of a person is never counted: it stays for those who come later.
      const picture = await upload(a, 1000);
      await got(b, [picture]);
      await got(c, [picture]);
      assert.equal((await s.stats()).blobs, 1);
      // Taken back by its owner.
      await got(a, [], [picture]);
      assert.equal((await s.stats()).blobs, 0);
    } finally {
      await s.stop();
    }
  });

  it("asked twice while the phone is slow, it is still waited for only once", async () => {
    const { s, a, b } = await pair({ HAND_MS: "600" });
    try {
      const c = await joined(s, "guest_three");
      await online(b, false); // connected, but does not confirm
      const id = await upload(a, 1000);
      const m = { envelopes: [a.env("guid-slowly", b, "photo"), a.env("guid-slowly", c, "photo")], blobs: [id] };
      await Promise.all([1, 2, 3].map(async () => a.want(200, a.do("POST", "/v1/messages", m))));
      assert.equal((await s.stats()).queued, 2);
      for (const p of [b, c]) {
        p.eager = true;
        await p.connect();
        assert.deepEqual((await p.next("msgs")).msgs.map(text), ["photo"]);
        await p.next("idle");
      }
      // Both have the message, and the answer to the sender was lost once more.
      assert.equal((await s.stats()).queued, 0);
      b.ws!.send(JSON.stringify({ t: "got", ids: [id] }));
      await b.next("got");
      await a.want(200, a.do("POST", "/v1/messages", m));
      await pause(100);
      assert.deepEqual([b.texts(), c.texts(), (await s.stats()).blobs], [[], [], 1]); // nothing arrives twice
      c.ws!.send(JSON.stringify({ t: "got", ids: [id] }));
      await c.next("got");
      assert.equal((await s.stats()).blobs, 0);
    } finally {
      await s.stop();
    }
  });

  it("nobody waits for a phone that is gone, and a phone that was not told does not count", async () => {
    const { s, a, b } = await pair();
    try {
      const c = await joined(s, "guest_three");
      const one = await upload(a, 1000);
      const two = await upload(a, 1000);
      await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("guid-photo-1", b, "photo"), a.env("guid-photo-1", c, "photo")], blobs: [one] }));
      await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("guid-photo-2", b, "photo")], blobs: [two] }));
      await online(a);
      a.ws!.send(JSON.stringify({ t: "got", ids: [one, two] })); // the sender's own phone
      await a.next("got");
      await online(c);
      c.ws!.send(JSON.stringify({ t: "got", ids: [one, two] })); // two was never for this one
      await c.next("got");
      assert.equal((await s.stats()).blobs, 2);
      await b.want(200, b.do("DELETE", "/v1/accounts/me"));
      assert.deepEqual([(await s.stats()).blobs, (await s.stats()).blobBytes], [0, 0]);
      await pause(200);
      assert.equal((await s.filesMeter()).blobs, 0);
    } finally {
      await s.stop();
    }
  });

  it("a message sent again after a lost answer is answered with the time it came the first time", async () => {
    const { s, a, b } = await pair();
    try {
      const m = { envelopes: [a.env("guid-again", b, "news")], blobs: [] };
      const first = await a.do("POST", "/v1/messages", m);
      assert.equal(first.status, 200);
      await new Promise((r) => setTimeout(r, 30));
      assert.equal((await a.do("POST", "/v1/messages", m)).json.ts, first.json.ts);
      await s.restart(); // what it had in its head is gone, the message still waits
      assert.equal((await a.do("POST", "/v1/messages", m)).json.ts, first.json.ts);
      const other = await a.do("POST", "/v1/messages", { envelopes: [a.env("guid-other", b, "more")], blobs: [] });
      assert.ok(other.json.ts > first.json.ts, "another message has its own time");
    } finally {
      await s.stop();
    }
  });

  it("no two messages have the same time, also when they come in the same millisecond", async () => {
    const { s, a, b } = await pair();
    try {
      const sent = await Promise.all(Array.from({ length: 30 }, (_, i) => a.do("POST", "/v1/messages", { envelopes: [a.env(`guid-moment-${i}`, b, "news")], blobs: [] })));
      assert.deepEqual([...new Set(sent.map((r) => r.status))], [200]);
      assert.equal(new Set(sent.map((r) => r.json.ts)).size, 30);
    } finally {
      await s.stop();
    }
  });

  it("a message sent twice, or later to somebody else, keeps the list right", async () => {
    const { s, a, b } = await pair();
    try {
      const c = await joined(s, "guest_three");
      const id = await upload(a, 1000);
      const m = { envelopes: [a.env("guid-twice", b, "photo")], blobs: [id] };
      await a.want(200, a.do("POST", "/v1/messages", m));
      await a.want(200, a.do("POST", "/v1/messages", m)); // the answer was lost
      await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("guid-twice", c, "photo")], blobs: [id] })); // held back until now
      await b.connect();
      await c.connect();
      b.ws!.send(JSON.stringify({ t: "got", ids: [id] }));
      await b.next("got");
      assert.equal((await s.stats()).blobs, 1);
      c.ws!.send(JSON.stringify({ t: "got", ids: [id] }));
      await c.next("got");
      assert.equal((await s.stats()).blobs, 0);
      // Somebody else's file in one's own message changes nothing about it.
      const other = await upload(c, 1000);
      await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("guid-foreign", b, "x")], blobs: [other] }));
      b.ws!.send(JSON.stringify({ t: "got", ids: [other] }));
      await b.next("got");
      assert.equal((await s.stats()).blobs, 1);
      await a.fails(400, "blobs", "POST", "/v1/messages", { envelopes: [a.env("guid-foreign2", b, "x")], blobs: [7] });
      await a.fails(400, "to", "POST", "/v1/blobs", { size: 5, to: b.account });
      await a.fails(400, "to", "POST", "/v1/blobs", { size: 5, to: "nobody", device: 1 });
    } finally {
      await s.stop();
    }
  });
});
