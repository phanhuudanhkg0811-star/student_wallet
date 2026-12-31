import type { Binding } from "./env.ts";
import type { Direction, PaymentEvent, PaymentRequest } from "./reconcile.ts";

const PROVIDER = "sepay";

export interface IncomingEvent {
  direction: Direction;
  transactionId: number;
  paymentCode: string;
  amountVnd: number;
  occurredAt: number;
  receivedAt: number;
  fingerprint: string;
}

export async function insertRequest(
  db: D1Database, binding: Binding, direction: Direction, request: PaymentRequest,
): Promise<void> {
  await db.prepare(
    `INSERT INTO requests
       (owner_id, request_id, bank, account_number, payment_code, amount_vnd, created_at, expires_at, direction)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING`,
  ).bind(binding.ownerId, request.requestId, binding.bank, binding.accountNumber, request.paymentCode,
    request.amountVnd, request.createdAt, request.expiresAt, direction).run();
}

export async function findRequest(
  db: D1Database, ownerId: string, direction: Direction, requestId: string,
): Promise<{ request: PaymentRequest; events: PaymentEvent[] } | null> {
  const [requests, events] = await db.batch([
    db.prepare(
      `SELECT request_id AS requestId, payment_code AS paymentCode, amount_vnd AS amountVnd,
              created_at AS createdAt, expires_at AS expiresAt, closed_at AS closedAt
       FROM requests WHERE owner_id = ? AND request_id = ? AND direction = ?`,
    ).bind(ownerId, requestId, direction),
    db.prepare(
      `SELECT transaction_id AS transactionId, amount_vnd AS amountVnd, occurred_at AS occurredAt, received_at AS receivedAt,
              conflict_at AS conflictAt
       FROM events WHERE owner_id = ? AND request_id = ? ORDER BY received_at, transaction_id`,
    ).bind(ownerId, requestId),
  ]);
  const request = requests!.results[0] as PaymentRequest | undefined;
  return request ? { request, events: events!.results as PaymentEvent[] } : null;
}

export async function closeRequest(
  db: D1Database, ownerId: string, direction: Direction, requestId: string, now: number,
): Promise<void> {
  await db.prepare(
    "UPDATE requests SET closed_at = ? WHERE owner_id = ? AND request_id = ? AND direction = ? AND closed_at IS NULL",
  ).bind(now, ownerId, requestId, direction).run();
}

const FLAG_CONFLICT_SQL =
  "UPDATE events SET conflict_at = ? WHERE provider = ? AND transaction_id = ? AND fingerprint <> ? AND (conflict_at IS NULL OR conflict_at < ?)";

/** Flags a known transaction ID whose business data changed. The stored evidence is kept as is. */
export async function flagChangedEvent(
  db: D1Database, transactionId: number, fingerprint: string, now: number,
): Promise<void> {
  await db.prepare(FLAG_CONFLICT_SQL).bind(now, PROVIDER, transactionId, fingerprint, now).run();
}

/** One transaction. Unknown codes insert nothing, and a repeated ID never adds a second row. */
export async function recordEvent(db: D1Database, binding: Binding, event: IncomingEvent): Promise<void> {
  await db.batch([
    db.prepare(FLAG_CONFLICT_SQL).bind(event.receivedAt, PROVIDER, event.transactionId, event.fingerprint, event.receivedAt),
    db.prepare(
      `INSERT INTO events
         (provider, transaction_id, owner_id, request_id, amount_vnd, occurred_at, received_at, fingerprint)
       SELECT ?, ?, owner_id, request_id, ?, ?, ?, ? FROM requests
       WHERE owner_id = ? AND bank = ? AND account_number = ? AND payment_code = ? AND direction = ?
       ON CONFLICT (provider, transaction_id) DO NOTHING`,
    ).bind(PROVIDER, event.transactionId, event.amountVnd, event.occurredAt, event.receivedAt, event.fingerprint,
      binding.ownerId, binding.bank, binding.accountNumber, event.paymentCode, event.direction),
  ]);
}

export async function purgeExpired(db: D1Database, before: number): Promise<void> {
  await db.prepare("DELETE FROM requests WHERE expires_at < ?").bind(before).run();
}
