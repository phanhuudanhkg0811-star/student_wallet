import crypto from "node:crypto";
import { Router } from "express";
import { z } from "zod";
import { isSqliteUniqueConstraintError, runInTransaction, type WalletDb } from "../db.js";
import type { ServerConfig } from "../config.js";
import { SlidingWindowRateLimiter } from "../rateLimit.js";
import {
  createAuthMiddleware,
  hashPassword,
  signToken,
  verifyPassword,
  type AuthenticatedRequest,
} from "../auth.js";
import type { GoogleOidcService } from "../googleOidc.js";
import type { PushService } from "../pushService.js";

const registerSchema = z.object({
  email: z.string().trim().email("Email không hợp lệ.").max(120),
  password: z.string().min(6, "Mật khẩu cần tối thiểu 6 ký tự.").max(100),
  displayName: z.string().trim().min(1, "Vui lòng nhập tên hiển thị.").max(60),
  phoneNumber: z.string().trim().max(30).optional().default(""),
  schoolName: z.string().trim().max(120).optional().default(""),
  studentId: z.string().trim().max(40).optional().default(""),
  bio: z.string().trim().max(200).optional().default(""),
  bankBin: z.string().trim().regex(/^$|^[0-9]{6}$/, "Mã BIN ngân hàng gồm 6 chữ số.").optional().default(""),
  bankName: z.string().trim().max(60).optional().default(""),
  accountNumber: z.string().trim().regex(/^$|^[0-9A-Za-z]{4,19}$/, "Số tài khoản không hợp lệ.").optional().default(""),
  accountName: z.string().trim().max(60).optional().default(""),
});

const loginSchema = z.object({
  email: z.string().trim().email("Email không hợp lệ."),
  password: z.string().min(1, "Vui lòng nhập mật khẩu."),
});

const googleOidcSchema = z.object({
  idToken: z.string().trim().min(20, "Google ID Token không hợp lệ."),
});

const bankProfileSchema = z.object({
  displayName: z.string().trim().min(1).max(60).optional(),
  bankBin: z.string().trim().regex(/^$|^[0-9]{6}$/, "Mã BIN ngân hàng gồm 6 chữ số."),
  bankName: z.string().trim().max(60),
  accountNumber: z.string().trim().regex(/^$|^[0-9A-Za-z]{4,19}$/, "Số tài khoản không hợp lệ."),
  accountName: z.string().trim().max(60),
});

const fullProfileSchema = z.object({
  displayName: z.string().trim().min(1, "Vui lòng nhập tên hiển thị.").max(60),
  phoneNumber: z.string().trim().max(30).optional().default(""),
  schoolName: z.string().trim().max(120).optional().default(""),
  studentId: z.string().trim().max(40).optional().default(""),
  bio: z.string().trim().max(200).optional().default(""),
  bankBin: z.string().trim().regex(/^$|^[0-9]{6}$/, "Mã BIN ngân hàng gồm 6 chữ số.").optional().default(""),
  bankName: z.string().trim().max(60).optional().default(""),
  accountNumber: z.string().trim().regex(/^$|^[0-9A-Za-z]{4,19}$/, "Số tài khoản không hợp lệ.").optional().default(""),
  accountName: z.string().trim().max(60).optional().default(""),
});

const pushTokenSchema = z.object({
  fcmToken: z.string().trim().min(10, "FCM token không hợp lệ.").max(512),
  platform: z.enum(["android", "ios", "web"]).optional().default("android"),
  deviceLabel: z.string().trim().max(80).optional().default(""),
});

const unregisterPushTokenSchema = z.object({
  fcmToken: z.string().trim().min(1).max(512),
});

export interface UserRow {
  id: number;
  email: string;
  password_hash: string;
  display_name: string;
  auth_provider: string;
  google_sub: string | null;
  avatar_url: string;
  phone_number: string;
  school_name: string;
  student_id: string;
  bio: string;
  bank_bin: string;
  bank_name: string;
  account_number: string;
  account_name: string;
  token_version: number;
  created_at: number;
}

