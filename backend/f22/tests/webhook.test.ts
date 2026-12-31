import { beforeEach, describe, mock } from "node:test";
import { expect, it } from "./expect.ts";
import {
  HOUR, MINUTE, REQUEST_ID, START, client, clock, credit, deliver, deliverRaw, env, eventCount, register, resetDatabase, sign, status,
} from "./harness.ts";

beforeEach(async () => {
  await resetDatabase();
  await register();
  clock.now = START + 6 * MINUTE;
});

describe("authentication", () => {
  const body = JSON.stringify(credit);
  const now = () => String(Math.floor(clock.now / 1000));
  const unchanged = async () => {
    expect(await eventCount()).toBe(0);
    expect((await status()).status).toBe("PENDING");
  };

  it("matches the documented HMAC construction", async () => {
    // Reference value from Node: createHmac("sha256", "k").update('1700000000.{"a":1}').digest("hex")
    expect(await sign('{"a":1}', "1700000000", "k"))
      .toBe("sha256=1b6ad1bc9bf48c52ce01939866d5877c6cc4e87ddad27e16673cb8c4964394a3");
  });

  it("rejects missing, wrong and malformed signatures", async () => {
    const good = await sign(body, now());
    for (const headers of [
      {}, { "X-SePay-Timestamp": now() }, { "X-SePay-Signature": good },
      { "X-SePay-Timestamp": now(), "X-SePay-Signature": good.slice(7) },
      { "X-SePay-Timestamp": now(), "X-SePay-Signature": await sign(body, now(), "x".repeat(32)) },
      { "X-SePay-Timestamp": String(Number(now()) + 1), "X-SePay-Signature": good },
    ] as Record<string, string>[]) expect((await deliverRaw(body, headers)).status).toBe(401);
    await unchanged();
  });

  it("rejects an edited body", async () => {
    const headers = { "X-SePay-Timestamp": now(), "X-SePay-Signature": await sign(body, now()) };
    expect((await deliverRaw(body.replace("120000", "920000"), headers)).status).toBe(401);
    expect((await deliverRaw(`${body} `, headers)).status).toBe(401);
    await unchanged();
  });

  it("accepts five minutes of clock difference, not more", async () => {
    const at = async (seconds: number) => {
      const timestamp = String(Number(now()) + seconds);
      return deliverRaw(body, { "X-SePay-Timestamp": timestamp, "X-SePay-Signature": await sign(body, timestamp) });
    };
    expect((await at(-301)).status).toBe(401);
    expect((await at(301)).status).toBe(401);
    await unchanged();
    expect((await at(-300)).status).toBe(200);
  });

  it("fails closed without a secret", async () => {
    expect((await deliver({}, { ...env, SEPAY_WEBHOOK_SECRET: undefined })).status).toBe(503);
    expect((await deliver({}, { ...env, SEPAY_WEBHOOK_SECRET: "" })).status).toBe(503);
    await unchanged();
  });

  it("rejects a large body", async () => {
    expect((await deliver({ description: "x".repeat(20_000) })).status).toBe(413);
    await unchanged();
  });
});

