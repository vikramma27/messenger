// Two pretend phones use the deployed service once, the way the app does, and then delete their accounts:
//   node test/probe.ts https://<address>
// It costs about 60 requests of the free day. Handles are random; nothing stays behind.
import assert from "node:assert/strict";
import { randomBytes } from "node:crypto";
import { Phone, randomData, solve, type Server } from "./harness.ts";

const url = process.argv[2]?.replace(/\/+$/, "") ?? "";
if (!/^https:\/\//.test(url)) {
  console.error("node test/probe.ts https://<address>");
  process.exit(2);
}
const at = { url } as unknown as Server;
const made: Phone[] = [];

async function step(name: string, f: () => Promise<string | void>): Promise<void> {
  const t = performance.now();
  const more = await f();
  console.log(`ok  ${name}  ${Math.round(performance.now() - t)} ms${more ? `  (${more})` : ""}`);
}

async function join(): Promise<Phone> {
  const p = new Phone(at);
  const handle = `probe_${randomBytes(4).toString("hex")}`;
  const task = (await p.do("GET", "/v1/accounts/challenge")).json;
  await p.want(200, p.register(handle, "", task?.nonce ? { nonce: task.nonce, solution: solve(task.nonce, handle, task.difficulty) } : undefined));
  made.push(p);
  return p;
}

let failed: unknown;
try {
  let a!: Phone, b!: Phone;
  await step("two accounts", async () => { [a, b] = [await join(), await join()]; });
  await step("live connections", async () => { await Promise.all([a.connect(), b.connect()]); b.eager = true; });
  await step("a message, live", async () => {
    const t = performance.now();
    await a.live([a.env(randomBytes(16).toString("hex"), b, "hello")]);
    const f = await b.next("msgs");
    assert.equal(Buffer.from(f.msgs[0].body, "base64").toString(), "hello");
    return `on the other phone after ${Math.round(performance.now() - t)} ms`;
  });
  await step("a message for a phone that is away", async () => {
    b.close();
    await new Promise((r) => setTimeout(r, 500));
    await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env(randomBytes(16).toString("hex"), b, "later")] }));
    await b.connect();
    assert.equal(Buffer.from((await b.next("msgs")).msgs[0].body, "base64").toString(), "later");
  });
  for (const mb of [0.3, 12]) {
    await step(`a file of ${mb} MB, there and back`, async () => {
      const data = randomData(Math.round(mb * 1_000_000));
      const id = (await a.do("POST", "/v1/blobs", { size: data.length })).json.id as string;
      const path = `/v1/blobs/${id}`;
      for (let off = 0; off < data.length; off += 4 << 20) await a.want(200, a.raw("PATCH", path, data.subarray(off, off + (4 << 20)), { "Upload-Offset": String(off) }));
      const got = await b.raw("GET", path);
      assert.equal(got.status, 200);
      assert.ok(got.bytes.equals(data), "content differs");
      await a.want(200, a.do("DELETE", path));
    });
  }
  await step("a whole game, and both see the same score", async () => {
    const room = (await a.do("POST", "/v1/rooms", { kind: "beads" })).json;
    const path = `/v1/rooms/${room.id}`;
    await b.want(200, b.do("POST", `${path}/join`, { secret: room.secret }));
    await a.want(200, a.do("POST", `${path}/start`, {}));
    for (let i = 0; i < 7; i++) await (i % 2 ? b : a).want(200, (i % 2 ? b : a).do("POST", `${path}/action`, { action: { type: "drop", col: i % 2 } }));
    const [x, y] = [(await a.do("GET", path)).json, (await b.do("GET", path)).json];
    assert.equal(x.status, "done");
    assert.deepEqual([x.duels[0].won, x.duels[0].lost, y.duels[0].won, y.duels[0].lost], [1, 0, 0, 1]);
  });
  await step("a hidden word against three computer players", async () => {
    const room = (await a.do("POST", "/v1/rooms", { kind: "words" })).json;
    const path = `/v1/rooms/${room.id}`;
    for (let i = 0; i < 3; i++) await a.want(200, a.do("POST", `${path}/addBot`, {}));
    await a.want(200, a.do("POST", `${path}/start`, {}));
    await a.want(200, a.do("POST", `${path}/action`, { action: { type: "stop" } }));
    const end = Date.now() + 60_000;
    while ((await a.do("GET", path)).json.status !== "done") {
      if (Date.now() > end) throw new Error("the computer players never finished"); // their moves run from the alarm
      await new Promise((r) => setTimeout(r, 1500));
    }
  });
} catch (e) {
  failed = e;
}
for (const p of made) {
  p.close();
  const r = await p.do("DELETE", "/v1/accounts/me").catch((e: unknown) => ({ status: String(e) }));
  if (r.status !== 200) failed ??= new Error(`a test account could not be deleted (${r.status})`);
}
if (failed) {
  console.error("FAILED", failed);
  process.exit(1);
}
console.log("The service works. Both test accounts are deleted.");
process.exit(0);
