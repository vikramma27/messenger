// The cases of the interface, run against the Worker over HTTP and WebSocket.
import { after, before, describe, it } from "node:test";
import assert from "node:assert/strict";
import { request as httpRequest, type ClientRequest } from "node:http";
import { Phone, Server, authText, b64, fastClock, joined, newKey, randomData, sign } from "./harness.ts";

const PAGE = 50;
let w: Server;
before(async () => {
  w = await Server.start();
});
after(async () => {
  await w.stop();
});

// Handles must be unique per server, so every test takes a prefix.
let counter = 0;
const tag = (): string => `t${(counter++).toString(36)}`;
const fresh = (w2: Server, regID = 1): Phone => {
  const p = new Phone(w2);
  p.regID = regID;
  return p;
};

describe("accounts", () => {
  it("an invitation is needed when sign-up is closed, and works once", async () => {
    const closed = await Server.start({ vars: { OPEN_SIGNUP: "false" } });
    try {
      assert.equal((await fresh(closed).do("GET", "/v1/server")).json.openSignup, false);
      const code = await closed.invite(true);
      const x = fresh(closed);
      await x.want(403, x.register("guest_zero", ""));
      await x.want(403, x.register("guest_zero", "wrong"));
      const host = await joined(closed, "host_one", code);
      await x.want(403, x.register("guest_zero", code)); // used up
      const me = (await host.do("GET", "/v1/accounts/me")).json;
      assert.equal(me.admin, true);
      assert.equal(me.handle, "host_one");
      const inv = (await host.do("POST", "/v1/invites")).json;
      await joined(closed, "guest_one", inv.code);
      assert.equal((await closed.stats()).accounts, 2);
    } finally {
      await closed.stop();
    }
  });

  it("sign in: tokens, nonces used once, wrong key, wrong purpose", async () => {
    const p = await joined(w, `${tag()}_in`);
    const anon = fresh(w);
    await anon.fails(401, "unauthorized", "GET", "/v1/accounts/me");
    anon.tok = "nonsense";
    await anon.fails(401, "unauthorized", "GET", "/v1/accounts/me");
    const attempt = async (key: { priv: any }, purpose: string) => {
      const n = await p.nonce();
      return { accountId: p.account, deviceId: p.device, nonce: n, signature: b64(sign(key.priv, authText(purpose, n, p.account, p.device))) };
    };
    const good = await attempt(p.auth, "token");
    const r = await p.do("POST", "/v1/auth/token", good);
    assert.equal(r.status, 200);
    assert.ok(r.json.token && r.json.token !== p.tok && r.json.expiresAt > Date.now());
    await p.fails(403, "auth_failed", "POST", "/v1/auth/token", good); // a nonce works once
    await p.fails(403, "auth_failed", "POST", "/v1/auth/token", await attempt(newKey(), "token"));
    await p.fails(403, "auth_failed", "POST", "/v1/auth/token", await attempt(p.auth, "recover"));
    p.tok = r.json.token;
    await p.want(200, p.do("GET", "/v1/accounts/me"));
  });

  it("registration rejects bad input", async () => {
    const a = await joined(w, `${tag()}_dup`);
    const x = fresh(w);
    const handle = (await a.do("GET", "/v1/accounts/me")).json.handle;
    await x.want(409, x.register(handle));
    await x.want(400, x.register("No Spaces"));
    await x.want(400, x.register("ab"));
    x.regID = 0;
    await x.want(400, x.register(`${tag()}_x`));
    x.regID = 1;
    await x.fails(400, "bad_json", "POST", "/v1/accounts", Buffer.from("{"));
    await x.fails(413, "too_large", "POST", "/v1/accounts", Buffer.from(`{"handle":"${"a".repeat(1 << 20)}"}`));
    // The error codes of the device checks
    const body = (mut: (d: any) => void) => {
      const d = x.deviceBody() as any;
      mut(d);
      return { handle: `${tag()}_y`, identityKey: b64(new Uint8Array(33).fill(5)), recoveryKey: b64(x.recovery.spki), device: d };
    };
    await x.fails(400, "device_name", "POST", "/v1/accounts", body((d) => (d.name = "")));
    await x.fails(400, "auth_key", "POST", "/v1/accounts", body((d) => (d.authKey = b64(new Uint8Array(10)))));
    await x.fails(400, "signed_keys", "POST", "/v1/accounts", body((d) => (d.signedPreKey.sig = "")));
    await x.fails(400, "too_many_keys", "POST", "/v1/accounts", body((d) => (d.preKeys = Array.from({ length: 201 }, (_, i) => ({ id: i + 1, key: "k" })))));
    await x.fails(400, "identity_key", "POST", "/v1/accounts", { ...body(() => {}), identityKey: b64(new Uint8Array(5)) });
    await x.fails(400, "recovery_key", "POST", "/v1/accounts", { ...body(() => {}), recoveryKey: b64(new Uint8Array(5)) });
  });

  it("discovery is opt-in", async () => {
    const [n1, n2] = [`${tag()}_a`, `${tag()}_b`];
    const a = await joined(w, n1);
    const b = await joined(w, n2);
    await a.fails(404, "not_found", "GET", `/v1/handles/${n2}`);
    await b.want(200, b.do("PATCH", "/v1/accounts/me", { handle: n2, discoverable: true }));
    const r = await a.do("GET", `/v1/handles/${n2}`);
    assert.equal(r.status, 200);
    assert.equal(r.json.accountId, b.account);
    await a.fails(409, "handle_taken", "PATCH", "/v1/accounts/me", { handle: n2 });
  });
});

describe("keys", () => {
  it("one-time keys are handed out once", async () => {
    const a = await joined(w, `${tag()}_a`);
    const b = await joined(w, `${tag()}_b`);
    const seen: Record<string, number> = {};
    for (let i = 0; i < 3; i++) {
      const x = (await a.do("GET", `/v1/keys/${b.account}`)).json;
      assert.equal(x.devices.length, 1);
      assert.equal(Buffer.from(x.identityKey, "base64").length, 33);
      const k = x.devices[0].preKey;
      if (k) seen[k.key] = (seen[k.key] ?? 0) + 1;
      const kk = x.devices[0].kyberPreKey.key;
      seen[kk] = (seen[kk] ?? 0) + 1;
    }
    assert.deepEqual(seen, { one: 1, two: 1, "k-one": 1, last: 2 });
    const n = (await b.do("PUT", "/v1/keys", { preKeys: [{ id: 9, key: "nine" }] })).json;
    assert.equal(n.preKeys, 1);
    assert.equal(n.kyberPreKeys, 0);
    await a.fails(404, "not_found", "GET", "/v1/keys/nobody");
  });
});

describe("messages", () => {
  it("keeps order and delivers once", async () => {
    const a = await joined(w, `${tag()}_a`);
    const b = await joined(w, `${tag()}_b`);
    const n = 130; // more than two pages
    for (let i = 0; i < n; i++) await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env(`guid-${String(i).padStart(5, "0")}`, b, String(i))] }));
    await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("guid-00000", b, "retry")] })); // the answer was lost, the phone repeats
    await b.connect();
    let got = 0;
    while (got < n) {
      const f = await b.next("msgs");
      assert.ok(f.msgs.length <= PAGE, `${f.msgs.length} at once`);
      for (const m of f.msgs) {
        assert.equal(Buffer.from(m.body, "base64").toString(), String(got));
        assert.equal(m.from, a.account);
        assert.equal(m.fromDevice, 1);
        got++;
      }
      b.ack(f.msgs);
    }
    await b.next("idle");
    await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("guid-live-1", b, "live")] }));
    assert.equal(Buffer.from((await b.next("msgs")).msgs[0].body, "base64").toString(), "live");
    // Not acknowledged: it must come again after a reconnect, and nothing else.
    b.close();
    await b.closed();
    await b.connect();
    const f = await b.next("msgs");
    assert.equal(f.msgs.length, 1);
    assert.equal(Buffer.from(f.msgs[0].body, "base64").toString(), "live");
    b.ack(f.msgs);
    await b.next("idle");
    b.close();
  });

  it("the queue survives a restart", async () => {
    const s = await Server.start();
    try {
      const a = await joined(s, "guest_one");
      const b = await joined(s, "guest_two");
      await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("guid-offline", b, "hello")] }));
      await s.restart();
      await b.connect(); // the token still works too
      assert.equal(Buffer.from((await b.next("msgs")).msgs[0].body, "base64").toString(), "hello");
      b.close();
    } finally {
      await s.stop();
    }
  });

  it("ephemeral messages are never stored", async () => {
    const a = await joined(w, `${tag()}_a`);
    const b = await joined(w, `${tag()}_b`);
    const before = (await w.stats()).queued;
    const e = a.env("guid-typing", b, "typing", { ephemeral: true });
    await a.want(200, a.do("POST", "/v1/messages", { envelopes: [e] }));
    assert.equal((await w.stats()).queued, before);
    await b.connect();
    await b.next("idle");
    await a.want(200, a.do("POST", "/v1/messages", { envelopes: [e] }));
    const f = await b.next("msgs");
    assert.ok(!f.msgs[0].id);
    assert.equal(Buffer.from(f.msgs[0].body, "base64").toString(), "typing");
    b.close();
  });

  it("the sender learns about device changes", async () => {
    const s = await Server.start();
    try {
      const a = await joined(s, "guest_one");
      const b = await joined(s, "guest_two");
      const mismatch = async (...e: Record<string, unknown>[]) => {
        const r = await a.fails(409, "device_mismatch", "POST", "/v1/messages", { envelopes: e });
        assert.equal(r.json.detail.length, 1);
        return r.json.detail[0];
      };
      // Link a second device with the recovery key.
      const second = new Phone(s);
      second.recovery = b.recovery;
      second.regID = 88;
      await second.want(403, second.addTo(b.account, false, newKey()));
      await second.want(200, second.addTo(b.account, false, b.recovery));
      assert.equal(second.device, 2);
      let m = await mismatch(a.env("guid-000001", b, "x"));
      assert.deepEqual(m.missing, [2]);
      await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("guid-000001", b, "x"), a.env("guid-000001", second, "y")] }));
      const stale = a.env("guid-000002", b, "x");
      stale.registrationId = (stale.registrationId as number) + 1;
      m = await mismatch(stale, a.env("guid-000002", second, "y"));
      assert.equal(m.stale.length, 1);
      // A device also sends its own messages to the person's other device.
      await b.want(200, b.do("POST", "/v1/messages", { envelopes: [b.env("guid-000003", second, "sync")] }));
      await second.connect();
      for (let got = ""; got !== "y sync "; ) {
        const f = await second.next("msgs");
        for (const x of f.msgs) got += Buffer.from(x.body, "base64").toString() + " ";
        second.ack(f.msgs);
      }
      // Removing a device cuts it off at once.
      await b.want(200, b.do("DELETE", "/v1/devices/2"));
      await second.closed();
      await second.fails(401, "unauthorized", "GET", "/v1/accounts/me");
      await second.fails(403, "device_removed", "POST", "/v1/auth/token", { accountId: b.account, deviceId: 2, nonce: await second.nonce(), signature: b64(sign(second.auth.priv, "x")) });
      m = await mismatch(a.env("guid-000004", b, "x"), a.env("guid-000004", second, "y"));
      assert.equal(m.extra.length, 1);
      // Restoring a backup replaces every device; ids are never used twice.
      const third = new Phone(s);
      third.recovery = b.recovery;
      third.regID = 99;
      await third.want(200, third.addTo(b.account, true, b.recovery));
      assert.equal(third.device, 3);
      await b.fails(401, "unauthorized", "GET", "/v1/accounts/me");
      // Deleting the account leaves nothing behind.
      await third.want(200, third.do("DELETE", "/v1/accounts/me"));
      m = await mismatch(a.env("guid-000005", third, "x"));
      assert.equal(m.gone, true);
      const st = await s.stats();
      assert.equal(st.accounts, 1);
      assert.equal(st.devices, 1);
      assert.equal(st.queued, 0);
    } finally {
      await s.stop();
    }
  });

  it("bad envelopes are refused", async () => {
    const a = await joined(w, `${tag()}_a`);
    const b = await joined(w, `${tag()}_b`);
    await a.fails(400, "envelopes", "POST", "/v1/messages", { envelopes: [] });
    await a.fails(400, "envelope", "POST", "/v1/messages", { envelopes: [a.env("short", b, "x")] });
    await a.fails(400, "envelope", "POST", "/v1/messages", { envelopes: [a.env("guid-000001", b, "x", { kind: "other" })] });
    await a.fails(400, "envelope", "POST", "/v1/messages", { envelopes: [a.env("guid-000001", b, "x".repeat(256 * 1024 + 1))] });
  });
});

