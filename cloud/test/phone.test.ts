// Found by phone number: only who wants it, one number at a time, and the number itself is kept nowhere.
import { describe, it } from "node:test";
import assert from "node:assert/strict";
import { Server, joined } from "./harness.ts";

const N = "+15550100123";

/** Whom somebody finds by the number N. */
async function found(who: Awaited<ReturnType<typeof joined>>): Promise<{ handle: string }[]> {
  const r = await who.do("POST", "/v1/phone/find", { number: N });
  await who.want(200, r);
  return (JSON.parse(r.bytes.toString()) as { people: { handle: string }[] }).people;
}

describe("found by number", () => {
  it("only who allows it is found, and no longer once they switch it off", async () => {
    const s = await Server.start();
    try {
      const a = await joined(s, "guest_one"), b = await joined(s, "guest_two");
      const find = async () => (await found(a)).map((p) => p.handle);
      assert.deepEqual(await find(), []);
      await b.want(200, b.do("PUT", "/v1/phone", { number: N }));
      assert.deepEqual(await find(), ["guest_two"]);
      await a.want(200, a.do("PUT", "/v1/phone", { number: N }));
      assert.deepEqual(await find(), ["guest_two"], "never oneself");
      await b.want(200, b.do("PUT", "/v1/phone", { number: "+15550100124" }));
      assert.deepEqual(await find(), [], "another number");
      await b.want(200, b.do("PUT", "/v1/phone", { number: N }));
      await b.want(200, b.do("PUT", "/v1/phone", { number: "" }));
      assert.deepEqual(await find(), []);
    } finally {
      await s.stop();
    }
  });

  it("a deleted account is not found, and nonsense is refused", async () => {
    const s = await Server.start();
    try {
      const a = await joined(s, "guest_one"), b = await joined(s, "guest_two");
      await b.want(200, b.do("PUT", "/v1/phone", { number: N }));
      await b.want(200, b.do("DELETE", "/v1/accounts/me"));
      assert.deepEqual(await found(a), []);
      for (const number of ["5550100", "+0123456789", "+1555", "+1555010012345678", "+1 555 0100 123", "hello"]) await a.want(400, a.do("POST", "/v1/phone/find", { number }));
    } finally {
      await s.stop();
    }
  });
});