const PUBLIC_USER_COLUMNS =
  "id, email, display_name, auth_provider, google_sub, avatar_url, phone_number, school_name, student_id, bio, bank_bin, bank_name, account_number, account_name, token_version, created_at";

export function toPublicUser(row: Omit<UserRow, "password_hash">) {
  return {
    id: Number(row.id),
    email: String(row.email),
    displayName: String(row.display_name),
    authProvider: String(row.auth_provider || "local"),
    avatarUrl: String(row.avatar_url || ""),
    personalProfile: {
      phoneNumber: String(row.phone_number || ""),
      schoolName: String(row.school_name || ""),
      studentId: String(row.student_id || ""),
      bio: String(row.bio || ""),
    },
    bankProfile: {
      bankBin: String(row.bank_bin || ""),
      bankName: String(row.bank_name || ""),
      accountNumber: String(row.account_number || ""),
      accountName: String(row.account_name || ""),
    },
    createdAt: Number(row.created_at),
  };
}

export interface NotificationCursorPayload {
  createdAt: number;
  id: number;
}

const NOTIFICATION_CURSOR_VERSION = 1;
const NOTIFICATION_CURSOR_BASE64URL_RE = /^[A-Za-z0-9_-]+$/;
const NOTIFICATION_CURSOR_MAX_LENGTH = 256;

export function encodeNotificationCursor(payload: NotificationCursorPayload): string {
  return Buffer.from(
    JSON.stringify({
      v: NOTIFICATION_CURSOR_VERSION,
      createdAt: payload.createdAt,
      id: payload.id,
    }),
    "utf8",
  ).toString("base64url");
}

export function decodeNotificationCursor(raw: unknown): NotificationCursorPayload | null {
  if (typeof raw !== "string") return null;
  if (
    raw.length === 0 ||
    raw.length > NOTIFICATION_CURSOR_MAX_LENGTH ||
    !NOTIFICATION_CURSOR_BASE64URL_RE.test(raw)
  ) {
    return null;
  }
  const buf = Buffer.from(raw, "base64url");
  if (buf.toString("base64url") !== raw) {
    return null;
  }
  let parsed: unknown;
  try {
    parsed = JSON.parse(buf.toString("utf8"));
  } catch {
    return null;
  }
  if (typeof parsed !== "object" || parsed === null || Array.isArray(parsed)) {
    return null;
  }
  const record = parsed as Record<string, unknown>;
  const keys = Object.keys(record);
  if (
    keys.length !== 3 ||
    !Object.prototype.hasOwnProperty.call(record, "v") ||
    !Object.prototype.hasOwnProperty.call(record, "createdAt") ||
    !Object.prototype.hasOwnProperty.call(record, "id")
  ) {
    return null;
  }
  const { v, createdAt, id } = record;
  if (
    v !== NOTIFICATION_CURSOR_VERSION ||
    typeof createdAt !== "number" ||
    !Number.isSafeInteger(createdAt) ||
    createdAt < 0 ||
    typeof id !== "number" ||
    !Number.isSafeInteger(id) ||
    id <= 0
  ) {
    return null;
  }
  return { createdAt, id };
}

