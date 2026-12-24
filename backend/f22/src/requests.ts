import { HttpError, positiveSetting, readBinding, type Binding, type Env } from "./env.ts";
import { json, parseObject, readBody, requireJson } from "./http.ts";
import { isAmount, isPaymentCode, reconcile, type PaymentEvent, type PaymentRequest } from "./reconcile.ts";
import { closeRequest, findRequest, insertRequest } from "./storage.ts";

const BODY_LIMIT = 2_048;
const RECEIVER_FIELDS = ["bankBin", "accountNumber"];
const REQUEST_FIELDS = ["requestId", "paymentCode", "amountVnd", ...RECEIVER_FIELDS];
const UUID = /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/;

/** Lets the app confirm its token and receiving account before it is paired. */
export async function checkReceiver(request: Request, env: Env): Promise<Response> {
  requireJson(request);
  const body = parseObject(await readBody(request, BODY_LIMIT));
  if (Object.keys(body).some((key) => !RECEIVER_FIELDS.includes(key))) throw new HttpError(400, "invalid_request");
  requireReceiver(body, readBinding(env));
  return json({ success: true });
}

/** A QR code for another account would never match, so the request is refused instead of waiting in silence. */
function requireReceiver(body: Record<string, unknown>, binding: Binding): void {
  const { bankBin, accountNumber } = body;
  if (typeof bankBin !== "string" || typeof accountNumber !== "string") throw new HttpError(400, "invalid_request");
  if (bankBin !== binding.bankBin || accountNumber !== binding.accountNumber) {
    throw new HttpError(409, "account_mismatch");
  }
}

export async function registerRequest(request: Request, env: Env, now: number): Promise<Response> {
  requireJson(request);
  const body = parseObject(await readBody(request, BODY_LIMIT));
  const { requestId, paymentCode, amountVnd } = body;
  if (Object.keys(body).some((key) => !REQUEST_FIELDS.includes(key)) ||
    typeof requestId !== "string" || !UUID.test(requestId) ||
    typeof paymentCode !== "string" || !isPaymentCode(paymentCode) || !isAmount(amountVnd)) {
    throw new HttpError(400, "invalid_request");
  }
  const binding = readBinding(env);
  requireReceiver(body, binding);
  await insertRequest(env.DB, binding, {
    requestId, paymentCode, amountVnd, createdAt: now, closedAt: null,
    expiresAt: now + positiveSetting(env.REQUEST_TTL_HOURS) * 3_600_000,
  });
  const saved = await findRequest(env.DB, binding.ownerId, requestId);
  // Nothing saved under this ID means the code already belongs to another request.
  if (!saved || saved.request.paymentCode !== paymentCode || saved.request.amountVnd !== amountVnd) {
    throw new HttpError(409, "conflict");
  }
  return json(view(saved.request, saved.events, now));
}

export async function readRequest(requestId: string, env: Env, now: number): Promise<Response> {
  const saved = await findRequest(env.DB, readBinding(env).ownerId, requestId);
  if (!saved) throw new HttpError(404, "not_found");
  return json(view(saved.request, saved.events, now));
}

export async function finishRequest(requestId: string, env: Env, now: number): Promise<Response> {
  await closeRequest(env.DB, readBinding(env).ownerId, requestId, now);
  return readRequest(requestId, env, now);
}

function view(request: PaymentRequest, events: PaymentEvent[], now: number) {
  return {
    ...request,
    ...reconcile(request, events, now),
    transactionCount: events.length,
    lastEventAt: events.at(-1)?.receivedAt ?? null,
  };
}
