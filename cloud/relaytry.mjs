// Asks a relay whether it takes a name and a password: the first two steps of the TURN protocol (RFC 8656) over TCP. Nothing is relayed.
//   import { express, tryRelay } from "./relaytry.mjs"
// It runs where the service is deployed from, not in the service, which has no TURN of its own to speak.
import { connect } from "node:net";
import { createHash, createHmac, randomBytes } from "node:crypto";
import { checkExpress } from "./src/checks.ts";

const COOKIE = 0x2112a442;
const ALLOCATE = 0x0003;
const DONE = 0x0103;
const USER = 0x0006, INTEGRITY = 0x0008, ERROR = 0x0009, REALM = 0x0014, NONCE = 0x0015, RELAYED = 0x0016, TRANSPORT = 0x0019;

function attribute(type, value) {
  const head = Buffer.alloc(4);
  head.writeUInt16BE(type, 0);
  head.writeUInt16BE(value.length, 2);
  return Buffer.concat([head, value, Buffer.alloc((4 - (value.length % 4)) % 4)]);
}

/** One message; with a key it is signed as the relay wants it. */
export function message(type, attributes, key, id = randomBytes(12)) {
  const body = Buffer.concat(attributes);
  const head = Buffer.alloc(8);
  head.writeUInt16BE(type, 0);
  head.writeUInt16BE(body.length + (key ? 24 : 0), 2);
  head.writeUInt32BE(COOKIE, 4);
  const all = Buffer.concat([head, id, body]);
  return key ? Buffer.concat([all, attribute(INTEGRITY, createHmac("sha1", key).update(all).digest())]) : all;
}

/** The first whole message in what has arrived, or null. */
export function read(data) {
  if (data.length < 20 || data.length < 20 + data.readUInt16BE(2)) return null;
  const found = new Map();
  for (let i = 20; i + 4 <= 20 + data.readUInt16BE(2); ) {
    const n = data.readUInt16BE(i + 2);
    found.set(data.readUInt16BE(i), data.subarray(i + 4, i + 4 + n));
    i += 4 + n + ((4 - (n % 4)) % 4);
  }
  const e = found.get(ERROR);
  return { type: data.readUInt16BE(0), found, code: e && e.length >= 4 ? e[2] * 100 + e[3] : 0, end: 20 + data.readUInt16BE(2) };
}

export const signingKey = (user, realm, password) => createHash("md5").update(`${user}:${realm}:${password}`).digest();

/** "ok": the relay gave us a place; "refused": not with this name and password; "silent": no answer that says one or the other. */
export function tryRelay(host, port, user, password, wait = 8000) {
  return new Promise((resolve) => {
    const udp = attribute(TRANSPORT, Buffer.from([17, 0, 0, 0]));
    let data = Buffer.alloc(0), asked = 0;
    const s = connect({ host, port });
    const end = (said) => { clearTimeout(clock); s.destroy(); resolve(said); };
    const clock = setTimeout(() => end("silent"), wait);
    s.on("error", () => end("silent"));
    s.on("close", () => end("silent"));
    s.on("connect", () => s.write(message(ALLOCATE, [udp])));
    s.on("data", (d) => {
      data = Buffer.concat([data, d]);
      const m = read(data);
      if (!m) return;
      data = data.subarray(m.end);
      if (m.type === DONE) return end(m.found.has(RELAYED) ? "ok" : "silent");
      const realm = m.found.get(REALM), nonce = m.found.get(NONCE);
      // 438 means that our question is old. ExpressTURN says it to a wrong password, but now and then to the right one too: so it is asked three times more.
      if (asked < 4 && m.code === (asked ? 438 : 401) && realm && nonce) {
        asked++;
        s.write(message(ALLOCATE, [attribute(USER, Buffer.from(user)), attribute(REALM, realm), attribute(NONCE, nonce), udp], signingKey(user, realm.toString(), password)));
      } else end(asked && [401, 403, 438].includes(m.code) ? "refused" : asked && m.code === 486 ? "ok" : "silent"); // 486: this name has as many places as it may have, so it is known
    });
  });
}

/** The first relay with the secrets of the environment, tried for real. Only three lines that all end with a no are a no. */
export async function express() {
  const user = process.env.EXPRESSTURN_USERNAME, password = process.env.EXPRESSTURN_PASSWORD;
  if (!user || !password) return checkExpress(user, password);
  let said = "silent";
  for (let n = 0; n < 3; n++) {
    if (n) await new Promise((r) => setTimeout(r, 1500));
    said = await tryRelay("free.expressturn.com", 3478, user, password, 5000);
    if (said === "ok") break;
  }
  return checkExpress(user, password, said);
}
