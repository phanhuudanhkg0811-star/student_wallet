import type { WalletDb } from "../db.js";
import { computeMinCashFlow } from "../minCashFlow.js";
import { sanitizeMemoText } from "./groupSchemas.js";

export type HistoryCollection = "expenses" | "settlements" | "pendingForMe";
export type PagedHistoryMode = "legacy" | "paged";

export const PAGED_HISTORY_DEFAULT_LIMIT = 50;
export const PAGED_HISTORY_MAX_LIMIT = 50;
export const PAGED_RESPONSE_MAX_BYTES = 7_500_000;

export interface HistoryCursorPayload {
  g: number;
  u: number;
  c: HistoryCollection;
  r: string;
  t: number;
  id: number;
}

export interface ParsedPagedHistoryQuery {
  mode: PagedHistoryMode;
  collection?: HistoryCollection;
  cursor?: string;
  revision?: string;
  limit: number;
}

export interface HistoryPagingMeta {
  mode: "paged";
  revision: string;
  pageSize: number;
  expensesNextCursor: string | null;
  settlementsNextCursor: string | null;
  pendingForMeNextCursor: string | null;
}

export interface GroupDetailOptions {
  mode?: PagedHistoryMode;
  collection?: HistoryCollection;
  cursor?: HistoryCursorPayload;
  revision?: string;
  limit?: number;
  wrapResponse?: (detail: unknown) => unknown;
  maxResponseBytes?: number;
}

export class HistoryQueryError extends Error {
  readonly status: number;
  readonly code?: string;
  readonly currentRevision?: string;

  constructor(
    status: number,
    message: string,
    extra?: { code?: string; currentRevision?: string },
  ) {
    super(message);
    this.name = "HistoryQueryError";
    this.status = status;
    this.code = extra?.code;
    this.currentRevision = extra?.currentRevision;
  }
}

export class PagedResponseTooLargeError extends Error {
  readonly code = "RESPONSE_BUDGET_EXCEEDED";

  constructor(message = "Phản hồi nhóm vượt quá giới hạn kích thước cho phép.") {
    super(message);
    this.name = "PagedResponseTooLargeError";
  }
}

const VALID_COLLECTIONS = new Set<HistoryCollection>(["expenses", "settlements", "pendingForMe"]);
const BASE64URL_RE = /^[A-Za-z0-9_-]+$/;
const POSITIVE_INT_RE = /^[0-9]+$/;

function getSingleQueryParam(
  query: Record<string, unknown>,
  key: string,
): { present: false; value: undefined } | { present: true; value: string } {
  const raw = query[key];
  if (raw === undefined) {
    return { present: false, value: undefined };
  }
  if (typeof raw !== "string") {
    throw new HistoryQueryError(400, `Tham số truy vấn "${key}" không hợp lệ.`);
  }
  return { present: true, value: raw };
}

export function parseHistoryModeQuery(query: Record<string, unknown>): PagedHistoryMode {
  const history = getSingleQueryParam(query, "history");
  const collection = getSingleQueryParam(query, "collection");
  const cursor = getSingleQueryParam(query, "cursor");
  const revision = getSingleQueryParam(query, "revision");
  const limit = getSingleQueryParam(query, "limit");

  if (collection.present || cursor.present || revision.present || limit.present) {
    throw new HistoryQueryError(400, "Tham số phân trang chi tiết chỉ hỗ trợ trên GET nhóm.");
  }
  if (!history.present) {
    return "legacy";
  }
  if (history.value !== "paged") {
    throw new HistoryQueryError(400, "Giá trị tham số history không hợp lệ.");
  }
  return "paged";
}

