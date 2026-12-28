// Settings. Everything is a plain variable in wrangler.jsonc (strings), read once per object.
import type { Home } from "./home.ts";
import type { Files } from "./files.ts";

export interface Env {
  HOME: DurableObjectNamespace<Home>;
  FILES: DurableObjectNamespace<Files>;
  // secrets (all optional: without them the feature is off)
  ADMIN_TOKEN?: string;
  TURN_KEY_ID?: string;
  TURN_KEY_TOKEN?: string;
  EXPRESSTURN_USERNAME?: string;
  EXPRESSTURN_PASSWORD?: string;
  METERED_SECRET_KEY?: string;
  BACKUP_KEY?: string; // the owner's public key (JSON Web Key): backups are locked to it
  /** The key file of a Firebase service account: wake-up signals through Google. Optional. */
  FCM_KEY?: string;
  // variables
  NAME?: string;
  VERSION?: string;
  SCHEME?: string;
  DOWNLOAD?: string; // where the app can be downloaded; without it the invitation page only says whom to ask
  APP_ID?: string; // package name and signing certificate (SHA-256) of the app: Android then opens invitations in it at once
  APP_CERT?: string;
  PUBLIC_HOST?: string;
  OPEN_SIGNUP?: string;
  ACCOUNT_CEILING?: string;
  POW_DIFFICULTY?: string;
  SIGNUP_PER_ADDRESS_PER_DAY?: string;
  MAX_BLOB_MB?: string;
  BLOB_DAYS?: string;
  BLOB_QUOTA_BYTES?: string;
  SENDER_PER_DAY?: string;
  MAIL_QUOTA_BYTES?: string;
  MAILBOX_LIMIT?: string;
  MAILBOX_SHARE?: string;
  FILE_SHARDS?: string;
  TURN_MONTHLY_GRANTS?: string;
  TURN_TTL_SECONDS?: string;
  EXPRESS_MONTHLY_GRANTS?: string;
  RESERVE_MONTHLY_GRANTS?: string;
  METERED_HOST?: string; // the address of our app at Metered; without it that relay is off
  STUN_URLS?: string;
  CLOCK_SECOND_MS?: string;
  CLOCK_ALLOWANCE_MS?: string;
  CLOCK_GRACE_MS?: string;
  ABSENT_MS?: string;
  NUDGE_AFTER_MS?: string;
  COUNT_IN_MS?: string;
  OPENING_MS?: string;
  OPENING_AGAIN_MS?: string;
  BOT_DELAY_MS?: string;
  LOOK_MS?: string;
  PAIR_LIFE_MS?: string;
  PAIR_WAIT_MS?: string;
  HAND_MS?: string;
  NO_LIMITS?: string;
  TEST_HOOKS?: string;
  /** What the service says it speaks; only tests of older apps change it. */
  PROTOCOL?: string;
}

export interface Config {
  name: string;
  version: string;
  scheme: string;
  download: string;
  appId: string;
  appCert: string;
  publicHost: string;
  openSignup: boolean;
  accountCeiling: number;
  powDifficulty: number;
  signupPerAddressPerDay: number;
  maxBlob: number;
  dailyBlobs: number;
  blobLifeMs: number;
  blobQuotaBytes: number;
  senderPerDay: number;
  mailQuotaBytes: number;
  mailboxLimit: number;
  mailboxShare: number;
  fileShards: number;
  turnMonthlyGrants: number;
  turnTtlSeconds: number;
  expressMonthlyGrants: number;
  reserveMonthlyGrants: number;
  meteredHost: string;
  stunUrls: string[];
  clockSecondMs: number;
  clockAllowanceMs: number;
  clockGraceMs: number;
  absentMs: number;
  nudgeAfterMs: number;
  countInMs: number;
  openingMs: number;
  openingAgainMs: number;
  botDelayMs: number;
  lookMs: number;
  pairLifeMs: number;
  pairWaitMs: number;
  handMs: number;
  noLimits: boolean;
  testHooks: boolean;
  protocol: number;
}

function num(v: string | undefined, def: number, min = 0): number {
  if (v === undefined || v.trim() === "") return def;
  const n = Number(v);
  return Number.isFinite(n) && n >= min ? n : def;
}

const flag = (v: string | undefined, def: boolean): boolean => (v === undefined || v === "" ? def : v === "true" || v === "1");

