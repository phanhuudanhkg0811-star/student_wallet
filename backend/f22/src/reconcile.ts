/** "in" collects a repayment (F22). "out" tracks an expense the user pays (F16). */
export type Direction = "in" | "out";

export type Status = "PENDING" | "MATCHED" | "SHORT" | "OVER" | "REVIEW" | "EXPIRED" | "CLOSED";

export interface PaymentRequest {
  requestId: string;
  paymentCode: string;
  amountVnd: number;
  createdAt: number;
  expiresAt: number;
  closedAt: number | null;
}

export interface PaymentEvent {
  transactionId: number;
  amountVnd: number;
  occurredAt: number;
  receivedAt: number;
  conflictAt: number | null;
}

export interface Reconciliation {
  status: Status;
  needsReview: boolean;
  /** Only set when exactly one transaction carries the code. Amounts are never added up. */
  receivedVnd: number | null;
  differenceVnd: number | null;
  version: number;
}

const CLOCK_SKEW_MS = 5 * 60_000;
const VIETNAM_OFFSET_MS = 7 * 3_600_000;
const PREFIX = { in: "SW", out: "SX" } as const;
const TOKEN = /(?<![A-Z0-9])S[WX][A-F0-9]{8}(?![A-Z0-9])/g;

/** Same limit as VietQrBuilder.MAX_AMOUNT in :core. */
export const MAX_AMOUNT_VND = 999_999_999_999;

export const isAmount = (value: unknown): value is number =>
  Number.isSafeInteger(value) && (value as number) > 0 && (value as number) <= MAX_AMOUNT_VND;

export const isPaymentCode = (value: string, direction: Direction) =>
  /^S[WX][A-F0-9]{8}$/.test(value) && value.startsWith(PREFIX[direction]);

/** Same rule as PaymentCodes in :core. Two different codes of the same kind give no result. */
export function extractCode(text: string, direction: Direction): string | null {
  const codes = new Set((text.toUpperCase().match(TOKEN) ?? []).filter((code) => code.startsWith(PREFIX[direction])));
  return codes.size === 1 ? [...codes][0]! : null;
}

/** SePay sends "YYYY-MM-DD HH:mm:ss" in Vietnam time (UTC+7). */
export function parseVietnamTime(text: string): number | null {
  if (!/^\d{4}-\d\d-\d\d \d\d:\d\d:\d\d$/.test(text)) return null;
  const wall = Date.parse(`${text.replace(" ", "T")}Z`);
  // The round trip rejects dates such as 31 February.
  if (Number.isNaN(wall) || new Date(wall).toISOString().slice(0, 19).replace("T", " ") !== text) return null;
  return wall - VIETNAM_OFFSET_MS;
}

export function reconcile(request: PaymentRequest, events: PaymentEvent[], now: number): Reconciliation {
  const { closedAt, amountVnd } = request;
  const only = events.length === 1 ? events[0]! : null;
  const expired = closedAt === null && events.length === 0 && now > request.expiresAt;
  const late = closedAt !== null &&
    events.some((e) => e.receivedAt >= closedAt || (e.conflictAt ?? -1) >= closedAt);
  const conflicts = events.filter((e) => e.conflictAt !== null).length;
  const base = {
    receivedVnd: only?.amountVnd ?? null,
    differenceVnd: only ? only.amountVnd - amountVnd : null,
    version:
      1 +
      events.length * 2 +
      conflicts * 2 +
      (closedAt !== null ? 2 : expired ? 1 : 0) +
      (late ? 1 : 0),
  };

  if (closedAt !== null) {
    return { ...base, status: "CLOSED", needsReview: late };
  }
  if (expired) return { ...base, status: "EXPIRED", needsReview: false };
  if (events.length === 0) return { ...base, status: "PENDING", needsReview: false };
  if (!only || only.conflictAt !== null || !isInWindow(request, only)) {
    return { ...base, status: "REVIEW", needsReview: true };
  }
  if (only.amountVnd === amountVnd) return { ...base, status: "MATCHED", needsReview: false };
  return { ...base, status: only.amountVnd < amountVnd ? "SHORT" : "OVER", needsReview: true };
}

function isInWindow(request: PaymentRequest, event: PaymentEvent): boolean {
  // Bank times have no milliseconds, so the start is rounded down to the second.
  const start = Math.floor(request.createdAt / 1000) * 1000;
  return event.occurredAt >= start && event.occurredAt <= request.expiresAt &&
    event.occurredAt <= event.receivedAt + CLOCK_SKEW_MS;
}