export function parsePagedHistoryQuery(query: Record<string, unknown>): ParsedPagedHistoryQuery {
  const history = getSingleQueryParam(query, "history");
  const collection = getSingleQueryParam(query, "collection");
  const cursor = getSingleQueryParam(query, "cursor");
  const revision = getSingleQueryParam(query, "revision");
  const limit = getSingleQueryParam(query, "limit");

  if (!history.present) {
    if (collection.present || cursor.present || revision.present || limit.present) {
      throw new HistoryQueryError(400, "Các tham số phân trang yêu cầu history=paged.");
    }
    return { mode: "legacy", limit: PAGED_HISTORY_DEFAULT_LIMIT };
  }
  if (history.value !== "paged") {
    throw new HistoryQueryError(400, "Giá trị tham số history không hợp lệ.");
  }

  let parsedLimit = PAGED_HISTORY_DEFAULT_LIMIT;
  if (limit.present) {
    if (!POSITIVE_INT_RE.test(limit.value)) {
      throw new HistoryQueryError(400, "Tham số limit phải là số nguyên từ 1 đến 50.");
    }
    parsedLimit = Number(limit.value);
    if (!Number.isSafeInteger(parsedLimit) || parsedLimit < 1 || parsedLimit > PAGED_HISTORY_MAX_LIMIT) {
      throw new HistoryQueryError(400, "Tham số limit phải là số nguyên từ 1 đến 50.");
    }
  }

  let parsedCollection: HistoryCollection | undefined;
  if (collection.present) {
    if (!VALID_COLLECTIONS.has(collection.value as HistoryCollection)) {
      throw new HistoryQueryError(400, "Tham số collection không hợp lệ.");
    }
    parsedCollection = collection.value as HistoryCollection;
  }

  if (revision.present && revision.value.length === 0) {
    throw new HistoryQueryError(400, "Tham số revision không hợp lệ.");
  }

  if (cursor.present) {
    if (!parsedCollection || !revision.present) {
      throw new HistoryQueryError(400, "Tham số cursor yêu cầu cả collection và revision.");
    }
    if (cursor.value.length === 0) {
      throw new HistoryQueryError(400, "Tham số cursor không hợp lệ.");
    }
  }

  return {
    mode: "paged",
    collection: parsedCollection,
    cursor: cursor.present ? cursor.value : undefined,
    revision: revision.present ? revision.value : undefined,
    limit: parsedLimit,
  };
}

export function encodeHistoryCursor(payload: HistoryCursorPayload): string {
  return Buffer.from(JSON.stringify(payload), "utf8").toString("base64url");
}

export function decodeAndValidateHistoryCursor(
  raw: string,
  expected: {
    groupId: number;
    userId: number;
    collection: HistoryCollection;
    revision: string;
  },
): HistoryCursorPayload {
  if (raw.length === 0 || raw.length > 512 || !BASE64URL_RE.test(raw)) {
    throw new HistoryQueryError(400, "Con trỏ phân trang không hợp lệ.");
  }
  const buf = Buffer.from(raw, "base64url");
  if (buf.toString("base64url") !== raw) {
    throw new HistoryQueryError(400, "Con trỏ phân trang không hợp lệ.");
  }

  let parsed: unknown;
  try {
    parsed = JSON.parse(buf.toString("utf8"));
  } catch {
    throw new HistoryQueryError(400, "Con trỏ phân trang không hợp lệ.");
  }

  if (typeof parsed !== "object" || parsed === null || Array.isArray(parsed)) {
    throw new HistoryQueryError(400, "Con trỏ phân trang không hợp lệ.");
  }
  const record = parsed as Record<string, unknown>;
  const keys = Object.keys(record);
  if (
    keys.length !== 6 ||
    !keys.includes("g") ||
    !keys.includes("u") ||
    !keys.includes("c") ||
    !keys.includes("r") ||
    !keys.includes("t") ||
    !keys.includes("id")
  ) {
    throw new HistoryQueryError(400, "Con trỏ phân trang không hợp lệ.");
  }

  const { g, u, c, r, t, id } = record;
  if (
    typeof g !== "number" ||
    !Number.isSafeInteger(g) ||
    g <= 0 ||
    typeof u !== "number" ||
    !Number.isSafeInteger(u) ||
    u <= 0 ||
    typeof c !== "string" ||
    !VALID_COLLECTIONS.has(c as HistoryCollection) ||
    typeof r !== "string" ||
    r.length === 0 ||
    typeof t !== "number" ||
    !Number.isSafeInteger(t) ||
    t < 0 ||
    typeof id !== "number" ||
    !Number.isSafeInteger(id) ||
    id <= 0
  ) {
    throw new HistoryQueryError(400, "Con trỏ phân trang không hợp lệ.");
  }

  if (
    g !== expected.groupId ||
    u !== expected.userId ||
    c !== expected.collection ||
    r !== expected.revision
  ) {
    throw new HistoryQueryError(400, "Con trỏ phân trang không khớp với yêu cầu.");
  }

  return { g, u, c: c as HistoryCollection, r, t, id };
}

