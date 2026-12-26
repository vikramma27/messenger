// Checks the optional parts and says for each: ok, off, or BAD with the reason. Exit code 1 if one is BAD.
//   node integrations.mjs            checks the values in the environment (before they are stored)
//   node integrations.mjs HOST       asks the running service at HOST to check what it has (needs ADMIN_TOKEN)
import { anyBad, checkAdmin, checkBackupKey, checkMetered, checkTurn, words } from "./src/checks.ts";
import { express } from "./relaytry.mjs";

const host = process.argv[2];
let all;
if (host) {
  if (!process.env.ADMIN_TOKEN) { console.error("Set ADMIN_TOKEN to ask the running service."); process.exit(1); }
  const r = await fetch(`https://${host}/admin/integrations`, { headers: { Authorization: `Bearer ${process.env.ADMIN_TOKEN}` } });
  if (!r.ok) { console.error(`The service answered ${r.status}${r.status === 401 ? ": the ADMIN_TOKEN is not the one it has" : ""}.`); process.exit(1); }
  const j = await r.json();
  all = j.integrations;
  if (j.relayLastRefused) console.log(`A relay last refused us at ${j.relayLastRefused}.`);
} else {
  all = [checkAdmin(process.env.ADMIN_TOKEN), await checkTurn(process.env.TURN_KEY_ID, process.env.TURN_KEY_TOKEN, fetch), await express(), await checkMetered(process.env.METERED_HOST, process.env.METERED_SECRET_KEY, fetch), checkBackupKey(process.env.BACKUP_KEY)];
}
console.log(words(all));
process.exit(anyBad(all) ? 1 : 0);