describe("matching", () => {
  it("reports a match and answers the way SePay expects", async () => {
    const response = await deliver();
    expect(response.status).toBe(200);
    expect(await response.text()).toBe('{"success":true}');
    expect(await status()).toMatchObject({ status: "MATCHED", needsReview: false, receivedVnd: 120_000, differenceVnd: 0 });
  });

  it("accepts null currency as VND", async () => {
    expect((await deliver({ currency: null })).status).toBe(200);
    expect(await status()).toMatchObject({ status: "MATCHED", needsReview: false, receivedVnd: 120_000, differenceVnd: 0 });
  });

  it.each([[100_000, "SHORT", -20_000], [130_000, "OVER", 10_000]])("amount", async (amount, expected, difference) => {
    await deliver({ transferAmount: amount });
    expect(await status()).toMatchObject({ status: expected, differenceVnd: difference });
  });

  it.each([
    ["outgoing", { transferType: "out" }],
    ["another bank", { gateway: "BIDV" }],
    ["another account", { accountNumber: "0000000001" }],
    ["account without its leading zero", { accountNumber: "000000000" }],
    ["no code", { content: "CHIA TIEN" }],
    ["only the code field", { content: "CHIA TIEN", code: "SW12AB34CD" }],
    ["code glued to text", { content: "XSW12AB34CD" }],
    ["two codes", { content: "SW12AB34CD SW00000001" }],
    ["unknown code", { content: "SW00000001" }],
    ["another currency", { currency: "USD" }],
    ["test button sample", { id: 0 }],
  ])("acknowledges but ignores:", async (_, change) => {
    expect((await deliver(change)).status).toBe(200);
    expect(await eventCount()).toBe(0);
    expect((await status()).status).toBe("PENDING");
  });

  it.each([
    { id: "10001" }, { id: null }, { transferAmount: -1 }, { transferAmount: "120000" }, { transferAmount: 1.5 },
    { transactionDate: "20/12/2026" }, { transactionDate: null }, { accountNumber: 0 }, { transferType: "IN" }, { content: null },
  ])("rejects a payload outside the contract:", async (change) => {
    expect((await deliver(change)).status).toBe(422);
    expect(await eventCount()).toBe(0);
  });

  it("sends old and late transactions to review", async () => {
    await deliver({ transactionDate: "2026-12-20 09:59:59" });
    expect((await status()).status).toBe("REVIEW");
  });

  it("does not match a transaction after expiry", async () => {
    clock.now = START + 25 * HOUR;
    await deliver({ transactionDate: "2026-12-21 11:00:00" });
    expect((await status()).status).toBe("REVIEW");
  });

  it("flags money that arrives after closing", async () => {
    await client("POST", `/v1/requests/${REQUEST_ID}/close`);
    clock.now += MINUTE;
    await deliver();
    expect(await status()).toMatchObject({ status: "CLOSED", needsReview: true });
  });
});

