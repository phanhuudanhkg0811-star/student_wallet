import type { Router } from "express";
import { isSqliteUniqueConstraintError, runInTransaction, type WalletDb } from "../db.js";
import type { SlidingWindowRateLimiter } from "../rateLimit.js";
import {
  computeVerificationHash,
  createAuthMiddleware,
  type AuthenticatedRequest,
} from "../auth.js";
import type { EmailService } from "../emailService.js";
import type { PushService } from "../pushService.js";
import {
  parseHistoryModeQuery,
  sendHistoryError,
  type GroupQueries,
  type PagedHistoryMode,
} from "./groupQueries.js";
import {
  computeMutationFingerprint,
  extractClientMutationId,
  formatVnd,
  offlineConfirmSettlementSchema,
  offlineSettlementEmailSchema,
  rejectSettlementSchema,
  remindPaymentSchema,
  sanitizeMemoText,
  submitSettlementSchema,
} from "./groupSchemas.js";

export interface GroupSettlementRouteDeps {
  db: WalletDb;
  requireAuth: ReturnType<typeof createAuthMiddleware>;
  emailLimiter: SlidingWindowRateLimiter;
  remindLimiter: SlidingWindowRateLimiter;
  remindActorLimiter: SlidingWindowRateLimiter;
  emailService: EmailService;
  pushService: PushService;
  queries: GroupQueries;
}

