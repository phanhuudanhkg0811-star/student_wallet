import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import type { Response } from "express";
import { cert, getApps, initializeApp, type ServiceAccount } from "firebase-admin/app";
import { getMessaging } from "firebase-admin/messaging";
import type { ServerConfig } from "./config.js";
import { runInTransaction, type WalletDb } from "./db.js";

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
  }): Promise<{
    successCount: number;
    succeededTokens?: string[];
    invalidTokens: string[];
    errorSummary: string;
  }>;
}

export const LINKED_GROUP_PUSH_CHANNEL_ID = "linked_group_push";
export const FCM_MULTICAST_MAX_TOKENS = 500;
export const MAX_STREAMS_PER_USER = 5;
export const MAX_TOTAL_STREAMS = 500;
const HEARTBEAT_INTERVAL_MS = 25_000;
const FCM_ACTIVITY_TITLE = "Student Wallet";
const FCM_ACTIVITY_BODY = "There is new group activity.";

export interface SubscribeStreamOptions {
  /** Explicitly pass false for non-FCM devices so they still receive system banners via SSE. */
  hasFcm?: boolean;
}

/**
 * Dual-channel Remote Push Notification service for Linked Groups with guaranteed zero-duplicate banners:
 * 1. Sends Firebase Cloud Messaging (FCM HTTP v1) FIRST for background/killed Android delivery.
 * 2. Sends Live SSE Push Stream (`GET /api/auth/push/stream`) with `skipSystemBanner="true"` for any user
 *    who already received FCM (so SSE only live-refreshes open UI without showing a second banner), and
 *    `skipSystemBanner="false"` as automatic real-time fallback when FCM is unavailable/not configured.
 */