export function loadConfig(env: Env): Config {
  const maxBlob = Math.floor(num(env.MAX_BLOB_MB, 100, 1) * 1048576);
  return {
    name: env.NAME || "Private relay",
    version: env.VERSION || "dev",
    scheme: env.SCHEME || "relayapp",
    download: /^https:\/\/[^\s"'<>]+$/.test(env.DOWNLOAD ?? "") ? env.DOWNLOAD! : "",
    appId: env.APP_ID ?? "",
    appCert: (env.APP_CERT ?? "").toUpperCase(),
    publicHost: env.PUBLIC_HOST ?? "",
    openSignup: flag(env.OPEN_SIGNUP, true),
    accountCeiling: Math.floor(num(env.ACCOUNT_CEILING, 2000, 1)),
    powDifficulty: Math.min(40, Math.floor(num(env.POW_DIFFICULTY, 16))),
    signupPerAddressPerDay: Math.floor(num(env.SIGNUP_PER_ADDRESS_PER_DAY, 20, 1)),
    maxBlob,
    dailyBlobs: 20 * maxBlob,
    blobLifeMs: Math.floor(num(env.BLOB_DAYS, 30, 1)) * 86400000,
    blobQuotaBytes: num(env.BLOB_QUOTA_BYTES, 4_500_000_000, 1),
    // The free plan has one daily allowance for everybody. One account may take a share of it, never all.
    senderPerDay: Math.floor(num(env.SENDER_PER_DAY, 6000, 1)),
    mailQuotaBytes: num(env.MAIL_QUOTA_BYTES, 400_000_000, 1),
    mailboxLimit: Math.floor(num(env.MAILBOX_LIMIT, 10_000, 1)), // how many messages wait for one phone at most
    mailboxShare: Math.floor(num(env.MAILBOX_SHARE, 5_000, 1)), // and how many of them may be from one sender
    fileShards: Math.min(64, Math.max(1, Math.floor(num(env.FILE_SHARDS, 16, 1)))),
    turnMonthlyGrants: Math.floor(num(env.TURN_MONTHLY_GRANTS, 300)),
    turnTtlSeconds: Math.min(172800, Math.max(60, Math.floor(num(env.TURN_TTL_SECONDS, 3600)))),
    // 1,000 GB a month: 200 MB for every phone that begins or answers a call, and most calls never use a relay.
    expressMonthlyGrants: Math.floor(num(env.EXPRESS_MONTHLY_GRANTS, 5000)),
    // 500 MB a month: 5 MB for every phone whose voice call finds no other way, about ten minutes of talking. Metered stops by itself at the end.
    reserveMonthlyGrants: Math.floor(num(env.RESERVE_MONTHLY_GRANTS, 100)),
    meteredHost: /^[a-z0-9-]+(\.[a-z0-9-]+)+$/.test(env.METERED_HOST ?? "") ? env.METERED_HOST! : "",
    stunUrls: (env.STUN_URLS || "stun:stun.cloudflare.com:3478").split(",").map((s) => s.trim()).filter(Boolean),
    // The turn timer: a second of it (tests make it short), the moment in which the last move is shown before the time starts,
    // the grace for a move on its way, how long a phone may stay away at the start of its turn, and when the others may nudge.
    clockSecondMs: num(env.CLOCK_SECOND_MS, 1000, 0.001),
    // The phones show what happened before a turn for at most 2 s (SHOWN_MAX in the app's Reel.kt: however many moves came in a
    // row, the table catches up within it); 250 ms more for the news to arrive. Change both together.
    clockAllowanceMs: num(env.CLOCK_ALLOWANCE_MS, 2250),
    clockGraceMs: num(env.CLOCK_GRACE_MS, 1500),
    absentMs: num(env.ABSENT_MS, 120000, 1),
    nudgeAfterMs: num(env.NUDGE_AFTER_MS, 86400000, 1),
    countInMs: num(env.COUNT_IN_MS, 3000), // the common count-in before the first turn of a timed game
    openingMs: num(env.OPENING_MS, 6600), // the common opening of a game: a short scene, and three, two, one in its last three seconds
    openingAgainMs: num(env.OPENING_AGAIN_MS, 4400), // before another round at the same table
    botDelayMs: num(env.BOT_DELAY_MS, 900, 1),
    // Two cards that differ lie open so long: about half a second goes for the way and for turning the second one.
    lookMs: num(env.LOOK_MS, 1900, 1),
    pairLifeMs: num(env.PAIR_LIFE_MS, 300000, 1),
    pairWaitMs: num(env.PAIR_WAIT_MS, 25000, 1),
    handMs: num(env.HAND_MS, 2500, 1), // how long a connected phone may take to confirm before a message is stored for it
    noLimits: flag(env.NO_LIMITS, false),
    testHooks: flag(env.TEST_HOOKS, false),
    protocol: Math.floor(num(env.PROTOCOL, 1, 1)),
  };
}

/** The shard that holds a file, from its id (the first character gives 6 bits). */
export function shardOf(id: string, shards: number): number {
  const c = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".indexOf(id[0] ?? "A");
  return (c < 0 ? 0 : c) % shards;
}
