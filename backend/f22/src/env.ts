export interface Env {
  DB: D1Database;
  REQUEST_TTL_HOURS: string;
  /** Same window as PayMatcher.WINDOW_MS in the app. */
  EXPENSE_TTL_MINUTES: string;
  RETENTION_DAYS: string;
  OWNER_ID?: string;
  /** Name SePay uses in webhooks, such as MBBank. */
  BANK_GATEWAY?: string;
  /** Six-digit VietQR code of the same bank. */
  BANK_BIN?: string;
  ACCOUNT_NUMBER?: string;
  CLIENT_TOKEN?: string;
  SEPAY_WEBHOOK_SECRET?: string;
}

/** The linked account is fixed on the server. Clients only send theirs to be compared. */
export interface Binding {
  ownerId: string;
  bank: string;
  bankBin: string;
  accountNumber: string;
}

export function readBinding(env: Env): Binding {
  if (!env.OWNER_ID || !env.BANK_GATEWAY || !env.BANK_BIN || !env.ACCOUNT_NUMBER) {
    throw new HttpError(503, "not_configured");
  }
  return {
    ownerId: env.OWNER_ID,
    bank: normalizeBank(env.BANK_GATEWAY),
    bankBin: env.BANK_BIN.trim(),
    accountNumber: env.ACCOUNT_NUMBER.trim(),
  };
}

export const normalizeBank = (name: string) => name.trim().toUpperCase();

export function positiveSetting(value: string): number {
  const number = Number(value);
  if (!Number.isFinite(number) || number <= 0) throw new HttpError(503, "not_configured");
  return number;
}

export class HttpError extends Error {
  readonly status: number;
  readonly code: string;

  constructor(status: number, code: string) {
    super(code);
    this.status = status;
    this.code = code;
  }
}