export function createAuthRouter(
  db: WalletDb,
  config: ServerConfig,
  googleOidc: GoogleOidcService,
  pushService: PushService,
): Router {
  const router = Router();
  const requireAuth = createAuthMiddleware(config.jwtSecret, db);
  const loginLimiter = new SlidingWindowRateLimiter(20, 15 * 60 * 1000);
  const loginIpLimiter = new SlidingWindowRateLimiter(30, 15 * 60 * 1000);
  const registerLimiter = new SlidingWindowRateLimiter(15, 15 * 60 * 1000);
  const googleLimiter = new SlidingWindowRateLimiter(20, 15 * 60 * 1000);
  const testPushLimiter = new SlidingWindowRateLimiter(5, 15 * 60 * 1000);

  // Public auth capabilities discovery for Android client (Google OIDC Web Client ID & FCM status)
  router.get("/config", (_req, res) => {
    res.json({
      googleOidcEnabled: googleOidc.isConfigured,
      googleWebClientId: googleOidc.primaryWebClientId,
      fcmEnabled: pushService.isFcmConfigured,
    });
  });

  // Google OpenID Connect sign-in (verifies Google ID Token from Android Credential Manager)
  router.post("/google", async (req, res) => {
    const googleRate = googleLimiter.consume(req.ip || "unknown");
    if (!googleRate.allowed) {
      res.setHeader("Retry-After", String(googleRate.retryAfterSeconds));
      res.status(429).json({ error: "Bạn đã thử đăng nhập Google quá nhiều lần. Vui lòng thử lại sau." });
      return;
    }

    const parsed = googleOidcSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({ error: parsed.error.issues[0]?.message || "Thiếu Google ID Token." });
      return;
    }

    let identity;
    try {
      identity = await googleOidc.verifyIdToken(parsed.data.idToken);
    } catch (err) {
      const msg = err instanceof Error ? err.message : "Xác thực Google OpenID Connect thất bại.";
      res.status(401).json({ error: msg });
      return;
    }

    const preExistingBySub = db
      .prepare(`SELECT ${PUBLIC_USER_COLUMNS} FROM users WHERE google_sub = ?`)
      .get(identity.sub) as unknown as Omit<UserRow, "password_hash"> | undefined;

    // Use a non-bcrypt unmatchable sentinel so local password login can never authenticate
    // OIDC-only or newly linked accounts without stalling the event loop on bcrypt.
    const preparedPasswordHash = preExistingBySub
      ? null
      : `!disabled!${crypto.randomBytes(24).toString("hex")}`;

    let userRow: Omit<UserRow, "password_hash"> | null;
    try {
      userRow = runInTransaction(db, (): Omit<UserRow, "password_hash"> | null => {
        const existingBySub = db
          .prepare(`SELECT ${PUBLIC_USER_COLUMNS} FROM users WHERE google_sub = ?`)
          .get(identity.sub) as unknown as Omit<UserRow, "password_hash"> | undefined;

        if (existingBySub) {
          if (identity.avatarUrl && identity.avatarUrl !== existingBySub.avatar_url) {
            db.prepare("UPDATE users SET avatar_url = ? WHERE id = ?").run(
              identity.avatarUrl,
              existingBySub.id,
            );
            return { ...existingBySub, avatar_url: identity.avatarUrl };
          }
          return existingBySub;
        }

        const existingByEmail = db
          .prepare(`SELECT ${PUBLIC_USER_COLUMNS} FROM users WHERE email = ? AND is_guest = 0`)
          .get(identity.email) as unknown as Omit<UserRow, "password_hash"> | undefined;

        const passwordHash =
          preparedPasswordHash ??
          crypto.randomBytes(32).toString("hex");

        if (existingByEmail) {
          if (existingByEmail.google_sub && existingByEmail.google_sub !== identity.sub) {
            return null;
          }
          db.prepare(
            `UPDATE users
             SET google_sub = ?,
                 auth_provider = 'google',
                 password_hash = ?,
                 display_name = ?,
                 avatar_url = CASE WHEN ? <> '' THEN ? ELSE avatar_url END,
                 phone_number = '',
                 school_name = '',
                 student_id = '',
                 bio = '',
                 bank_bin = '',
                 bank_name = '',
                 account_number = '',
                 account_name = '',
                 token_version = token_version + 1
             WHERE id = ?`,
          ).run(
            identity.sub,
            passwordHash,
            identity.displayName,
            identity.avatarUrl,
            identity.avatarUrl,
            existingByEmail.id,
          );
          db.prepare("DELETE FROM device_push_tokens WHERE user_id = ?").run(existingByEmail.id);

          return db
            .prepare(`SELECT ${PUBLIC_USER_COLUMNS} FROM users WHERE id = ?`)
            .get(existingByEmail.id) as unknown as Omit<UserRow, "password_hash">;
        }

        const now = Date.now();
        const insert = db
          .prepare(
            `INSERT INTO users (email, password_hash, display_name, auth_provider, google_sub, avatar_url, created_at)
             VALUES (?, ?, ?, 'google', ?, ?, ?)`,
          )
          .run(
            identity.email,
            passwordHash,
            identity.displayName,
            identity.sub,
            identity.avatarUrl,
            now,
          );
        const newUserId = Number(insert.lastInsertRowid);
        return db
          .prepare(`SELECT ${PUBLIC_USER_COLUMNS} FROM users WHERE id = ?`)
          .get(newUserId) as unknown as Omit<UserRow, "password_hash">;
      });
    } catch (err) {
      if (isSqliteUniqueConstraintError(err)) {
        const raced = db
          .prepare(`SELECT ${PUBLIC_USER_COLUMNS} FROM users WHERE google_sub = ?`)
          .get(identity.sub) as unknown as Omit<UserRow, "password_hash"> | undefined;
        if (raced) {
          userRow = raced;
        } else {
          throw err;
        }
      } else {
        throw err;
      }
    }

    if (!userRow) {
      res.status(409).json({ error: "Email này đã liên kết với một tài khoản Google khác." });
      return;
    }

    const token = signToken(
      { userId: Number(userRow.id), email: userRow.email, tokenVersion: Number(userRow.token_version ?? 0) },
      config.jwtSecret,
    );
    res.json({ token, user: toPublicUser(userRow) });
  });

  router.post("/register", async (req, res) => {
    const registerRate = registerLimiter.consume(req.ip || "unknown");
    if (!registerRate.allowed) {
      res.setHeader("Retry-After", String(registerRate.retryAfterSeconds));
      res.status(429).json({ error: "Bạn đã tạo tài khoản quá nhiều lần. Vui lòng thử lại sau." });
      return;
    }

    const parsed = registerSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({ error: parsed.error.issues[0]?.message || "Dữ liệu không hợp lệ." });
      return;
    }

    const email = parsed.data.email.toLowerCase();
    const existing = db
      .prepare("SELECT id FROM users WHERE email = ?")
      .get(email) as { id: number } | undefined;
    if (existing) {
      res.status(409).json({ error: "Email này đã được đăng ký." });
      return;
    }

    const passwordHash = await hashPassword(parsed.data.password);
    const now = Date.now();
    let userId: number;
    try {
      const result = db
        .prepare(
          `INSERT INTO users
           (email, password_hash, display_name, auth_provider, phone_number, school_name, student_id, bio, bank_bin, bank_name, account_number, account_name, created_at)
           VALUES (?, ?, ?, 'local', ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
        )
        .run(
          email,
          passwordHash,
          parsed.data.displayName,
          parsed.data.phoneNumber,
          parsed.data.schoolName,
          parsed.data.studentId,
          parsed.data.bio,
          parsed.data.bankBin,
          parsed.data.bankName,
          parsed.data.accountNumber,
          parsed.data.accountName,
          now,
        );
      userId = Number(result.lastInsertRowid);
    } catch (err) {
      if (isSqliteUniqueConstraintError(err)) {
        res.status(409).json({ error: "Email này đã được đăng ký." });
        return;
      }
      throw err;
    }

    const row = db
      .prepare(`SELECT ${PUBLIC_USER_COLUMNS} FROM users WHERE id = ?`)
      .get(userId) as unknown as Omit<UserRow, "password_hash">;

    const token = signToken(
      { userId, email, tokenVersion: Number(row.token_version ?? 0) },
      config.jwtSecret,
    );
    res.status(201).json({ token, user: toPublicUser(row) });
  });

  router.post("/login", async (req, res) => {
    const rawEmail =
      req.body &&
      typeof req.body === "object" &&
      typeof (req.body as { email?: unknown }).email === "string"
        ? (req.body as { email: string }).email.trim().toLowerCase()
        : "";
    const clientIp = req.ip || "unknown";
    const ipRate = loginIpLimiter.consume(clientIp);
    if (!ipRate.allowed) {
      res.setHeader("Retry-After", String(ipRate.retryAfterSeconds));
      res.status(429).json({ error: "Bạn đã thử đăng nhập quá nhiều lần. Vui lòng thử lại sau." });
      return;
    }
    const loginKey = rawEmail ? `${clientIp}:${rawEmail}` : clientIp;
    const loginRate = loginLimiter.consume(loginKey);
    if (!loginRate.allowed) {
      res.setHeader("Retry-After", String(loginRate.retryAfterSeconds));
      res.status(429).json({ error: "Bạn đã thử đăng nhập quá nhiều lần. Vui lòng thử lại sau." });
      return;
    }

    const parsed = loginSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({ error: parsed.error.issues[0]?.message || "Dữ liệu không hợp lệ." });
      return;
    }

    const email = parsed.data.email.toLowerCase();
    const row = db
      .prepare(`SELECT ${PUBLIC_USER_COLUMNS}, password_hash FROM users WHERE email = ? AND is_guest = 0`)
      .get(email) as unknown as UserRow | undefined;

    if (
      !row ||
      row.auth_provider !== "local" ||
      !row.password_hash.startsWith("$2") ||
      !(await verifyPassword(parsed.data.password, row.password_hash))
    ) {
      res.status(401).json({ error: "Email hoặc mật khẩu không đúng." });
      return;
    }

    const token = signToken(
      { userId: Number(row.id), email: row.email, tokenVersion: Number(row.token_version ?? 0) },
      config.jwtSecret,
    );
    res.json({ token, user: toPublicUser(row) });
  });

  router.get("/me", requireAuth, (req: AuthenticatedRequest, res) => {
    const row = db
      .prepare(`SELECT ${PUBLIC_USER_COLUMNS} FROM users WHERE id = ?`)
      .get(req.auth!.userId) as unknown as Omit<UserRow, "password_hash"> | undefined;

    if (!row) {
      res.status(404).json({ error: "Không tìm thấy tài khoản." });
      return;
    }
    res.json({ user: toPublicUser(row) });
  });

  // Update complete personal profile + VietQR bank profile from Settings -> Account
  router.put("/me/profile", requireAuth, (req: AuthenticatedRequest, res) => {
    const parsed = fullProfileSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({ error: parsed.error.issues[0]?.message || "Thông tin hồ sơ không hợp lệ." });
      return;
    }

    const exists = db.prepare("SELECT 1 FROM users WHERE id = ?").get(req.auth!.userId);
    if (!exists) {
      res.status(404).json({ error: "Không tìm thấy tài khoản." });
      return;
    }

    db.prepare(
      `UPDATE users
       SET display_name = ?,
           phone_number = ?,
           school_name = ?,
           student_id = ?,
           bio = ?,
           bank_bin = ?,
           bank_name = ?,
           account_number = ?,
           account_name = ?
       WHERE id = ?`,
    ).run(
      parsed.data.displayName,
      parsed.data.phoneNumber,
      parsed.data.schoolName,
      parsed.data.studentId,
      parsed.data.bio,
      parsed.data.bankBin,
      parsed.data.bankName,
      parsed.data.accountNumber,
      parsed.data.accountName,
      req.auth!.userId,
    );

    const updated = db
      .prepare(`SELECT ${PUBLIC_USER_COLUMNS} FROM users WHERE id = ?`)
      .get(req.auth!.userId) as unknown as Omit<UserRow, "password_hash">;

    res.json({ user: toPublicUser(updated) });
  });

  router.put("/me/bank-profile", requireAuth, (req: AuthenticatedRequest, res) => {
    const parsed = bankProfileSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({ error: parsed.error.issues[0]?.message || "Thông tin ngân hàng không hợp lệ." });
      return;
    }

    const current = db
      .prepare("SELECT display_name FROM users WHERE id = ?")
      .get(req.auth!.userId) as { display_name: string } | undefined;
    if (!current) {
      res.status(404).json({ error: "Không tìm thấy tài khoản." });
      return;
    }

    const nextDisplayName = parsed.data.displayName || current.display_name;
    db.prepare(
      `UPDATE users
       SET display_name = ?, bank_bin = ?, bank_name = ?, account_number = ?, account_name = ?
       WHERE id = ?`,
    ).run(
      nextDisplayName,
      parsed.data.bankBin,
      parsed.data.bankName,
      parsed.data.accountNumber,
      parsed.data.accountName,
      req.auth!.userId,
    );

    const updated = db
      .prepare(`SELECT ${PUBLIC_USER_COLUMNS} FROM users WHERE id = ?`)
      .get(req.auth!.userId) as unknown as Omit<UserRow, "password_hash">;

    res.json({ user: toPublicUser(updated) });
  });

  // Register/refresh FCM Remote Push token for the authenticated device
  router.post("/me/push-token", requireAuth, (req: AuthenticatedRequest, res) => {
    const parsed = pushTokenSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({ error: parsed.error.issues[0]?.message || "FCM token không hợp lệ." });
      return;
    }
    pushService.registerToken(
      req.auth!.userId,
      parsed.data.fcmToken,
      parsed.data.platform,
      parsed.data.deviceLabel,
    );
    res.json({ ok: true, fcmEnabled: pushService.isFcmConfigured });
  });

  // Remove device FCM token on sign-out
  router.delete("/me/push-token", requireAuth, (req: AuthenticatedRequest, res) => {
    const parsed = unregisterPushTokenSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({ error: "Thiếu FCM token cần gỡ." });
      return;
    }
    pushService.unregisterToken(req.auth!.userId, parsed.data.fcmToken);
    res.json({ ok: true });
  });

  // Live SSE Remote Push Stream for authenticated Android devices
  router.get("/push/stream", requireAuth, (req: AuthenticatedRequest, res) => {
    const rawHasFcm = String(req.query.hasFcm ?? "").trim().toLowerCase();
    const hasFcm = rawHasFcm === "0" || rawHasFcm === "false" ? false : undefined;
    const unsubscribe = pushService.subscribeStream(req.auth!.userId, res, { hasFcm });
    if (!unsubscribe) {
      res.status(503).json({
        error: "Máy chủ đã đạt giới hạn kết nối thông báo trực tiếp. Vui lòng thử lại sau.",
      });
      return;
    }

    res.setHeader("Content-Type", "text/event-stream");
    res.setHeader("Cache-Control", "no-cache, no-transform");
    res.setHeader("Connection", "keep-alive");
    res.flushHeaders?.();
    res.write(
      `event: connected\ndata: ${JSON.stringify({
        userId: req.auth!.userId,
        fcmEnabled: pushService.isFcmConfigured,
        timestamp: Date.now(),
      })}\n\n`,
    );

    req.on("close", unsubscribe);
    res.on("close", unsubscribe);
    res.on("error", unsubscribe);
  });

  // Inspect push channel readiness for the authenticated user
  router.get("/me/push-status", requireAuth, (req: AuthenticatedRequest, res) => {
    const userId = req.auth!.userId;
    res.json({
      fcmConfigured: pushService.isFcmConfigured,
      registeredFcmDevices: pushService.getDeviceCountForUser(userId),
      liveStreamsConnected: pushService.getLiveStreamCountForUser(userId),
    });
  });

  // Notification inbox for missed remote push alerts (strictly scoped to authenticated user)
  const markReadSchema = z.object({
    notificationIds: z.array(z.number().int().positive()).max(100).optional(),
  });

  router.get("/me/notifications", requireAuth, (req: AuthenticatedRequest, res) => {
    const userId = req.auth!.userId;
    const rawLimit = Number(req.query.limit);
    const limit = Number.isFinite(rawLimit) && rawLimit > 0 ? Math.min(Math.floor(rawLimit), 50) : 30;

    let cursor: NotificationCursorPayload | null = null;
    if (req.query.cursor !== undefined) {
      cursor = decodeNotificationCursor(req.query.cursor);
      if (!cursor) {
        res.status(400).json({ error: "Con trỏ thông báo không hợp lệ." });
        return;
      }
    }

    const fetchLimit = limit + 1;
    type NotificationRow = {
      id: number;
      group_id: number | null;
      event_type: string;
      title: string;
      body: string;
      delivery_status: string;
      created_at: number;
      read_at: number | null;
    };
    const rows = (
      cursor
        ? db
            .prepare(
              `SELECT id, group_id, event_type, title, body, delivery_status, created_at, read_at
               FROM push_notifications
               WHERE user_id = ?
                 AND (created_at < ? OR (created_at = ? AND id < ?))
               ORDER BY created_at DESC, id DESC
               LIMIT ?`,
            )
            .all(userId, cursor.createdAt, cursor.createdAt, cursor.id, fetchLimit)
        : db
            .prepare(
              `SELECT id, group_id, event_type, title, body, delivery_status, created_at, read_at
               FROM push_notifications
               WHERE user_id = ?
               ORDER BY created_at DESC, id DESC
               LIMIT ?`,
            )
            .all(userId, fetchLimit)
    ) as NotificationRow[];

    const hasMore = rows.length > limit;
    const pageRows = hasMore ? rows.slice(0, limit) : rows;
    const lastRow = pageRows[pageRows.length - 1];
    const nextCursor =
      hasMore && lastRow
        ? encodeNotificationCursor({
            createdAt: Number(lastRow.created_at),
            id: Number(lastRow.id),
          })
        : null;

    const unreadRow = db
      .prepare("SELECT COUNT(*) AS cnt FROM push_notifications WHERE user_id = ? AND read_at IS NULL")
      .get(userId) as { cnt: number };

    res.json({
      notifications: pageRows.map((r) => ({
        id: Number(r.id),
        groupId: r.group_id === null ? null : Number(r.group_id),
        eventType: r.event_type,
        title: r.title,
        body: r.body,
        deliveryStatus: r.delivery_status,
        createdAt: Number(r.created_at),
        readAt: r.read_at === null ? null : Number(r.read_at),
      })),
      unreadCount: Number(unreadRow?.cnt || 0),
      nextCursor,
    });
  });

  router.post("/me/notifications/read", requireAuth, (req: AuthenticatedRequest, res) => {
    const parsed = markReadSchema.safeParse(req.body ?? {});
    if (!parsed.success) {
      res.status(400).json({ error: "Danh sách thông báo không hợp lệ." });
      return;
    }
    const userId = req.auth!.userId;
    const now = Date.now();
    const ids = parsed.data.notificationIds;
    let updatedCount = 0;

    if (ids === undefined) {
      const result = db
        .prepare("UPDATE push_notifications SET read_at = ? WHERE user_id = ? AND read_at IS NULL")
        .run(now, userId);
      updatedCount = Number(result.changes || 0);
    } else if (ids.length > 0) {
      const placeholders = ids.map(() => "?").join(",");
      const result = db
        .prepare(
          `UPDATE push_notifications
           SET read_at = ?
           WHERE user_id = ? AND read_at IS NULL AND id IN (${placeholders})`,
        )
        .run(now, userId, ...ids);
      updatedCount = Number(result.changes || 0);
    }

    const unreadRow = db
      .prepare("SELECT COUNT(*) AS cnt FROM push_notifications WHERE user_id = ? AND read_at IS NULL")
      .get(userId) as { cnt: number };

    res.json({
      ok: true,
      updatedCount,
      unreadCount: Number(unreadRow?.cnt || 0),
    });
  });

  // Trigger a real test push notification back to the authenticated user's device(s)
  router.post("/me/test-push", requireAuth, async (req: AuthenticatedRequest, res) => {
    const userId = req.auth!.userId;
    const rate = testPushLimiter.consume(`test-push:${userId}`);
    if (!rate.allowed) {
      res.setHeader("Retry-After", String(rate.retryAfterSeconds));
      res.status(429).json({
        error: "Bạn đã gửi quá nhiều thông báo thử nghiệm. Vui lòng thử lại sau.",
      });
      return;
    }
    const user = db
      .prepare("SELECT display_name FROM users WHERE id = ?")
      .get(userId) as { display_name: string } | undefined;

    const result = await pushService.sendToUsers([userId], {
      groupId: 0,
      eventType: "TEST_PUSH",
      title: "Student Wallet · Remote Push đã sẵn sàng!",
      body: `Xin chào ${user?.display_name || "bạn"} — thông báo đẩy nhóm liên kết hoạt động bình thường.`,
    });

    res.json({
      ok: result.status === "SENT",
      fcmConfigured: pushService.isFcmConfigured,
      pushNotice: result,
    });
  });

  return router;
}
