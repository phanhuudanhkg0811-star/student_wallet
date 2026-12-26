import type { WalletDb } from "../db.js";
import { computeMinCashFlow } from "../minCashFlow.js";
import { sanitizeMemoText } from "./groupSchemas.js";

export type GroupSummaryRow = {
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

export function createGroupQueries(db: WalletDb) {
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

  return {
    assertMembership,
    appendAudit,
    buildGroupDetail,
    buildGroupSummaries,
  };
}

export type GroupQueries = ReturnType<typeof createGroupQueries>;