export function registerGroupSettlementRoutes(
  router: Router,
  deps: GroupSettlementRouteDeps,
): void {
  const {
    db,
    requireAuth,
    emailLimiter,
    remindLimiter,
    remindActorLimiter,
    emailService,
    pushService,
    queries,
  } = deps;

  // Creditor sends a 1-tap Remote Push payment reminder to an Online debtor in the group
  router.post("/groups/:groupId/remind", requireAuth, async (req: AuthenticatedRequest, res) => {
    const groupId = Number(req.params.groupId);
    const actorUserId = req.auth!.userId;
    if (!Number.isInteger(groupId) || groupId <= 0 || !queries.assertMembership(groupId, actorUserId)) {
      res.status(403).json({ error: "Không có quyền truy cập nhóm này." });
      return;
    }

    const parsed = remindPaymentSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({ error: parsed.error.issues[0]?.message || "Thông tin nhắc thanh toán không hợp lệ." });
      return;
    }

    const { toUserId, amount, message } = parsed.data;
    if (toUserId === actorUserId) {
      res.status(400).json({ error: "Không thể tự nhắc chính mình." });
      return;
    }
    if (!queries.assertMembership(groupId, toUserId)) {
      res.status(400).json({ error: "Thành viên này không thuộc nhóm." });
      return;
    }

    const targetUser = db
      .prepare("SELECT display_name, is_guest FROM users WHERE id = ?")
      .get(toUserId) as { display_name: string; is_guest: number } | undefined;
    if (!targetUser) {
      res.status(404).json({ error: "Không tìm thấy thành viên." });
      return;
    }
    if (Number(targetUser.is_guest) === 1) {
      res.status(400).json({
        error: "Thành viên Offline không dùng app — vui lòng mở VietQR xác nhận tại chỗ.",
      });
      return;
    }

    const netBalances = queries.computeGroupNetBalances(groupId);
    const actorNetBalance = netBalances.get(actorUserId) ?? 0;
    const targetNetBalance = netBalances.get(toUserId) ?? 0;
    if (actorNetBalance <= 0 || targetNetBalance >= 0) {
      res.status(400).json({
        error: "Chỉ chủ nợ đang có số dư dương mới được gửi nhắc tới thành viên đang nợ.",
      });
      return;
    }
    const maxRemindAmount = Math.min(actorNetBalance, -targetNetBalance);
    if (amount > maxRemindAmount) {
      res.status(400).json({
        error: `Số tiền nhắc vượt quá công nợ hợp lệ tối đa (${formatVnd(maxRemindAmount)}).`,
      });
      return;
    }

    const pairRate = remindLimiter.consume(`remind:${actorUserId}:${groupId}:${toUserId}`);
    if (!pairRate.allowed) {
      res.setHeader("Retry-After", String(pairRate.retryAfterSeconds));
      res.status(429).json({
        error: "Bạn đã nhắc thành viên này quá nhiều lần. Vui lòng thử lại sau.",
      });
      return;
    }
    const actorRate = remindActorLimiter.consume(`remind-actor:${actorUserId}`);
    if (!actorRate.allowed) {
      res.setHeader("Retry-After", String(actorRate.retryAfterSeconds));
      res.status(429).json({
        error: "Bạn đã gửi quá nhiều lời nhắc thanh toán. Vui lòng thử lại sau.",
      });
      return;
    }

    const actor = db
      .prepare("SELECT display_name FROM users WHERE id = ?")
      .get(actorUserId) as { display_name: string };
    const group = db
      .prepare("SELECT name FROM linked_groups WHERE id = ?")
      .get(groupId) as { name: string };

    const pushBody = message
      ? `${actor.display_name} nhắc bạn tất toán ${formatVnd(amount)}: ${message}`
      : `${actor.display_name} yêu cầu bạn thanh toán ${formatVnd(amount)}. Chạm để mở VietQR tất toán.`;

    const pushNotice = await pushService.sendToUsers([toUserId], {
      groupId,
      eventType: "PAYMENT_REMINDER",
      title: `${group.name} · Nhắc thanh toán`,
      body: pushBody,
      data: {
        amount: String(amount),
        fromUserId: String(actorUserId),
      },
    });

    queries.appendAudit(
      groupId,
      "PAYMENT_REMINDER_SENT",
      actorUserId,
      `${actor.display_name} đã gửi thông báo nhắc ${targetUser.display_name} thanh toán ${formatVnd(amount)}.`,
      toUserId,
    );

    res.json({
      ok: pushNotice.status === "SENT",
      pushNotice,
    });
  });

  // Payer submits a settlement transfer (with optional VietQR memo, receipt image, transaction ref & Gmail notify)
  router.post("/groups/:groupId/settlements", requireAuth, async (req: AuthenticatedRequest, res) => {
    const groupId = Number(req.params.groupId);
    const fromUserId = req.auth!.userId;
    if (!Number.isInteger(groupId) || groupId <= 0 || !queries.assertMembership(groupId, fromUserId)) {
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

    const parsed = submitSettlementSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({ error: parsed.error.issues[0]?.message || "Thông tin tất toán không hợp lệ." });
      return;
    }

    const { toUserId, amount, transactionRef, note, proofImageBase64, notifyEmail } = parsed.data;
    if (toUserId === fromUserId) {
      res.status(400).json({ error: "Không thể tự tất toán cho chính mình." });
      return;
    }
    if (!queries.assertMembership(groupId, toUserId)) {
      res.status(400).json({ error: "Người nhận không thuộc nhóm này." });
      return;
    }

    const fromUser = db
      .prepare("SELECT display_name, email FROM users WHERE id = ?")
      .get(fromUserId) as { display_name: string; email: string };
    const toUser = db
      .prepare("SELECT display_name, email, is_guest FROM users WHERE id = ?")
      .get(toUserId) as { display_name: string; email: string; is_guest: number } | undefined;
    if (!toUser || Number(toUser.is_guest) === 1) {
      res.status(400).json({
        error: "Thành viên Offline không thể xác nhận 2 chiều — vui lòng dùng xác nhận tất toán tại chỗ.",
      });
      return;
    }
    const group = db
      .prepare("SELECT name FROM linked_groups WHERE id = ?")
      .get(groupId) as { name: string };

    const submittedAt = Date.now();
    const transferMemo =
      parsed.data.transferMemo?.trim() ||
      `SW G${groupId} ${sanitizeMemoText(fromUser.display_name).slice(0, 10)}`.trim();

    const verificationHash = computeVerificationHash({
      stage: "SUBMITTED",
      groupId,
      fromUserId,
      toUserId,
      amount,
      submittedAt,
      transactionRef,
    });

    const clientMutationId = extractClientMutationId(
      req.header("Idempotency-Key"),
      parsed.data.clientMutationId,
    );
    const mutationFingerprint = clientMutationId
      ? computeMutationFingerprint({
          route: "SUBMIT_SETTLEMENT",
          actorUserId: fromUserId,
          toUserId,
          amount,
          transferMemo: parsed.data.transferMemo?.trim() ?? "",
          transactionRef,
          note,
          notifyEmail,
          proofLength: proofImageBase64.length,
        })
      : "";
    if (clientMutationId) {
      const existing = db
        .prepare(
          "SELECT id, verification_hash, client_mutation_fingerprint FROM linked_settlements WHERE group_id = ? AND client_mutation_id = ?",
        )
        .get(groupId, clientMutationId) as
        | { id: number; verification_hash: string; client_mutation_fingerprint: string }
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
          const settlementId = Number(existing.id);
          const detail = queries.buildGroupDetail(groupId, fromUserId, {
            mode: historyMode,
            wrapResponse: (d) => ({
              settlementId,
              verificationHash: existing.verification_hash,
              pushNotice: null,
              detail: d,
              deduplicated: true,
            }),
          });
          res.status(200).json({
            settlementId,
            verificationHash: existing.verification_hash,
            pushNotice: null,
            detail,
            deduplicated: true,
          });
        } catch (err) {
          if (sendHistoryError(res, err)) return;
          throw err;
        }
        return;
      }
    }

    let settlementId: number;
    try {
      settlementId = runInTransaction(db, () => {
        const stRes = db
          .prepare(
            `INSERT INTO linked_settlements
             (group_id, from_user_id, to_user_id, amount, transfer_memo, transaction_ref, note,
              proof_image_base64, has_proof, status, submitted_at, verification_hash, notify_email, client_mutation_id, client_mutation_fingerprint)
             VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING_CONFIRMATION', ?, ?, ?, ?, ?)`,
          )
          .run(
            groupId,
            fromUserId,
            toUserId,
            amount,
            transferMemo,
            transactionRef,
            note,
            proofImageBase64,
            proofImageBase64 ? 1 : 0,
            submittedAt,
            verificationHash,
            notifyEmail,
            clientMutationId,
            mutationFingerprint,
          );

        const createdSettlementId = Number(stRes.lastInsertRowid);
        queries.appendAudit(
          groupId,
          "SETTLEMENT_SUBMITTED",
          fromUserId,
          `${fromUser.display_name} báo đã chuyển ${formatVnd(amount)} cho ${toUser.display_name} (chờ xác nhận).`,
          createdSettlementId,
          verificationHash,
        );
        return createdSettlementId;
      });
    } catch (err) {
      if (clientMutationId && isSqliteUniqueConstraintError(err)) {
        const existing = db
          .prepare(
            "SELECT id, verification_hash, client_mutation_fingerprint FROM linked_settlements WHERE group_id = ? AND client_mutation_id = ?",
          )
          .get(groupId, clientMutationId) as {
          id: number;
          verification_hash: string;
          client_mutation_fingerprint: string;
        };
        if (
          existing.client_mutation_fingerprint &&
          existing.client_mutation_fingerprint !== mutationFingerprint
        ) {
          res.status(409).json({ error: "Idempotency key đã được dùng cho yêu cầu khác." });
          return;
        }
        try {
          const existingSettlementId = Number(existing.id);
          const detail = queries.buildGroupDetail(groupId, fromUserId, {
            mode: historyMode,
            wrapResponse: (d) => ({
              settlementId: existingSettlementId,
              verificationHash: existing.verification_hash,
              pushNotice: null,
              detail: d,
              deduplicated: true,
            }),
          });
          res.status(200).json({
            settlementId: existingSettlementId,
            verificationHash: existing.verification_hash,
            pushNotice: null,
            detail,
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

    const pushNotice = await pushService.sendToUsers([toUserId], {
      groupId,
      eventType: "SETTLEMENT_SUBMITTED",
      title: `${group.name} · Có khoản chuyển cần duyệt`,
      body: `${fromUser.display_name} báo đã chuyển ${formatVnd(amount)}. Chạm để xem biên lai & xác nhận.`,
      data: {
        settlementId: String(settlementId),
        verificationHash,
      },
    });

    try {
      const detail = queries.buildGroupDetail(groupId, fromUserId, {
        mode: historyMode,
        wrapResponse: (d) => ({
          settlementId,
          verificationHash,
          pushNotice,
          detail: d,
        }),
      });
      res.status(201).json({
        settlementId,
        verificationHash,
        pushNotice,
        detail,
      });
    } catch (err) {
      if (sendHistoryError(res, err)) return;
      throw err;
    }
  });

  // Recipient confirms receiving the transfer -> locks status CONFIRMED + seals SHA-256 verification proof
  router.post(
    "/groups/:groupId/settlements/:settlementId/confirm",
    requireAuth,
    async (req: AuthenticatedRequest, res) => {
      const groupId = Number(req.params.groupId);
      const settlementId = Number(req.params.settlementId);
      const userId = req.auth!.userId;
      if (!queries.assertMembership(groupId, userId)) {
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

      const st = db
        .prepare(
          `SELECT id, from_user_id, to_user_id, amount, transfer_memo, transaction_ref, status, submitted_at, notify_email
           FROM linked_settlements WHERE id = ? AND group_id = ?`,
        )
        .get(settlementId, groupId) as
        | {
            id: number;
            from_user_id: number;
            to_user_id: number;
            amount: number;
            transfer_memo: string;
            transaction_ref: string;
            status: string;
            submitted_at: number;
            notify_email: string;
          }
        | undefined;

      if (!st) {
        res.status(404).json({ error: "Không tìm thấy lệnh tất toán." });
        return;
      }
      if (Number(st.to_user_id) !== userId) {
        res.status(403).json({ error: "Chỉ người nhận tiền mới có quyền xác nhận lệnh này." });
        return;
      }
      if (st.status !== "PENDING_CONFIRMATION") {
        res.status(409).json({ error: "Lệnh tất toán này đã được xử lý trước đó." });
        return;
      }

      const confirmedAt = Date.now();
      const sealedHash = computeVerificationHash({
        stage: "CONFIRMED",
        groupId,
        settlementId,
        fromUserId: Number(st.from_user_id),
        toUserId: Number(st.to_user_id),
        amount: Number(st.amount),
        submittedAt: Number(st.submitted_at),
        confirmedAt,
        transactionRef: st.transaction_ref,
      });

      const fromUser = db
        .prepare("SELECT display_name, email FROM users WHERE id = ?")
        .get(st.from_user_id) as { display_name: string; email: string };
      const toUser = db
        .prepare("SELECT display_name, email FROM users WHERE id = ?")
        .get(st.to_user_id) as { display_name: string; email: string };
      const group = db
        .prepare("SELECT name FROM linked_groups WHERE id = ?")
        .get(groupId) as { name: string };

      const confirmed = runInTransaction(db, () => {
        const updateRes = db
          .prepare(
            `UPDATE linked_settlements
             SET status = 'CONFIRMED', confirmed_at = ?, verification_hash = ?
             WHERE id = ? AND group_id = ? AND status = 'PENDING_CONFIRMATION'`,
          )
          .run(confirmedAt, sealedHash, settlementId, groupId);
        if (Number(updateRes.changes) === 0) {
          return false;
        }
        queries.appendAudit(
          groupId,
          "SETTLEMENT_CONFIRMED",
          userId,
          `${toUser.display_name} đã xác nhận nhận ${formatVnd(Number(st.amount))} từ ${fromUser.display_name}.`,
          settlementId,
          sealedHash,
        );
        return true;
      });

      if (!confirmed) {
        res.status(409).json({ error: "Lệnh tất toán này đã được xử lý trước đó." });
        return;
      }

      const pushNotice = await pushService.sendToUsers([Number(st.from_user_id)], {
        groupId,
        eventType: "SETTLEMENT_CONFIRMED",
        title: `${group.name} · Đã xác nhận tất toán`,
        body: `${toUser.display_name} đã xác nhận nhận đủ ${formatVnd(Number(st.amount))} (Mã #${sealedHash}).`,
        data: {
          settlementId: String(settlementId),
          verificationHash: sealedHash,
        },
      });

      try {
        const detail = queries.buildGroupDetail(groupId, userId, {
          mode: historyMode,
          wrapResponse: (d) => ({
            settlementId,
            status: "CONFIRMED",
            verificationHash: sealedHash,
            pushNotice,
            detail: d,
          }),
        });
        res.json({
          settlementId,
          status: "CONFIRMED",
          verificationHash: sealedHash,
          pushNotice,
          detail,
        });
      } catch (err) {
        if (sendHistoryError(res, err)) return;
        throw err;
      }
    },
  );

  // Recipient rejects a pending settlement (e.g., transfer not received yet)
  router.post(
    "/groups/:groupId/settlements/:settlementId/reject",
    requireAuth,
    async (req: AuthenticatedRequest, res) => {
      const groupId = Number(req.params.groupId);
      const settlementId = Number(req.params.settlementId);
      const userId = req.auth!.userId;
      if (!queries.assertMembership(groupId, userId)) {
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

      const parsed = rejectSettlementSchema.safeParse(req.body);
      if (!parsed.success) {
        res.status(400).json({ error: parsed.error.issues[0]?.message || "Vui lòng nhập lý do." });
        return;
      }

      const st = db
        .prepare("SELECT id, from_user_id, to_user_id, amount, status FROM linked_settlements WHERE id = ? AND group_id = ?")
        .get(settlementId, groupId) as
        | { id: number; from_user_id: number; to_user_id: number; amount: number; status: string }
        | undefined;

      if (!st) {
        res.status(404).json({ error: "Không tìm thấy lệnh tất toán." });
        return;
      }
      if (Number(st.to_user_id) !== userId) {
        res.status(403).json({ error: "Chỉ người nhận mới có quyền từ chối lệnh này." });
        return;
      }
      if (st.status !== "PENDING_CONFIRMATION") {
        res.status(409).json({ error: "Lệnh tất toán này đã được xử lý trước đó." });
        return;
      }

      const now = Date.now();
      const rejected = runInTransaction(db, () => {
        const updateRes = db
          .prepare(
            `UPDATE linked_settlements
             SET status = 'REJECTED', rejected_at = ?, reject_reason = ?
             WHERE id = ? AND group_id = ? AND status = 'PENDING_CONFIRMATION'`,
          )
          .run(now, parsed.data.reason, settlementId, groupId);
        if (Number(updateRes.changes) === 0) {
          return false;
        }
        queries.appendAudit(
          groupId,
          "SETTLEMENT_REJECTED",
          userId,
          `Từ chối xác nhận lệnh ${formatVnd(Number(st.amount))}: ${parsed.data.reason}`,
          settlementId,
        );
        return true;
      });

      if (!rejected) {
        res.status(409).json({ error: "Lệnh tất toán này đã được xử lý trước đó." });
        return;
      }

      const toUser = db
        .prepare("SELECT display_name FROM users WHERE id = ?")
        .get(st.to_user_id) as { display_name: string } | undefined;
      const groupInfo = db
        .prepare("SELECT name FROM linked_groups WHERE id = ?")
        .get(groupId) as { name: string } | undefined;

      const pushNotice = await pushService.sendToUsers([Number(st.from_user_id)], {
        groupId,
        eventType: "SETTLEMENT_REJECTED",
        title: `${groupInfo?.name || "Nhóm liên kết"} · Lệnh tất toán bị từ chối`,
        body: `${toUser?.display_name || "Người nhận"} từ chối lệnh ${formatVnd(Number(st.amount))}: ${parsed.data.reason}`,
        data: { settlementId: String(settlementId) },
      });

      try {
        const detail = queries.buildGroupDetail(groupId, userId, {
          mode: historyMode,
          wrapResponse: (d) => ({
            settlementId,
            status: "REJECTED",
            pushNotice,
            detail: d,
          }),
        });
        res.json({
          settlementId,
          status: "REJECTED",
          pushNotice,
          detail,
        });
      } catch (err) {
        if (sendHistoryError(res, err)) return;
        throw err;
      }
    },
  );

  // Instant on-the-spot confirmation for a settlement involving an Offline (Guest) member + optional Gmail receipt!
  router.post(
    "/groups/:groupId/settlements/offline-confirm",
    requireAuth,
    async (req: AuthenticatedRequest, res) => {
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

      const parsed = offlineConfirmSettlementSchema.safeParse(req.body);
      if (!parsed.success) {
        res.status(400).json({ error: parsed.error.issues[0]?.message || "Thông tin tất toán không hợp lệ." });
        return;
      }

      const { fromUserId, toUserId, amount, transactionRef, note, proofImageBase64, notifyEmail } = parsed.data;
      if (fromUserId === toUserId) {
        res.status(400).json({ error: "Người trả và người nhận phải khác nhau." });
        return;
      }
      if (!queries.assertMembership(groupId, fromUserId) || !queries.assertMembership(groupId, toUserId)) {
        res.status(400).json({ error: "Thành viên không thuộc nhóm này." });
        return;
      }

      const actorMembership = db
        .prepare("SELECT role FROM linked_group_members WHERE group_id = ? AND user_id = ?")
        .get(groupId, actorUserId) as { role: string } | undefined;
      const actorRole = actorMembership?.role || "MEMBER";
      if (actorUserId !== fromUserId && actorUserId !== toUserId && actorRole !== "ADMIN") {
        res.status(403).json({
          error: "Chỉ thành viên liên quan hoặc quản trị nhóm mới có quyền xác nhận tất toán tại chỗ.",
        });
        return;
      }

      const fromUser = db
        .prepare("SELECT display_name, is_guest, contact_email FROM users WHERE id = ?")
        .get(fromUserId) as { display_name: string; is_guest: number; contact_email: string };
      const toUser = db
        .prepare("SELECT display_name, is_guest, contact_email FROM users WHERE id = ?")
        .get(toUserId) as { display_name: string; is_guest: number; contact_email: string };

      const involvesGuest = Number(fromUser.is_guest) === 1 || Number(toUser.is_guest) === 1;
      if (!involvesGuest) {
        res.status(400).json({
          error: "Cả 2 người đều là thành viên Online — vui lòng dùng luồng xác nhận 2 chiều.",
        });
        return;
      }

      const guestContactEmail =
        (Number(fromUser.is_guest) === 1 ? fromUser.contact_email : toUser.contact_email) || "";
      if (
        notifyEmail &&
        notifyEmail.toLowerCase() !== guestContactEmail.toLowerCase() &&
        actorRole !== "ADMIN"
      ) {
        res.status(403).json({
          error: "Chỉ quản trị nhóm mới được gửi biên nhận tới email khác email đã lưu của khách.",
        });
        return;
      }

      const actor = db
        .prepare("SELECT display_name FROM users WHERE id = ?")
        .get(actorUserId) as { display_name: string };
      const group = db
        .prepare("SELECT name FROM linked_groups WHERE id = ?")
        .get(groupId) as { name: string };

      const now = Date.now();
      const transferMemo =
        parsed.data.transferMemo?.trim() ||
        `SW G${groupId} ${sanitizeMemoText(fromUser.display_name).slice(0, 10)}`.trim();

      const resolvedEmail = notifyEmail || guestContactEmail;
      const clientMutationId = extractClientMutationId(
        req.header("Idempotency-Key"),
        parsed.data.clientMutationId,
      );
      const mutationFingerprint = clientMutationId
        ? computeMutationFingerprint({
            route: "OFFLINE_CONFIRM_SETTLEMENT",
            actorUserId,
            fromUserId,
            toUserId,
            amount,
            transferMemo: parsed.data.transferMemo?.trim() ?? "",
            transactionRef,
            note,
            notifyEmail: resolvedEmail,
            proofLength: proofImageBase64.length,
          })
        : "";
      if (clientMutationId) {
        const existing = db
          .prepare(
            "SELECT id, verification_hash, client_mutation_fingerprint FROM linked_settlements WHERE group_id = ? AND client_mutation_id = ?",
          )
          .get(groupId, clientMutationId) as
          | { id: number; verification_hash: string; client_mutation_fingerprint: string }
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
            const existingSettlementId = Number(existing.id);
            const detail = queries.buildGroupDetail(groupId, actorUserId, {
              mode: historyMode,
              wrapResponse: (d) => ({
                settlementId: existingSettlementId,
                verificationHash: existing.verification_hash,
                emailNotice: null,
                pushNotice: null,
                detail: d,
                deduplicated: true,
              }),
            });
            res.status(200).json({
              settlementId: existingSettlementId,
              verificationHash: existing.verification_hash,
              emailNotice: null,
              pushNotice: null,
              detail,
              deduplicated: true,
            });
          } catch (err) {
            if (sendHistoryError(res, err)) return;
            throw err;
          }
          return;
        }
      }

      if (resolvedEmail) {
        const emailRate = emailLimiter.consume(String(actorUserId));
        if (!emailRate.allowed) {
          res.setHeader("Retry-After", String(emailRate.retryAfterSeconds));
          res.status(429).json({
            error: "Bạn đã gửi quá nhiều email biên nhận. Vui lòng thử lại sau 15 phút.",
          });
          return;
        }
      }

      const sealedHash = computeVerificationHash({
        stage: "OFFLINE_GUEST_CONFIRMED",
        groupId,
        actorUserId,
        fromUserId,
        toUserId,
        amount,
        confirmedAt: now,
        transactionRef,
      });

      let settlementId: number;
      try {
        settlementId = runInTransaction(db, () => {
          const stRes = db
            .prepare(
              `INSERT INTO linked_settlements
               (group_id, from_user_id, to_user_id, amount, transfer_memo, transaction_ref, note,
                proof_image_base64, has_proof, status, submitted_at, confirmed_at, verification_hash, notify_email, client_mutation_id, client_mutation_fingerprint)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'CONFIRMED', ?, ?, ?, ?, ?, ?)`,
            )
            .run(
              groupId,
              fromUserId,
              toUserId,
              amount,
              transferMemo,
              transactionRef,
              note,
              proofImageBase64,
              proofImageBase64 ? 1 : 0,
              now,
              now,
              sealedHash,
              resolvedEmail,
              clientMutationId,
              mutationFingerprint,
            );

          const createdSettlementId = Number(stRes.lastInsertRowid);
          queries.appendAudit(
            groupId,
            "OFFLINE_SETTLEMENT_CONFIRMED",
            actorUserId,
            `${actor.display_name} xác nhận tất toán tại chỗ ${formatVnd(amount)} (${fromUser.display_name} → ${toUser.display_name}).`,
            createdSettlementId,
            sealedHash,
          );
          return createdSettlementId;
        });
      } catch (err) {
        if (clientMutationId && isSqliteUniqueConstraintError(err)) {
          const existing = db
            .prepare(
              "SELECT id, verification_hash, client_mutation_fingerprint FROM linked_settlements WHERE group_id = ? AND client_mutation_id = ?",
            )
            .get(groupId, clientMutationId) as {
            id: number;
            verification_hash: string;
            client_mutation_fingerprint: string;
          };
          if (
            existing.client_mutation_fingerprint &&
            existing.client_mutation_fingerprint !== mutationFingerprint
          ) {
            res.status(409).json({ error: "Idempotency key đã được dùng cho yêu cầu khác." });
            return;
          }
          try {
            const existingSettlementId = Number(existing.id);
            const detail = queries.buildGroupDetail(groupId, actorUserId, {
              mode: historyMode,
              wrapResponse: (d) => ({
                settlementId: existingSettlementId,
                verificationHash: existing.verification_hash,
                emailNotice: null,
                pushNotice: null,
                detail: d,
                deduplicated: true,
              }),
            });
            res.status(200).json({
              settlementId: existingSettlementId,
              verificationHash: existing.verification_hash,
              emailNotice: null,
              pushNotice: null,
              detail,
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

      let emailNotice = null;
      if (resolvedEmail) {
        emailNotice = await emailService.sendSettlementNotice({
          to: resolvedEmail,
          subject: `[Student Wallet] Biên nhận tất toán ${formatVnd(amount)} — ${group.name}`,
          bodyText: [
            `Biên nhận xác nhận tất toán tại chỗ từ nhóm "${group.name}":`,
            `- Người chuyển: ${fromUser.display_name}`,
            `- Người nhận: ${toUser.display_name}`,
            `- Số tiền: ${formatVnd(amount)}`,
            `- Xác nhận bởi: ${actor.display_name}`,
            `- Nội dung CK: ${transferMemo}`,
            transactionRef ? `- Mã giao dịch: ${transactionRef}` : null,
            note ? `- Ghi chú: ${note}` : null,
            `- Thời gian: ${new Date(now).toISOString()}`,
            `- Mã kiểm chứng (SHA-256): ${sealedHash}`,
          ]
            .filter(Boolean)
            .join("\n"),
        });
      }

      // Notify other Online members in the group via Remote Push
      const otherOnlineIds = (
        db
          .prepare(
            `SELECT u.id FROM linked_group_members m
             JOIN users u ON u.id = m.user_id
             WHERE m.group_id = ? AND u.is_guest = 0 AND u.id <> ?`,
          )
          .all(groupId, actorUserId) as Array<{ id: number }>
      ).map((r) => Number(r.id));

      const pushNotice =
        otherOnlineIds.length > 0
          ? await pushService.sendToUsers(otherOnlineIds, {
              groupId,
              eventType: "OFFLINE_SETTLEMENT_CONFIRMED",
              title: `${group.name} · Xác nhận tất toán tại chỗ`,
              body: `${actor.display_name} xác nhận ${fromUser.display_name} → ${toUser.display_name} (${formatVnd(amount)}).`,
              data: {
                settlementId: String(settlementId),
                verificationHash: sealedHash,
              },
            })
          : null;

      try {
        const detail = queries.buildGroupDetail(groupId, actorUserId, {
          mode: historyMode,
          wrapResponse: (d) => ({
            settlementId,
            status: "CONFIRMED",
            verificationHash: sealedHash,
            emailNotice,
            pushNotice,
            detail: d,
          }),
        });
        res.status(201).json({
          settlementId,
          status: "CONFIRMED",
          verificationHash: sealedHash,
          emailNotice,
          pushNotice,
          detail,
        });
      } catch (err) {
        if (sendHistoryError(res, err)) return;
        throw err;
      }
    },
  );

  // Fetch receipt proof image & verification details for any linked member in the group
  router.get(
    "/groups/:groupId/settlements/:settlementId/proof",
    requireAuth,
    (req: AuthenticatedRequest, res) => {
      const groupId = Number(req.params.groupId);
      const settlementId = Number(req.params.settlementId);
      if (!queries.assertMembership(groupId, req.auth!.userId)) {
        res.status(403).json({ error: "Không có quyền truy cập nhóm này." });
        return;
      }

      const row = db
        .prepare(
          `SELECT id, amount, transfer_memo, transaction_ref, note, proof_image_base64,
                  status, submitted_at, confirmed_at, rejected_at, reject_reason, verification_hash
           FROM linked_settlements WHERE id = ? AND group_id = ?`,
        )
        .get(settlementId, groupId) as
        | {
            id: number;
            amount: number;
            transfer_memo: string;
            transaction_ref: string;
            note: string;
            proof_image_base64: string;
            status: string;
            submitted_at: number;
            confirmed_at: number | null;
            rejected_at: number | null;
            reject_reason: string;
            verification_hash: string;
          }
        | undefined;

      if (!row) {
        res.status(404).json({ error: "Không tìm thấy biên lai tất toán." });
        return;
      }

      res.json({
        id: Number(row.id),
        amount: Number(row.amount),
        transferMemo: row.transfer_memo,
        transactionRef: row.transaction_ref,
        note: row.note,
        proofImageBase64: row.proof_image_base64,
        status: row.status,
        submittedAt: Number(row.submitted_at),
        confirmedAt: row.confirmed_at ? Number(row.confirmed_at) : null,
        rejectedAt: row.rejected_at ? Number(row.rejected_at) : null,
        rejectReason: row.reject_reason,
        verificationHash: row.verification_hash,
      });
    },
  );

  // Optional Gmail notification endpoint for offline / unlinked settlements (authenticated + rate-limited)
  router.post(
    "/notifications/settlement-email",
    requireAuth,
    async (req: AuthenticatedRequest, res) => {
      const parsed = offlineSettlementEmailSchema.safeParse(req.body);
      if (!parsed.success) {
        res.status(400).json({ error: parsed.error.issues[0]?.message || "Thông tin gửi Gmail không hợp lệ." });
        return;
      }

      const userId = req.auth!.userId;
      const callerEmail = req.auth!.email.trim().toLowerCase();
      const normalizedRecipient = parsed.data.recipientEmail.trim().toLowerCase();
      const allowedRecipient =
        normalizedRecipient === callerEmail ||
        Boolean(
          db
            .prepare(
              `SELECT 1
               FROM linked_group_members m1
               JOIN linked_group_members m2 ON m1.group_id = m2.group_id
               JOIN users u ON u.id = m2.user_id
               WHERE m1.user_id = ?
                 AND (LOWER(u.email) = ? OR (u.contact_email <> '' AND LOWER(u.contact_email) = ?))
               LIMIT 1`,
            )
            .get(userId, normalizedRecipient, normalizedRecipient),
        );
      if (!allowedRecipient) {
        res.status(403).json({
          error:
            "Chỉ hỗ trợ gửi biên nhận qua server tới email của bạn hoặc thành viên trong cùng nhóm liên kết. Hãy dùng ứng dụng Gmail trên máy cho người nhận ngoài nhóm.",
        });
        return;
      }

      const emailRate = emailLimiter.consume(String(userId));
      if (!emailRate.allowed) {
        res.setHeader("Retry-After", String(emailRate.retryAfterSeconds));
        res.status(429).json({
          error: "Bạn đã gửi quá nhiều email biên nhận. Vui lòng thử lại sau 15 phút.",
        });
        return;
      }

      const { groupName, fromName, toName, amount, currency, note } = parsed.data;
      const safeGroupName = groupName.replace(/[\r\n]+/g, " ").trim();
      const safeFromName = fromName.replace(/[\r\n]+/g, " ").trim();
      const safeToName = toName.replace(/[\r\n]+/g, " ").trim();
      const timestamp = new Date().toISOString();
      const proofCode = computeVerificationHash({
        stage: "OFFLINE_EMAIL_NOTICE",
        groupName: safeGroupName,
        fromName: safeFromName,
        toName: safeToName,
        amount,
        timestamp,
      });

      const result = await emailService.sendSettlementNotice({
        to: normalizedRecipient,
        subject: `[Student Wallet] Biên nhận tất toán ${formatVnd(amount)} — ${safeGroupName}`,
        bodyText: [
          `Biên nhận tất toán tại chỗ từ ứng dụng Student Wallet:`,
          `- Nhóm: ${safeGroupName}`,
          `- Người trả: ${safeFromName}`,
          `- Người nhận: ${safeToName}`,
          `- Số tiền: ${formatVnd(amount)} (${currency})`,
          note ? `- Ghi chú: ${note}` : null,
          `- Thời gian: ${timestamp}`,
          `- Mã đối chiếu: ${proofCode}`,
        ]
          .filter(Boolean)
          .join("\n"),
      });

      res.json({
        verificationHash: proofCode,
        emailNotice: result,
      });
    },
  );
}
