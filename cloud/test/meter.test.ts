// Measures what each everyday action costs in Durable Object rows and requests. The numbers go
// to the README table. Rows come from the SQL cursors of the real code running in workerd.
import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { Phone, Server, joined, randomData } from "./harness.ts";

interface Row {
  name: string;
  clientRequests: number;
  doRequests: number;
  wsIncoming: number;
  rowsRead: number;
  rowsWritten: number;
}
const results: Row[] = [];

async function measure(s: Server, name: string, filesCalls: () => number, run: () => Promise<void>): Promise<Row> {
  await s.resetMeter();
  const f0 = await s.filesMeter();
  const calls0 = Phone.calls;
  const files0 = filesCalls();
  await run();
  await new Promise((r) => setTimeout(r, 300)); // let waitUntil work finish
  const m = await s.meter();
  const f1 = await s.filesMeter();
  const row: Row = {
    name,
    clientRequests: Phone.calls - calls0,
    doRequests: m.requests - 1 + (filesCalls() - files0), // minus this read
    wsIncoming: m.wsMessages,
    rowsRead: m.rowsRead + (f1.rowsRead - f0.rowsRead),
    rowsWritten: m.rowsWritten + (f1.rowsWritten - f0.rowsWritten),
  };
  results.push(row);
  console.log("METER", JSON.stringify(row));
  return row;
}

describe("cost of everyday actions", () => {
  it("measures", async () => {
    const s = await Server.start({ vars: { MAX_BLOB_MB: "25", TURN_TIMEOUT_MS: "600000", AWAY_TIMEOUT_MS: "600000" } });
    let filesCalls = 0; // Files object invocations: one per file request that passes the gate
    const fc = () => filesCalls;
    try {
      const a = await joined(s, "guest_one");
      const b = await joined(s, "guest_two");

      const p = new Phone(s);
      await measure(s, "signup", fc, async () => {
        await p.do("GET", "/v1/accounts/challenge");
        await p.want(200, p.register("guest_new"));
      });

      await b.connect();
      await b.next("idle");
      await measure(s, "one-to-one message, sent and acknowledged", fc, async () => {
        await a.want(200, a.do("POST", "/v1/messages", { envelopes: [a.env("guid-one-0001", b, "hello")] }));
        const f = await b.next("msgs");
        b.ack(f.msgs);
        await b.next("idle");
      });

      const group: Phone[] = [];
      for (let i = 0; i < 10; i++) {
        const g = await joined(s, `group_${i}`);
        await g.connect();
        await g.next("idle");
        group.push(g);
      }
      await measure(s, "group message to 10 people", fc, async () => {
        await a.want(200, a.do("POST", "/v1/messages", { envelopes: group.map((g) => a.env("guid-group-01", g, "hello all")) }));
        for (const g of group) {
          const f = await g.next("msgs");
          g.ack(f.msgs);
          await g.next("idle");
        }
      });
      group.forEach((g) => g.close());

      const photo = randomData(5 * 1024 * 1024);
      await measure(s, "5 MB photo, uploaded once and downloaded once", fc, async () => {
        const id = (await a.do("POST", "/v1/blobs", { size: photo.length })).json.id as string;
        await a.want(200, a.raw("PATCH", `/v1/blobs/${id}`, photo, { "Upload-Offset": "0" }));
        filesCalls++;
        const got = await b.raw("GET", `/v1/blobs/${id}`);
        filesCalls++;
        assert.equal(got.status, 200);
        assert.ok(got.bytes.equals(photo));
      });

      const rm = (await a.do("POST", "/v1/rooms", { kind: "ludo" })).json;
      await b.want(200, b.do("POST", `/v1/rooms/${rm.id}/join`, { secret: rm.secret }));
      await a.want(200, a.do("POST", `/v1/rooms/${rm.id}/start`, {}));
      await a.connect();
      await a.next("idle");
      const turn = (await a.do("GET", `/v1/rooms/${rm.id}`)).json.game.turn as number;
      const mover = [a, b][turn]!;
      await measure(s, "one game move (a dice roll), two players online", fc, async () => {
        await mover.want(200, mover.do("POST", `/v1/rooms/${rm.id}/action`, { action: { type: "roll" } }));
        await a.next("room");
        await b.next("room");
      });
      a.close();
      b.close();

      const hour = new Phone(s);
      await measure(s, "one hour connected (connect and disconnect; pings are answered without waking)", fc, async () => {
        hour.account = a.account;
        hour.tok = a.tok;
        hour.device = a.device;
        await hour.connect();
        await hour.next("idle");
        hour.close();
        await hour.closed();
      });
      writeFileSync(join(tmpdir(), "relay-meter.json"), JSON.stringify(results, null, 2));
    } finally {
      await s.stop();
    }
  });
});
