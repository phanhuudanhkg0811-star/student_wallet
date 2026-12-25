import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import type { Response } from "express";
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
  pushId: string;
  status: "SENT" | "LOGGED_ONLY" | "NO_TOKENS" | "FAILED";
  targetedUsers: number;
  deliveredTokens: number;
  deliveredLiveStreams: number;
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

/**
 * Dual-channel Remote Push Notification service for Linked Groups:
 * 1. Firebase Cloud Messaging (FCM HTTP v1 via firebase-admin) — wakes killed/background Android devices.
 * 2. Live SSE Push Stream (`GET /api/push/stream`) — instant real-time push over LAN/Internet even before
 *    Firebase Admin credentials are attached, deduplicated on Android via `pushId`.
 */
export class PushService {
  private readonly db: WalletDb;
  private readonly sender: PushSender | null;
  private readonly configured: boolean;
  private readonly sseClients = new Map<number, Set<Response>>();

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

  getDeviceCountForUser(userId: number): number {
    const row = this.db
      .prepare("SELECT COUNT(*) AS cnt FROM device_push_tokens WHERE user_id = ?")
      .get(userId) as { cnt: number };
    return Number(row?.cnt || 0);
  }

  getLiveStreamCountForUser(userId: number): number {
    return this.sseClients.get(userId)?.size || 0;
  }

  subscribeStream(userId: number, res: Response): () => void {
    let set = this.sseClients.get(userId);
    if (!set) {
      set = new Set<Response>();
      this.sseClients.set(userId, set);
    }
    set.add(res);

    const heartbeat = setInterval(() => {
      try {
        res.write(": ping\n\n");
      } catch {
        // Closed socket will be cleaned up on close event
      }
    }, 25_000);
    heartbeat.unref();

    return () => {
      clearInterval(heartbeat);
      const current = this.sseClients.get(userId);
      if (current) {
        current.delete(res);
        if (current.size === 0) {
          this.sseClients.delete(userId);
        }
      }
    };
  }

