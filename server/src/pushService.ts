import fs from "node:fs";
import path from "node:path";
import { cert, getApps, initializeApp, type ServiceAccount } from "firebase-admin/app";
import { getMessaging } from "firebase-admin/messaging";
import type { ServerConfig } from "./config.js";
import type { WalletDb } from "./db.js";

export interface PushNotificationPayload {
  groupId: number;
  eventType: string;
  title: string;
  body: string;
  data?: Record<string, string>;
}

export interface PushDispatchResult {
  status: "SENT" | "LOGGED_ONLY" | "NO_TOKENS" | "FAILED";
  targetedUsers: number;
  deliveredTokens: number;
  detail: string;
}

export interface PushSender {
  sendEachForMulticast(params: {
    tokens: string[];
    title: string;
    body: string;
    data: Record<string, string>;
  }): Promise<{ successCount: number; invalidTokens: string[]; errorSummary: string }>;
}

export const LINKED_GROUP_PUSH_CHANNEL_ID = "linked_group_push";
export const FCM_MULTICAST_MAX_TOKENS = 500;

/**
 * Remote Push Notification service backed by Firebase Cloud Messaging (FCM HTTP v1 via firebase-admin).
 * Gracefully records `LOGGED_ONLY` when Firebase Admin credentials are not configured yet so local dev & tests never break.
 */
export class PushService {
  private readonly db: WalletDb;
  private readonly sender: PushSender | null;
  private readonly configured: boolean;

  constructor(config: ServerConfig, db: WalletDb, customSender?: PushSender) {
    this.db = db;
    if (customSender) {
      this.sender = customSender;
      this.configured = true;
      return;
    }

    const serviceAccount = loadFirebaseServiceAccount(config);
    if (!serviceAccount) {
      this.sender = null;
      this.configured = false;
      return;
    }

    const appName = "student-wallet-fcm";
    const existingApp = getApps().find((a) => a.name === appName);
    const firebaseApp =
      existingApp ||
      initializeApp(
        { credential: cert(serviceAccount) },
        appName,
      );
    const messaging = getMessaging(firebaseApp);

    this.configured = true;
    this.sender = {
      async sendEachForMulticast({ tokens, title, body, data }) {
        const response = await messaging.sendEachForMulticast({
          tokens,
          notification: { title, body },
          data,
          android: {
            priority: "high",
            notification: {
              channelId: LINKED_GROUP_PUSH_CHANNEL_ID,
              sound: "default",
            },
          },
        });
        const invalidTokens: string[] = [];
        const errors: string[] = [];
        response.responses.forEach((res, idx) => {
          if (!res.success) {
            const code = res.error?.code || "unknown";
            if (
              code === "messaging/registration-token-not-registered" ||
              code === "messaging/invalid-registration-token"
            ) {
              invalidTokens.push(tokens[idx]);
            }
            errors.push(res.error?.message || code);
          }
        });
        return {
          successCount: response.successCount,
          invalidTokens,
          errorSummary: errors.slice(0, 3).join("; "),
        };
      },
    };
  }

  get isFcmConfigured(): boolean {
    return this.configured;
  }

  registerToken(
    userId: number,
    fcmToken: string,
    platform = "android",
    deviceLabel = "",
  ): void {
    const cleaned = fcmToken.trim();
    if (!cleaned) return;
    this.db
      .prepare(
        `INSERT INTO device_push_tokens (user_id, fcm_token, platform, device_label, updated_at)
         VALUES (?, ?, ?, ?, ?)
         ON CONFLICT(fcm_token) DO UPDATE SET
           user_id = excluded.user_id,
           platform = excluded.platform,
           device_label = excluded.device_label,
           updated_at = excluded.updated_at`,
      )
      .run(userId, cleaned, platform, deviceLabel.slice(0, 80), Date.now());
  }

  unregisterToken(userId: number, fcmToken: string): void {
    const cleaned = fcmToken.trim();
    if (!cleaned) return;
    this.db
      .prepare("DELETE FROM device_push_tokens WHERE user_id = ? AND fcm_token = ?")
      .run(userId, cleaned);
  }

