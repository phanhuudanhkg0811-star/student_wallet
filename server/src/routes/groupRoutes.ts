import crypto from "node:crypto";
import { Router } from "express";
import { isSqliteUniqueConstraintError, runInTransaction, type WalletDb } from "../db.js";
import type { ServerConfig } from "../config.js";
import { SlidingWindowRateLimiter } from "../rateLimit.js";
import {
  createAuthMiddleware,
  generateInviteCode,
  type AuthenticatedRequest,
} from "../auth.js";
import type { EmailService } from "../emailService.js";
import type { PushService } from "../pushService.js";
import {
  createGroupQueries,
  decodeAndValidateHistoryCursor,
  parseHistoryModeQuery,
  parsePagedHistoryQuery,
  sendHistoryError,
  type GroupSummaryRow,
  type PagedHistoryMode,
} from "./groupQueries.js";
import {
  addExpenseSchema,
  addGuestMemberSchema,
  computeMutationFingerprint,
  createGroupSchema,
  extractClientMutationId,
  formatVnd,
  joinGroupSchema,
  normalizeInviteCode,
} from "./groupSchemas.js";
import { registerGroupSettlementRoutes } from "./groupSettlementRoutes.js";

const MAX_GUESTS_PER_GROUP = 50;

function dispatchPushWithTimeout(promise: Promise<unknown>, timeoutMs = 1500): Promise<void> {
  const safePromise = promise.then(
    () => undefined,
    (err) => {
      console.warn("[PUSH] Background dispatch failed:", err instanceof Error ? err.message : String(err));
    },
  );
  let timer: NodeJS.Timeout | undefined;
  const timeout = new Promise<void>((resolve) => {
    timer = setTimeout(resolve, timeoutMs);
    timer.unref?.();
  });
  return Promise.race([safePromise, timeout]).finally(() => {
    if (timer) clearTimeout(timer);
  });
}