export class PushService {
  private readonly db: WalletDb;
  private readonly sender: PushSender | null;
  private readonly configured: boolean;
  private readonly sseClients = new Map<number, Set<Response>>();
  private readonly sseClientMeta = new WeakMap<Response, { hasFcm?: boolean }>();
  private heartbeatTimer: NodeJS.Timeout | null = null;
  private totalStreams = 0;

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
        const succeededTokens: string[] = [];
        const invalidTokens: string[] = [];
        const errors: string[] = [];
        response.responses.forEach((res, idx) => {
          if (res.success) {
            succeededTokens.push(tokens[idx]);
          } else {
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
          succeededTokens,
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

  subscribeStream(
    userId: number,
    res: Response,
    options: SubscribeStreamOptions = {},
  ): (() => void) | null {
    let set = this.sseClients.get(userId);
    if (set && set.size >= MAX_STREAMS_PER_USER) {
      const oldest = set.values().next().value;
      if (oldest) {
        this.removeClient(userId, oldest, true);
      }
      set = this.sseClients.get(userId);
    }
    if (this.totalStreams >= MAX_TOTAL_STREAMS) {
      return null;
    }
    if (!set) {
      set = new Set<Response>();
      this.sseClients.set(userId, set);
    }
    set.add(res);
    this.sseClientMeta.set(res, { hasFcm: options.hasFcm });
    this.totalStreams++;
    this.ensureHeartbeatStarted();

    return () => {
      this.removeClient(userId, res, false);
    };
  }

  private ensureHeartbeatStarted(): void {
    if (this.heartbeatTimer) return;
    this.heartbeatTimer = setInterval(() => {
      for (const [uid, clients] of Array.from(this.sseClients.entries())) {
        for (const client of Array.from(clients)) {
          if (client.writableEnded || client.destroyed) {
            this.removeClient(uid, client, true);
            continue;
          }
          try {
            client.write(": ping\n\n");
          } catch {
            this.removeClient(uid, client, true);
          }
        }
      }
    }, HEARTBEAT_INTERVAL_MS);
    this.heartbeatTimer.unref();
  }

  private stopHeartbeatIfIdle(): void {
    if (this.totalStreams === 0 && this.heartbeatTimer) {
      clearInterval(this.heartbeatTimer);
      this.heartbeatTimer = null;
    }
  }

  private removeClient(userId: number, res: Response, endResponse: boolean): void {
    const current = this.sseClients.get(userId);
    if (current && current.delete(res)) {
      this.totalStreams = Math.max(0, this.totalStreams - 1);
      if (current.size === 0) {
        this.sseClients.delete(userId);
      }
    }
    if (endResponse) {
      try {
        if (!res.writableEnded && !res.destroyed) {
          res.end();
        }
      } catch {
        // ignore closed socket
      }
    }
    this.stopHeartbeatIfIdle();
  }

  closeAllStreams(): void {
    if (this.heartbeatTimer) {
      clearInterval(this.heartbeatTimer);
      this.heartbeatTimer = null;
    }
    for (const clients of this.sseClients.values()) {
      for (const res of clients) {
        try {
          if (!res.writableEnded && !res.destroyed) {
            res.end();
          }
        } catch {
          // ignore
        }
      }
    }
    this.sseClients.clear();
    this.totalStreams = 0;
  }

  pruneOldNotifications(retentionDays = 90, nowMs = Date.now()): number {
    const cutoff = nowMs - retentionDays * 24 * 60 * 60 * 1000;
    const result = this.db
      .prepare("DELETE FROM push_notifications WHERE created_at < ?")
      .run(cutoff);
    return Number(result.changes || 0);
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
    basePayload: Record<string, string>,
    fcmDeliveredUserIds: Set<number>,
  ): number {
    let delivered = 0;
    for (const uid of userIds) {
      const clients = this.sseClients.get(uid);
      if (!clients || clients.size === 0) continue;
      for (const res of Array.from(clients)) {
        if (res.writableEnded || res.destroyed) {
          this.removeClient(uid, res, true);
          continue;
        }
        const meta = this.sseClientMeta.get(res);
        const skipBanner = fcmDeliveredUserIds.has(uid) && meta?.hasFcm !== false;
        const perUserPayload: Record<string, string> = {
          ...basePayload,
          skipSystemBanner: skipBanner ? "true" : "false",
        };
        const serialized = `event: push\ndata: ${JSON.stringify(perUserPayload)}\n\n`;
        try {
          res.write(serialized);
          delivered++;
        } catch {
          this.removeClient(uid, res, true);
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

    const fcmEnvelope = {
      title: FCM_ACTIVITY_TITLE,
      body: FCM_ACTIVITY_BODY,
      data: {
        pushId,
        eventType: "GROUP_ACTIVITY",
        title: FCM_ACTIVITY_TITLE,
        body: FCM_ACTIVITY_BODY,
      },
    };

    const placeholders = uniqueUserIds.map(() => "?").join(",");
    const tokenRows = this.db
      .prepare(
        `SELECT user_id, fcm_token
         FROM device_push_tokens
         WHERE user_id IN (${placeholders})`,
      )
      .all(...uniqueUserIds) as Array<{ user_id: number; fcm_token: string }>;

    const tokenToUserId = new Map<string, number>();
    const uniqueTokens: string[] = [];
    for (const row of tokenRows) {
      if (!tokenToUserId.has(row.fcm_token)) {
        uniqueTokens.push(row.fcm_token);
        tokenToUserId.set(row.fcm_token, Number(row.user_id));
      }
    }

    // 1. Dispatch FCM FIRST (chunked <=500 tokens/batch) so we know which users already received a native FCM push
    const fcmDeliveredUserIds = new Set<number>();
    let fcmSuccessCount = 0;
    const allInvalidTokens: string[] = [];
    const errorSummaries: string[] = [];

    if (this.sender && uniqueTokens.length > 0) {
      for (let offset = 0; offset < uniqueTokens.length; offset += FCM_MULTICAST_MAX_TOKENS) {
        const chunk = uniqueTokens.slice(offset, offset + FCM_MULTICAST_MAX_TOKENS);
        try {
          const chunkResult = await this.sender.sendEachForMulticast({
            tokens: chunk,
            ...fcmEnvelope,
          });
          fcmSuccessCount += chunkResult.successCount;
          allInvalidTokens.push(...chunkResult.invalidTokens);
          if (chunkResult.errorSummary) {
            errorSummaries.push(chunkResult.errorSummary);
          }

          const succeededList =
            chunkResult.succeededTokens ??
            (chunkResult.successCount > 0
              ? chunk.filter((t) => !chunkResult.invalidTokens.includes(t))
              : []);
          for (const okToken of succeededList) {
            const uid = tokenToUserId.get(okToken);
            if (uid !== undefined) {
              fcmDeliveredUserIds.add(uid);
            }
          }
        } catch (chunkErr) {
          const msg = chunkErr instanceof Error ? chunkErr.message : String(chunkErr);
          errorSummaries.push(msg);
        }
      }

      const uniqueInvalidTokens = Array.from(new Set(allInvalidTokens));
      if (uniqueInvalidTokens.length > 0) {
        const delStmt = this.db.prepare("DELETE FROM device_push_tokens WHERE fcm_token = ?");
        runInTransaction(this.db, () => {
          for (const bad of uniqueInvalidTokens) {
            delStmt.run(bad);
          }
        });
      }
    }

    const fcmErrorSummary = errorSummaries.slice(0, 3).join("; ");

    // 2. Broadcast over live SSE stream — skip system banner for users who already received FCM!
    const deliveredLiveStreams = this.broadcastToLiveStreams(
      uniqueUserIds,
      dataMap,
      fcmDeliveredUserIds,
    );

    const status: PushDispatchResult["status"] =
      fcmSuccessCount > 0 || deliveredLiveStreams > 0
        ? "SENT"
        : !this.sender
          ? "LOGGED_ONLY"
          : uniqueTokens.length === 0
            ? "NO_TOKENS"
            : "FAILED";

    const now = Date.now();
    const insertLog = this.db.prepare(
      `INSERT INTO push_notifications (user_id, group_id, event_type, title, body, delivery_status, error_message, created_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
    );
    runInTransaction(this.db, () => {
      for (const uid of uniqueUserIds) {
        insertLog.run(
          uid,
          payload.groupId,
          payload.eventType,
          payload.title,
          payload.body,
          status,
          fcmErrorSummary,
          now,
        );
      }
    });

    const detail =
      fcmSuccessCount > 0
        ? `Đã gửi FCM Remote Push tới ${fcmSuccessCount} thiết bị.`
        : deliveredLiveStreams > 0
          ? `Đã đẩy thông báo trực tiếp tới ${deliveredLiveStreams} thiết bị đang kết nối.`
          : !this.sender
            ? "Đã ghi nhật ký thông báo đẩy (chưa gắn Firebase Admin key trên server)."
            : uniqueTokens.length === 0
              ? "Người nhận chưa đăng ký thiết bị nhận Remote Push."
              : `Gửi FCM thất bại: ${fcmErrorSummary}`;

    console.log(
      `[PUSH] ${payload.eventType} | group=#${payload.groupId} | toUsers=[${uniqueUserIds.join(",")}] | FCM=${fcmSuccessCount}/${uniqueTokens.length} | SSE=${deliveredLiveStreams} | status=${status}${fcmErrorSummary ? ` | err=${fcmErrorSummary}` : ""}`,
    );

    return {
      pushId,
      status,
      targetedUsers: uniqueUserIds.length,
      deliveredTokens: fcmSuccessCount,
      deliveredLiveStreams,
      detail,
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
