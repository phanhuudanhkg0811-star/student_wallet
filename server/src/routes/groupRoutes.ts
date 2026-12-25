import crypto from "node:crypto";
import { Router } from "express";
import { z } from "zod";
import { isSqliteUniqueConstraintError, runInTransaction, type WalletDb } from "../db.js";
import type { ServerConfig } from "../config.js";
import { SlidingWindowRateLimiter } from "../rateLimit.js";
import {
  computeVerificationHash,
  createAuthMiddleware,
  generateInviteCode,
  hashPassword,
  type AuthenticatedRequest,
} from "../auth.js";
import { computeMinCashFlow } from "../minCashFlow.js";
import type { EmailService } from "../emailService.js";
import type { PushService } from "../pushService.js";

const createGroupSchema = z.object({
  name: z.string().trim().min(1, "Vui lòng nhập tên nhóm.").max(80),
  groupType: z.string().trim().max(30).optional().default("GENERAL"),
  description: z.string().trim().max(240).optional().default(""),
});

const joinGroupSchema = z.object({
  inviteCode: z.string().trim().min(4, "Vui lòng nhập mã mời nhóm.").max(120),
});

const addExpenseSchema = z.object({
  title: z.string().trim().min(1, "Vui lòng nhập tên khoản chi.").max(120),
  totalAmount: z.number().int().positive("Số tiền phải lớn hơn 0.").max(999_000_000),
  payerUserId: z.number().int().positive().optional(),
  splitMode: z.enum(["EQUAL", "FIXED"]).optional().default("EQUAL"),
  participantUserIds: z.array(z.number().int().positive()).optional(),
  customSplits: z
    .array(
      z.object({
        userId: z.number().int().positive(),
        shareAmount: z.number().int().nonnegative(),
      }),
    )
    .optional(),
  note: z.string().trim().max(240).optional().default(""),
});

const submitSettlementSchema = z.object({
  toUserId: z.number().int().positive("Thiếu người nhận tiền."),
  amount: z.number().int().positive("Số tiền phải lớn hơn 0.").max(999_000_000),
  transferMemo: z.string().trim().max(60).optional(),
  transactionRef: z.string().trim().max(80).optional().default(""),
  note: z.string().trim().max(240).optional().default(""),
  proofImageBase64: z.string().max(4_000_000).optional().default(""),
  notifyEmail: z.string().trim().max(120).email("Gmail không hợp lệ.").or(z.literal("")).optional().default(""),
});

const rejectSettlementSchema = z.object({
  reason: z.string().trim().min(1, "Vui lòng nhập lý do.").max(200),
});

const addGuestMemberSchema = z.object({
  displayName: z.string().trim().min(1, "Vui lòng nhập tên thành viên.").max(60),
  contactEmail: z
    .string()
    .trim()
    .email("Gmail không đúng định dạng.")
    .or(z.literal(""))
    .optional()
    .default(""),
  bankBin: z.string().trim().regex(/^$|^[0-9]{6}$/, "Mã BIN ngân hàng gồm 6 chữ số.").optional().default(""),
  bankName: z.string().trim().max(60).optional().default(""),
  accountNumber: z.string().trim().regex(/^$|^[0-9A-Za-z]{4,19}$/, "Số tài khoản không hợp lệ.").optional().default(""),
  accountName: z.string().trim().max(60).optional().default(""),
});

const offlineConfirmSettlementSchema = z.object({
  fromUserId: z.number().int().positive("Thiếu người trả tiền."),
  toUserId: z.number().int().positive("Thiếu người nhận tiền."),
  amount: z.number().int().positive("Số tiền phải lớn hơn 0.").max(999_000_000),
  transferMemo: z.string().trim().max(60).optional(),
  transactionRef: z.string().trim().max(80).optional().default(""),
  note: z.string().trim().max(240).optional().default(""),
  proofImageBase64: z.string().max(4_000_000).optional().default(""),
  notifyEmail: z
    .string()
    .trim()
    .max(120)
    .email("Gmail không đúng định dạng.")
    .or(z.literal(""))
    .optional()
    .default(""),
});

