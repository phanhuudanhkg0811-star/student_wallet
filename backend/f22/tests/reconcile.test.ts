import { describe } from "node:test";
import { expect, it } from "./expect.ts";
import { extractCode, isAmount, parseVietnamTime, reconcile } from "../src/reconcile.ts";

describe("extractCode follows PaymentCodes.extract", () => {
  it.each([
    ["SW12AB34CD CHIA TIEN", "SW12AB34CD"],
    ["sw12ab34cd chia tien", "SW12AB34CD"],
    ["MBVCB.123.SW12AB34CD.CT", "SW12AB34CD"],
    ["SW12AB34CD SW12AB34CD", "SW12AB34CD"],
    ["SW12AB34CD SW00000001", null],
    ["XSW12AB34CD", null],
    ["SW12AB34CD9", null],
    ["SW12AB34CG", null],
    ["", null],
  ])("extracts", (text, expected) => expect(extractCode(text, "in")).toBe(expected));
});

describe("parseVietnamTime", () => {
  it("converts UTC+7 to UTC", () => expect(parseVietnamTime("2026-01-01 00:30:00")).toBe(Date.UTC(2025, 11, 31, 17, 30)));
  it.each(["2026-02-31 10:00:00", "2026-12-20T10:00:00", "2026-12-20 25:00:00", "20/12/2026", ""])(
    "rejects", (text) => expect(parseVietnamTime(text)).toBeNull());
});

it("accepts whole VND only", () => {
  expect(isAmount(1)).toBe(true);
  expect(isAmount(999_999_999_999)).toBe(true);
  for (const bad of [0, -1, 1.5, 1_000_000_000_000, "120000", null, NaN]) expect(isAmount(bad)).toBe(false);
});

describe("reconcile", () => {
  const request = { requestId: "r", paymentCode: "SW12AB34CD", amountVnd: 120_000, createdAt: 10_500, expiresAt: 100_000, closedAt: null };
  const event = { transactionId: 1, amountVnd: 120_000, occurredAt: 20_000, receivedAt: 21_000, conflictAt: null };

  it("accepts a bank time in the same second as the registration", () =>
    expect(reconcile(request, [{ ...event, occurredAt: 10_000 }], 30_000).status).toBe("MATCHED"));
  it.each([
    ["before registration", { occurredAt: 9_000 }],
    ["after expiry", { occurredAt: 101_000, receivedAt: 102_000 }],
    ["dated in the future", { occurredAt: 90_000, receivedAt: 90_000 - 5 * 60_000 - 1 }],
    ["changed later", { conflictAt: 25_000 }],
  ])("needs review when", (_, change) =>
    expect(reconcile(request, [{ ...event, ...change }], 30_000)).toMatchObject({ status: "REVIEW", needsReview: true }));
  it("keeps a match after expiry", () =>
    expect(reconcile(request, [event], 200_000).status).toBe("MATCHED"));
  it("keeps version stable when a matched request passes expiresAt", () =>
    expect(reconcile(request, [event], 30_000).version).toBe(reconcile(request, [event], 200_000).version));
  it("increments version across PENDING -> EXPIRED -> CLOSED", () => {
    const vPending = reconcile(request, [], 30_000).version;
    const vExpired = reconcile(request, [], 200_000).version;
    const vClosed = reconcile({ ...request, closedAt: 210_000 }, [], 210_000).version;
    expect(vPending < vExpired).toBe(true);
    expect(vExpired < vClosed).toBe(true);
  });
  it("increments version when a late event arrives after EXPIRED", () => {
    const vExpired = reconcile(request, [], 200_000).version;
    const vLate = reconcile(request, [{ ...event, occurredAt: 150_000, receivedAt: 151_000 }], 200_000).version;
    expect(vExpired < vLate).toBe(true);
  });
  it("increments version when an existing conflict is updated after close", () => {
    const before = reconcile({ ...request, closedAt: 50_000 }, [{ ...event, conflictAt: 40_000 }], 55_000);
    const after = reconcile({ ...request, closedAt: 50_000 }, [{ ...event, conflictAt: 60_000 }], 65_000);
    expect(before.needsReview).toBe(false);
    expect(after.needsReview).toBe(true);
    expect(before.version < after.version).toBe(true);
  });
  it("never adds amounts up", () =>
    expect(reconcile(request, [{ ...event, amountVnd: 60_000 }, { ...event, amountVnd: 60_000 }], 30_000))
      .toMatchObject({ status: "REVIEW", receivedVnd: null, differenceVnd: null }));
});