describe("attachments", () => {
  it("resume, range, ownership, limits", async () => {
    const s = await Server.start();
    try {
      const a = await joined(s, "guest_one");
      const b = await joined(s, "guest_two");
      const data = randomData(300_000);
      const id = (await a.do("POST", "/v1/blobs", { size: data.length })).json.id as string;
      const path = `/v1/blobs/${id}`;
      const up = (p: Phone, off: number, part: Buffer) => p.raw("PATCH", path, part, { "Upload-Offset": String(off) });
      await a.want(200, up(a, 0, data.subarray(0, 100_000)));
      await b.fails(404, "incomplete", "GET", path);
      await a.want(409, up(a, 50_000, data.subarray(50_000)));
      assert.equal(a.header.get("Upload-Offset"), "100000");
      await b.want(404, up(b, 100_000, data.subarray(100_000))); // only the owner may write
      await s.restart();
      await a.want(200, a.raw("HEAD", path));
      assert.equal(a.header.get("Upload-Offset"), "100000");
      assert.equal(a.header.get("Upload-Length"), "300000");
      const done = await up(a, 100_000, data.subarray(100_000));
      assert.equal(done.status, 200);
      assert.equal(done.json.complete, true);
      const got = await b.raw("GET", path);
      assert.equal(got.status, 200);
      assert.ok(got.bytes.equals(data), "content differs");
      const part = await b.raw("GET", path, undefined, { Range: "bytes=299990-" });
      assert.equal(part.status, 206);
      assert.ok(part.bytes.equals(data.subarray(299_990)));
      assert.equal(part.headers.get("Content-Range"), "bytes 299990-299999/300000");
      const mid = await b.raw("GET", path, undefined, { Range: "bytes=1048000-1049000" });
      assert.equal(mid.status, 416);
      assert.equal(mid.headers.get("Content-Range"), "bytes */300000");
      const suffix = await b.raw("GET", path, undefined, { Range: "bytes=-10" });
      assert.ok(suffix.bytes.equals(data.subarray(299_990)));
      await b.want(404, b.do("DELETE", path));
      await a.want(200, a.do("DELETE", path));
      await b.want(404, b.do("GET", path));
      await a.fails(413, "too_large", "POST", "/v1/blobs", { size: 2 << 20 });
      await a.fails(400, "size", "POST", "/v1/blobs", { size: 0 });
    } finally {
      await s.stop();
    }
  });

  it("a file whose connection died without a word goes on at once over a new one", async () => {
    const s = await Server.start();
    try {
      const a = await joined(s, "guest_one");
      const data = randomData(900_000);
      const id = (await a.do("POST", "/v1/blobs", { size: data.length })).json.id as string;
      const path = `/v1/blobs/${id}`;
      // The phone has sent a part when its network goes: the service sees no end of it.
      const lost = (from: number, bytes: number, wait: number) => new Promise<ClientRequest>((ok, no) => {
        const r = httpRequest(s.url + path, { method: "PATCH", headers: { Authorization: `Bearer ${a.tok}`, "Upload-Offset": String(from), "Content-Length": String(data.length - from) } });
        r.on("error", () => undefined);
        r.setTimeout(20_000, () => no(new Error("the service took nothing")));
        r.write(data.subarray(from, from + bytes), () => setTimeout(() => ok(r), wait));
      });
      const gone: ClientRequest[] = [];
      let at = 0;
      for (let i = 1; at === 0; i++) {
        assert.ok(i < 6, "what had come counts");
        gone.push(await lost(0, 300_000, i * 400)); // a busy computer hands it on later
        await a.want(200, a.raw("HEAD", path));
        at = Number(a.header.get("Upload-Offset"));
      }
      assert.ok(at <= 300_000, String(at));
      gone.push(await lost(at, 200_000, 1500));
      // Without asking first: refused with the right place, not with "busy".
      await a.want(409, a.raw("PATCH", path, data.subarray(at, at + 10), { "Upload-Offset": String(at) }));
      const now = Number(a.header.get("Upload-Offset"));
      assert.ok(now > at && now <= at + 200_000, `the second part counts as well: ${now}`);
      const end = await a.raw("PATCH", path, data.subarray(now), { "Upload-Offset": String(now) });
      assert.equal(end.status, 200);
      assert.equal(end.json.complete, true);
      assert.ok((await a.raw("GET", path)).bytes.equals(data), "nothing lost, nothing twice");
      for (const r of gone) r.destroy();
    } finally {
      await s.stop();
    }
  });

  it("a file over several chunks reads back whole and in ranges across a chunk edge", async () => {
    const s = await Server.start({ vars: { MAX_BLOB_MB: "5" } });
    try {
      const a = await joined(s, "guest_one");
      const data = randomData(2_600_000);
      const id = (await a.do("POST", "/v1/blobs", { size: data.length })).json.id as string;
      const path = `/v1/blobs/${id}`;
      await a.want(200, a.raw("PATCH", path, data.subarray(0, 1_500_000), { "Upload-Offset": "0" }));
      await a.want(200, a.raw("PATCH", path, data.subarray(1_500_000), { "Upload-Offset": "1500000" }));
      const all = await a.raw("GET", path);
      assert.ok(all.bytes.equals(data));
      const edge = await a.raw("GET", path, undefined, { Range: "bytes=1048570-1048580" });
      assert.ok(edge.bytes.equals(data.subarray(1_048_570, 1_048_581)));
    } finally {
      await s.stop();
    }
  });

  it("the daily allowance ends in 507", async () => {
    const a = await joined(w, `${tag()}_a`);
    let last = 200;
    let n = 0;
    while (last === 200 && n < 40) {
      last = (await a.do("POST", "/v1/blobs", { size: 1 << 20 })).status;
      n++;
    }
    assert.equal(last, 507);
    assert.equal(n, 21); // 20 times the largest file
  });
});

describe("limits", () => {
  it("answers 429 with Retry-After", async () => {
    const s = await Server.start({ vars: { NO_LIMITS: "false" } });
    try {
      const a = await joined(s, "guest_one");
      for (let i = 0; i < 40; i++) {
        const r = await a.do("POST", "/v1/invites");
        if (r.status === 429) {
          assert.ok(i >= 10 && a.header.get("Retry-After"), `limited after ${i} requests`);
          assert.equal(r.json.error, "rate_limited");
          return;
        }
      }
      assert.fail("no limit");
    } finally {
      await s.stop();
    }
  });
});

