import { verifySepay } from "./auth.ts";
import { HttpError, normalizeBank, readBinding, type Env } from "./env.ts";
import { json, parseObject, readBody, requireJson } from "./http.ts";
import { extractCode, isAmount, parseVietnamTime } from "./reconcile.ts";
import { flagChangedEvent, recordEvent } from "./storage.ts";

const BODY_LIMIT = 16_384;

export async function receiveSepay(request: Request, env: Env, now: number): Promise<Response> {
  const body = await readBody(request, BODY_LIMIT);
  await verifySepay(request.headers, body, env, now);
  requireJson(request);
  const binding = readBinding(env);
  const payload = parseObject(body);
  const { id, gateway, accountNumber, transactionDate, transferType, transferAmount, content, currency } = payload;

  // The "Gửi thử" button in SePay sends a sample with ID 0.
  if (id === 0) return json({ success: true });

  const occurredAt = typeof transactionDate === "string" ? parseVietnamTime(transactionDate) : null;
  if (!Number.isSafeInteger(id) || (id as number) < 0 || typeof gateway !== "string" ||
    typeof accountNumber !== "string" || (transferType !== "in" && transferType !== "out") ||
    typeof content !== "string" || !isAmount(transferAmount) || occurredAt === null) {
    throw new HttpError(422, "invalid_payload");
  }

  const transactionId = id as number;
  const paymentCode = extractCode(content, transferType);
  const bank = normalizeBank(gateway);
  const isVnd = currency === undefined || currency === null || currency === "VND";
  const fingerprint = await sha256(JSON.stringify(
    [transferType, bank, accountNumber, transferAmount, occurredAt, paymentCode, isVnd],
  ));

  // Money out without a code this server issued is never stored: it may be any private expense.
  if (isVnd && paymentCode !== null &&
    bank === binding.bank && accountNumber === binding.accountNumber) {
    await recordEvent(env.DB, binding, {
      direction: transferType, transactionId, paymentCode, amountVnd: transferAmount, occurredAt, receivedAt: now, fingerprint,
    });
  } else {
    await flagChangedEvent(env.DB, transactionId, fingerprint, now);
  }
  return json({ success: true });
}

async function sha256(text: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(digest)].map((byte) => byte.toString(16).padStart(2, "0")).join("");
}
