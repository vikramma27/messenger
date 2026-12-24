// The cases of the interface, run against the Worker over HTTP and WebSocket.
import { after, before, describe, it } from "node:test";
import assert from "node:assert/strict";
import { Phone, Server, authText, b64, joined, newKey, randomData, sign } from "./harness.ts";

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
      assert.ok(f.room.timeLeft > 0);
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
      const s = await Server.start({ vars: { TURN_TIMEOUT_MS: "1", AWAY_TIMEOUT_MS: "1", BOT_DELAY_MS: "1" } });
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
        }
      } finally {
        await s.stop();
      }
    });
  }

  it("a game against computers waits for its only person, also when the other person left", async () => {
    const s = await Server.start({ vars: { TURN_TIMEOUT_MS: "1", AWAY_TIMEOUT_MS: "1", BOT_DELAY_MS: "1" } });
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
  const open = async (s: Server, kind: string, people: number, vars: { bots?: number; twist?: boolean } = {}) => {
    const all: Awaited<ReturnType<typeof joined>>[] = [];
    for (let i = 0; i < people; i++) all.push(await joined(s, `guest_${i}`));
    const rm = (await all[0]!.do("POST", "/v1/rooms", { kind, quick: true })).json;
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

  it("the hidden word: all at once, words stay secret, the last ones get a time limit", async () => {
    const s = await Server.start({ vars: { TURN_TIMEOUT_MS: "300", AWAY_TIMEOUT_MS: "1", BOT_DELAY_MS: "100000" } });
    try {
      const { all: [a, , c], path, act, see } = await open(s, "words", 3);
      await a!.want(200, a!.do("POST", `${path}/start`, none));
      await a!.want(200, act(2, { type: "guess", word: "stone" }));
      await a!.want(200, act(0, { type: "guess", word: "about" }));
      await a!.fails(409, "unknown_word", "POST", `${path}/action`, { action: { type: "guess", word: "zzzzz" } });
      await new Promise((r) => setTimeout(r, 500)); // longer than a turn: nobody is hurried while all still guess
      const quiet = await see(1);
      assert.ok(quiet.status === "playing" && quiet.timeLeft === undefined && quiet.game.turn === 1 && quiet.game.answer === undefined);
      assert.ok(!JSON.stringify(quiet).includes("stone") && quiet.game.players[2].rows[0].marks.length === 5);
      await c!.want(200, act(2, { type: "stop" }));
      const later = await see(0);
      assert.ok(later.timeLeft > 1500 && later.timeLeft <= 3000 && !JSON.stringify(later).includes("stone"), JSON.stringify(later));
      await s.restart();
      await new Promise((r) => setTimeout(r, 300));
      await a!.want(200, act(0, { type: "guess", word: "crane" })); // does not make the time longer
      const left = (await see(0)).timeLeft;
      assert.ok(left === undefined || left < later.timeLeft - 250, `${left} of ${later.timeLeft}`);
      const end = Date.now() + 20_000;
      let v = await see(1);
      while (v.status !== "done") { assert.ok(Date.now() < end, "it never ends"); await new Promise((r) => setTimeout(r, 50)); v = await see(1); }
      assert.ok(v.game.answer.length === 5 && v.game.result.places.length === 3 && JSON.stringify(v).includes("stone"));
    } finally {
      await s.stop();
    }
  });

  it("a day for a turn: nobody is hurried, a reminder comes, a missed turn is marked, three of them end it", async () => {
    const day = 2400; // stands for a day
    const s = await Server.start({ vars: { TURN_TIMEOUT_MS: "1", AWAY_TIMEOUT_MS: "1", CALM_TIMEOUT_MS: String(day), BOT_DELAY_MS: "1" } });
    try {
      const [a, b] = [await joined(s, "calm_a"), await joined(s, "calm_b")];
      const made = (await a.do("POST", "/v1/rooms", { kind: "beads" })).json;
      assert.equal(made.quick, false, "calm unless somebody wants it quick");
      assert.ok(Math.abs(made.until - Date.now() - 7 * 86400000) < 60_000);
      const path = `/v1/rooms/${made.id}`;
      await b.want(200, b.do("POST", `${path}/join`, { secret: made.secret }));
      assert.equal((await a.do("POST", `${path}/set`, { quick: true })).json.quick, true);
      assert.equal((await a.do("POST", `${path}/set`, { quick: false })).json.quick, false);
      const start = Date.now();
      await a.want(200, a.do("POST", `${path}/start`, none));
      const see = async () => (await b.do("GET", path)).json;
      await new Promise((r) => setTimeout(r, 400)); // both are away, and still nobody plays for them
      let v = await see();
      assert.ok(v.game.turn === 0 && v.timeLeft > 0 && v.timeLeft <= day - 400 && !JSON.stringify(v.game).includes("played_for"), JSON.stringify(v));
      const until = async (ok: (v: any) => boolean) => { for (;;) { v = await see(); if (ok(v)) return v; assert.ok(Date.now() < start + 60_000, JSON.stringify(v)); await new Promise((r) => setTimeout(r, 25)); } };
      await until((x) => x.game.turn === 1);
      assert.ok(Date.now() - start >= day - 50, "not before the day is over");
      assert.deepEqual(v.events[0], { type: "played_for", seat: 0, data: { missed: 1, left: false } });
      assert.ok(!("missed" in v.seats[0]));
      assert.equal(v.seats[0].played, 1, "the table says that the app played for this person");
      assert.ok(!("played" in v.seats[1]), "and not for the one who plays");
      await b.want(200, b.do("POST", `${path}/action`, { action: { type: "drop", col: 3 } }));
      for (let i = 2; i <= 3; i++) { // one of them does not come back, the other one plays on
        await until((x) => x.status === "done" || x.game.turn === 1);
        if (v.status === "done") break;
        await b.want(200, b.do("POST", `${path}/action`, { action: { type: "drop", col: i === 2 ? 0 : 6 } }));
      }
      await until((x) => x.status === "done");
      assert.ok(v.seats[0].left && v.events.some((e: any) => e.type === "played_for" && e.data.missed === 3 && e.data.left), JSON.stringify(v));
      assert.equal(v.game.result.winner, 1);
      await a.want(404, a.do("GET", path));
    } finally {
      await s.stop();
    }
  });

  it("another round: anybody at the table may ask for it, the host starts it", async () => {
    const s = await Server.start({ vars: { TURN_TIMEOUT_MS: "1", AWAY_TIMEOUT_MS: "1", BOT_DELAY_MS: "1" } });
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
      while (v.status !== "done") { assert.ok(Date.now() < end, JSON.stringify(v)); await new Promise((r) => setTimeout(r, 25)); v = (await b.do("GET", path)).json; }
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
    const s = await Server.start({ vars: { TURN_TIMEOUT_MS: "1", AWAY_TIMEOUT_MS: "1", BOT_DELAY_MS: "1" } });
    try {
      const { all: [a, b], path, see } = await open(s, "beads", 2);
      await a!.want(409, a!.do("POST", `${path}/addBot`, none)); // two people are a full table
      for (const begins of [0, 1]) {
        assert.equal((await see(begins)).you, 0);
        await a!.want(200, a!.do("POST", `${path}/start`, none));
        const end = Date.now() + 30_000;
        while ((await see(0)).status !== "done") { assert.ok(Date.now() < end); await new Promise((r) => setTimeout(r, 25)); }
        await b!.want(403, b!.do("POST", `${path}/rematch`, none));
        await a!.want(200, a!.do("POST", `${path}/rematch`, none));
      }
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