describe("rooms", () => {
  it("a game room: secrets, turns, restart, leave and rematch", async () => {
    const s = await Server.start();
    try {
      const a = await joined(s, "guest_one");
      const b = await joined(s, "guest_two");
      const c = await joined(s, "guest_three");
      await b.connect();
      await b.next("idle");
      let rm = (await a.do("POST", "/v1/rooms", { kind: "ludo" })).json;
      const path = `/v1/rooms/${rm.id}`;
      const none = {};
      const secret = { secret: rm.secret };
      await a.want(409, a.do("POST", `${path}/start`, none)); // alone
      await b.want(404, b.do("POST", `${path}/join`, { secret: "guess" }));
      await b.want(404, b.do("GET", path));
      await b.want(200, b.do("POST", `${path}/join`, secret));
      await b.want(200, b.do("POST", `${path}/join`, secret)); // again: a reconnect
      await b.want(403, b.do("POST", `${path}/start`, none));
      await a.want(200, a.do("POST", `${path}/start`, none));
      await c.want(409, c.do("POST", `${path}/join`, secret));
      let f = await b.next("room");
      while (f.room.status !== "playing") f = await b.next("room");
      assert.equal(f.room.you, 1);
      assert.equal(f.room.seats.length, 2);
      assert.equal(f.room.seats[0].online, false);
      assert.equal(f.room.seats[1].online, true);
      assert.ok(f.room.clock === 0 && f.room.timeLeft === undefined, "no timer unless the host switches it on");
      // The server decides who moves and what is legal.
      const turn = (await a.do("GET", path)).json.game.turn as number;
      const players = [a, b];
      await players[1 - turn]!.fails(409, "not_your_turn", "POST", `${path}/action`, { action: { type: "roll" } });
      await players[turn]!.want(409, players[turn]!.do("POST", `${path}/action`, { action: { type: "cheat" } }));

      // The table is the same after a restart.
      const table = async () => {
        const v = (await a.do("GET", path)).json;
        for (const k of ["timeLeft", "seats", "events"]) delete v[k];
        return JSON.stringify(v);
      };
      const before = await table();
      b.close();
      await s.restart();
      assert.equal(await table(), before);
      // Leaving ends a two player game and keeps the room for a rematch.
      await b.want(200, b.do("POST", `${path}/leave`, none));
      rm = (await a.do("GET", path)).json;
      assert.equal(rm.status, "done");
      await a.want(200, a.do("POST", `${path}/rematch`, none));
      await a.want(200, a.do("POST", `${path}/leave`, none));
      await a.want(404, a.do("GET", path));
    } finally {
      await s.stop();
    }
  });

  for (const kind of ["ludo", "vannam"]) {
    it(`computer players and timeouts finish a ${kind} game`, async () => {
      const s = await Server.start({ vars: { ...fastClock, BOT_DELAY_MS: "1" } });
      try {
        const a = await joined(s, "guest_one");
        const b = await joined(s, "guest_two");
        let rm = (await a.do("POST", "/v1/rooms", { kind, quick: true })).json;
        const path = `/v1/rooms/${rm.id}`;
        await b.want(200, b.do("POST", `${path}/join`, { secret: rm.secret }));
        await a.want(200, a.do("POST", `${path}/addBot`, {}));
        await a.want(200, a.do("POST", `${path}/start`, {}));
        const end = Date.now() + 120_000;
        while (rm.status !== "done") {
          assert.ok(Date.now() < end, `still running at revision ${rm.rev}`);
          await new Promise((r) => setTimeout(r, 25));
          rm = (await a.do("GET", path)).json;
          if (rm.resting) await a.want(200, a.do("POST", `${path}/back`, {})); // nobody moves: the table rests until one is back
        }
      } finally {
        await s.stop();
      }
    });
  }

  it("a game against computers waits for its only person, also when the other person left", async () => {
    const s = await Server.start({ vars: { ...fastClock, BOT_DELAY_MS: "1" } });
    try {
      const a = await joined(s, "guest_one");
      const b = await joined(s, "guest_two");
      for (const together of [false, true]) {
        let rm = (await a.do("POST", "/v1/rooms", { kind: "vannam", quick: true })).json;
        const path = `/v1/rooms/${rm.id}`;
        if (together) await b.want(200, b.do("POST", `${path}/join`, { secret: rm.secret }));
        await a.want(200, a.do("POST", `${path}/addBot`, {}));
        await a.want(200, a.do("POST", `${path}/start`, {}));
        if (together) await b.want(200, b.do("POST", `${path}/leave`, {}));
        const end = Date.now() + 20_000;
        do {
          assert.ok(Date.now() < end, "it is never the person's turn");
          await new Promise((r) => setTimeout(r, 50));
          rm = (await a.do("GET", path)).json;
        } while (rm.status === "playing" && rm.game.turn !== rm.you);
        if (rm.status === "done") continue; // the computers were faster than the leaving
        await new Promise((r) => setTimeout(r, 400));
        const later = (await a.do("GET", path)).json;
        assert.equal(later.rev, rm.rev, "nobody moves for the person");
        assert.equal(later.timeLeft, undefined);
      }
    } finally {
      await s.stop();
    }
  });
});

describe("the games with a twist", () => {
  const none = {};
  const open = async (s: Server, kind: string, people: number, vars: { bots?: number; twist?: boolean; clock?: number } = {}) => {
    const all: Awaited<ReturnType<typeof joined>>[] = [];
    for (let i = 0; i < people; i++) all.push(await joined(s, `guest_${i}`));
    const rm = (await all[0]!.do("POST", "/v1/rooms", vars.clock === undefined ? { kind, quick: true } : { kind, clock: vars.clock })).json;
    const path = `/v1/rooms/${rm.id}`;
    for (const x of all.slice(1)) await x.want(200, x.do("POST", `${path}/join`, { secret: rm.secret }));
    for (let i = 0; i < (vars.bots ?? 0); i++) await all[0]!.want(200, all[0]!.do("POST", `${path}/addBot`, none));
    if (vars.twist !== undefined) await all[0]!.want(200, all[0]!.do("POST", `${path}/set`, { twist: vars.twist }));
    return { all, path, act: (i: number, action: object) => all[i]!.do("POST", `${path}/action`, { action }), see: async (i: number) => (await all[i]!.do("GET", path)).json };
  };

  it("the host chooses between the twist and the plain rules, only before the start", async () => {
    for (const kind of ["ludo", "words", "beads"]) {
      const s = await Server.start();
      try {
        const { all: [a, b], path, see } = await open(s, kind, 2);
        assert.equal((await see(1)).twist, true);
        await b!.want(403, b!.do("POST", `${path}/set`, { twist: false }));
        await a!.want(400, a!.do("POST", `${path}/set`, none));
        await a!.want(400, a!.do("POST", `${path}/set`, { twist: "no" }));
        await a!.want(200, a!.do("POST", `${path}/set`, { twist: false }));
        await s.restart();
        assert.equal((await see(1)).twist, false);
        await a!.want(200, a!.do("POST", `${path}/start`, none));
        const v = await see(1);
        assert.ok(v.game.twist === false && v.twist === false, kind);
        await a!.want(409, a!.do("POST", `${path}/set`, { twist: true }));
      } finally {
        await s.stop();
      }
    }
  });

  it("head to head: both sides see the same score, game by game, and it goes with the account", async () => {
    const s = await Server.start();
    try {
      const { all: [a, b, c], path, act, see } = await open(s, "words", 3);
      const score = async (x: typeof a) => (await x!.do("GET", "/v1/duels")).json.duels as { with: string; kind: string; won: number; lost: number; drawn: number; past: string }[];
      assert.deepEqual((await see(0)).duels, [], "nothing yet");
      await a!.want(200, a!.do("POST", `${path}/start`, none));
      assert.equal((await see(0)).duels, undefined, "not while playing");
      for (const i of [0, 1, 2]) await a!.want(200, act(i, { type: "stop" }));
      const end = await see(0);
      assert.equal(end.status, "done");
      assert.deepEqual(end.duels.map((d: any) => [d.kind, d.won, d.lost, d.drawn, d.past]), [["words", 0, 0, 1, "d"], ["words", 0, 0, 1, "d"]], "nobody found it");

      const beads = (await a!.do("POST", "/v1/rooms", { kind: "beads", quick: true })).json;
      const at = `/v1/rooms/${beads.id}`;
      await b!.want(200, b!.do("POST", `${at}/join`, { secret: beads.secret }));
      await a!.want(200, a!.do("POST", `${at}/start`, none));
      for (const [x, col] of [[a, 0], [b, 1], [a, 0], [b, 1], [a, 0], [b, 1], [a, 0]] as const) await x!.want(200, x!.do("POST", `${at}/action`, { action: { type: "drop", col } }));
      const mine = (await a!.do("GET", at)).json.duels;
      const theirs = (await b!.do("GET", at)).json.duels;
      assert.deepEqual([mine[0].won, mine[0].lost, mine[0].past, theirs[0].won, theirs[0].lost, theirs[0].past], [1, 0, "w", 0, 1, "l"]);
      await a!.want(200, a!.do("POST", `${at}/rematch`, none));
      assert.deepEqual((await b!.do("GET", at)).json.duels, theirs, "the score stands on the table before the next round");
      await a!.want(200, a!.do("POST", `${at}/start`, none));
      await a!.want(200, a!.do("POST", `${at}/leave`, none));
      await s.restart();
      const all = await score(b);
      assert.deepEqual(all.map((d) => [d.kind, d.won, d.lost, d.drawn, d.past]).sort(), [["beads", 1, 1, 0, "lw"], ["words", 0, 0, 1, "d"], ["words", 0, 0, 1, "d"]]);
      assert.equal((await score(c)).length, 2);
      await a!.want(200, a!.do("DELETE", "/v1/accounts/me"));
      assert.equal((await score(b)).length, 1, "gone on the other side too");
      assert.equal((await score(c)).length, 1);
    } finally {
      await s.stop();
    }
  });

  it("the hidden word: all at once, words stay secret, without a timer nobody is ever hurried", async () => {
    const s = await Server.start({ vars: { ...fastClock, BOT_DELAY_MS: "100000" } });
    try {
      const { all: [a, , c], path, act, see } = await open(s, "words", 3, { clock: 0 });
      await a!.want(200, a!.do("POST", `${path}/start`, none));
      await a!.want(200, act(2, { type: "guess", word: "stone" }));
      await a!.want(200, act(0, { type: "guess", word: "about" }));
      await a!.fails(409, "unknown_word", "POST", `${path}/action`, { action: { type: "guess", word: "zzzzz" } });
      await new Promise((r) => setTimeout(r, 300));
      const quiet = await see(1);
      assert.ok(quiet.status === "playing" && quiet.timeLeft === undefined && quiet.game.turn === 1 && quiet.game.answer === undefined);
      assert.ok(!JSON.stringify(quiet).includes("stone") && quiet.game.players[2].rows[0].marks.length === 5);
      await c!.want(200, act(2, { type: "stop" }));
      await new Promise((r) => setTimeout(r, 300));
      const later = await see(0);
      assert.ok(later.status === "playing" && later.timeLeft === undefined && !JSON.stringify(later).includes("stone"), JSON.stringify(later));
      assert.ok(!JSON.stringify(later.events ?? []).includes("played_for"));
      await a!.want(200, act(0, { type: "stop" }));
      await a!.want(200, act(1, { type: "stop" }));
      const v = await see(1);
      assert.ok(v.status === "done" && v.game.answer.length === 5 && v.game.result.places.length === 3 && JSON.stringify(v).includes("stone"));
    } finally {
      await s.stop();
    }
  });

  it("another round: anybody at the table may ask for it, the host starts it", async () => {
    const s = await Server.start({ vars: { ...fastClock, BOT_DELAY_MS: "1" } });
    try {
      const [a, b, c] = [await joined(s, "round_a"), await joined(s, "round_b"), await joined(s, "round_c")];
      const made = (await a.do("POST", "/v1/rooms", { kind: "beads", quick: true })).json;
      assert.equal(made.quick, true);
      const path = `/v1/rooms/${made.id}`;
      await b.want(200, b.do("POST", `${path}/join`, { secret: made.secret }));
      await b.fails(409, "not_done", "POST", `${path}/again`, none);
      await a.want(200, a.do("POST", `${path}/start`, none));
      const end = Date.now() + 30_000;
      let v = (await b.do("GET", path)).json;
      while (v.status !== "done") {
        assert.ok(Date.now() < end, JSON.stringify(v));
        await new Promise((r) => setTimeout(r, 25));
        v = (await b.do("GET", path)).json;
        if (v.resting) await b.want(200, b.do("POST", `${path}/back`, none)); // nobody moves: the table rests until one is back
      }
      assert.ok(v.seats.some((x: any) => x.played > 0), "the app played for somebody: " + JSON.stringify(v.seats));
      assert.ok(v.seats.every((x: any) => !x.left), "a quick table takes nobody out");
      await c.want(404, c.do("POST", `${path}/again`, none));
      v = (await b.do("POST", `${path}/again`, none)).json;
      assert.equal(v.seats[1].again, true);
      assert.deepEqual(v.events, [{ type: "again", seat: 1, data: null }]);
      await b.want(200, b.do("POST", `${path}/again`, none)); // twice is the same
      const host = (await a.do("GET", path)).json;
      assert.ok(host.seats[1].again && !host.seats[0].again, JSON.stringify(host.seats));
      await b.want(403, b.do("POST", `${path}/rematch`, none));
      v = (await a.do("POST", `${path}/rematch`, none)).json;
      assert.equal(v.status, "lobby");
      assert.ok(v.seats.every((x: any) => !x.again && !x.played), JSON.stringify(v.seats));
    } finally {
      await s.stop();
    }
  });

  it("the hidden word: alone, and against computers that finish by themselves", async () => {
    const s = await Server.start({ vars: { BOT_DELAY_MS: "1" } });
    try {
      for (const bots of [0, 3]) {
        const a = await joined(s, `solo_${bots}`);
        const rm = (await a.do("POST", "/v1/rooms", { kind: "words" })).json;
        const path = `/v1/rooms/${rm.id}`;
        for (let i = 0; i < bots; i++) await a.want(200, a.do("POST", `${path}/addBot`, none));
        await a.want(200, a.do("POST", `${path}/start`, none));
        const see = async () => (await a.do("GET", path)).json;
        const end = Date.now() + 20_000;
        const until = async (ok: (v: any) => boolean) => { for (;;) { const v = await see(); if (ok(v)) return v; assert.ok(Date.now() < end, JSON.stringify(v)); await new Promise((r) => setTimeout(r, 50)); } };
        const v = await until((x) => x.game.players.slice(1).every((p: any) => p.done));
        assert.ok(v.status === "playing" && v.timeLeft === undefined && v.game.turn === 0, "it waits for its only person");
        await a.want(200, a.do("POST", `${path}/action`, { action: { type: "stop" } }));
        await until((x) => x.status === "done");
      }
    } finally {
      await s.stop();
    }
  });

  it("four in a row: the other one begins the next round, and timeouts finish a game", async () => {
    const s = await Server.start({ vars: { ...fastClock, BOT_DELAY_MS: "1" } });
    try {
      const { all: [a, b], path, see } = await open(s, "beads", 2);
      await a!.want(409, a!.do("POST", `${path}/addBot`, none)); // two people are a full table
      for (const begins of [0, 1]) {
        assert.equal((await see(begins)).you, 0);
        await a!.want(200, a!.do("POST", `${path}/start`, none));
        const end = Date.now() + 30_000;
        for (let v = await see(0); v.status !== "done"; v = await see(0)) {
          assert.ok(Date.now() < end);
          if (v.resting) await a!.want(200, a!.do("POST", `${path}/back`, none)); // nobody moves: the table rests until one is back
          await new Promise((r) => setTimeout(r, 25));
        }
        await b!.want(403, b!.do("POST", `${path}/rematch`, none));
        await a!.want(200, a!.do("POST", `${path}/rematch`, none));
      }
    } finally {
      await s.stop();
    }
  });
});