  closeAllStreams(): void {
    for (const clients of this.sseClients.values()) {
      for (const res of clients) {
        try {
          res.end();
        } catch {
          // ignore
        }
      }
    }
    this.sseClients.clear();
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

  private broadcastToLiveStreams(
    userIds: number[],
    eventPayload: Record<string, string>,
  ): number {
    let delivered = 0;
    const serialized = `event: push\ndata: ${JSON.stringify(eventPayload)}\n\n`;
    for (const uid of userIds) {
      const clients = this.sseClients.get(uid);
      if (!clients || clients.size === 0) continue;
      for (const res of Array.from(clients)) {
        try {
          res.write(serialized);
          delivered++;
        } catch {
          clients.delete(res);
        }
      }
    }
    return delivered;
  }

  async sendToUsers(
    targetUserIds: number[],
    payload: PushNotificationPayload,
  ): Promise<PushDispatchResult> {
    const pushId = `push_${Date.now()}_${crypto.randomBytes(4).toString("hex")}`;
    const uniqueUserIds = Array.from(new Set(targetUserIds.filter((id) => id > 0)));
    if (uniqueUserIds.length === 0) {
      return {
        pushId,
        status: "NO_TOKENS",
        targetedUsers: 0,
        deliveredTokens: 0,
        deliveredLiveStreams: 0,
        detail: "Không có người nhận thông báo.",
      };
    }

    const dataMap: Record<string, string> = {
      pushId,
      groupId: String(payload.groupId),
      eventType: payload.eventType,
      title: payload.title,
      body: payload.body,
      ...(payload.data || {}),
    };

    // 1. Always fan out instantly over live SSE push stream for connected Android devices
    const deliveredLiveStreams = this.broadcastToLiveStreams(uniqueUserIds, dataMap);

    // 2. Also dispatch via Firebase Cloud Messaging (FCM) for background/killed devices
    const placeholders = uniqueUserIds.map(() => "?").join(",");
    const tokenRows = this.db
      .prepare(
        `SELECT user_id, fcm_token
         FROM device_push_tokens
         WHERE user_id IN (${placeholders})`,
      )
      .all(...uniqueUserIds) as Array<{ user_id: number; fcm_token: string }>;

    const tokens = tokenRows.map((r) => r.fcm_token);
    const now = Date.now();
    const insertLog = this.db.prepare(
      `INSERT INTO push_notifications (user_id, group_id, event_type, title, body, delivery_status, error_message, created_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
    );

    if (!this.sender) {
      const status = deliveredLiveStreams > 0 ? "SENT" : "LOGGED_ONLY";
      for (const uid of uniqueUserIds) {
        insertLog.run(
          uid,
          payload.groupId,
          payload.eventType,
          payload.title,
          payload.body,
          status,
          "",
          now,
        );
      }
      return {
        pushId,
        status,
        targetedUsers: uniqueUserIds.length,
        deliveredTokens: 0,
        deliveredLiveStreams,
        detail:
          deliveredLiveStreams > 0
            ? `Đã đẩy thông báo trực tiếp tới ${deliveredLiveStreams} thiết bị đang kết nối.`
            : "Đã ghi nhật ký thông báo đẩy (chưa gắn Firebase Admin key trên server).",
      };
    }

    if (tokens.length === 0) {
      const status = deliveredLiveStreams > 0 ? "SENT" : "NO_TOKENS";
      for (const uid of uniqueUserIds) {
        insertLog.run(
          uid,
          payload.groupId,
          payload.eventType,
          payload.title,
          payload.body,
          status,
          "",
          now,
        );
      }
      return {
        pushId,
        status,
        targetedUsers: uniqueUserIds.length,
        deliveredTokens: 0,
        deliveredLiveStreams,
        detail:
          deliveredLiveStreams > 0
            ? `Đã đẩy thông báo trực tiếp tới ${deliveredLiveStreams} thiết bị đang kết nối.`
            : "Người nhận chưa đăng ký thiết bị nhận Remote Push.",
      };
    }

    try {
      const sendResult = await this.sender.sendEachForMulticast({
        tokens,
        title: payload.title,
        body: payload.body,
        data: dataMap,
      });

      if (sendResult.invalidTokens.length > 0) {
        const delStmt = this.db.prepare("DELETE FROM device_push_tokens WHERE fcm_token = ?");
        for (const bad of sendResult.invalidTokens) {
          delStmt.run(bad);
        }
      }

      const status =
        sendResult.successCount > 0 || deliveredLiveStreams > 0 ? "SENT" : "FAILED";
      for (const uid of uniqueUserIds) {
        insertLog.run(
          uid,
          payload.groupId,
          payload.eventType,
          payload.title,
          payload.body,
          status,
          sendResult.errorSummary,
          now,
        );
      }
      return {
        pushId,
        status,
        targetedUsers: uniqueUserIds.length,
        deliveredTokens: sendResult.successCount,
        deliveredLiveStreams,
        detail:
          sendResult.successCount > 0
            ? `Đã gửi FCM Remote Push tới ${sendResult.successCount} thiết bị.`
            : deliveredLiveStreams > 0
              ? `Đã đẩy thông báo trực tiếp tới ${deliveredLiveStreams} thiết bị.`
              : `Gửi FCM thất bại: ${sendResult.errorSummary}`,
      };
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      const status = deliveredLiveStreams > 0 ? "SENT" : "FAILED";
      for (const uid of uniqueUserIds) {
        insertLog.run(
          uid,
          payload.groupId,
          payload.eventType,
          payload.title,
          payload.body,
          status,
          msg,
          now,
        );
      }
      return {
        pushId,
        status,
        targetedUsers: uniqueUserIds.length,
        deliveredTokens: 0,
        deliveredLiveStreams,
        detail:
          deliveredLiveStreams > 0
            ? `Đã đẩy qua kênh trực tiếp (${deliveredLiveStreams} thiết bị); FCM lỗi: ${msg}`
            : `Lỗi gửi FCM: ${msg}`,
      };
    }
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
