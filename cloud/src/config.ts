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
  // variables
  NAME?: string;
  VERSION?: string;
  SCHEME?: string;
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
  FILE_SHARDS?: string;
  TURN_MONTHLY_GRANTS?: string;
  TURN_TTL_SECONDS?: string;
  STUN_URLS?: string;
  TURN_TIMEOUT_MS?: string;
  AWAY_TIMEOUT_MS?: string;
  CALM_TIMEOUT_MS?: string;
  BOT_DELAY_MS?: string;
  PAIR_LIFE_MS?: string;
  PAIR_WAIT_MS?: string;
  HAND_MS?: string;
  NO_LIMITS?: string;
  TEST_HOOKS?: string;
}

export interface Config {
  name: string;
  version: string;
  scheme: string;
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
  fileShards: number;
  turnMonthlyGrants: number;
  turnTtlSeconds: number;
  stunUrls: string[];
  turnTimeoutMs: number;
  awayTimeoutMs: number;
  calmTimeoutMs: number;
  botDelayMs: number;
  pairLifeMs: number;
  pairWaitMs: number;
  handMs: number;
  noLimits: boolean;
  testHooks: boolean;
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
    fileShards: Math.min(64, Math.max(1, Math.floor(num(env.FILE_SHARDS, 16, 1)))),
    turnMonthlyGrants: Math.floor(num(env.TURN_MONTHLY_GRANTS, 300)),
    turnTtlSeconds: Math.min(172800, Math.max(60, Math.floor(num(env.TURN_TTL_SECONDS, 3600)))),
    stunUrls: (env.STUN_URLS || "stun:stun.cloudflare.com:3478").split(",").map((s) => s.trim()).filter(Boolean),
    turnTimeoutMs: num(env.TURN_TIMEOUT_MS, 60000, 1),
    awayTimeoutMs: num(env.AWAY_TIMEOUT_MS, 20000, 1),
    calmTimeoutMs: num(env.CALM_TIMEOUT_MS, 86400000, 1), // a day for a turn, unless the host wants it quick
    botDelayMs: num(env.BOT_DELAY_MS, 900, 1),
    pairLifeMs: num(env.PAIR_LIFE_MS, 300000, 1),
    pairWaitMs: num(env.PAIR_WAIT_MS, 25000, 1),
    handMs: num(env.HAND_MS, 2500, 1), // how long a connected phone may take to confirm before a message is stored for it
    noLimits: flag(env.NO_LIMITS, false),
    testHooks: flag(env.TEST_HOOKS, false),
  };
}

/** The shard that holds a file, from its id (the first character gives 6 bits). */
export function shardOf(id: string, shards: number): number {
  const c = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".indexOf(id[0] ?? "A");
  return (c < 0 ? 0 : c) % shards;
}