const none = {};
// A timer second lasts 50 ms here: 10 seconds are 500 ms, plus 100 ms for the last move to be shown, plus 200 ms for the network.
const T = { CLOCK_SECOND_MS: "50", CLOCK_ALLOWANCE_MS: "100", CLOCK_GRACE_MS: "200", ABSENT_MS: "1500", NUDGE_AFTER_MS: "600", BOT_DELAY_MS: "1" };
const wait = (ms: number) => new Promise((r) => setTimeout(r, ms));
/** Whether a time of [all] ms began after [since]: what is left and what has really passed make the whole. No guess at how fast this computer is. */
const fullTime = (left: number, since: number, all = 600) => left <= all && left + (Date.now() - since) >= all - 5;
let n = 0;
const table = async (s: Server, kind: string, body: Record<string, unknown>, people = 2, online = true) => {
  const all: Phone[] = [];
  for (let i = 0; i < people; i++) {
    const p = await joined(s, `clock_${n++}`);
    if (online) { await p.connect(); await p.next("idle"); }
    all.push(p);
  }
  const rm = (await all[0]!.do("POST", "/v1/rooms", { kind, ...body })).json;
  const path = `/v1/rooms/${rm.id}`;
  for (const x of all.slice(1)) await x.want(200, x.do("POST", `${path}/join`, { secret: rm.secret }));
  const see = async (i: number) => (await all[i]!.do("GET", path)).json;
  const act = (i: number, action: object) => all[i]!.do("POST", `${path}/action`, { action });
  const op = (i: number, name: string, b: object = none) => all[i]!.do("POST", `${path}/${name}`, b);
  const until = async (i: number, ok: (v: any) => boolean, ms = 20_000) => {
    const end = Date.now() + ms;
    for (;;) { const v = await see(i); if (ok(v)) return v; assert.ok(Date.now() < end, JSON.stringify(v)); await wait(15); }
  };
  return { all, rm, path, see, act, op, until };
};
const played = (v: any, seat: number) => (v.events ?? []).some((e: any) => e.type === "played_for" && e.seat === seat);