  async sendToUsers(
    targetUserIds: number[],
    payload: PushNotificationPayload,
  ): Promise<PushDispatchResult> {
    const uniqueUserIds = Array.from(new Set(targetUserIds.filter((id) => id > 0)));
    if (uniqueUserIds.length === 0) {
      return {
        status: "NO_TOKENS",
        targetedUsers: 0,
        deliveredTokens: 0,
        detail: "Không có người nhận thông báo.",
      };
    }

    const placeholders = uniqueUserIds.map(() => "?").join(",");
    const tokenRows = this.db
      .prepare(
        `SELECT user_id, fcm_token
         FROM device_push_tokens
         WHERE user_id IN (${placeholders})`,
      )
      .all(...uniqueUserIds) as Array<{ user_id: number; fcm_token: string }>;

    const uniqueTokens = Array.from(new Set(tokenRows.map((r) => r.fcm_token)));
    const now = Date.now();
    const insertLog = this.db.prepare(
      `INSERT INTO push_notifications (user_id, group_id, event_type, title, body, delivery_status, error_message, created_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
    );

    if (!this.sender) {
      for (const uid of uniqueUserIds) {
        insertLog.run(
          uid,
          payload.groupId,
          payload.eventType,
          payload.title,
          payload.body,
          "LOGGED_ONLY",
          "",
          now,
        );
      }
      return {
        status: "LOGGED_ONLY",
        targetedUsers: uniqueUserIds.length,
        deliveredTokens: 0,
        detail: "Đã ghi nhật ký thông báo đẩy (chưa gắn Firebase Admin key trên server).",
      };
    }

    if (uniqueTokens.length === 0) {
      for (const uid of uniqueUserIds) {
        insertLog.run(
          uid,
          payload.groupId,
          payload.eventType,
          payload.title,
          payload.body,
          "NO_TOKENS",
          "",
          now,
        );
      }
      return {
        status: "NO_TOKENS",
        targetedUsers: uniqueUserIds.length,
        deliveredTokens: 0,
        detail: "Người nhận chưa đăng ký thiết bị nhận Remote Push.",
      };
    }

    const dataMap: Record<string, string> = {
      groupId: String(payload.groupId),
      eventType: payload.eventType,
      title: payload.title,
      body: payload.body,
      ...(payload.data || {}),
    };

    let totalSuccessCount = 0;
    const allInvalidTokens: string[] = [];
    const errorSummaries: string[] = [];

    for (let offset = 0; offset < uniqueTokens.length; offset += FCM_MULTICAST_MAX_TOKENS) {
      const chunk = uniqueTokens.slice(offset, offset + FCM_MULTICAST_MAX_TOKENS);
      try {
        const chunkResult = await this.sender.sendEachForMulticast({
          tokens: chunk,
          title: payload.title,
          body: payload.body,
          data: dataMap,
        });
        totalSuccessCount += chunkResult.successCount;
        allInvalidTokens.push(...chunkResult.invalidTokens);
        if (chunkResult.errorSummary) {
          errorSummaries.push(chunkResult.errorSummary);
        }
      } catch (chunkErr) {
        const msg = chunkErr instanceof Error ? chunkErr.message : String(chunkErr);
        errorSummaries.push(msg);
      }
    }

    const uniqueInvalidTokens = Array.from(new Set(allInvalidTokens));
    if (uniqueInvalidTokens.length > 0) {
      const delStmt = this.db.prepare("DELETE FROM device_push_tokens WHERE fcm_token = ?");
      for (const bad of uniqueInvalidTokens) {
        delStmt.run(bad);
      }
    }

    const status = totalSuccessCount > 0 ? "SENT" : "FAILED";
    const combinedError = errorSummaries.slice(0, 3).join("; ");
    for (const uid of uniqueUserIds) {
      insertLog.run(
        uid,
        payload.groupId,
        payload.eventType,
        payload.title,
        payload.body,
        status,
        combinedError,
        now,
      );
    }
    return {
      status,
      targetedUsers: uniqueUserIds.length,
      deliveredTokens: totalSuccessCount,
      detail:
        status === "SENT"
          ? `Đã gửi Remote Push tới ${totalSuccessCount} thiết bị.`
          : `Gửi FCM thất bại: ${combinedError}`,
    };
  }
}

function loadFirebaseServiceAccount(config: ServerConfig): ServiceAccount | null {
  try {
    if (config.firebaseServiceAccountJson.trim()) {
      return JSON.parse(config.firebaseServiceAccountJson) as ServiceAccount;
    }
    if (config.firebaseServiceAccountPath.trim()) {
      const resolved = path.resolve(config.firebaseServiceAccountPath.trim());
      if (fs.existsSync(resolved)) {
        return JSON.parse(fs.readFileSync(resolved, "utf8")) as ServiceAccount;
      }
    }
  } catch (err) {
    console.error("[push] Failed to parse Firebase service account:", err);
  }
  return null;
}