const offlineSettlementEmailSchema = z.object({
  recipientEmail: z.string().trim().max(120).email("Vui lòng nhập đúng định dạng Gmail."),
  groupName: z.string().trim().min(1).max(100),
  fromName: z.string().trim().min(1).max(80),
  toName: z.string().trim().min(1).max(80),
  amount: z.number().int().positive().max(999_000_000),
  currency: z.string().trim().max(10).optional().default("VND"),
  note: z.string().trim().max(240).optional().default(""),
});

function formatVnd(amount: number): string {
  return `${amount.toLocaleString("vi-VN")} đ`;
}

function normalizeInviteCode(raw: string): string {
  const trimmed = raw.trim();
  const uriMatch = /[?&]code=([A-Za-z0-9-]+)/i.exec(trimmed);
  const extracted = uriMatch ? uriMatch[1] : trimmed;
  return extracted.toUpperCase();
}

function sanitizeMemoText(raw: string): string {
  return raw
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .replace(/đ/g, "d")
    .replace(/Đ/g, "D")
    .replace(/[^A-Za-z0-9 ]/g, " ")
    .replace(/\s+/g, " ")
    .trim();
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

  function assertMembership(groupId: number, userId: number): boolean {
    const row = db
      .prepare("SELECT 1 FROM linked_group_members WHERE group_id = ? AND user_id = ?")
      .get(groupId, userId);
    return Boolean(row);
  }

  function appendAudit(
    groupId: number,
    eventType: string,
    actorUserId: number | null,
    summary: string,
    referenceId: number | null = null,
    verificationHash = "",
  ): void {
    db.prepare(
      `INSERT INTO audit_logs (group_id, event_type, actor_user_id, summary, reference_id, verification_hash, created_at)
       VALUES (?, ?, ?, ?, ?, ?, ?)`,
    ).run(groupId, eventType, actorUserId, summary, referenceId, verificationHash, Date.now());
  }

  function buildGroupDetail(groupId: number, currentUserId: number) {
    const group = db
      .prepare(
        `SELECT id, name, group_type, description, invite_code, creator_user_id, created_at
         FROM linked_groups WHERE id = ?`,
      )
      .get(groupId) as
      | {
          id: number;
          name: string;
          group_type: string;
          description: string;
          invite_code: string;
          creator_user_id: number;
          created_at: number;
        }
      | undefined;
    if (!group) return null;

    const memberRows = db
      .prepare(
        `SELECT u.id, u.email, u.display_name, u.is_guest, u.contact_email,
                u.bank_bin, u.bank_name, u.account_number, u.account_name,
                m.role, m.joined_at
         FROM linked_group_members m
         JOIN users u ON u.id = m.user_id
         WHERE m.group_id = ?
         ORDER BY u.is_guest ASC, m.joined_at ASC`,
      )
      .all(groupId) as Array<{
      id: number;
      email: string;
      display_name: string;
      is_guest: number;
      contact_email: string;
      bank_bin: string;
      bank_name: string;
      account_number: string;
      account_name: string;
      role: string;
      joined_at: number;
    }>;

    const memberMap = new Map(memberRows.map((m) => [Number(m.id), m]));

    const expenseRows = db
      .prepare(
        `SELECT id, title, payer_user_id, total_amount, split_mode, note, created_by_user_id, created_at
         FROM linked_expenses
         WHERE group_id = ?
         ORDER BY created_at DESC`,
      )
      .all(groupId) as Array<{
      id: number;
      title: string;
      payer_user_id: number;
      total_amount: number;
      split_mode: string;
      note: string;
      created_by_user_id: number;
      created_at: number;
    }>;

    const splitRows = db
      .prepare(
        `SELECT s.expense_id, s.user_id, s.share_amount
         FROM linked_expense_splits s
         JOIN linked_expenses e ON e.id = s.expense_id
         WHERE e.group_id = ?`,
      )
      .all(groupId) as Array<{
      expense_id: number;
      user_id: number;
      share_amount: number;
    }>;

    const splitsByExpense = new Map<number, Array<{ userId: number; displayName: string; shareAmount: number }>>();
    for (const s of splitRows) {
      const expId = Number(s.expense_id);
      const uid = Number(s.user_id);
      const list = splitsByExpense.get(expId) || [];
      list.push({
        userId: uid,
        displayName: memberMap.get(uid)?.display_name || `User #${uid}`,
        shareAmount: Number(s.share_amount),
      });
      splitsByExpense.set(expId, list);
    }

    const settlementRows = db
      .prepare(
        `SELECT id, from_user_id, to_user_id, amount, transfer_memo, transaction_ref, note,
                length(proof_image_base64) AS proof_len, status, submitted_at, confirmed_at,
                rejected_at, reject_reason, verification_hash, notify_email
         FROM linked_settlements
         WHERE group_id = ?
         ORDER BY submitted_at DESC`,
      )
      .all(groupId) as Array<{
      id: number;
      from_user_id: number;
      to_user_id: number;
      amount: number;
      transfer_memo: string;
      transaction_ref: string;
      note: string;
      proof_len: number;
      status: string;
      submitted_at: number;
      confirmed_at: number | null;
      rejected_at: number | null;
      reject_reason: string;
      verification_hash: string;
      notify_email: string;
    }>;

    // Net balance computation: paid expenses (+) - expense shares (-) + confirmed outgoing (+) - confirmed incoming (-)
    const netByUser = new Map<number, number>();
    for (const m of memberRows) {
      netByUser.set(Number(m.id), 0);
    }
    for (const e of expenseRows) {
      const payerId = Number(e.payer_user_id);
      netByUser.set(payerId, (netByUser.get(payerId) || 0) + Number(e.total_amount));
    }
    for (const s of splitRows) {
      const uid = Number(s.user_id);
      netByUser.set(uid, (netByUser.get(uid) || 0) - Number(s.share_amount));
    }
    for (const st of settlementRows) {
      if (st.status === "CONFIRMED") {
        const fromId = Number(st.from_user_id);
        const toId = Number(st.to_user_id);
        const amt = Number(st.amount);
        netByUser.set(fromId, (netByUser.get(fromId) || 0) + amt);
        netByUser.set(toId, (netByUser.get(toId) || 0) - amt);
      }
    }

    const balances = memberRows.map((m) => ({
      userId: Number(m.id),
      displayName: m.display_name,
      netAmount: netByUser.get(Number(m.id)) || 0,
    }));

    const transfers = computeMinCashFlow(
      balances.map((b) => ({ userId: b.userId, netAmount: b.netAmount })),
    ).map((t) => {
      const from = memberMap.get(t.fromUserId);
      const to = memberMap.get(t.toUserId);
      const cleanName = sanitizeMemoText(from?.display_name || "TV").slice(0, 10);
      const suggestedMemo = `SW G${group.id} ${cleanName}`.trim().slice(0, 25);
      const fromIsGuest = Number(from?.is_guest || 0) === 1;
      const toIsGuest = Number(to?.is_guest || 0) === 1;
      const guestContactEmail = fromIsGuest
        ? from?.contact_email || ""
        : toIsGuest
          ? to?.contact_email || ""
          : "";
      return {
        fromUserId: t.fromUserId,
        fromDisplayName: from?.display_name || `User #${t.fromUserId}`,
        fromIsGuest,
        toUserId: t.toUserId,
        toDisplayName: to?.display_name || `User #${t.toUserId}`,
        toIsGuest,
        guestContactEmail,
        amount: t.amount,
        suggestedMemo,
        recipientBankProfile: {
          bankBin: to?.bank_bin || "",
          bankName: to?.bank_name || "",
          accountNumber: to?.account_number || "",
          accountName: to?.account_name || "",
        },
        isCurrentUserDebtor: t.fromUserId === currentUserId,
        isCurrentUserCreditor: t.toUserId === currentUserId,
      };
    });

    const auditRows = db
      .prepare(
        `SELECT a.id, a.event_type, a.actor_user_id, u.display_name AS actor_name,
                a.summary, a.reference_id, a.verification_hash, a.created_at
         FROM audit_logs a
         LEFT JOIN users u ON u.id = a.actor_user_id
         WHERE a.group_id = ?
         ORDER BY a.created_at DESC
         LIMIT 100`,
      )
      .all(groupId) as Array<{
      id: number;
      event_type: string;
      actor_user_id: number | null;
      actor_name: string | null;
      summary: string;
      reference_id: number | null;
      verification_hash: string;
      created_at: number;
    }>;

    const totalSpend = expenseRows.reduce((sum, e) => sum + Number(e.total_amount), 0);
    const pendingConfirmationsForMe = settlementRows.filter(
      (s) => s.status === "PENDING_CONFIRMATION" && Number(s.to_user_id) === currentUserId,
    ).length;

    return {
      group: {
        id: Number(group.id),
        name: group.name,
        groupType: group.group_type,
        description: group.description,
        inviteCode: group.invite_code,
        inviteQrPayload: `studentwallet://join?code=${group.invite_code}`,
        creatorUserId: Number(group.creator_user_id),
        createdAt: Number(group.created_at),
        totalSpend,
        currentUserNetBalance: netByUser.get(currentUserId) || 0,
        pendingConfirmationsForMe,
      },
      members: memberRows.map((m) => {
        const isGuest = Number(m.is_guest || 0) === 1;
        return {
          userId: Number(m.id),
          email: isGuest ? m.contact_email || "" : m.email,
          contactEmail: m.contact_email || "",
          isGuest,
          displayName: m.display_name,
          role: isGuest ? "OFFLINE_GUEST" : m.role,
          joinedAt: Number(m.joined_at),
          isCurrentUser: Number(m.id) === currentUserId,
          netBalance: netByUser.get(Number(m.id)) || 0,
          bankProfile: {
            bankBin: m.bank_bin,
            bankName: m.bank_name,
            accountNumber: m.account_number,
            accountName: m.account_name,
          },
        };
      }),
      expenses: expenseRows.map((e) => ({
        id: Number(e.id),
        title: e.title,
        payerUserId: Number(e.payer_user_id),
        payerName: memberMap.get(Number(e.payer_user_id))?.display_name || "",
        totalAmount: Number(e.total_amount),
        splitMode: e.split_mode,
        note: e.note,
        createdAt: Number(e.created_at),
        splits: splitsByExpense.get(Number(e.id)) || [],
      })),
      suggestedTransfers: transfers,
      settlements: settlementRows.map((s) => ({
        id: Number(s.id),
        fromUserId: Number(s.from_user_id),
        fromDisplayName: memberMap.get(Number(s.from_user_id))?.display_name || "",
        toUserId: Number(s.to_user_id),
        toDisplayName: memberMap.get(Number(s.to_user_id))?.display_name || "",
        amount: Number(s.amount),
        transferMemo: s.transfer_memo,
        transactionRef: s.transaction_ref,
        note: s.note,
        hasProofImage: Number(s.proof_len || 0) > 0,
        status: s.status,
        submittedAt: Number(s.submitted_at),
        confirmedAt: s.confirmed_at ? Number(s.confirmed_at) : null,
        rejectedAt: s.rejected_at ? Number(s.rejected_at) : null,
        rejectReason: s.reject_reason,
        verificationHash: s.verification_hash,
        notifyEmail: s.notify_email,
        canConfirm: s.status === "PENDING_CONFIRMATION" && Number(s.to_user_id) === currentUserId,
      })),
      auditLogs: auditRows.map((a) => ({
        id: Number(a.id),
        eventType: a.event_type,
        actorUserId: a.actor_user_id ? Number(a.actor_user_id) : null,
        actorName: a.actor_name || "",
        summary: a.summary,
        referenceId: a.reference_id ? Number(a.reference_id) : null,
        verificationHash: a.verification_hash,
        createdAt: Number(a.created_at),
      })),
    };
  }

  type GroupSummaryRow = {
    id: number;
    name: string;
    group_type: string;
    description: string;
    invite_code: string;
    creator_user_id: number;
    created_at: number;
  };

  function bucketByGroup<T extends { group_id: number }>(rows: T[]): Map<number, T[]> {
    const map = new Map<number, T[]>();
    for (const row of rows) {
      const gid = Number(row.group_id);
      const bucket = map.get(gid);
      if (bucket) {
        bucket.push(row);
      } else {
        map.set(gid, [row]);
      }
    }
    return map;
  }

  function buildGroupSummaries(groupRows: GroupSummaryRow[], currentUserId: number) {
    if (groupRows.length === 0) {
      return [];
    }

    const groupIds = groupRows.map((g) => Number(g.id));
    const placeholders = groupIds.map(() => "?").join(",");

    const memberRows = db
      .prepare(
        `SELECT group_id, user_id
         FROM linked_group_members
         WHERE group_id IN (${placeholders})`,
      )
      .all(...groupIds) as Array<{ group_id: number; user_id: number }>;

    const expenseRows = db
      .prepare(
        `SELECT id, group_id, payer_user_id, total_amount
         FROM linked_expenses
         WHERE group_id IN (${placeholders})`,
      )
      .all(...groupIds) as Array<{
      id: number;
      group_id: number;
      payer_user_id: number;
      total_amount: number;
    }>;

    const splitRows = db
      .prepare(
        `SELECT e.group_id, s.user_id, s.share_amount
         FROM linked_expense_splits s
         JOIN linked_expenses e ON e.id = s.expense_id
         WHERE e.group_id IN (${placeholders})`,
      )
      .all(...groupIds) as Array<{
      group_id: number;
      user_id: number;
      share_amount: number;
    }>;

    const settlementRows = db
      .prepare(
        `SELECT group_id, from_user_id, to_user_id, amount, status
         FROM linked_settlements
         WHERE group_id IN (${placeholders})`,
      )
      .all(...groupIds) as Array<{
      group_id: number;
      from_user_id: number;
      to_user_id: number;
      amount: number;
      status: string;
    }>;

    const membersByGroup = bucketByGroup(memberRows);
    const expensesByGroup = bucketByGroup(expenseRows);
    const splitsByGroup = bucketByGroup(splitRows);
    const settlementsByGroup = bucketByGroup(settlementRows);

    return groupRows.map((g) => {
      const groupId = Number(g.id);
      const groupMembers = membersByGroup.get(groupId) || [];
      const groupExpenses = expensesByGroup.get(groupId) || [];
      const groupSplits = splitsByGroup.get(groupId) || [];
      const groupSettlements = settlementsByGroup.get(groupId) || [];

      const memberIds = groupMembers.map((m) => Number(m.user_id));
      const netByUser = new Map<number, number>();
      for (const uid of memberIds) {
        netByUser.set(uid, 0);
      }
      for (const e of groupExpenses) {
        const payerId = Number(e.payer_user_id);
        netByUser.set(payerId, (netByUser.get(payerId) || 0) + Number(e.total_amount));
      }
      for (const s of groupSplits) {
        const uid = Number(s.user_id);
        netByUser.set(uid, (netByUser.get(uid) || 0) - Number(s.share_amount));
      }
      for (const st of groupSettlements) {
        if (st.status === "CONFIRMED") {
          const fromId = Number(st.from_user_id);
          const toId = Number(st.to_user_id);
          const amt = Number(st.amount);
          netByUser.set(fromId, (netByUser.get(fromId) || 0) + amt);
          netByUser.set(toId, (netByUser.get(toId) || 0) - amt);
        }
      }

      const suggestedTransferCount = computeMinCashFlow(
        memberIds.map((uid) => ({
          userId: uid,
          netAmount: netByUser.get(uid) || 0,
        })),
      ).length;

      const totalSpend = groupExpenses.reduce((sum, e) => sum + Number(e.total_amount), 0);
      let pendingConfirmationsForMe = 0;
      let pendingSettlementCount = 0;
      for (const st of groupSettlements) {
        if (st.status === "PENDING_CONFIRMATION") {
          pendingSettlementCount++;
          if (Number(st.to_user_id) === currentUserId) {
            pendingConfirmationsForMe++;
          }
        }
      }

      return {
        id: groupId,
        name: g.name,
        groupType: g.group_type,
        description: g.description,
        inviteCode: g.invite_code,
        inviteQrPayload: `studentwallet://join?code=${g.invite_code}`,
        creatorUserId: Number(g.creator_user_id),
        createdAt: Number(g.created_at),
        totalSpend,
        currentUserNetBalance: netByUser.get(currentUserId) || 0,
        pendingConfirmationsForMe,
        memberCount: memberIds.length,
        expenseCount: groupExpenses.length,
        pendingSettlementCount,
        suggestedTransferCount,
      };
    });
  }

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

    const groups = buildGroupSummaries(rows, userId);

    res.json({ groups });
  });

  // Create a new linked group and generate a unique invite code
  router.post("/groups", requireAuth, (req: AuthenticatedRequest, res) => {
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

          appendAudit(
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

    const detail = buildGroupDetail(groupId!, userId);
    res.status(201).json(detail);
  });

  // Join an existing linked group via invite code or QR URI
  router.post("/groups/join", requireAuth, async (req: AuthenticatedRequest, res) => {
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
        if (assertMembership(groupId, userId)) {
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

        appendAudit(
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
      await pushService.sendToUsers(joinNotice.existingMemberIds, {
        groupId,
        eventType: "MEMBER_JOINED",
        title: `${group.name} · Thành viên mới`,
        body: `${joinNotice.displayName} vừa liên kết vào nhóm.`,
      });
    }

    res.json(buildGroupDetail(groupId, userId));
  });

  // Add an Offline (Guest) member into a linked group — no app install or login required for them!
  router.post("/groups/:groupId/guests", requireAuth, async (req: AuthenticatedRequest, res) => {
    const groupId = Number(req.params.groupId);
    const actorUserId = req.auth!.userId;
    if (!Number.isInteger(groupId) || groupId <= 0 || !assertMembership(groupId, actorUserId)) {
      res.status(403).json({ error: "Không có quyền truy cập nhóm này." });
      return;
    }

    const parsed = addGuestMemberSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({ error: parsed.error.issues[0]?.message || "Thông tin thành viên không hợp lệ." });
      return;
    }

    const now = Date.now();
    const internalEmail = `guest.${groupId}.${crypto.randomBytes(8).toString("hex")}@offline.local`;
    const unguessableHash = await hashPassword(crypto.randomBytes(24).toString("hex"));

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

      appendAudit(
        groupId,
        "GUEST_MEMBER_ADDED",
        actorUserId,
        `${actor?.display_name || "Thành viên"} đã thêm thành viên Offline "${parsed.data.displayName}" vào nhóm.`,
        guestUserId,
      );
    });

    res.status(201).json(buildGroupDetail(groupId, actorUserId));
  });

  // Get full detail of a linked group
  router.get("/groups/:groupId", requireAuth, (req: AuthenticatedRequest, res) => {
    const groupId = Number(req.params.groupId);
    if (!Number.isInteger(groupId) || groupId <= 0) {
      res.status(400).json({ error: "ID nhóm không hợp lệ." });
      return;
    }
    if (!assertMembership(groupId, req.auth!.userId)) {
      res.status(403).json({ error: "Bạn không phải thành viên của nhóm này." });
      return;
    }
    const detail = buildGroupDetail(groupId, req.auth!.userId);
    if (!detail) {
      res.status(404).json({ error: "Không tìm thấy nhóm." });
      return;
    }
    res.json(detail);
  });

  // Add a shared expense to a linked group
  router.post("/groups/:groupId/expenses", requireAuth, async (req: AuthenticatedRequest, res) => {
    const groupId = Number(req.params.groupId);
    const userId = req.auth!.userId;
    if (!Number.isInteger(groupId) || groupId <= 0 || !assertMembership(groupId, userId)) {
      res.status(403).json({ error: "Không có quyền truy cập nhóm này." });
      return;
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

    const now = Date.now();
    const expenseId = runInTransaction(db, () => {
      const expRes = db
        .prepare(
          `INSERT INTO linked_expenses (group_id, title, payer_user_id, total_amount, split_mode, note, created_by_user_id, created_at)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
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
        );

      const createdExpenseId = Number(expRes.lastInsertRowid);
      const insertSplit = db.prepare(
        "INSERT INTO linked_expense_splits (expense_id, user_id, share_amount) VALUES (?, ?, ?)",
      );
      for (const s of finalSplits) {
        insertSplit.run(createdExpenseId, s.userId, s.shareAmount);
      }

      appendAudit(
        groupId,
        "EXPENSE_ADDED",
        userId,
        `Thêm khoản chi "${parsed.data.title}" (${formatVnd(parsed.data.totalAmount)}) chia cho ${finalSplits.length} người.`,
        createdExpenseId,
      );
      return createdExpenseId;
    });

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
      await pushService.sendToUsers(notifyTargets, {
        groupId,
        eventType: "EXPENSE_ADDED",
        title: `${groupInfo?.name || "Nhóm liên kết"} · Khoản chi mới`,
        body: `${actor?.display_name || "Thành viên"} đã thêm "${parsed.data.title}" (${formatVnd(parsed.data.totalAmount)}).`,
        data: { expenseId: String(expenseId) },
      });
    }

    res.status(201).json(buildGroupDetail(groupId, userId));
  });

  // Payer submits a settlement transfer (with optional VietQR memo, receipt image, transaction ref & Gmail notify)
  router.post("/groups/:groupId/settlements", requireAuth, async (req: AuthenticatedRequest, res) => {
    const groupId = Number(req.params.groupId);
    const fromUserId = req.auth!.userId;
    if (!Number.isInteger(groupId) || groupId <= 0 || !assertMembership(groupId, fromUserId)) {
      res.status(403).json({ error: "Không có quyền truy cập nhóm này." });
      return;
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
    if (!assertMembership(groupId, toUserId)) {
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

    const settlementId = runInTransaction(db, () => {
      const stRes = db
        .prepare(
          `INSERT INTO linked_settlements
           (group_id, from_user_id, to_user_id, amount, transfer_memo, transaction_ref, note,
            proof_image_base64, status, submitted_at, verification_hash, notify_email)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'PENDING_CONFIRMATION', ?, ?, ?)`,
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
          submittedAt,
          verificationHash,
          notifyEmail,
        );

      const createdSettlementId = Number(stRes.lastInsertRowid);
      appendAudit(
        groupId,
        "SETTLEMENT_SUBMITTED",
        fromUserId,
        `${fromUser.display_name} báo đã chuyển ${formatVnd(amount)} cho ${toUser.display_name} (chờ xác nhận).`,
        createdSettlementId,
        verificationHash,
      );
      return createdSettlementId;
    });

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

    res.status(201).json({
      settlementId,
      verificationHash,
      pushNotice,
      detail: buildGroupDetail(groupId, fromUserId),
    });
  });

  // Recipient confirms receiving the transfer -> locks status CONFIRMED + seals SHA-256 verification proof
  router.post(
    "/groups/:groupId/settlements/:settlementId/confirm",
    requireAuth,
    async (req: AuthenticatedRequest, res) => {
      const groupId = Number(req.params.groupId);
      const settlementId = Number(req.params.settlementId);
      const userId = req.auth!.userId;
      if (!assertMembership(groupId, userId)) {
        res.status(403).json({ error: "Không có quyền truy cập nhóm này." });
        return;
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
        appendAudit(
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

      res.json({
        settlementId,
        status: "CONFIRMED",
        verificationHash: sealedHash,
        pushNotice,
        detail: buildGroupDetail(groupId, userId),
      });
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
      if (!assertMembership(groupId, userId)) {
        res.status(403).json({ error: "Không có quyền truy cập nhóm này." });
        return;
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
        appendAudit(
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

      res.json({
        settlementId,
        status: "REJECTED",
        pushNotice,
        detail: buildGroupDetail(groupId, userId),
      });
    },
  );

  // Instant on-the-spot confirmation for a settlement involving an Offline (Guest) member + optional Gmail receipt!
  router.post(
    "/groups/:groupId/settlements/offline-confirm",
    requireAuth,
    async (req: AuthenticatedRequest, res) => {
      const groupId = Number(req.params.groupId);
      const actorUserId = req.auth!.userId;
      if (!Number.isInteger(groupId) || groupId <= 0 || !assertMembership(groupId, actorUserId)) {
        res.status(403).json({ error: "Không có quyền truy cập nhóm này." });
        return;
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
      if (!assertMembership(groupId, fromUserId) || !assertMembership(groupId, toUserId)) {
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

      const settlementId = runInTransaction(db, () => {
        const stRes = db
          .prepare(
            `INSERT INTO linked_settlements
             (group_id, from_user_id, to_user_id, amount, transfer_memo, transaction_ref, note,
              proof_image_base64, status, submitted_at, confirmed_at, verification_hash, notify_email)
             VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'CONFIRMED', ?, ?, ?, ?)`,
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
            now,
            now,
            sealedHash,
            resolvedEmail,
          );

        const createdSettlementId = Number(stRes.lastInsertRowid);
        appendAudit(
          groupId,
          "OFFLINE_SETTLEMENT_CONFIRMED",
          actorUserId,
          `${actor.display_name} xác nhận tất toán tại chỗ ${formatVnd(amount)} (${fromUser.display_name} → ${toUser.display_name}).`,
          createdSettlementId,
          sealedHash,
        );
        return createdSettlementId;
      });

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

      res.status(201).json({
        settlementId,
        status: "CONFIRMED",
        verificationHash: sealedHash,
        emailNotice,
        pushNotice,
        detail: buildGroupDetail(groupId, actorUserId),
      });
    },
  );

  // Fetch receipt proof image & verification details for any linked member in the group
  router.get(
    "/groups/:groupId/settlements/:settlementId/proof",
    requireAuth,
    (req: AuthenticatedRequest, res) => {
      const groupId = Number(req.params.groupId);
      const settlementId = Number(req.params.settlementId);
      if (!assertMembership(groupId, req.auth!.userId)) {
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
      const emailRate = emailLimiter.consume(String(userId));
      if (!emailRate.allowed) {
        res.setHeader("Retry-After", String(emailRate.retryAfterSeconds));
        res.status(429).json({
          error: "Bạn đã gửi quá nhiều email biên nhận. Vui lòng thử lại sau 15 phút.",
        });
        return;
      }

      const { recipientEmail, groupName, fromName, toName, amount, currency, note } = parsed.data;
    const timestamp = new Date().toISOString();
    const proofCode = computeVerificationHash({
      stage: "OFFLINE_EMAIL_NOTICE",
      groupName,
      fromName,
      toName,
      amount,
      timestamp,
    });

    const result = await emailService.sendSettlementNotice({
      to: recipientEmail,
      subject: `[Student Wallet] Biên nhận tất toán ${formatVnd(amount)} — ${groupName}`,
      bodyText: [
        `Biên nhận tất toán tại chỗ từ ứng dụng Student Wallet:`,
        `- Nhóm: ${groupName}`,
        `- Người trả: ${fromName}`,
        `- Người nhận: ${toName}`,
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
  });

  return router;
}