describe("the turn timer", () => {

  it("off unless the host switches it on; only 10, 15, 30 or 60 seconds; until the start; guests see it; older apps", async () => {
    const s = await Server.start({ vars: T });
    try {
      const { all: [a, b], rm, see, op } = await table(s, "beads", {});
      assert.ok(rm.clock === 0 && rm.quick === false, JSON.stringify(rm));
      for (const c of [10, 15, 30, 60, 0, 30]) {
        const v = (await op(0, "set", { clock: c })).json;
        assert.ok(v.clock === c && v.quick === c > 0, JSON.stringify(v));
        assert.equal((await see(1)).clock, c, "the guest sees it at once");
      }
      for (const bad of [5, 20, 61, -1, "30", 0.5]) await a!.want(400, op(0, "set", { clock: bad }));
      await b!.want(403, op(1, "set", { clock: 10 }));
      assert.equal((await op(0, "set", { quick: false })).json.clock, 0, "an older app switches it off");
      assert.equal((await op(0, "set", { quick: true })).json.clock, 60, "an older app's quick is a minute");
      assert.equal((await a!.do("POST", "/v1/rooms", { kind: "ludo", quick: true })).json.clock, 60);
      assert.equal((await a!.do("POST", "/v1/rooms", { kind: "ludo", clock: 15 })).json.clock, 15);
      await a!.want(400, a!.do("POST", "/v1/rooms", { kind: "ludo", clock: 20 }));
      await a!.want(200, op(0, "start"));
      await a!.want(409, op(0, "set", { clock: 10 }));
      await s.restart();
      assert.equal((await see(1)).clock, 60, "kept with the table");
    } finally {
      await s.stop();
    }
  });

  it("no timer: nobody is hurried or played for; after a long wait Nudge for the others and Let the app play for the host", async () => {
    const s = await Server.start({ vars: T });
    try {
      const { all: [a, b], see, act, op } = await table(s, "beads", { clock: 0 });
      await a!.want(200, op(0, "start"));
      let v = await see(1);
      assert.ok(v.game.turn === 0 && v.timeLeft === undefined && !v.canNudge && !v.canPlayFor, JSON.stringify(v));
      await b!.fails(409, "too_soon", "POST", `/v1/rooms/${v.id}/nudge`, none);
      await wait(900);
      v = await see(1);
      assert.ok(v.game.turn === 0 && v.timeLeft === undefined && v.canNudge === true && !v.canPlayFor, JSON.stringify(v));
      const host = await see(0);
      assert.ok(!host.canNudge && !host.canPlayFor, "nobody nudges or plays for themselves");
      await b!.want(200, op(1, "nudge"));
      assert.equal((await see(0)).nudged, 1, "the one on turn is told");
      await b!.fails(409, "too_soon", "POST", `/v1/rooms/${v.id}/nudge`, none); // once a day
      await a!.want(200, act(0, { type: "drop", col: 3 }));
      v = await see(0);
      assert.ok(v.game.turn === 1 && v.nudged === undefined && !v.canPlayFor, JSON.stringify(v));
      await wait(900);
      v = await see(0);
      assert.ok(v.canPlayFor === true && v.canNudge === true, JSON.stringify(v));
      await b!.want(403, op(1, "playFor"));
      v = (await op(0, "playFor")).json;
      assert.ok(v.game.turn === 0 && played(v, 1) && v.seats[1].played === 1 && !v.seats[1].left, JSON.stringify(v));
      const rev = v.rev;
      await wait(2000); // longer than every limit there is: still nothing happens by itself
      v = await see(0);
      assert.ok(v.rev === rev && v.game.turn === 0 && v.timeLeft === undefined, JSON.stringify(v));
    } finally {
      await s.stop();
    }
  });

  it("a timer: full time after the last move is shown, a late move within the grace counts once, the app plays when time is up, three in a row", async () => {
    const s = await Server.start({ vars: T });
    try {
      const { all: [a], see, act, op, until } = await table(s, "beads", { clock: 10 });
      const began = Date.now();
      await a!.want(200, op(0, "start"));
      let v = await see(0);
      assert.ok(v.clock === 10 && fullTime(v.timeLeft, began), JSON.stringify(v));
      await wait(v.timeLeft + 60); // the clock shows nothing left, the network still has time
      await a!.want(200, act(0, { type: "drop", col: 3 }));
      await wait(400);
      v = await see(0);
      assert.equal(v.game.cells.filter((c: number) => c === 0).length, 1, "one move, never two");
      assert.ok(!played(v, 0));
      v = await until(0, (x) => x.game.turn === 0);
      assert.ok(played(v, 1), "the app played for the one who let the time run out " + JSON.stringify(v.events));
      for (const col of [0, 6]) { // two more missed turns in a row
        await a!.want(200, act(0, { type: "drop", col }));
        v = await until(0, (x) => x.status === "done" || x.game.turn === 0);
        if (v.status === "done") return;
      }
      assert.ok(v.seats[1].played === 3 && !v.seats[1].left, JSON.stringify(v.seats));
      assert.deepEqual(v.events.find((e: any) => e.type === "played_for").data, { missed: 3, left: false });
      await a!.want(200, act(0, { type: "drop", col: 2 }));
      const quick = Date.now();
      v = await until(0, (x) => x.status === "done" || x.game.turn === 0);
      assert.ok(Date.now() - quick < 600, "after three in a row the app plays for them at once, and nobody is thrown out");
    } finally {
      await s.stop();
    }
  });

  it("offline when the turn starts: the time starts when they are back; leaving mid-turn changes nothing; never back: the app plays", async () => {
    const s = await Server.start({ vars: T });
    try {
      const { all: [a, b], see, act, op, until } = await table(s, "beads", { clock: 10 }, 2, false);
      await a!.connect(); await a!.next("idle");
      await a!.want(200, op(0, "start"));
      await a!.want(200, act(0, { type: "drop", col: 3 }));
      let v = await see(0);
      assert.ok(v.game.turn === 1 && v.timeLeft === undefined && v.away === true, JSON.stringify(v));
      await wait(800);
      assert.equal((await see(0)).game.turn, 1, "nobody can play against a clock they cannot see");
      const back = Date.now();
      await b!.connect(); await b!.next("idle");
      v = await see(1);
      assert.ok(fullTime(v.timeLeft, back) && v.away === undefined, JSON.stringify(v));
      b!.close();
      v = await until(0, (x) => x.game.turn === 0, 3000);
      assert.ok(played(v, 1), "the time ran on while the phone was away");
      await a!.want(200, act(0, { type: "drop", col: 0 }));
      const start = Date.now();
      v = await until(0, (x) => x.game.turn === 0, 5000);
      assert.ok(played(v, 1) && Date.now() - start >= 1300, "never back: the app plays after a while");
    } finally {
      await s.stop();
    }
  });

  it("the service keeps the time: a reconnect reads it, each step of a turn has the full time, a rematch keeps it", async () => {
    const s = await Server.start({ vars: T });
    try {
      const { all: [a, b], see, act, op } = await table(s, "ludo", { clock: 10 });
      await a!.want(200, op(0, "start"));
      const first = (await see(1)).timeLeft;
      await wait(200);
      b!.close(); await b!.connect(); await b!.next("idle");
      const later = (await see(1)).timeLeft;
      assert.ok(later < first - 150, `${later} after ${first}: the time went on`);
      const rolled = Date.now();
      await a!.want(200, act(0, { type: "roll" }));
      const next = await see(0);
      assert.ok(fullTime(next.timeLeft, rolled), "the next step, an extra roll or the move, or the next person: full time " + JSON.stringify(next));
      await b!.want(200, op(1, "leave"));
      assert.equal((await see(0)).status, "done");
      const again = (await op(0, "rematch")).json;
      assert.ok(again.clock === 10 && again.status === "lobby", "a rematch keeps the timer");
    } finally {
      await s.stop();
    }
  });

  it("against computers alone the timer runs too: the full time for each turn, played for when it is up, at rest after three; the computer has none", async () => {
    // A second lasts longer here than in the others: an answer that a busy machine holds back for a moment must not use up the whole turn.
    const s = await Server.start({ vars: { ...T, CLOCK_SECOND_MS: "200", BOT_DELAY_MS: "250" } }); const whole = 2000 + 100;
    try {
      const { all: [a], see, act, op, until } = await table(s, "beads", { clock: 10 }, 1);
      await a!.want(200, op(0, "addBot"));
      const began = Date.now();
      await a!.want(200, op(0, "start"));
      const v = await see(0);
      assert.ok(v.game.turn === 0 && fullTime(v.timeLeft, began, whole), "my turn, with its full time: " + JSON.stringify(v));
      await wait(150);
      assert.ok((await see(0)).timeLeft < v.timeLeft - 100, "it goes down");
      const moved = await act(0, { type: "drop", col: 3 }); // the answer itself: asked again a moment later, the computer may have moved already
      assert.equal(moved.status, 200);
      const theirs = moved.json;
      assert.ok(theirs.game.turn === 1 && theirs.timeLeft === undefined, "the computer moves without a clock: " + JSON.stringify(theirs));
      const back = await until(0, (x) => x.game.turn === 0);
      assert.ok(back.timeLeft > 0 && back.timeLeft <= whole, "and then my time again: " + back.timeLeft);
      const late = await until(0, (x) => (x.seats[0].played ?? 0) === 1);
      assert.ok(played(late, 0) || late.game.turn === 0, "the time was up: the app made one move for me");
      const rest = await until(0, (x) => x.resting === true);
      assert.ok(rest.seats[0].auto === true && rest.timeLeft === undefined, "after three it waits at no cost: " + JSON.stringify(rest));
      await a!.want(200, op(0, "back"));
      assert.ok((await see(0)).timeLeft > 0, "back: the time runs again");
    } finally {
      await s.stop();
    }
  });

  it("alone against computers, and the phone goes away: nobody waits, so the time stops, nothing is played, and it is the full time after", async () => {
    const s = await Server.start({ vars: { ...T, ABSENT_MS: "200" } });
    try {
      const { all: [a], see, op } = await table(s, "beads", { clock: 10 }, 1);
      await a!.want(200, op(0, "addBot"));
      await a!.want(200, op(0, "start"));
      const rev = (await see(0)).rev;
      a!.close();
      for (const end = Date.now() + 5000; ;) { const v = await see(0); if (v.away === true) break; assert.ok(Date.now() < end, JSON.stringify(v)); await wait(15); }
      await wait(1200);
      const v = await see(0);
      assert.deepEqual([v.game.turn, v.timeLeft, v.seats[0].played, v.away], [0, undefined, undefined, true], "waits, longer than the time and the patience for others");
      assert.equal(v.rev, rev, "nothing was played");
      const since = Date.now();
      await a!.connect(); await a!.next("idle");
      assert.ok(fullTime((await see(0)).timeLeft, since), "the full time from now on");
    } finally {
      await s.stop();
    }
  });

  it("the hidden word: everybody has their own time for each guess", async () => {
    const s = await Server.start({ vars: { ...T, CLOCK_SECOND_MS: "200" } }); const whole = 2000 + 100; // long enough for an answer that a busy machine holds back
    try {
      const { see, act, op, until } = await table(s, "words", { clock: 10 });
      const began = Date.now();
      await op(0, "start");
      assert.ok(fullTime((await see(0)).timeLeft, began, whole) && fullTime((await see(1)).timeLeft, began, whole));
      await wait(250);
      const guessed = Date.now();
      await act(0, { type: "guess", word: "stone" });
      const [mine, theirs] = [(await see(0)).timeLeft, (await see(1)).timeLeft];
      assert.ok(fullTime(mine, guessed, whole) && theirs <= whole - 250, `${mine} ${theirs}`);
      const v = await until(1, (x) => x.game.players[1].rows.length === 1);
      assert.ok(v.game.players[0].rows.length === 1, "the app guessed for the one whose time ran out, not for the other");
    } finally {
      await s.stop();
    }
  });
});