export function sendHistoryError(res: { status: (code: number) => { json: (body: unknown) => void } }, err: unknown): boolean {
  if (err instanceof HistoryQueryError) {
    const body: Record<string, unknown> = { error: err.message };
    if (err.code) body.code = err.code;
    if (err.currentRevision !== undefined) body.currentRevision = err.currentRevision;
    res.status(err.status).json(body);
    return true;
  }
  if (err instanceof PagedResponseTooLargeError) {
    res.status(500).json({ error: err.message, code: err.code });
    return true;
  }
  return false;
}

type SettlementRow = {
  id: number;
  from_user_id: number;
  to_user_id: number;
  amount: number;
  transfer_memo: string;
  transaction_ref: string;
  note: string;
  has_proof: number;
  status: string;
  submitted_at: number;
  confirmed_at: number | null;
  rejected_at: number | null;
  reject_reason: string;
  verification_hash: string;
  notify_email: string;
};

type ExpenseRow = {
  id: number;
  title: string;
  payer_user_id: number;
  total_amount: number;
  split_mode: string;
  note: string;
  created_by_user_id: number;
  created_at: number;
};

function mapSettlementRow(
  s: SettlementRow,
  memberMap: Map<number, { display_name: string }>,
  currentUserId: number,
) {
  return {
    id: Number(s.id),
    fromUserId: Number(s.from_user_id),
    fromDisplayName: memberMap.get(Number(s.from_user_id))?.display_name || "",
    toUserId: Number(s.to_user_id),
    toDisplayName: memberMap.get(Number(s.to_user_id))?.display_name || "",
    amount: Number(s.amount),
    transferMemo: s.transfer_memo,
    transactionRef: s.transaction_ref,
    note: s.note,
    hasProofImage: Number(s.has_proof || 0) === 1,
    status: s.status,
    submittedAt: Number(s.submitted_at),
    confirmedAt: s.confirmed_at ? Number(s.confirmed_at) : null,
    rejectedAt: s.rejected_at ? Number(s.rejected_at) : null,
    rejectReason: s.reject_reason,
    verificationHash: s.verification_hash,
    notifyEmail: s.notify_email,
    canConfirm: s.status === "PENDING_CONFIRMATION" && Number(s.to_user_id) === currentUserId,
  };
}

function estimateArrayItemBytes(items: unknown[]): number[] {
  return items.map((item) => Buffer.byteLength(JSON.stringify(item), "utf8") + 1);
}

