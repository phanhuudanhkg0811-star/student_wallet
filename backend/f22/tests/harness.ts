import { readFileSync, readdirSync } from "node:fs";
import { join } from "node:path";
import { after } from "node:test";
import { getPlatformProxy } from "wrangler";
import type { Env } from "../src/env.ts";
import { createApp } from "../src/index.ts";

// A private in-memory D1 per test file. It never touches .wrangler or the cloud.
const proxy = await getPlatformProxy<Env>({ persist: false, remoteBindings: false, envFiles: [] });
after(() => proxy.dispose());

const migrations = join(import.meta.dirname, "../migrations");
const schema = readdirSync(migrations).sort().map((file) => readFileSync(join(migrations, file), "utf8")).join("\n")
  .replace(/--.*$/gm, "").split(";").map((statement) => statement.trim()).filter(Boolean);
await proxy.env.DB.batch(schema.map((statement) => proxy.env.DB.prepare(statement)));

export const credit = JSON.parse(readFileSync(join(import.meta.dirname, "fixtures/credit.json"), "utf8"));

export const REQUEST_ID = "11111111-1111-4111-8111-111111111111";
export const OTHER_ID = "22222222-2222-4222-8222-222222222222";
export const CODE = "SW12AB34CD";
/** 10:00:00 in Vietnam, five minutes before the fixture transaction. */
export const START = Date.UTC(2026, 11, 20, 3, 0, 0);
export const MINUTE = 60_000;
export const HOUR = 60 * MINUTE;

export const clock = { now: START };
export const app = createApp(() => clock.now);
export const db = proxy.env.DB;

export const env: Env = {
  DB: db,
  REQUEST_TTL_HOURS: "24",
  EXPENSE_TTL_MINUTES: "30",
  RETENTION_DAYS: "7",
  OWNER_ID: "owner-a",
  BANK_GATEWAY: "Vietcombank",
  BANK_BIN: "970436",
  ACCOUNT_NUMBER: "0000000000",
  CLIENT_TOKEN: "test-client-token-0000000000000001",
  SEPAY_WEBHOOK_SECRET: "test-webhook-secret-00000000000001",
};

export async function resetDatabase() {
  clock.now = START;
  await db.batch([db.prepare("DELETE FROM events"), db.prepare("DELETE FROM requests")]);
}

export async function sign(body: string, timestamp: string, secret = env.SEPAY_WEBHOOK_SECRET!) {
  const encoder = new TextEncoder();
  const key = await crypto.subtle.importKey(
    "raw", encoder.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"],
  );
  const mac = await crypto.subtle.sign("HMAC", key, encoder.encode(`${timestamp}.${body}`));
  return "sha256=" + [...new Uint8Array(mac)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

export function client(method: string, path: string, body?: unknown, using: Env = env, token = env.CLIENT_TOKEN) {
  return app.fetch(new Request(`https://f22.test${path}`, {
    method,
    headers: {
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...(body === undefined ? {} : { "Content-Type": "application/json" }),
    },
    ...(body === undefined ? {} : { body: JSON.stringify(body) }),
  }), using);
}

export const RECEIVER = { bankBin: "970436", accountNumber: "0000000000" };

export const register = (overrides: object = {}, using: Env = env) =>
  client("POST", "/v1/requests", { requestId: REQUEST_ID, paymentCode: CODE, amountVnd: 120_000, ...RECEIVER, ...overrides }, using);

export const status = async (id = REQUEST_ID) =>
  (await client("GET", `/v1/requests/${id}`)).json<Record<string, any>>();

export const deliverRaw = (body: string, headers: Record<string, string>, using: Env = env) =>
  app.fetch(new Request("https://f22.test/webhooks/sepay", {
    method: "POST", headers: { "Content-Type": "application/json", ...headers }, body,
  }), using);

export async function deliver(overrides: object = {}, using: Env = env) {
  const body = JSON.stringify({ ...credit, ...overrides });
  const timestamp = String(Math.floor(clock.now / 1000));
  return deliverRaw(body, {
    "X-SePay-Timestamp": timestamp, "X-SePay-Signature": await sign(body, timestamp),
  }, using);
}

export const eventCount = async () =>
  (await db.prepare("SELECT COUNT(*) AS n FROM events").first<{ n: number }>())!.n;