describe("duplicates", () => {
  it("counts a replay once", async () => {
    await deliver();
    const before = await status();
    clock.now += MINUTE;
    expect((await deliver()).status).toBe(200);
    expect(await status()).toEqual(before);
  });

  it("stores one event for 20 simultaneous deliveries", async () => {
    const responses = await Promise.all(Array.from({ length: 20 }, () => deliver()));
    expect(responses.every((r) => r.status === 200)).toBe(true);
    expect(await eventCount()).toBe(1);
    expect(await status()).toMatchObject({ status: "MATCHED", transactionCount: 1 });
  });

  it("keeps the review after the first transaction is replayed", async () => {
    await deliver();
    await deliver({ id: 10002 });
    expect(await status()).toMatchObject({ status: "REVIEW", transactionCount: 2, receivedVnd: null });
    await deliver();
    expect(await status()).toMatchObject({ status: "REVIEW", transactionCount: 2 });
  });

  it.each([
    ["amount", { transferAmount: 500_000 }],
    ["content without a code", { content: "KHAC" }],
    ["account", { accountNumber: "0000000001" }],
  ])("flags a known ID with a changed field and keeps the evidence:", async (_, change) => {
    await deliver();
    expect((await deliver(change)).status).toBe(200);
    await deliver();
    expect(await status()).toMatchObject({ status: "REVIEW", transactionCount: 1, receivedVnd: 120_000 });
  });

  it.each([
    ["amount", { transferAmount: 500_000 }, { transferAmount: 600_000 }],
    ["content without a code", { content: "KHAC" }, { content: "KHAC", transferAmount: 500_000 }],
  ])("keeps late review after older conflict:", async (_, laterChange, olderChange) => {
    await deliver();
    clock.now = START + 8 * MINUTE;
    expect((await client("POST", `/v1/requests/${REQUEST_ID}/close`)).status).toBe(200);
    clock.now = START + 9 * MINUTE;
    expect((await deliver(laterChange)).status).toBe(200);
    const afterLate = await status();
    expect(afterLate).toMatchObject({ status: "CLOSED", needsReview: true, transactionCount: 1, receivedVnd: 120_000 });

    clock.now = START + 7 * MINUTE;
    expect((await deliver(olderChange)).status).toBe(200);
    expect(await status()).toMatchObject({
      status: "CLOSED",
      needsReview: true,
      version: afterLate.version,
      transactionCount: 1,
      receivedVnd: 120_000,
    });

    clock.now = START + 9 * MINUTE;
    expect((await deliver(olderChange)).status).toBe(200);
    expect(await status()).toEqual(afterLate);

    clock.now = START + 10 * MINUTE;
    expect((await deliver()).status).toBe(200);
    expect(await status()).toEqual(afterLate);
  });

  it.each([
    ["amount", { transferAmount: 500_000 }, { transferAmount: 600_000 }],
    ["content without a code", { content: "KHAC" }, { content: "KHAC", transferAmount: 500_000 }],
  ])("advances conflict time from pre-close to post-close:", async (_, olderChange, laterChange) => {
    await deliver();
    clock.now = START + 8 * MINUTE;
    expect((await client("POST", `/v1/requests/${REQUEST_ID}/close`)).status).toBe(200);
    const closed = await status();
    expect(closed).toMatchObject({ status: "CLOSED", needsReview: false, transactionCount: 1, receivedVnd: 120_000 });

    clock.now = START + 7 * MINUTE;
    expect((await deliver(olderChange)).status).toBe(200);
    const before = await status();
    expect(before).toMatchObject({ status: "CLOSED", needsReview: false, transactionCount: 1, receivedVnd: 120_000 });
    expect(closed.version < before.version).toBe(true);

    expect((await deliver(laterChange)).status).toBe(200);
    expect(await status()).toEqual(before);

    clock.now = START + 9 * MINUTE;
    expect((await deliver(laterChange)).status).toBe(200);
    const after = await status();
    expect(after).toMatchObject({ status: "CLOSED", needsReview: true, transactionCount: 1, receivedVnd: 120_000 });
    expect(before.version < after.version).toBe(true);

    clock.now = START + 10 * MINUTE;
    expect((await deliver()).status).toBe(200);
    expect(await status()).toEqual(after);
  });
});

describe("storage failure", () => {
  it("does not report success and recovers on retry", async () => {
    const log = mock.method(console, "error", () => {});
    const batch = () => Promise.reject(new Error("D1_ERROR 0000000000"));
    const failing = { ...env, DB: { prepare: env.DB.prepare.bind(env.DB), batch } as unknown as D1Database };
    const response = await deliver({}, failing);
    expect(response.status).toBe(500);
    expect(await response.json()).toEqual({ success: false, error: "internal" });
    expect(JSON.stringify(log.mock.calls.map((call) => call.arguments))).notToMatch(/0000000000/);
    log.mock.restore();
    expect(await eventCount()).toBe(0);
    await deliver();
    expect(await status()).toMatchObject({ status: "MATCHED", transactionCount: 1 });
  });

  it("rolls back when the second statement fails", async () => {
    await deliver();
    const log = mock.method(console, "error", () => {});
    const batch = (statements: D1PreparedStatement[]) =>
      env.DB.batch([statements[0]!, env.DB.prepare("INSERT INTO missing_table VALUES (1)")]);
    const failing = { ...env, DB: { prepare: env.DB.prepare.bind(env.DB), batch } as unknown as D1Database };
    expect((await deliver({ transferAmount: 1 }, failing)).status).toBe(500);
    log.mock.restore();
    expect((await status()).status).toBe("MATCHED");
  });
});
