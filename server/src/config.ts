import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const INSECURE_PLACEHOLDER_SECRET = "student-wallet-dev-secret-change-me";
const MIN_JWT_SECRET_LENGTH = 32;

/** Loads optional .env file from server/ directory without requiring external dotenv packages. */
function loadDotEnv(): void {
  const envPath = path.resolve(
    path.dirname(fileURLToPath(import.meta.url)),
    "..",
    ".env",
  );
  if (!fs.existsSync(envPath)) return;
  const content = fs.readFileSync(envPath, "utf8");
  for (const rawLine of content.split(/\r?\n/)) {
    const line = rawLine.trim();
    if (!line || line.startsWith("#")) continue;
    const eqIndex = line.indexOf("=");
    if (eqIndex <= 0) continue;
    const key = line.slice(0, eqIndex).trim();
    let value = line.slice(eqIndex + 1).trim();
    if (
      (value.startsWith('"') && value.endsWith('"')) ||
      (value.startsWith("'") && value.endsWith("'"))
    ) {
      value = value.slice(1, -1);
    }
    if (process.env[key] === undefined) {
      process.env[key] = value;
    }
  }
}

loadDotEnv();

export interface ServerConfig {
  port: number;
  trustProxy: boolean | number;
  jwtSecret: string;
  dbPath: string;
  /** Primary Google OAuth 2.0 Web Client ID (and optional comma-separated list of accepted audiences). */
  googleWebClientIds: string[];
  /** Path to Firebase Admin service account JSON file (for FCM Remote Push). */
  firebaseServiceAccountPath: string;
  /** Inline Firebase Admin service account JSON string (for Render/Railway env vars). */
  firebaseServiceAccountJson: string;
  /** Optional Gmail SMTP (strictly used for offline/unlinked settlement email notices). */
  smtpHost: string;
  smtpPort: number;
  smtpSecure: boolean;
  smtpUser: string;
  smtpPass: string;
  smtpFrom: string;
  /** Whether to mount the browser-based /demo FCM test simulator. */
  enableDemoPage: boolean;
  /** Allowed browser CORS origins (comma-separated). Empty blocks cross-origin browsers. */
  corsAllowedOrigins: string[];
}

function parseEnableDemoPage(raw: string | undefined): boolean {
  if (raw !== undefined && raw.trim() !== "") {
    const normalized = raw.trim().toLowerCase();
    if (normalized === "true" || normalized === "1") return true;
    if (normalized === "false" || normalized === "0") return false;
  }
  return process.env.NODE_ENV !== "production" && process.env.RENDER !== "true";
}

function parseTrustProxy(raw: string | undefined): boolean | number {
  if (raw === undefined || raw.trim() === "") {
    return process.env.RENDER === "true" ? 1 : false;
  }
  const normalized = raw.trim().toLowerCase();
  if (normalized === "false" || normalized === "0") return false;
  if (normalized === "true") return true;
  const parsed = Number(normalized);
  if (Number.isInteger(parsed) && parsed > 0) return parsed;
  return false;
}

function parseClientIds(raw: string | undefined): string[] {
  if (!raw) return [];
  return raw
    .split(",")
    .map((item) => item.trim())
    .filter(Boolean);
}

export function readConfig(overrides: Partial<ServerConfig> = {}): ServerConfig {
  const jwtSecret = (overrides.jwtSecret ?? process.env.JWT_SECRET ?? "").trim();
  if (!jwtSecret) {
    throw new Error(
      "JWT_SECRET must be configured via environment variable or explicit config override.",
    );
  }
  if (jwtSecret === INSECURE_PLACEHOLDER_SECRET) {
    throw new Error("JWT_SECRET must not use the default placeholder value.");
  }
  if (jwtSecret.length < MIN_JWT_SECRET_LENGTH) {
    throw new Error("JWT_SECRET must be at least 32 characters long.");
  }

  return {
    port: overrides.port ?? Number(process.env.PORT || 3000),
    trustProxy: overrides.trustProxy ?? parseTrustProxy(process.env.TRUST_PROXY),
    jwtSecret,
    dbPath:
      overrides.dbPath ??
      (process.env.DB_PATH || "./data/student_wallet_sync.db"),
    googleWebClientIds:
      overrides.googleWebClientIds ??
      parseClientIds(process.env.GOOGLE_WEB_CLIENT_ID),
    firebaseServiceAccountPath:
      overrides.firebaseServiceAccountPath ??
      (process.env.FIREBASE_SERVICE_ACCOUNT_PATH || ""),
    firebaseServiceAccountJson:
      overrides.firebaseServiceAccountJson ??
      (process.env.FIREBASE_SERVICE_ACCOUNT_JSON || ""),
    smtpHost: overrides.smtpHost ?? (process.env.SMTP_HOST || "smtp.gmail.com"),
    smtpPort: overrides.smtpPort ?? Number(process.env.SMTP_PORT || 465),
    smtpSecure:
      overrides.smtpSecure ??
      (process.env.SMTP_SECURE ? process.env.SMTP_SECURE === "true" : true),
    smtpUser: overrides.smtpUser ?? (process.env.SMTP_USER || ""),
    smtpPass: overrides.smtpPass ?? (process.env.SMTP_PASS || ""),
    smtpFrom:
      overrides.smtpFrom ??
      (process.env.SMTP_FROM || "Student Wallet <no-reply@studentwallet.app>"),
    enableDemoPage:
      overrides.enableDemoPage ?? parseEnableDemoPage(process.env.ENABLE_DEMO_PAGE),
    corsAllowedOrigins:
      overrides.corsAllowedOrigins ?? parseClientIds(process.env.CORS_ALLOWED_ORIGINS),
  };
}