describe("page, headers, pairing", () => {
  it("the page escapes the name; unknown paths 404; headers are set", async () => {
    const s = await Server.start({ vars: { NAME: "<script>alert(1)</script>" } });
    try {
      const p = fresh(s);
      const r = await p.do("GET", "/");
      assert.equal(r.status, 200);
      assert.ok(!r.bytes.includes("<script>alert"));
      assert.ok(p.header.get("Content-Security-Policy")!.includes("default-src 'none'"));
      assert.equal((await p.do("GET", "/etc/passwd")).status, 404);
      assert.equal((await p.do("GET", "/healthz")).status, 200);
      for (const [k, v] of [["x-content-type-options", "nosniff"], ["referrer-policy", "no-referrer"], ["cache-control", "no-store"]] as const) {
        assert.equal(p.header.get(k) ?? r.headers.get(k), v, k);
      }
      assert.ok(r.headers.get("strict-transport-security"));
      const j = await p.do("GET", "/v1/server");
      assert.equal(j.headers.get("x-content-type-options"), "nosniff");
    } finally {
      await s.stop();
    }
  });

  it("the invitation page: the look of the app, a way into it, what to do without it, no word of a server", async () => {
    const s = await Server.start({ vars: { NAME: "Wagtongue", SCHEME: "wagtongue" } });
    try {
      const r = await fresh(s).do("GET", "/");
      assert.equal(r.status, 200);
      const page = r.bytes.toString();
      for (const words of ["Open in Wagtongue", "No app yet? Ask the person who invited you for it, install it, then open this link again.", "Copy", "#F8F6F1", "invites you to", "invites you to the group "]) {
        assert.ok(page.includes(words), words);
      }
      assert.ok(page.includes(`"wagtongue"+'://join?'+h`), "the button opens the app with what follows #");
      assert.ok(!/server/i.test(page), "no word server");
      assert.ok(!/color-scheme:\s*light dark/.test(page), "light, as the app's own pages");
    } finally {
      await s.stop();
    }
  });

  it("the invitation page for somebody without the app: the way to it, and the invitation goes along", async () => {
    const download = "https://example.org/files/app.apk";
    const s = await Server.start({ vars: { NAME: "Wagtongue", SCHEME: "wagtongue", DOWNLOAD: download } });
    try {
      const r = await fresh(s).do("GET", "/");
      const page = r.bytes.toString();
      for (const words of [`href="${download}"`, "Get Wagtongue", "It finds this invitation by itself.", "If it does not, open this link once more.", "I have the app: Open in Wagtongue", "clipboard.writeText", "Copy"]) assert.ok(page.includes(words), words);
      assert.ok(!page.includes("Ask the person who invited you for it"), "nobody has to ask for the app any more");
      assert.ok(!/server/i.test(page), "no word server");
      // What stands in the page's script is a script: a quote too many would leave a page whose buttons do nothing.
      new Function(/<script nonce="[^"]+">([\s\S]*)<\/script>/.exec(page)![1]!);
    } finally {
      await s.stop();
    }
    const odd = await Server.start({ vars: { DOWNLOAD: 'javascript:alert(1)//"><b>' } });
    try {
      const page = (await fresh(odd).do("GET", "/")).bytes.toString();
      assert.ok(!page.includes("alert(1)"), "only a web address is taken");
      assert.ok(page.includes("Ask the person who invited you for it"));
    } finally {
      await odd.stop();
    }
  });

  it("the proof for Android that address and app belong together", async () => {
    const cert = Array.from({ length: 32 }, (_, i) => (i + 160).toString(16)).join(":");
    const s = await Server.start({ vars: { APP_ID: "app.example", APP_CERT: cert } });
    try {
      const r = await fresh(s).do("GET", "/.well-known/assetlinks.json");
      assert.equal(r.status, 200);
      assert.equal(r.headers.get("content-type"), "application/json");
      assert.deepEqual(r.json, [{ relation: ["delegate_permission/common.handle_all_urls"], target: { namespace: "android_app", package_name: "app.example", sha256_cert_fingerprints: [cert.toUpperCase()] } }]);
    } finally {
      await s.stop();
    }
    const none = await Server.start();
    try {
      assert.equal((await fresh(none).do("GET", "/.well-known/assetlinks.json")).status, 404);
    } finally {
      await none.stop();
    }
  });

  it("whether an account still exists, asked without an account", async () => {
    const s = await Server.start();
    try {
      const a = await joined(s, "guest_one");
      const id = a.account;
      const ask = async () => (await fresh(s).do("GET", `/v1/accounts/${id}/known`)).json.known;
      assert.equal(await ask(), true);
      await a.want(200, a.do("DELETE", "/v1/accounts/me"));
      assert.equal(await ask(), false);
      assert.equal((await fresh(s).do("GET", "/v1/accounts/AAAAAAAAAAAAAAAAAAAAAA/known")).json.known, false);
    } finally {
      await s.stop();
    }
  });

  it("the pairing box", async () => {
    const s = await Server.start({ vars: { PAIR_LIFE_MS: "3000" } });
    try {
      const old = await joined(s, "oldphone");
      const young = fresh(s); // has no account yet
      await young.fails(401, "unauthorized", "POST", "/v1/pair");
      const box = (await old.do("POST", "/v1/pair")).json;
      const waiting = old.do("GET", `/v1/pair/${box.id}/new`); // the old phone waits before the new one has answered
      await new Promise((r) => setTimeout(r, 100));
      await young.want(200, young.do("PUT", `/v1/pair/${box.id}/new`, Buffer.from("public key")));
      const got = await Promise.race([waiting, new Promise<null>((r) => setTimeout(() => r(null), 5000))]);
      assert.ok(got, "the waiting phone was not woken");
      assert.equal(got.bytes.toString(), "public key");
      await young.fails(409, "already_used", "PUT", `/v1/pair/${box.id}/new`, Buffer.from("attacker"));
      await young.fails(404, "not_found", "PUT", `/v1/pair/${box.id}/other`, Buffer.from("x"));
      await young.fails(404, "not_found", "GET", "/v1/pair/unknown/new");
      await young.fails(400, "note", "PUT", `/v1/pair/${box.id}/old`, Buffer.alloc(64 * 1024 + 1, 1));
      await old.want(200, old.do("PUT", `/v1/pair/${box.id}/old`, Buffer.from("sealed account")));
      assert.equal((await young.do("GET", `/v1/pair/${box.id}/old`)).bytes.toString(), "sealed account");
      await new Promise((r) => setTimeout(r, 3300));
      await young.fails(404, "not_found", "GET", `/v1/pair/${box.id}/old`);
    } finally {
      await s.stop();
    }
  });

});

describe("the turn timer in each game", () => {
  // The step the seat on turn takes now: a plain legal one (words: a guess).
  const step = (v: any): any => {
    const legal: any[] = v.game.legal ?? [];
    const pick = legal.find((x) => x.type === "draw") ?? legal.find((x) => x.type === "pass") ?? legal.find((x) => x.type === "roll") ?? legal.find((x) => x.type === "move") ?? legal.find((x) => x.type === "drop") ?? legal.find((x) => x.type === "guess") ?? legal.find((x) => x.type === "line");
    assert.ok(pick, "a legal step: " + JSON.stringify(legal));
    const { catches: _c, danger: _d, ...a } = pick;
    return a.type === "guess" ? { ...a, word: "stone" } : a;
  };
  const onTurn = (v: any) => (v.game.turn ?? 0) as number;

  for (const kind of ["beads", "ludo", "vannam", "words", "boxes"]) {
    it(`${kind}: a move just after the end, within the grace, counts and the app does not play; one after it is the app's`, async () => {
      const s = await Server.start({ vars: T });
      try {
        const { all, rm, see, act, until } = await table(s, kind, { clock: 10 });
        await all[0]!.want(200, all[0]!.do("POST", `/v1/rooms/${rm.id}/start`, {}));
        let v = await see(0);
        let seat = onTurn(v);
        v = await see(seat);
        const end = Date.now() + v.timeLeft;
        await wait(end - Date.now() + 100); // the time is up, the move was on its way: inside the 200 ms grace
        const r = await act(seat, step(v));
        assert.equal(r.status, 200, `${kind}: ${JSON.stringify(r.json)}`);
        assert.ok(!played(r.json, seat), "the app did not play as well");
        // the next one waits until after the grace: the app has played, the late move does not count twice
        v = await see(0);
        seat = kind === "words" ? 1 : onTurn(v);
        v = await see(seat);
        const late = step(v);
        const end2 = Date.now() + (v.timeLeft ?? 0); // in words the other one's time began with the game and may be up already
        await until(seat, (x) => played(x, seat), 5000);
        if (kind !== "words") assert.ok(Date.now() >= end2 + 200 - 30, "not before the end and the grace"); // words: the other's own clock began with the game
        if (kind !== "ludo" && kind !== "words") {
          const r2 = await act(seat, late);
          assert.ok(r2.status === 409, `${kind}: a move too late is refused, not made after the app's: ${r2.status}`);
        }
      } finally {
        await s.stop();
      }
    });
  }

  it("Homeward: every step has its own time, also the extra turn after a six; three sixes hand the turn on with fresh time", async () => {
    const s = await Server.start({ vars: { ...T, CLOCK_SECOND_MS: "200" } });
    try {
      let extra = false, triple = false, steps = 0;
      while ((!extra || !triple) && steps < 4000) {
        const { all, rm, see, act, op } = await table(s, "ludo", { clock: 10 });
        await op(0, "set", { twist: false });
        await all[0]!.want(200, op(0, "start"));
        let v = await see(0);
        while (v.status === "playing" && steps < 4000 && (!extra || !triple)) {
          const seat = onTurn(v);
          const before = (await see(seat)).game;
          const moving = step(await see(seat)), since = Date.now();
          const r = await act(seat, moving);
          assert.equal(r.status, 200, JSON.stringify(r.json));
          steps++;
          v = r.json;
          if (v.status !== "playing") break;
          const full = fullTime(v.timeLeft ?? 0, since, 2000 + 100); // 10 seconds of 200 ms, the allowance of 100 ms
          const ev = v.events ?? [];
          if (ev.some((e: any) => e.type === "tripleSix")) {
            triple = true;
            assert.notEqual(onTurn(v), seat, "three sixes hand the turn on");
            assert.ok(full, "the next one has full time: " + v.timeLeft);
          } else if (before.phase === "move" && onTurn(v) === seat && v.game.phase === "roll") {
            extra = true;
            assert.ok(full, "the extra turn has its own full time: " + v.timeLeft);
          } else assert.ok(full || onTurn(v) !== seat || v.timeLeft === undefined, "every step: " + v.timeLeft);
        }
      }
      assert.ok(extra && triple, `seen an extra turn: ${extra}, three sixes: ${triple}, in ${steps} steps`);
    } finally {
      await s.stop();
    }
  });

  it("a turn's time starts only after the table has shown what came before (2 s, plus the way)", async () => {
    const s = await Server.start({ vars: { CLOCK_SECOND_MS: "50", BOT_DELAY_MS: "1" } });
    try {
      const { all, rm, act, op } = await table(s, "beads", { clock: 10 });
      await all[0]!.want(200, op(0, "start"));
      const moved = Date.now();
      const r = await act(0, { type: "drop", col: 3 });
      assert.ok(fullTime(r.json.timeLeft, moved, 2250 + 500), "allowance 2250 ms, then 10 seconds of 50 ms: " + r.json.timeLeft);
    } finally {
      await s.stop();
    }
  });

  it("Shades: draw, then play with its own time; when the time runs out after a draw the app finishes the turn", async () => {
    const s = await Server.start({ vars: T });
    try {
      // three people: of two, a skip, a turn round or a penalty laid by the app gives the same person the turn again
      const { all, rm, see, act, until } = await table(s, "vannam", { clock: 10 }, 3);
      await all[0]!.want(200, all[0]!.do("POST", `/v1/rooms/${rm.id}/start`, {}));
      const seat = onTurn(await see(0));
      const drew = Date.now();
      const r = await act(seat, { type: "draw" });
      assert.equal(r.status, 200);
      assert.equal(r.json.game.phase, "drawn");
      assert.equal(onTurn(r.json), seat, "still the same turn");
      assert.ok(fullTime(r.json.timeLeft, drew), "time again for the play after the draw: " + r.json.timeLeft);
      const stale = (r.json.game.legal as any[]).find((x) => x.type === "play") ?? { type: "pass" };
      const v = await until(seat, (x) => played(x, seat));
      assert.notEqual(onTurn(v), seat, "the app finished the turn: the table goes on");
      const { targets: _t, gives: _g, suits, leavesOne: _l, ...a } = stale;
      const r2 = await act(seat, suits ? { ...a, suit: suits[0] } : a);
      assert.equal(r2.status, 409, "a choice made after the time ran out does not count as well");
    } finally {
      await s.stop();
    }
  });
});

