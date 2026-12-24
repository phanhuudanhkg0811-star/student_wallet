import { HttpError, type Env } from "./env.ts";

const encoder = new TextEncoder();
const MIN_SECRET_LENGTH = 32;
export const SIGNATURE_TOLERANCE_SECONDS = 300;

function requireSecret(secret: string | undefined): string {
  if (!secret || secret.length < MIN_SECRET_LENGTH) throw new HttpError(503, "not_configured");
  return secret;
}

export async function authorizeClient(request: Request, env: Env): Promise<void> {
  const expected = requireSecret(env.CLIENT_TOKEN);
  const actual = /^Bearer (\S+)$/.exec(request.headers.get("Authorization") ?? "")?.[1];
  if (!actual) throw new HttpError(401, "unauthorized");
  // Equal-length digests, so the comparison time does not reveal the token.
  const [a, b] = await Promise.all([
    crypto.subtle.digest("SHA-256", encoder.encode(actual)),
    crypto.subtle.digest("SHA-256", encoder.encode(expected)),
  ]);
  if (!sameDigest(new Uint8Array(a), new Uint8Array(b))) throw new HttpError(401, "unauthorized");
}

function sameDigest(a: Uint8Array, b: Uint8Array): boolean {
  let difference = a.length ^ b.length;
  for (let i = 0; i < a.length; i++) difference |= a[i]! ^ b[i]!;
  return difference === 0;
}

/** SePay signs the bytes of "{timestamp}.{raw body}" with HMAC-SHA256. */
export async function verifySepay(headers: Headers, body: Uint8Array, env: Env, now: number): Promise<void> {
  const secret = requireSecret(env.SEPAY_WEBHOOK_SECRET);
  const timestamp = headers.get("X-SePay-Timestamp") ?? "";
  const hex = /^sha256=([0-9a-f]{64})$/i.exec(headers.get("X-SePay-Signature") ?? "")?.[1];
  if (!hex || !/^\d{10}$/.test(timestamp)) throw new HttpError(401, "invalid_signature");
  if (Math.abs(Math.floor(now / 1000) - Number(timestamp)) > SIGNATURE_TOLERANCE_SECONDS) {
    throw new HttpError(401, "invalid_signature");
  }
  const prefix = encoder.encode(`${timestamp}.`);
  const signed = new Uint8Array(prefix.length + body.length);
  signed.set(prefix);
  signed.set(body, prefix.length);
  const signature = Uint8Array.from(hex.match(/../g)!, (byte) => parseInt(byte, 16));
  const key = await crypto.subtle.importKey(
    "raw", encoder.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["verify"],
  );
  if (!(await crypto.subtle.verify("HMAC", key, signature, signed))) throw new HttpError(401, "invalid_signature");
}
