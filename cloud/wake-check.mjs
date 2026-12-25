// Says whether the wake-up signal through Google is set up, without printing anything of the key:
//   FCM_KEY=<service account key file> GOOGLE_SERVICES=<google-services.json> node wake-check.mjs
// Asks Google for an access token and sends a test message to an address that does not exist (validate only, nobody is woken).
import { readFileSync } from "node:fs";
import { Waker, readKey } from "./src/wake.ts";

const raw = process.env.FCM_KEY ?? "";
const app = process.env.GOOGLE_SERVICES ?? "";
if (!raw && !app) { console.log("wake-up signal: not set up (phones keep their own line with its quiet notification)"); process.exit(0); }
if (!raw) { console.log("::warning::wake-up signal: not set up for the service (the secret FCM_KEY is missing)"); process.exit(0); }
const key = readKey(raw);
if (!key) { console.log("::error::wake-up signal: FCM_KEY is not a service account key file (paste the whole downloaded file)"); process.exit(1); }
if (!app) console.log("::warning::the secret GOOGLE_SERVICES is missing: the app is built without the wake-up signal");
else {
  let project = "", apps = [];
  try {
    const j = JSON.parse(app);
    project = j.project_info?.project_id ?? "";
    apps = (j.client ?? []).map((c) => c.client_info?.android_client_info?.package_name);
  } catch { /* reported below */ }
  if (!project) { console.log("::error::GOOGLE_SERVICES is not a google-services.json file (paste the whole downloaded file)"); process.exit(1); }
  if (project !== key.project) { console.log("::error::wake-up signal: the two files belong to different Firebase projects"); process.exit(1); }
  const id = readFileSync(new URL("../brand.properties", import.meta.url), "utf8").match(/^id=(.*)$/m)?.[1]?.trim();
  if (!apps.includes(id)) { console.log(`::error::GOOGLE_SERVICES does not hold the app ${id} (register it in the Firebase project, then download the file again)`); process.exit(1); }
  if (!apps.includes(`${id}.debug`)) console.log(`::warning::GOOGLE_SERVICES does not hold ${id}.debug: only the second app of the try-outs goes without the wake-up signal`);
}
const w = new Waker(key, /** @type {any} */ (null), () => undefined);
const o = await w.send("check-of-the-key-not-a-phone", true);
if (o === "refused") { console.log("::error::wake-up signal: key refused by Google"); process.exit(1); }
if (o === "later") { console.log("::warning::wake-up signal: Google did not answer now; try again later"); process.exit(0); }
console.log("wake-up signal: set up");