describe("when the app plays for everybody", () => {
  const auto = (v: any, i: number) => v.seats[i].auto === true;
  // Nobody moves: after three missed turns each the app plays for both, then the table rests.
  const away = async (s: Server, kind: string, people = 2, bot = false) => {
    const t = await table(s, kind, { clock: 10 }, people);
    if (bot) await t.all[0]!.want(200, t.op(0, "addBot"));
    await t.all[0]!.want(200, t.op(0, "start"));
    const v = await t.until(0, (x) => x.resting === true, 30_000);
    return { ...t, v };
  };

  it("everybody away: the table rests, without moves and without time; the first one back goes on with full time", async () => {
    const s = await Server.start({ vars: T });
    try {
      const { see, op, act, v } = await away(s, "beads");
      assert.ok(auto(v, 0) && auto(v, 1) && v.timeLeft === undefined, JSON.stringify(v.seats));
      await wait(1500);
      assert.equal((await see(0)).rev, v.rev, "nothing moves while the table rests");
      const turn = v.game.turn as number;
      const other = 1 - turn;
      // back in the middle of somebody else's turn: it does not touch that one's time
      let asked = Date.now(); // the last time it was still the other one's turn
      let w = (await op(other, "back")).json;
      assert.ok(!auto(w, other) && auto(w, turn) && w.resting === undefined, JSON.stringify(w.seats));
      const again = (await op(other, "back")).json;
      // the app may have moved for the one on turn meanwhile; a second "back" itself changes nothing
      assert.ok(!(again.events ?? []).some((e: any) => e.type === "back") || again.rev === w.rev, "back twice is back once: " + JSON.stringify(again.events));
      // the one on turn is still played for: the app moves for them, then it is the returner's turn with full time
      const mine = await (async () => { for (;;) { const t = Date.now(); const x = await see(other); if (x.game.turn === other) return x; asked = t; await wait(10); } })();
      assert.ok(fullTime(mine.timeLeft, asked), "the returner's own full time: " + mine.timeLeft);
      await act(other, { type: "drop", col: 3 });
      // back on one's own turn: fresh, full time, and the waiting automatic move is dropped
      const before = await see(turn);
      if (before.game.turn === turn) {
        const came = Date.now();
        const b = (await op(turn, "back")).json;
        assert.ok(!auto(b, turn) && fullTime(b.timeLeft, came), "full time again on one's own turn: " + b.timeLeft);
        await wait(300);
        assert.equal((await see(turn)).rev, b.rev, "the automatic move that was waiting is not made");
      }
    } finally {
      await s.stop();
    }
  });

  it("with a computer at the table it rests too; an older app gets back in by a move", async () => {
    const s = await Server.start({ vars: T });
    try {
      const { see, act, v } = await away(s, "ludo", 2, true);
      await wait(1200);
      assert.equal((await see(0)).rev, v.rev, "the computer does not play on alone");
      // an older app knows nothing of "back": its move is enough
      const seat = v.game.turn as number;
      assert.ok(!v.seats[seat].bot, "it rests on a person's turn");
      // the last thing the app did may have been the throw: then a piece waits to be moved, else the die to be thrown
      const first = (await see(seat)).game.legal[0];
      const r = await act(seat, first.type === "move" ? { type: "move", token: first.token } : { type: "roll" });
      assert.equal(r.status, 200, JSON.stringify(r.json));
      assert.ok(!auto(r.json, seat) && r.json.resting === undefined, JSON.stringify(r.json.seats));
    } finally {
      await s.stop();
    }
  });
});

