import { beforeEach, describe } from "node:test";
import { expect, it } from "./expect.ts";
import {
  CODE, HOUR, MINUTE, OTHER_ID, REQUEST_ID, START, app, client, clock, deliver, env, eventCount, register, resetDatabase,
  status,
} from "./harness.ts";

const SX = "SX12AB34CD";
const PAID = { transferType: "out", transferAmount: 35_000, content: `${SX} CHUYEN TIEN`, code: null };

const track = (overrides: object = {}, using = env) =>
  client("POST", "/v1/expenses", { requestId: OTHER_ID, paymentCode: SX, amountVnd: 35_000, bankBin: "970436", ...overrides }, using);
const expense = async (id = OTHER_ID) =>
  (await client("GET", `/v1/expenses/${id}`)).json<Record<string, any>>();

beforeEach(async () => {
  await resetDatabase();
  await track();
  clock.now = START + 6 * MINUTE;
});

describe("tracking an expense", () => {
  it("reports one exact debit and never repeats it", async () => {
    expect((await expense()).status).toBe("PENDING");
    for (let i = 0; i < 3; i++) expect((await deliver(PAID)).status).toBe(200);
    const saved = await expense();
    expect(saved.status).toBe("MATCHED");
    expect(saved.transactions).toEqual([
      { transactionId: 10001, amountVnd: 35_000, occurredAt: START + 5 * MINUTE, changed: false },
    ]);
    expect(await eventCount()).toBe(1);
  });

  it("registers once and returns the latest state", async () => {
    await deliver(PAID);
    const again = await track();
    expect(again.status).toBe(200);
    expect((await again.json<any>()).transactions.length).toBe(1);
    expect((await track({ amountVnd: 36_000 })).status).toBe(409);
    expect((await track({ requestId: REQUEST_ID })).status).toBe(409);
  });

  it("asks for a review when anything differs", async () => {
    await deliver({ ...PAID, transferAmount: 36_000 });
    expect((await expense()).needsReview).toBe(true);
    await deliver({ ...PAID, id: 10002 });
    const two = await expense();
    expect(two.status).toBe("REVIEW");
    expect(two.transactions.length).toBe(2);
  });

  it("flags a transaction whose data changed later", async () => {
    await deliver(PAID);
    await deliver({ ...PAID, transferAmount: 99_000 });
    const saved = await expense();
    expect(saved.needsReview).toBe(true);
    expect(saved.transactions[0].changed).toBe(true);
    expect(saved.transactions[0].amountVnd).toBe(35_000);
  });

  it("uses a 30 minute window on the bank's time", async () => {
    clock.now = START + 2 * HOUR;
    expect((await expense()).status).toBe("EXPIRED");
    await deliver(PAID);
    expect((await expense()).status).toBe("MATCHED");
    await deliver({ ...PAID, transactionDate: "2026-12-20 10:31:00" });
    await resetDatabase();
    await track();
    clock.now = START + 2 * HOUR;
    await deliver({ ...PAID, transactionDate: "2026-12-20 10:31:00" });
    expect((await expense()).status).toBe("REVIEW");
  });

  it("closes without losing a late debit", async () => {
    await client("POST", `/v1/expenses/${OTHER_ID}/close`);
    expect((await expense()).status).toBe("CLOSED");
    await deliver(PAID);
    expect((await expense()).needsReview).toBe(true);
  });
});

describe("privacy and separation", () => {
  it("stores nothing about unrelated money out", async () => {
    for (const other of [
      { content: "MUA SAM" }, { content: "SX00000000 KHAC" }, { content: `${SX} SX00000000` }, { content: `A${SX}` },
      { accountNumber: "9999999999" }, { gateway: "MBBank" }, { currency: "USD" },
    ]) expect((await deliver({ ...PAID, ...other })).status).toBe(200);
    expect(await eventCount()).toBe(0);
  });

  it("keeps each direction to its own code", async () => {
    clock.now = START;
    await register();
    clock.now = START + 6 * MINUTE;
    await deliver({ ...PAID, id: 1, content: CODE, transferAmount: 120_000 });
    await deliver({ ...PAID, id: 2, transferType: "in" });
    expect(await eventCount()).toBe(0);
    await deliver({ id: 3 });
    await deliver({ ...PAID, id: 4 });
    expect((await status()).status).toBe("MATCHED");
    expect((await expense()).status).toBe("MATCHED");
  });

  it("counts one transaction ID in one direction only", async () => {
    await register();
    await deliver(PAID);
    await deliver();
    expect((await status()).status).toBe("PENDING");
    expect((await expense()).transactions[0].changed).toBe(true);
    expect(await eventCount()).toBe(1);
  });

  it("does not mix the two APIs", async () => {
    await register();
    expect((await client("GET", `/v1/requests/${OTHER_ID}`)).status).toBe(404);
    expect((await client("GET", `/v1/expenses/${REQUEST_ID}`)).status).toBe(404);
    expect((await client("POST", `/v1/requests/${OTHER_ID}/close`)).status).toBe(404);
    expect((await expense()).closedAt).toBe(null);
    expect((await track({ requestId: REQUEST_ID, paymentCode: "SX99999999" })).status).toBe(409);
    expect("transactions" in (await status())).toBe(false);
  });

  it("rejects bad input, other banks and missing tokens", async () => {
    for (const bad of [
      { paymentCode: CODE }, { paymentCode: "sx12ab34cd" }, { amountVnd: 0 }, { amountVnd: "35000" }, { bankBin: undefined },
      { requestId: "1" }, { accountNumber: "0000000000" }, { note: "com trua" },
    ]) expect((await track(bad)).status).toBe(400);
    expect((await track({ bankBin: "970422" })).status).toBe(409);
    expect((await track({}, { ...env, EXPENSE_TTL_MINUTES: "" })).status).toBe(503);
    expect((await client("GET", `/v1/expenses/${OTHER_ID}`, undefined, env, "")).status).toBe(401);
    expect((await app.fetch(new Request("https://f22.test/v1/expenses"), env)).status).toBe(405);
  });
});
