import { beforeEach, describe } from "node:test";
import { expect, it } from "./expect.ts";
import {
  CODE, HOUR, MINUTE, OTHER_ID, RECEIVER, REQUEST_ID, START, app, client, clock, db, deliver, env, register, resetDatabase, status,
} from "./harness.ts";

beforeEach(resetDatabase);

it("health reveals nothing about the configuration", async () => {
  const response = await client("GET", "/health", undefined, env, "");
  expect(await response.json()).toEqual({ status: "ok" });
});

it("the return page only leads back to the app", async () => {
  const response = await client("GET", "/pay/return?status=success", undefined, env, "");
  expect(response.status).toBe(200);
  expect(response.headers.get("Content-Security-Policy")!.startsWith("default-src 'none'")).toBe(true);
  const page = await response.text();
  expect(page.includes('href="studentwallet://pay-return"')).toBe(true);
  expect(page.includes("status=success")).toBe(false);
  expect((await client("POST", "/pay/return", {}, env, "")).status).toBe(405);
});

describe("registration", () => {
  it("is idempotent and keeps the first server time", async () => {
    const first = await (await register()).json<any>();
    clock.now += MINUTE;
    const again = await register();
    expect(again.status).toBe(200);
    expect(await again.json()).toEqual(first);
    expect(first).toMatchObject({ status: "PENDING", createdAt: START, expiresAt: START + 24 * HOUR });
  });

  it("rejects changed data and a code that is already in use", async () => {
    await register();
    expect((await register({ amountVnd: 1 })).status).toBe(409);
    expect((await register({ paymentCode: "SW00000001" })).status).toBe(409);
    expect((await register({ requestId: OTHER_ID })).status).toBe(409);
    expect(await status()).toMatchObject({ amountVnd: 120_000, paymentCode: CODE });
  });

  it("gives one winner when two requests race for a code", async () => {
    const results = await Promise.all([register(), register({ requestId: OTHER_ID })]);
    expect(results.map((r) => r.status).sort()).toEqual([200, 409]);
  });

  it.each([
    { requestId: "1" }, { paymentCode: "sw12ab34cd" }, { amountVnd: 0 }, { amountVnd: 1.5 }, { amountVnd: "120000" },
    { ownerId: "owner-b" }, { accountNumber: 0 }, { bankBin: null }, { note: "Chia tien" },
  ])("rejects", async (change) => expect((await register(change)).status).toBe(400));

  it("limits the body and requires JSON", async () => {
    expect((await register({ note: "x".repeat(3_000) })).status).toBe(413);
    const text = new Request("https://f22.test/v1/requests", {
      method: "POST", headers: { Authorization: `Bearer ${env.CLIENT_TOKEN}` }, body: "{}",
    });
    expect((await app.fetch(text, env)).status).toBe(415);
  });
});

describe("receiving account", () => {
  const check = (body: object, using = env, token = env.CLIENT_TOKEN) =>
    client("POST", "/v1/receiver/check", body, using, token);

  it("accepts only the configured account", async () => {
    expect((await check(RECEIVER)).status).toBe(200);
    for (const change of [{ bankBin: "970422" }, { accountNumber: "0000000001" }, { accountNumber: "000000000" }]) {
      const response = await check({ ...RECEIVER, ...change });
      expect(response.status).toBe(409);
      expect(await response.json()).toEqual({ success: false, error: "account_mismatch" });
    }
    expect((await check({})).status).toBe(400);
    expect((await check(RECEIVER, env, "wrong")).status).toBe(401);
    expect((await check(RECEIVER, { ...env, BANK_BIN: undefined })).status).toBe(503);
  });

  it("refuses to register a QR code for another account", async () => {
    expect((await register({ accountNumber: "0000000001" })).status).toBe(409);
    expect((await register({ bankBin: "970422" })).status).toBe(409);
    expect(await db.prepare("SELECT COUNT(*) AS n FROM requests").first("n")).toBe(0);
  });
});

describe("access", () => {
  it("needs the client token, which is not the webhook secret", async () => {
    await register();
    for (const token of ["", "wrong", env.SEPAY_WEBHOOK_SECRET!]) {
      expect((await client("GET", `/v1/requests/${REQUEST_ID}`, undefined, env, token)).status).toBe(401);
    }
  });

  it("fails closed without a token or a receiving account", async () => {
    expect((await register({}, { ...env, CLIENT_TOKEN: undefined })).status).toBe(503);
    expect((await register({}, { ...env, CLIENT_TOKEN: "short" })).status).toBe(503);
    expect((await register({}, { ...env, ACCOUNT_NUMBER: undefined })).status).toBe(503);
  });

  it("hides requests of another owner and cannot look up by code", async () => {
    await register();
    const other = { ...env, OWNER_ID: "owner-b" };
    expect((await client("GET", `/v1/requests/${REQUEST_ID}`, undefined, other)).status).toBe(404);
    expect((await client("POST", `/v1/requests/${REQUEST_ID}/close`, undefined, other)).status).toBe(404);
    expect((await client("GET", `/v1/requests/${CODE}`)).status).toBe(404);
    expect((await status()).status).toBe("PENDING");
  });

  it("does not return account or payer data", async () => {
    await register();
    await deliver();
    expect(JSON.stringify(await status())).notToMatch(/0000000000|NGUOI TRA|CHIA TIEN|FTDEMO|Vietcombank|owner/i);
  });
});

describe("lifecycle", () => {
  it("closes once and can be called again", async () => {
    await register();
    const close = () => client("POST", `/v1/requests/${REQUEST_ID}/close`);
    const first = await (await close()).json();
    clock.now += MINUTE;
    expect(await (await close()).json()).toEqual(first);
    expect(first).toMatchObject({ status: "CLOSED", needsReview: false, closedAt: START });
  });

  it("expires after 24 hours", async () => {
    await register();
    clock.now += 24 * HOUR + 1;
    expect((await status()).status).toBe("EXPIRED");
  });

  it("purges requests and their events seven days after expiry", async () => {
    await register();
    await deliver();
    clock.now = START + 24 * HOUR + 7 * 24 * HOUR;
    await app.scheduled({} as ScheduledController, env);
    expect((await status()).status).toBe("MATCHED");
    clock.now += 1;
    await app.scheduled({} as ScheduledController, env);
    expect((await client("GET", `/v1/requests/${REQUEST_ID}`)).status).toBe(404);
    expect(await db.prepare("SELECT COUNT(*) AS n FROM events").first("n")).toBe(0);
  });
});