function buildPagingMeta(
  revision: string,
  pageSize: number,
  groupId: number,
  currentUserId: number,
  expenses: Array<{ id: number; createdAt: number }>,
  expensesHasMore: boolean,
  settlements: Array<{ id: number; submittedAt: number }>,
  settlementsHasMore: boolean,
  pendingSettlementsForMe: Array<{ id: number; submittedAt: number }>,
  pendingHasMore: boolean,
): HistoryPagingMeta {
  const lastExpense = expenses.length > 0 ? expenses[expenses.length - 1] : undefined;
  const lastSettlement = settlements.length > 0 ? settlements[settlements.length - 1] : undefined;
  const lastPending =
    pendingSettlementsForMe.length > 0
      ? pendingSettlementsForMe[pendingSettlementsForMe.length - 1]
      : undefined;

  return {
    mode: "paged",
    revision,
    pageSize,
    expensesNextCursor:
      expensesHasMore && lastExpense
        ? encodeHistoryCursor({
            g: groupId,
            u: currentUserId,
            c: "expenses",
            r: revision,
            t: lastExpense.createdAt,
            id: lastExpense.id,
          })
        : null,
    settlementsNextCursor:
      settlementsHasMore && lastSettlement
        ? encodeHistoryCursor({
            g: groupId,
            u: currentUserId,
            c: "settlements",
            r: revision,
            t: lastSettlement.submittedAt,
            id: lastSettlement.id,
          })
        : null,
    pendingForMeNextCursor:
      pendingHasMore && lastPending
        ? encodeHistoryCursor({
            g: groupId,
            u: currentUserId,
            c: "pendingForMe",
            r: revision,
            t: lastPending.submittedAt,
            id: lastPending.id,
          })
        : null,
  };
}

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

  function buildGroupDetail(
    groupId: number,
    currentUserId: number,
    options?: GroupDetailOptions,
  ) {
    if (options?.mode === "paged") {
      return buildPagedGroupDetail(groupId, currentUserId, options);
    }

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
      .all(groupId) as ExpenseRow[];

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
                has_proof, status, submitted_at, confirmed_at,
                rejected_at, reject_reason, verification_hash, notify_email
         FROM linked_settlements
         WHERE group_id = ?
         ORDER BY submitted_at DESC`,
      )
      .all(groupId) as SettlementRow[];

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
      settlements: settlementRows.map((s) => mapSettlementRow(s, memberMap, currentUserId)),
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

  function buildPagedGroupDetail(
    groupId: number,
    currentUserId: number,
    options: GroupDetailOptions,
  ) {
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

    const expStats = db
      .prepare(
        `SELECT COALESCE(MAX(id), 0) AS max_id,
                COUNT(*) AS cnt,
                COALESCE(SUM(total_amount), 0) AS total_amount
         FROM linked_expenses
         WHERE group_id = ?`,
      )
      .get(groupId) as { max_id: number; cnt: number; total_amount: number };

    const setStats = db
      .prepare(
        `SELECT COALESCE(MAX(id), 0) AS max_id,
                COUNT(*) AS cnt,
                COALESCE(SUM(CASE WHEN status = 'CONFIRMED' THEN 1 ELSE 0 END), 0) AS confirmed_cnt,
                COALESCE(SUM(CASE WHEN status = 'CONFIRMED' THEN amount ELSE 0 END), 0) AS confirmed_total,
                COALESCE(SUM(CASE WHEN status = 'REJECTED' THEN 1 ELSE 0 END), 0) AS rejected_cnt,
                COALESCE(SUM(CASE WHEN status = 'PENDING_CONFIRMATION' AND to_user_id = ? THEN 1 ELSE 0 END), 0) AS pending_for_me_cnt
         FROM linked_settlements
         WHERE group_id = ?`,
      )
      .get(currentUserId, groupId) as {
      max_id: number;
      cnt: number;
      confirmed_cnt: number;
      confirmed_total: number;
      rejected_cnt: number;
      pending_for_me_cnt: number;
    };

    const maxExpId = Number(expStats.max_id);
    const expCount = Number(expStats.cnt);
    const totalSpend = Number(expStats.total_amount);
    const maxSetId = Number(setStats.max_id);
    const setCount = Number(setStats.cnt);
    const confirmedCount = Number(setStats.confirmed_cnt);
    const confirmedSettlementTotal = Number(setStats.confirmed_total);
    const rejectedCount = Number(setStats.rejected_cnt);
    const pendingConfirmationsForMe = Number(setStats.pending_for_me_cnt);

    const revision = `e${maxExpId}:ec${expCount}:s${maxSetId}:sc${setCount}:c${confirmedCount}:r${rejectedCount}`;

    if (options.revision !== undefined && options.revision !== revision) {
      throw new HistoryQueryError(
        409,
        "Lịch sử nhóm đã thay đổi, vui lòng tải lại từ đầu.",
        { code: "HISTORY_REVISION_CHANGED", currentRevision: revision },
      );
    }

    const pageSize = options.limit ?? PAGED_HISTORY_DEFAULT_LIMIT;
    const fetchLimit = pageSize + 1;
    const collection = options.collection;
    const cursor = options.cursor;
    const maxResponseBytes = options.maxResponseBytes ?? PAGED_RESPONSE_MAX_BYTES;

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
    const netByUser = computeGroupNetBalances(groupId);

    const pendingPairs = new Set(
      (
        db
          .prepare(
            `SELECT DISTINCT from_user_id, to_user_id
             FROM linked_settlements
             WHERE group_id = ? AND status = 'PENDING_CONFIRMATION'`,
          )
          .all(groupId) as Array<{ from_user_id: number; to_user_id: number }>
      ).map((r) => `${Number(r.from_user_id)}:${Number(r.to_user_id)}`),
    );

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
        hasPendingSettlement: pendingPairs.has(`${t.fromUserId}:${t.toUserId}`),
      };
    });

    const wantExpenses = collection === undefined || collection === "expenses";
    const wantSettlements = collection === undefined || collection === "settlements";
    const wantPending = collection === undefined || collection === "pendingForMe";

    let expenseRows: ExpenseRow[] = [];
    let expensesHasMore = false;
    if (wantExpenses) {
      const expCursor = collection === "expenses" ? cursor : undefined;
      expenseRows = (
        expCursor
          ? db
              .prepare(
                `SELECT id, title, payer_user_id, total_amount, split_mode, note, created_by_user_id, created_at
                 FROM linked_expenses
                 WHERE group_id = ? AND (created_at < ? OR (created_at = ? AND id < ?))
                 ORDER BY created_at DESC, id DESC
                 LIMIT ?`,
              )
              .all(groupId, expCursor.t, expCursor.t, expCursor.id, fetchLimit)
          : db
              .prepare(
                `SELECT id, title, payer_user_id, total_amount, split_mode, note, created_by_user_id, created_at
                 FROM linked_expenses
                 WHERE group_id = ?
                 ORDER BY created_at DESC, id DESC
                 LIMIT ?`,
              )
              .all(groupId, fetchLimit)
      ) as ExpenseRow[];
      if (expenseRows.length > pageSize) {
        expensesHasMore = true;
        expenseRows = expenseRows.slice(0, pageSize);
      }
    }

    const splitsByExpense = new Map<number, Array<{ userId: number; displayName: string; shareAmount: number }>>();
    if (expenseRows.length > 0) {
      const expIds = expenseRows.map((e) => Number(e.id));
      const placeholders = expIds.map(() => "?").join(",");
      const splitRows = db
        .prepare(
          `SELECT expense_id, user_id, share_amount
           FROM linked_expense_splits
           WHERE expense_id IN (${placeholders})`,
        )
        .all(...expIds) as Array<{
        expense_id: number;
        user_id: number;
        share_amount: number;
      }>;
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
    }

    let settlementRows: SettlementRow[] = [];
    let settlementsHasMore = false;
    if (wantSettlements) {
      const stCursor = collection === "settlements" ? cursor : undefined;
      settlementRows = (
        stCursor
          ? db
              .prepare(
                `SELECT id, from_user_id, to_user_id, amount, transfer_memo, transaction_ref, note,
                        has_proof, status, submitted_at, confirmed_at,
                        rejected_at, reject_reason, verification_hash, notify_email
                 FROM linked_settlements
                 WHERE group_id = ? AND (submitted_at < ? OR (submitted_at = ? AND id < ?))
                 ORDER BY submitted_at DESC, id DESC
                 LIMIT ?`,
              )
              .all(groupId, stCursor.t, stCursor.t, stCursor.id, fetchLimit)
          : db
              .prepare(
                `SELECT id, from_user_id, to_user_id, amount, transfer_memo, transaction_ref, note,
                        has_proof, status, submitted_at, confirmed_at,
                        rejected_at, reject_reason, verification_hash, notify_email
                 FROM linked_settlements
                 WHERE group_id = ?
                 ORDER BY submitted_at DESC, id DESC
                 LIMIT ?`,
              )
              .all(groupId, fetchLimit)
      ) as SettlementRow[];
      if (settlementRows.length > pageSize) {
        settlementsHasMore = true;
        settlementRows = settlementRows.slice(0, pageSize);
      }
    }

    let pendingRows: SettlementRow[] = [];
    let pendingHasMore = false;
    if (wantPending) {
      const pendCursor = collection === "pendingForMe" ? cursor : undefined;
      pendingRows = (
        pendCursor
          ? db
              .prepare(
                `SELECT id, from_user_id, to_user_id, amount, transfer_memo, transaction_ref, note,
                        has_proof, status, submitted_at, confirmed_at,
                        rejected_at, reject_reason, verification_hash, notify_email
                 FROM linked_settlements
                 WHERE group_id = ? AND status = 'PENDING_CONFIRMATION' AND to_user_id = ?
                   AND (submitted_at < ? OR (submitted_at = ? AND id < ?))
                 ORDER BY submitted_at DESC, id DESC
                 LIMIT ?`,
              )
              .all(groupId, currentUserId, pendCursor.t, pendCursor.t, pendCursor.id, fetchLimit)
          : db
              .prepare(
                `SELECT id, from_user_id, to_user_id, amount, transfer_memo, transaction_ref, note,
                        has_proof, status, submitted_at, confirmed_at,
                        rejected_at, reject_reason, verification_hash, notify_email
                 FROM linked_settlements
                 WHERE group_id = ? AND status = 'PENDING_CONFIRMATION' AND to_user_id = ?
                 ORDER BY submitted_at DESC, id DESC
                 LIMIT ?`,
              )
              .all(groupId, currentUserId, fetchLimit)
      ) as SettlementRow[];
      if (pendingRows.length > pageSize) {
        pendingHasMore = true;
        pendingRows = pendingRows.slice(0, pageSize);
      }
    }

    const auditRows =
      collection === undefined
        ? (db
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
          }>)
        : [];

    const expenses = expenseRows.map((e) => ({
      id: Number(e.id),
      title: e.title,
      payerUserId: Number(e.payer_user_id),
      payerName: memberMap.get(Number(e.payer_user_id))?.display_name || "",
      totalAmount: Number(e.total_amount),
      splitMode: e.split_mode,
      note: e.note,
      createdAt: Number(e.created_at),
      splits: splitsByExpense.get(Number(e.id)) || [],
    }));
    const settlements = settlementRows.map((s) => mapSettlementRow(s, memberMap, currentUserId));
    const pendingSettlementsForMe = pendingRows.map((s) =>
      mapSettlementRow(s, memberMap, currentUserId),
    );

    const detail = {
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
        expenseCount: expCount,
        confirmedSettlementTotal,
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
      expenses,
      suggestedTransfers: transfers,
      settlements,
      pendingSettlementsForMe,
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
      historyPaging: buildPagingMeta(
        revision,
        pageSize,
        groupId,
        currentUserId,
        expenses,
        expensesHasMore,
        settlements,
        settlementsHasMore,
        pendingSettlementsForMe,
        pendingHasMore,
      ),
    };

    const measure = (): number => {
      detail.historyPaging = buildPagingMeta(
        revision,
        pageSize,
        groupId,
        currentUserId,
        expenses,
        expensesHasMore,
        settlements,
        settlementsHasMore,
        pendingSettlementsForMe,
        pendingHasMore,
      );
      const envelope = options.wrapResponse ? options.wrapResponse(detail) : detail;
      return Buffer.byteLength(JSON.stringify(envelope), "utf8");
    };

    let currentBytes = measure();
    if (currentBytes > maxResponseBytes) {
      const expSizes = estimateArrayItemBytes(expenses);
      const setSizes = estimateArrayItemBytes(settlements);
      const pendSizes = estimateArrayItemBytes(pendingSettlementsForMe);
      let expTotalBytes = expSizes.reduce((a, b) => a + b, 0);
      let setTotalBytes = setSizes.reduce((a, b) => a + b, 0);
      let pendTotalBytes = pendSizes.reduce((a, b) => a + b, 0);

      while (currentBytes > maxResponseBytes) {
        let excess = currentBytes - maxResponseBytes;
        let trimmedAny = false;
        while (excess > 0) {
          const candidates: Array<{ key: "expenses" | "settlements" | "pendingForMe"; bytes: number }> = [];
          if (expenses.length > 1) candidates.push({ key: "expenses", bytes: expTotalBytes });
          if (settlements.length > 1) candidates.push({ key: "settlements", bytes: setTotalBytes });
          if (pendingSettlementsForMe.length > 1) {
            candidates.push({ key: "pendingForMe", bytes: pendTotalBytes });
          }
          if (candidates.length === 0) break;
          candidates.sort((a, b) => b.bytes - a.bytes);
          const chosen = candidates[0].key;
          if (chosen === "expenses") {
            expenses.pop();
            const dropped = expSizes.pop() || 0;
            expTotalBytes -= dropped;
            expensesHasMore = true;
            excess -= dropped;
          } else if (chosen === "settlements") {
            settlements.pop();
            const dropped = setSizes.pop() || 0;
            setTotalBytes -= dropped;
            settlementsHasMore = true;
            excess -= dropped;
          } else {
            pendingSettlementsForMe.pop();
            const dropped = pendSizes.pop() || 0;
            pendTotalBytes -= dropped;
            pendingHasMore = true;
            excess -= dropped;
          }
          trimmedAny = true;
        }
        if (!trimmedAny) {
          throw new PagedResponseTooLargeError();
        }
        currentBytes = measure();
      }
    }

    return detail;
  }

  function computeGroupNetBalances(groupId: number): Map<number, number> {
    const members = db
      .prepare("SELECT user_id FROM linked_group_members WHERE group_id = ?")
      .all(groupId) as Array<{ user_id: number }>;
    const netByUser = new Map<number, number>();
    for (const m of members) {
      netByUser.set(Number(m.user_id), 0);
    }

    const paidRows = db
      .prepare(
        `SELECT payer_user_id AS user_id, COALESCE(SUM(total_amount), 0) AS total
         FROM linked_expenses WHERE group_id = ? GROUP BY payer_user_id`,
      )
      .all(groupId) as Array<{ user_id: number; total: number }>;
    for (const r of paidRows) {
      const uid = Number(r.user_id);
      netByUser.set(uid, (netByUser.get(uid) || 0) + Number(r.total));
    }

    const shareRows = db
      .prepare(
        `SELECT s.user_id, COALESCE(SUM(s.share_amount), 0) AS total
         FROM linked_expense_splits s
         JOIN linked_expenses e ON e.id = s.expense_id
         WHERE e.group_id = ?
         GROUP BY s.user_id`,
      )
      .all(groupId) as Array<{ user_id: number; total: number }>;
    for (const r of shareRows) {
      const uid = Number(r.user_id);
      netByUser.set(uid, (netByUser.get(uid) || 0) - Number(r.total));
    }

    const outRows = db
      .prepare(
        `SELECT from_user_id AS user_id, COALESCE(SUM(amount), 0) AS total
         FROM linked_settlements
         WHERE group_id = ? AND status = 'CONFIRMED'
         GROUP BY from_user_id`,
      )
      .all(groupId) as Array<{ user_id: number; total: number }>;
    for (const r of outRows) {
      const uid = Number(r.user_id);
      netByUser.set(uid, (netByUser.get(uid) || 0) + Number(r.total));
    }

    const inRows = db
      .prepare(
        `SELECT to_user_id AS user_id, COALESCE(SUM(amount), 0) AS total
         FROM linked_settlements
         WHERE group_id = ? AND status = 'CONFIRMED'
         GROUP BY to_user_id`,
      )
      .all(groupId) as Array<{ user_id: number; total: number }>;
    for (const r of inRows) {
      const uid = Number(r.user_id);
      netByUser.set(uid, (netByUser.get(uid) || 0) - Number(r.total));
    }

    return netByUser;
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

    const expenseTotals = db
      .prepare(
        `SELECT group_id, COUNT(*) AS cnt, COALESCE(SUM(total_amount), 0) AS total
         FROM linked_expenses
         WHERE group_id IN (${placeholders})
         GROUP BY group_id`,
      )
      .all(...groupIds) as Array<{ group_id: number; cnt: number; total: number }>;

    const paidByUserRows = db
      .prepare(
        `SELECT group_id, payer_user_id AS user_id, COALESCE(SUM(total_amount), 0) AS total
         FROM linked_expenses
         WHERE group_id IN (${placeholders})
         GROUP BY group_id, payer_user_id`,
      )
      .all(...groupIds) as Array<{ group_id: number; user_id: number; total: number }>;

    const shareByUserRows = db
      .prepare(
        `SELECT e.group_id, s.user_id, COALESCE(SUM(s.share_amount), 0) AS total
         FROM linked_expense_splits s
         JOIN linked_expenses e ON e.id = s.expense_id
         WHERE e.group_id IN (${placeholders})
         GROUP BY e.group_id, s.user_id`,
      )
      .all(...groupIds) as Array<{ group_id: number; user_id: number; total: number }>;

    const settledOutRows = db
      .prepare(
        `SELECT group_id, from_user_id AS user_id, COALESCE(SUM(amount), 0) AS total
         FROM linked_settlements
         WHERE group_id IN (${placeholders}) AND status = 'CONFIRMED'
         GROUP BY group_id, from_user_id`,
      )
      .all(...groupIds) as Array<{ group_id: number; user_id: number; total: number }>;

    const settledInRows = db
      .prepare(
        `SELECT group_id, to_user_id AS user_id, COALESCE(SUM(amount), 0) AS total
         FROM linked_settlements
         WHERE group_id IN (${placeholders}) AND status = 'CONFIRMED'
         GROUP BY group_id, to_user_id`,
      )
      .all(...groupIds) as Array<{ group_id: number; user_id: number; total: number }>;

    const pendingStatsRows = db
      .prepare(
        `SELECT group_id,
                COUNT(*) AS pending_count,
                SUM(CASE WHEN to_user_id = ? THEN 1 ELSE 0 END) AS pending_for_me
         FROM linked_settlements
         WHERE group_id IN (${placeholders}) AND status = 'PENDING_CONFIRMATION'
         GROUP BY group_id`,
      )
      .all(currentUserId, ...groupIds) as Array<{
      group_id: number;
      pending_count: number;
      pending_for_me: number;
    }>;

    const membersByGroup = bucketByGroup(memberRows);
    const expenseStatsByGroup = new Map<number, { cnt: number; total: number }>();
    for (const r of expenseTotals) {
      expenseStatsByGroup.set(Number(r.group_id), { cnt: Number(r.cnt), total: Number(r.total) });
    }
    const pendingByGroup = new Map<number, { pending: number; forMe: number }>();
    for (const r of pendingStatsRows) {
      pendingByGroup.set(Number(r.group_id), {
        pending: Number(r.pending_count || 0),
        forMe: Number(r.pending_for_me || 0),
      });
    }

    const netMaps = new Map<number, Map<number, number>>();
    for (const g of groupIds) {
      const m = new Map<number, number>();
      for (const mem of membersByGroup.get(g) || []) m.set(Number(mem.user_id), 0);
      netMaps.set(g, m);
    }
    for (const r of paidByUserRows) {
      const m = netMaps.get(Number(r.group_id));
      if (m) m.set(Number(r.user_id), (m.get(Number(r.user_id)) || 0) + Number(r.total));
    }
    for (const r of shareByUserRows) {
      const m = netMaps.get(Number(r.group_id));
      if (m) m.set(Number(r.user_id), (m.get(Number(r.user_id)) || 0) - Number(r.total));
    }
    for (const r of settledOutRows) {
      const m = netMaps.get(Number(r.group_id));
      if (m) m.set(Number(r.user_id), (m.get(Number(r.user_id)) || 0) + Number(r.total));
    }
    for (const r of settledInRows) {
      const m = netMaps.get(Number(r.group_id));
      if (m) m.set(Number(r.user_id), (m.get(Number(r.user_id)) || 0) - Number(r.total));
    }

    return groupRows.map((g) => {
      const groupId = Number(g.id);
      const groupMembers = membersByGroup.get(groupId) || [];
      const memberIds = groupMembers.map((m) => Number(m.user_id));
      const netByUser = netMaps.get(groupId) || new Map<number, number>();
      const expStats = expenseStatsByGroup.get(groupId) || { cnt: 0, total: 0 };
      const pendStats = pendingByGroup.get(groupId) || { pending: 0, forMe: 0 };

      const suggestedTransferCount = computeMinCashFlow(
        memberIds.map((uid) => ({
          userId: uid,
          netAmount: netByUser.get(uid) || 0,
        })),
      ).length;

      return {
        id: groupId,
        name: g.name,
        groupType: g.group_type,
        description: g.description,
        inviteCode: g.invite_code,
        inviteQrPayload: `studentwallet://join?code=${g.invite_code}`,
        creatorUserId: Number(g.creator_user_id),
        createdAt: Number(g.created_at),
        totalSpend: expStats.total,
        currentUserNetBalance: netByUser.get(currentUserId) || 0,
        pendingConfirmationsForMe: pendStats.forMe,
        memberCount: memberIds.length,
        expenseCount: expStats.cnt,
        pendingSettlementCount: pendStats.pending,
        suggestedTransferCount,
      };
    });
  }

  return {
    assertMembership,
    appendAudit,
    computeGroupNetBalances,
    buildGroupDetail,
    buildGroupSummaries,
  };
}

export type GroupQueries = ReturnType<typeof createGroupQueries>;