export function createGroupRouter(
  db: WalletDb,
  config: ServerConfig,
  emailService: EmailService,
  pushService: PushService,
): Router {
  const router = Router();
  const requireAuth = createAuthMiddleware(config.jwtSecret, db);
  const emailLimiter = new SlidingWindowRateLimiter(5, 15 * 60 * 1000);
  const joinLimiter = new SlidingWindowRateLimiter(15, 15 * 60 * 1000);
  const remindLimiter = new SlidingWindowRateLimiter(5, 15 * 60 * 1000);
  const remindActorLimiter = new SlidingWindowRateLimiter(15, 15 * 60 * 1000);
  const queries = createGroupQueries(db);

  // List all linked groups for the authenticated user
  router.get("/groups", requireAuth, (req: AuthenticatedRequest, res) => {
    const userId = req.auth!.userId;
    const rows = db
      .prepare(
        `SELECT g.id, g.name, g.group_type, g.description, g.invite_code, g.creator_user_id, g.created_at
         FROM linked_groups g
         JOIN linked_group_members m ON m.group_id = g.id
         WHERE m.user_id = ?
         ORDER BY g.created_at DESC`,
      )
      .all(userId) as GroupSummaryRow[];

    const groups = queries.buildGroupSummaries(rows, userId);

    res.json({ groups });
  });

  // Create a new linked group and generate a unique invite code
  router.post("/groups", requireAuth, (req: AuthenticatedRequest, res) => {
    let historyMode: PagedHistoryMode;
    try {
      historyMode = parseHistoryModeQuery(req.query as Record<string, unknown>);
    } catch (err) {
      if (sendHistoryError(res, err)) return;
      throw err;
    }

    const parsed = createGroupSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({ error: parsed.error.issues[0]?.message || "Dữ liệu không hợp lệ." });
      return;
    }

    const userId = req.auth!.userId;
    const now = Date.now();
    let groupId: number | null = null;
    for (let attempt = 0; attempt < 5; attempt++) {
      const inviteCode = generateInviteCode();
      try {
        groupId = runInTransaction(db, () => {
          const insertRes = db
            .prepare(
              `INSERT INTO linked_groups (name, group_type, description, invite_code, creator_user_id, created_at)
               VALUES (?, ?, ?, ?, ?, ?)`,
            )
            .run(
              parsed.data.name,
              parsed.data.groupType,
              parsed.data.description,
              inviteCode,
              userId,
              now,
            );

          const createdGroupId = Number(insertRes.lastInsertRowid);
          db.prepare(
            `INSERT INTO linked_group_members (group_id, user_id, role, joined_at)
             VALUES (?, ?, 'ADMIN', ?)`,
          ).run(createdGroupId, userId, now);

          queries.appendAudit(
            createdGroupId,
            "GROUP_CREATED",
            userId,
            `Đã tạo nhóm liên kết "${parsed.data.name}" (mã mời ${inviteCode}).`,
            createdGroupId,
          );
          return createdGroupId;
        });
        break;
      } catch (err) {
        if (isSqliteUniqueConstraintError(err) && attempt < 4) {
          continue;
        }
        throw err;
      }
    }

    try {
      const detail = queries.buildGroupDetail(groupId!, userId, { mode: historyMode });
      res.status(201).json(detail);
    } catch (err) {
      if (sendHistoryError(res, err)) return;
      throw err;
    }
  });

  // Join an existing linked group via invite code or QR URI
  router.post("/groups/join", requireAuth, async (req: AuthenticatedRequest, res) => {
    let historyMode: PagedHistoryMode;
    try {
      historyMode = parseHistoryModeQuery(req.query as Record<string, unknown>);
    } catch (err) {
      if (sendHistoryError(res, err)) return;
      throw err;
    }

    const userId = req.auth!.userId;
    const joinRate = joinLimiter.consume(String(userId));
    if (!joinRate.allowed) {
      res.setHeader("Retry-After", String(joinRate.retryAfterSeconds));
      res.status(429).json({
        error: "Bạn đã thử mã mời quá nhiều lần. Vui lòng thử lại sau.",
      });
      return;
    }

    const parsed = joinGroupSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({ error: parsed.error.issues[0]?.message || "Mã mời không hợp lệ." });
      return;
    }

    const code = normalizeInviteCode(parsed.data.inviteCode);
    const group = db
      .prepare("SELECT id, name FROM linked_groups WHERE invite_code = ?")
      .get(code) as { id: number; name: string } | undefined;

    if (!group) {
      res.status(404).json({ error: `Không tìm thấy nhóm với mã mời "${code}".` });
      return;
    }

    const groupId = Number(group.id);
    let joinNotice: { existingMemberIds: number[]; displayName: string } | null = null;
    try {
      joinNotice = runInTransaction(db, () => {
        if (queries.assertMembership(groupId, userId)) {
          return null;
        }
        const existingMemberIds = (
          db
            .prepare(
              `SELECT u.id AS user_id FROM linked_group_members m
               JOIN users u ON u.id = m.user_id
               WHERE m.group_id = ? AND u.is_guest = 0`,
            )
            .all(groupId) as Array<{ user_id: number }>
        ).map((r) => Number(r.user_id));

        db.prepare(
          `INSERT INTO linked_group_members (group_id, user_id, role, joined_at)
           VALUES (?, ?, 'MEMBER', ?)`,
        ).run(groupId, userId, Date.now());

        const user = db
          .prepare("SELECT display_name FROM users WHERE id = ?")
          .get(userId) as { display_name: string } | undefined;
        const displayName = user?.display_name || "Thành viên";

        queries.appendAudit(
          groupId,
          "MEMBER_JOINED",
          userId,
          `${displayName} đã liên kết tài khoản vào nhóm qua mã ${code}.`,
          userId,
        );

        return { existingMemberIds, displayName };
      });
    } catch (err) {
      if (!isSqliteUniqueConstraintError(err)) {
        throw err;
      }
      joinNotice = null;
    }

    if (joinNotice && joinNotice.existingMemberIds.length > 0) {
      await dispatchPushWithTimeout(
        pushService.sendToUsers(joinNotice.existingMemberIds, {
          groupId,
          eventType: "MEMBER_JOINED",
          title: `${group.name} · Thành viên mới`,
          body: `${joinNotice.displayName} vừa liên kết vào nhóm.`,
        }),
      );
    }

    try {
      res.json(queries.buildGroupDetail(groupId, userId, { mode: historyMode }));
    } catch (err) {
      if (sendHistoryError(res, err)) return;
      throw err;
    }
  });

  // Add an Offline (Guest) member into a linked group — no app install or login required for them!
  router.post("/groups/:groupId/guests", requireAuth, async (req: AuthenticatedRequest, res) => {
    const groupId = Number(req.params.groupId);
    const actorUserId = req.auth!.userId;
    if (!Number.isInteger(groupId) || groupId <= 0 || !queries.assertMembership(groupId, actorUserId)) {
      res.status(403).json({ error: "Không có quyền truy cập nhóm này." });
      return;
    }

    let historyMode: PagedHistoryMode;
    try {
      historyMode = parseHistoryModeQuery(req.query as Record<string, unknown>);
    } catch (err) {
      if (sendHistoryError(res, err)) return;
      throw err;
    }

    const parsed = addGuestMemberSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({ error: parsed.error.issues[0]?.message || "Thông tin thành viên không hợp lệ." });
      return;
    }

    const guestCount = db
      .prepare(
        "SELECT COUNT(*) AS cnt FROM linked_group_members WHERE group_id = ? AND role = 'OFFLINE_GUEST'",
      )
      .get(groupId) as { cnt: number };
    if (Number(guestCount.cnt) >= MAX_GUESTS_PER_GROUP) {
      res.status(400).json({ error: `Nhóm đã đạt giới hạn tối đa ${MAX_GUESTS_PER_GROUP} thành viên Offline.` });
      return;
    }

    const now = Date.now();
    const internalEmail = `guest.${groupId}.${crypto.randomBytes(8).toString("hex")}@offline.local`;
    const unguessableHash = `!disabled!${crypto.randomBytes(24).toString("hex")}`;

    runInTransaction(db, () => {
      const userRes = db
        .prepare(
          `INSERT INTO users
           (email, password_hash, display_name, auth_provider, is_guest, contact_email, bank_bin, bank_name, account_number, account_name, created_at)
           VALUES (?, ?, ?, 'offline_guest', 1, ?, ?, ?, ?, ?, ?)`,
        )
        .run(
          internalEmail,
          unguessableHash,
          parsed.data.displayName,
          parsed.data.contactEmail,
          parsed.data.bankBin,
          parsed.data.bankName,
          parsed.data.accountNumber,
          parsed.data.accountName,
          now,
        );

      const guestUserId = Number(userRes.lastInsertRowid);
      db.prepare(
        `INSERT INTO linked_group_members (group_id, user_id, role, joined_at)
         VALUES (?, ?, 'OFFLINE_GUEST', ?)`,
      ).run(groupId, guestUserId, now);

      const actor = db
        .prepare("SELECT display_name FROM users WHERE id = ?")
        .get(actorUserId) as { display_name: string } | undefined;

      queries.appendAudit(
        groupId,
        "GUEST_MEMBER_ADDED",
        actorUserId,
        `${actor?.display_name || "Thành viên"} đã thêm thành viên Offline "${parsed.data.displayName}" vào nhóm.`,
        guestUserId,
      );
    });

    try {
      res.status(201).json(queries.buildGroupDetail(groupId, actorUserId, { mode: historyMode }));
    } catch (err) {
      if (sendHistoryError(res, err)) return;
      throw err;
    }
  });

  // Get full detail of a linked group
  router.get("/groups/:groupId", requireAuth, (req: AuthenticatedRequest, res) => {
    const groupId = Number(req.params.groupId);
    if (!Number.isInteger(groupId) || groupId <= 0) {
      res.status(400).json({ error: "ID nhóm không hợp lệ." });
      return;
    }
    if (!queries.assertMembership(groupId, req.auth!.userId)) {
      res.status(403).json({ error: "Bạn không phải thành viên của nhóm này." });
      return;
    }
    try {
      const parsedQuery = parsePagedHistoryQuery(req.query as Record<string, unknown>);
      const cursor =
        parsedQuery.mode === "paged" && parsedQuery.cursor
          ? decodeAndValidateHistoryCursor(parsedQuery.cursor, {
              groupId,
              userId: req.auth!.userId,
              collection: parsedQuery.collection!,
              revision: parsedQuery.revision!,
            })
          : undefined;
      const detail = queries.buildGroupDetail(groupId, req.auth!.userId, {
        mode: parsedQuery.mode,
        collection: parsedQuery.collection,
        cursor,
        revision: parsedQuery.revision,
        limit: parsedQuery.limit,
      });
      if (!detail) {
        res.status(404).json({ error: "Không tìm thấy nhóm." });
        return;
      }
      res.json(detail);
    } catch (err) {
      if (sendHistoryError(res, err)) return;
      throw err;
    }
  });

  // Add a shared expense to a linked group
  router.post("/groups/:groupId/expenses", requireAuth, async (req: AuthenticatedRequest, res) => {
    const groupId = Number(req.params.groupId);
    const userId = req.auth!.userId;
    if (!Number.isInteger(groupId) || groupId <= 0 || !queries.assertMembership(groupId, userId)) {
      res.status(403).json({ error: "Không có quyền truy cập nhóm này." });
      return;
    }

    let historyMode: PagedHistoryMode;
    try {
      historyMode = parseHistoryModeQuery(req.query as Record<string, unknown>);
    } catch (err) {
      if (sendHistoryError(res, err)) return;
      throw err;
    }

    const parsed = addExpenseSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({ error: parsed.error.issues[0]?.message || "Khoản chi không hợp lệ." });
      return;
    }

    const memberIds = (
      db
        .prepare("SELECT user_id FROM linked_group_members WHERE group_id = ? ORDER BY joined_at ASC")
        .all(groupId) as Array<{ user_id: number }>
    ).map((r) => Number(r.user_id));

    const payerId = parsed.data.payerUserId ?? userId;
    if (!memberIds.includes(payerId)) {
      res.status(400).json({ error: "Người trả tiền không thuộc nhóm." });
      return;
    }

    let finalSplits: Array<{ userId: number; shareAmount: number }> = [];
    if (parsed.data.splitMode === "FIXED") {
      if (!parsed.data.customSplits || parsed.data.customSplits.length === 0) {
        res.status(400).json({ error: "Chế độ chia cố định yêu cầu danh sách phần chia." });
        return;
      }
      if (new Set(parsed.data.customSplits.map((s) => s.userId)).size !== parsed.data.customSplits.length) {
        res.status(400).json({ error: "Danh sách chia tiền không được chứa thành viên trùng lặp." });
        return;
      }
      const sum = parsed.data.customSplits.reduce((acc, s) => acc + s.shareAmount, 0);
      if (sum !== parsed.data.totalAmount) {
        res.status(400).json({ error: "Tổng phần chia phải bằng đúng tổng số tiền khoản chi." });
        return;
      }
      if (parsed.data.customSplits.some((s) => !memberIds.includes(s.userId))) {
        res.status(400).json({ error: "Có thành viên không thuộc nhóm trong danh sách chia tiền." });
        return;
      }
      finalSplits = parsed.data.customSplits;
    } else {
      let participants: number[];
      if (parsed.data.participantUserIds && parsed.data.participantUserIds.length > 0) {
        const rawIds = parsed.data.participantUserIds;
        if (rawIds.some((id) => !memberIds.includes(id))) {
          res.status(400).json({ error: "Có thành viên không thuộc nhóm trong danh sách chia tiền." });
          return;
        }
        if (new Set(rawIds).size !== rawIds.length) {
          res.status(400).json({ error: "Danh sách thành viên tham gia không được trùng lặp." });
          return;
        }
        participants = rawIds;
      } else {
        participants = memberIds;
      }
      if (participants.length === 0) {
        res.status(400).json({ error: "Cần ít nhất 1 thành viên tham gia chia tiền." });
        return;
      }
      const base = Math.floor(parsed.data.totalAmount / participants.length);
      let remainder = parsed.data.totalAmount - base * participants.length;
      finalSplits = participants.map((uid) => {
        const extra = remainder > 0 ? 1 : 0;
        if (remainder > 0) remainder--;
        return { userId: uid, shareAmount: base + extra };
      });
    }

    const clientMutationId = extractClientMutationId(
      req.header("Idempotency-Key"),
      parsed.data.clientMutationId,
    );
    const mutationFingerprint = clientMutationId
      ? computeMutationFingerprint({
          route: "ADD_EXPENSE",
          actorUserId: userId,
          title: parsed.data.title,
          totalAmount: parsed.data.totalAmount,
          payerId,
          splitMode: parsed.data.splitMode,
          finalSplits,
          note: parsed.data.note,
        })
      : "";
    if (clientMutationId) {
      const existing = db
        .prepare(
          "SELECT id, client_mutation_fingerprint FROM linked_expenses WHERE group_id = ? AND client_mutation_id = ?",
        )
        .get(groupId, clientMutationId) as
        | { id: number; client_mutation_fingerprint: string }
        | undefined;
      if (existing) {
        if (
          existing.client_mutation_fingerprint &&
          existing.client_mutation_fingerprint !== mutationFingerprint
        ) {
          res.status(409).json({ error: "Idempotency key đã được dùng cho yêu cầu khác." });
          return;
        }
        try {
          res.status(200).json({
            ...queries.buildGroupDetail(groupId, userId, {
              mode: historyMode,
              wrapResponse: (d) => ({ ...(d as Record<string, unknown>), deduplicated: true }),
            }),
            deduplicated: true,
          });
        } catch (err) {
          if (sendHistoryError(res, err)) return;
          throw err;
        }
        return;
      }
    }

    const now = Date.now();
    let expenseId: number;
    try {
      expenseId = runInTransaction(db, () => {
        const expRes = db
          .prepare(
            `INSERT INTO linked_expenses (group_id, title, payer_user_id, total_amount, split_mode, note, created_by_user_id, created_at, client_mutation_id, client_mutation_fingerprint)
             VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
          )
          .run(
            groupId,
            parsed.data.title,
            payerId,
            parsed.data.totalAmount,
            parsed.data.splitMode,
            parsed.data.note,
            userId,
            now,
            clientMutationId,
            mutationFingerprint,
          );

        const createdExpenseId = Number(expRes.lastInsertRowid);
        const insertSplit = db.prepare(
          "INSERT INTO linked_expense_splits (expense_id, user_id, share_amount) VALUES (?, ?, ?)",
        );
        for (const s of finalSplits) {
          insertSplit.run(createdExpenseId, s.userId, s.shareAmount);
        }

        queries.appendAudit(
          groupId,
          "EXPENSE_ADDED",
          userId,
          `Thêm khoản chi "${parsed.data.title}" (${formatVnd(parsed.data.totalAmount)}) chia cho ${finalSplits.length} người.`,
          createdExpenseId,
        );
        return createdExpenseId;
      });
    } catch (err) {
      if (clientMutationId && isSqliteUniqueConstraintError(err)) {
        const existing = db
          .prepare(
            "SELECT id, client_mutation_fingerprint FROM linked_expenses WHERE group_id = ? AND client_mutation_id = ?",
          )
          .get(groupId, clientMutationId) as
          | { id: number; client_mutation_fingerprint: string }
          | undefined;
        if (
          existing?.client_mutation_fingerprint &&
          existing.client_mutation_fingerprint !== mutationFingerprint
        ) {
          res.status(409).json({ error: "Idempotency key đã được dùng cho yêu cầu khác." });
          return;
        }
        try {
          res.status(200).json({
            ...queries.buildGroupDetail(groupId, userId, {
              mode: historyMode,
              wrapResponse: (d) => ({ ...(d as Record<string, unknown>), deduplicated: true }),
            }),
            deduplicated: true,
          });
        } catch (err) {
          if (sendHistoryError(res, err)) return;
          throw err;
        }
        return;
      }
      throw err;
    }

    const actor = db
      .prepare("SELECT display_name FROM users WHERE id = ?")
      .get(userId) as { display_name: string } | undefined;
    const groupInfo = db
      .prepare("SELECT name FROM linked_groups WHERE id = ?")
      .get(groupId) as { name: string } | undefined;
    const onlineMemberIds = new Set(
      (
        db
          .prepare(
            `SELECT u.id FROM linked_group_members m
             JOIN users u ON u.id = m.user_id
             WHERE m.group_id = ? AND u.is_guest = 0`,
          )
          .all(groupId) as Array<{ id: number }>
      ).map((r) => Number(r.id)),
    );
    const notifyTargets = finalSplits
      .map((s) => s.userId)
      .filter((uid) => uid !== userId && onlineMemberIds.has(uid));
    if (notifyTargets.length > 0) {
      await dispatchPushWithTimeout(
        pushService.sendToUsers(notifyTargets, {
          groupId,
          eventType: "EXPENSE_ADDED",
          title: `${groupInfo?.name || "Nhóm liên kết"} · Khoản chi mới`,
          body: `${actor?.display_name || "Thành viên"} đã thêm "${parsed.data.title}" (${formatVnd(parsed.data.totalAmount)}).`,
          data: { expenseId: String(expenseId) },
        }),
      );
    }

    try {
      res.status(201).json(queries.buildGroupDetail(groupId, userId, { mode: historyMode }));
    } catch (err) {
      if (sendHistoryError(res, err)) return;
      throw err;
    }
  });

  registerGroupSettlementRoutes(router, {
    db,
    requireAuth,
    emailLimiter,
    remindLimiter,
    remindActorLimiter,
    emailService,
    pushService,
    queries,
  });

  return router;
}