describe("playing live", () => {
  // ---- who is at the table, fleeting signals, a count-in, calling back, a move sent twice

  const at = (p: Phone, room: string) => p.frame({ t: "at", room });
  const lastRoom = async (p: Phone, ok: (r: any) => boolean, ms = 5000) => {
    const end = Date.now() + ms;
    for (;;) { const f = await p.next("room", Math.max(1, end - Date.now())); if (ok(f.room)) return f.room; }
  };

  it("who has the table open: here comes and goes with the page and the connection", async () => {
    const s = await Server.start({ vars: T });
    try {
      const { all: [a, b], rm } = await table(s, "beads", {});
      at(a!, rm.id);
      await lastRoom(a!, (r) => r.id === rm.id && JSON.stringify(r.here) === "[0]");
      at(b!, rm.id);
      await lastRoom(a!, (r) => JSON.stringify(r.here) === "[0,1]");
      at(b!, ""); // the guest leaves the page (or the screen goes off)
      await lastRoom(a!, (r) => JSON.stringify(r.here) === "[0]");
      at(b!, rm.id);
      await lastRoom(a!, (r) => JSON.stringify(r.here) === "[0,1]");
      b!.close(); // a lost connection ends it too
      await lastRoom(a!, (r) => JSON.stringify(r.here) === "[0]");
    } finally {
      await s.stop();
    }
  });

  it("fleeting signals: only to the others at the table, only small numbers, at most four a second, never stored", async () => {
    const s = await Server.start({ vars: T });
    try {
      const { all: [a, b], rm, op } = await table(s, "vannam", { clock: 30 });
      const tell = (p: Phone, what: string, value: unknown, room = rm.id) => p.frame({ t: "tell", room, what, value });
      const settle = () => wait(150);
      tell(b!, "cheer", 2); // a cheer may be sent in the lobby; nobody is at the table yet
      await settle();
      assert.equal(a!.take("live").length, 0, "nothing for somebody who does not have the table open");
      at(a!, rm.id);
      at(b!, rm.id);
      await lastRoom(a!, (r) => JSON.stringify(r.here) === "[0,1]");
      await a!.want(200, op(0, "start"));
      await wait(1100);
      a!.take("live");
      tell(b!, "hold", 2);
      const f = await a!.next("live");
      assert.deepEqual(f.raw, { t: "live", id: rm.id, seat: 1, what: "hold", value: 2 }, "the place of the lifted card, never which card");
      assert.equal(b!.take("live").length, 0, "not back to the sender");
      for (const [what, value] of [["hold", "R5"], ["hold", { card: "R5" }], ["hold", 64], ["typing", 13], ["aim", 1.5], ["word", 3], ["typing", "LIGHT"]] as const) tell(b!, what, value);
      tell(b!, "hold", 1, "nonexistent");
      await settle();
      assert.equal(a!.take("live").length, 0, "nothing that is not a small number of a known kind passes");
      await wait(1000);
      for (let i = 0; i < 7; i++) tell(b!, "aim", i);
      await settle();
      const got = a!.take("live");
      assert.equal(got.length, 4, "at most four a second: " + JSON.stringify(got));
      const stranger = await joined(s, "stranger_1");
      await stranger.connect(); await stranger.next("idle");
      at(stranger, rm.id);
      tell(stranger, "cheer", 1);
      await settle();
      assert.equal(a!.take("live").length, 0, "only somebody who sits at the table");
      const v = (await a!.do("GET", `/v1/rooms/${rm.id}`)).json;
      assert.ok(!JSON.stringify(v).includes("\"hold\"") && !JSON.stringify(v).includes("aim"), "nothing of it is kept");
    } finally {
      await s.stop();
    }
  });

  it("with a timer and everybody at the table: a common count-in; the time starts after it", async () => {
    const s = await Server.start({ vars: { ...T, COUNT_IN_MS: "600" } });
    try {
      const { all: [a, b], rm, op, act, see } = await table(s, "beads", { clock: 10 });
      at(a!, rm.id);
      at(b!, rm.id);
      await lastRoom(a!, (r) => JSON.stringify(r.here) === "[0,1]");
      const began = Date.now();
      const v = (await op(0, "start")).json;
      assert.ok(fullTime(v.startsIn, began), JSON.stringify(v));
      assert.ok(fullTime(v.timeLeft, began, 600 + 600), "the time of the first turn begins after the count-in: " + v.timeLeft);
      assert.equal((await see(1)).startsIn > 0, true, "the guest counts in too");
      await a!.fails(409, "not_yet", "POST", `/v1/rooms/${rm.id}/action`, { action: { type: "drop", col: 3 } });
      await wait(650);
      await a!.want(200, act(0, { type: "drop", col: 3 }));
      // somebody not at the table: no count-in
      const t2 = await table(s, "beads", { clock: 10 });
      at(t2.all[0]!, t2.rm.id);
      const w = (await t2.op(0, "start")).json;
      assert.equal(w.startsIn, undefined, "no count-in when somebody is not at the table");
    } finally {
      await s.stop();
    }
  });

  // ---- the common opening: it begins when everybody who sits there is at the table, for all at the same moment
  const O = { ...T, COUNT_IN_MS: "300", OPENING_MS: "1500", OPENING_AGAIN_MS: "700" };
  const TOGETHER = { together: true };

  it("started together: the table waits until everybody is there, then the opening runs for both, and the first turn has its full time after it", async () => {
    const s = await Server.start({ vars: O });
    try {
      const { all: [a, b], rm, op, act, see } = await table(s, "beads", { clock: 10 });
      at(a!, rm.id);
      await lastRoom(a!, (r) => JSON.stringify(r.here) === "[0]");
      const v = (await op(0, "start", TOGETHER)).json;
      assert.deepEqual([v.status, v.gathers, v.game, v.startsIn], ["lobby", true, undefined, undefined], "nothing is dealt and no time runs");
      assert.equal((await op(0, "start", TOGETHER)).json.rev, v.rev, "asked again while it waits: nothing changes");
      assert.equal((await see(1)).calledAt, undefined, "nobody is called who was not to be called");
      await wait(200);
      assert.equal((await see(0)).status, "lobby", "however long it takes");
      a!.take("room"); b!.take("room");
      const came = Date.now();
      at(b!, rm.id);
      const [mine, theirs] = [await lastRoom(a!, (r) => r.status === "playing"), await lastRoom(b!, (r) => r.status === "playing")];
      assert.deepEqual([mine.opens, theirs.opens, mine.gathers], [1500, 1500, undefined]);
      assert.equal(mine.beginsAt, theirs.beginsAt, "one moment for both");
      assert.ok(fullTime(mine.startsIn, came, 1500), JSON.stringify(mine.startsIn));
      assert.ok(fullTime(mine.timeLeft, came, 1500 + 600), "the first turn has all its time after the opening: " + mine.timeLeft);
      await a!.fails(409, "not_yet", "POST", `/v1/rooms/${rm.id}/action`, { action: { type: "drop", col: 3 } });
      await wait(mine.beginsAt - Date.now() + 20);
      const after = await see(1);
      assert.deepEqual([after.startsIn, after.beginsAt, after.opens], [undefined, undefined, undefined], "whoever comes back later sees no opening");
      await a!.want(200, act(0, { type: "drop", col: 3 }));
    } finally {
      await s.stop();
    }
  });

  it("the opening is broken off when somebody goes away: no turn was lost, the table waits, says why, and begins anew", async () => {
    const s = await Server.start({ vars: O });
    try {
      for (const away of ["page", "line"]) {
        const { all: [a, b], rm, op, see } = await table(s, "carrom", { clock: 10 });
        at(a!, rm.id); at(b!, rm.id);
        await lastRoom(a!, (r) => JSON.stringify(r.here) === "[0,1]");
        assert.equal((await op(0, "start", TOGETHER)).json.opens, 1500);
        if (away === "page") at(b!, ""); else b!.close();
        const v = await lastRoom(a!, (r) => r.status === "lobby" && r.gathers);
        assert.deepEqual([v.stopped, v.game, v.startsIn, v.timeLeft, v.seats.length], ["away", undefined, undefined, undefined, 2]);
        await wait(1700);
        assert.equal((await see(0)).status, "lobby", "it does not begin without them");
        if (away === "line") { await b!.connect(); await b!.next("idle"); }
        at(b!, rm.id);
        const w = await lastRoom(a!, (r) => r.status === "playing");
        assert.ok(w.opens === 1500 && w.startsIn > 1000 && w.stopped === undefined, JSON.stringify(w));
      }
    } finally {
      await s.stop();
    }
  });

  it("leaving the table during the opening is no lost game: the host is back in the lobby", async () => {
    const s = await Server.start({ vars: O });
    try {
      const { all: [a, b], rm, op, see } = await table(s, "beads", { clock: 0 });
      at(a!, rm.id); at(b!, rm.id);
      await lastRoom(a!, (r) => JSON.stringify(r.here) === "[0,1]");
      assert.equal((await op(0, "start", TOGETHER)).json.opens, 1500, "without a timer they begin together as well");
      await b!.want(200, op(1, "leave"));
      const v = await see(0);
      assert.deepEqual([v.status, v.seats.length, v.stopped, v.gathers, v.duels], ["lobby", 1, "left", undefined, []]);
      await b!.want(200, op(1, "join", { secret: rm.secret }));
      assert.equal((await see(0)).stopped, undefined, "somebody sits there again");
    } finally {
      await s.stop();
    }
  });

  it("three people: it waits for all of them; the one it waits for may leave, and a computer player waits with the others", async () => {
    const s = await Server.start({ vars: { ...O, BOT_DELAY_MS: "10" } });
    try {
      const { all: [a, b, c], rm, op, see } = await table(s, "ludo", { clock: 10 }, 3);
      await a!.want(200, op(0, "addBot"));
      at(a!, rm.id); at(b!, rm.id);
      await lastRoom(a!, (r) => JSON.stringify(r.here) === "[0,1]");
      assert.equal((await op(0, "start", { ...TOGETHER, call: true })).json.gathers, true);
      assert.ok((await see(2)).calledAt > 0, "the one who is missing is called");
      assert.equal((await see(1)).calledAt, undefined, "the one who is there is not");
      await c!.want(200, op(2, "leave"));
      const v = await see(1);
      assert.deepEqual([v.status, v.seats.length, v.opens], ["playing", 3, 1500], "it begins with those who are there");
      await wait(300);
      assert.equal((await see(0)).rev, v.rev, "nobody moves during the opening, the computer neither");
    } finally {
      await s.stop();
    }
  });

  it("the host does not want to wait, a round after a round, computers alone, and an older app", async () => {
    const s = await Server.start({ vars: O });
    try {
      const { all: [a, b], rm, op, act, see } = await table(s, "beads", { clock: 0 });
      at(a!, rm.id);
      await lastRoom(a!, (r) => JSON.stringify(r.here) === "[0]");
      await op(0, "start", TOGETHER);
      const v = (await op(0, "start")).json;
      assert.deepEqual([v.status, v.gathers, v.startsIn], ["playing", undefined, undefined], "without the others: at once");
      await a!.want(200, act(0, { type: "drop", col: 3 }));
      await b!.want(200, op(1, "leave"));
      await a!.want(200, op(0, "rematch"));
      await b!.want(200, op(1, "join", { secret: rm.secret }));
      at(b!, rm.id);
      await lastRoom(a!, (r) => JSON.stringify(r.here) === "[0,1]");
      assert.equal((await op((await see(0)).you === (await see(0)).host ? 0 : 1, "start", TOGETHER)).json.opens, 700, "another round has a short opening");
      const alone = await table(s, "beads", { clock: 10 }, 1);
      await alone.op(0, "addBot");
      const w = (await alone.op(0, "start", TOGETHER)).json;
      assert.deepEqual([w.status, w.startsIn], ["playing", undefined], "nobody to wait for");
      const old = await table(s, "beads", { clock: 10 });
      for (const p of old.all) at(p, old.rm.id);
      await lastRoom(old.all[0]!, (r) => r.id === old.rm.id && JSON.stringify(r.here) === "[0,1]");
      const o = (await old.op(0, "start")).json;
      assert.ok(o.opens === undefined && o.startsIn > 0 && o.startsIn <= 300, "an older host starts as before: the count-in alone");
    } finally {
      await s.stop();
    }
  });

  it("a table that waits, and one in its opening, are the same after the service starts anew", async () => {
    const s = await Server.start({ vars: { ...O, OPENING_MS: "60000" } });
    try {
      const { all: [a, b], rm, op, see } = await table(s, "beads", { clock: 10 });
      at(a!, rm.id);
      await lastRoom(a!, (r) => JSON.stringify(r.here) === "[0]");
      await op(0, "start", TOGETHER);
      await s.restart();
      assert.equal((await see(0)).gathers, true);
      for (const p of [a!, b!]) { p.close(); await p.connect(); await p.next("idle"); at(p, rm.id); }
      const v = await lastRoom(a!, (r) => r.status === "playing");
      assert.equal(v.opens, 60000);
    } finally {
      await s.stop();
    }
  });

  it("calling back somebody who is not at the table, once a minute", async () => {
    const s = await Server.start({ vars: T });
    try {
      const { all: [a, b], rm, op } = await table(s, "beads", { clock: 10 });
      at(a!, rm.id);
      await a!.want(200, op(0, "start"));
      const v = (await op(0, "call", { seat: 1 })).json;
      assert.ok(v.events.some((e: any) => e.type === "call" && e.seat === 0 && e.data.to === 1), JSON.stringify(v.events));
      const r = await lastRoom(b!, (x) => (x.events ?? []).some((e: any) => e.type === "call"));
      assert.equal(r.you, 1, "the one called hears of it");
      await a!.fails(409, "too_soon", "POST", `/v1/rooms/${rm.id}/call`, { seat: 1 });
      assert.ok(!JSON.stringify(v.seats).includes("rang"), "when somebody was called is nobody's business: " + JSON.stringify(v.seats));
      at(b!, rm.id);
      await lastRoom(a!, (x) => JSON.stringify(x.here) === "[0,1]");
      at(a!, "");
      await lastRoom(b!, (x) => JSON.stringify(x.here) === "[1]");
      await b!.want(200, op(1, "call", { seat: 0 })); // another person: that this one was called a moment ago does not matter
      at(a!, rm.id);
      await lastRoom(b!, (x) => JSON.stringify(x.here) === "[0,1]");
      await b!.want(400, op(1, "call", { seat: 1 }));
    } finally {
      await s.stop();
    }
  });

  it("a move sent twice counts once; the other phone has it within a second", async () => {
    const s = await Server.start({ vars: { ...T, COUNT_IN_MS: "0" } });
    try {
      const { all: [a, b], rm, op, act, see } = await table(s, "beads", { clock: 30 });
      at(a!, rm.id);
      at(b!, rm.id);
      await a!.want(200, op(0, "start"));
      await wait(50);
      b!.take("room");
      const sent = Date.now();
      const first = (await a!.do("POST", `/v1/rooms/${rm.id}/action`, { action: { type: "drop", col: 3 }, key: "m1" })).json;
      const r = await lastRoom(b!, (x) => x.rev === first.rev);
      const ms = Date.now() - sent;
      console.log(`from one phone's move to the other phone: ${ms} ms`);
      assert.ok(ms < 1000, `a move reaches the other phone within a second, took ${ms} ms`);
      assert.equal(r.game.turn, 1);
      const again = (await a!.do("POST", `/v1/rooms/${rm.id}/action`, { action: { type: "drop", col: 3 }, key: "m1" })).json;
      assert.equal(again.rev, first.rev, "the same move again (a lost answer) changes nothing");
      assert.equal((await see(1)).rev, first.rev);
      await b!.want(200, act(1, { type: "drop", col: 2 }));
      await a!.want(200, a!.do("POST", `/v1/rooms/${rm.id}/action`, { action: { type: "drop", col: 3 }, key: "m2" }));
      assert.equal((await see(0)).game.turn, 1, "a new move counts");
    } finally {
      await s.stop();
    }
  });
});
