import crypto from "node:crypto";
import { z } from "zod";

export const createGroupSchema = z.object({
  name: z.string().trim().min(1, "Vui lòng nhập tên nhóm.").max(80),
  groupType: z.string().trim().max(30).optional().default("GENERAL"),
  description: z.string().trim().max(240).optional().default(""),
});

export const joinGroupSchema = z.object({
  inviteCode: z.string().trim().min(4, "Vui lòng nhập mã mời nhóm.").max(120),
});

export const addExpenseSchema = z.object({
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
  clientMutationId: z.string().trim().min(8).max(128).optional(),
});

export const submitSettlementSchema = z.object({
  toUserId: z.number().int().positive("Thiếu người nhận tiền."),
  amount: z.number().int().positive("Số tiền phải lớn hơn 0.").max(999_000_000),
  transferMemo: z.string().trim().max(60).optional(),
  transactionRef: z.string().trim().max(80).optional().default(""),
  note: z.string().trim().max(240).optional().default(""),
  proofImageBase64: z.string().max(4_000_000).optional().default(""),
  notifyEmail: z.string().trim().max(120).email("Gmail không hợp lệ.").or(z.literal("")).optional().default(""),
  clientMutationId: z.string().trim().min(8).max(128).optional(),
});

export const rejectSettlementSchema = z.object({
  reason: z.string().trim().min(1, "Vui lòng nhập lý do.").max(200),
});

export const remindPaymentSchema = z.object({
  toUserId: z.number().int().positive("Thiếu thành viên cần nhắc."),
  amount: z.number().int().positive("Số tiền phải lớn hơn 0.").max(999_000_000),
  message: z.string().trim().max(160).optional().default(""),
});

export const addGuestMemberSchema = z.object({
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

export const offlineConfirmSettlementSchema = z.object({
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
  clientMutationId: z.string().trim().min(8).max(128).optional(),
});

export function extractClientMutationId(
  headerValue: string | undefined,
  bodyValue: string | undefined,
): string | null {
  const raw = (headerValue?.trim() || bodyValue?.trim() || "");
  if (raw.length < 8 || raw.length > 128) return null;
  return raw;
}

export function computeMutationFingerprint(parts: Record<string, unknown>): string {
  return crypto.createHash("sha256").update(JSON.stringify(parts)).digest("hex");
}

export const offlineSettlementEmailSchema = z.object({
  recipientEmail: z.string().trim().max(120).email("Vui lòng nhập đúng định dạng Gmail."),
  groupName: z.string().trim().min(1).max(100),
  fromName: z.string().trim().min(1).max(80),
  toName: z.string().trim().min(1).max(80),
  amount: z.number().int().positive().max(999_000_000),
  currency: z.string().trim().max(10).optional().default("VND"),
  note: z.string().trim().max(240).optional().default(""),
});

export function formatVnd(amount: number): string {
  return `${amount.toLocaleString("vi-VN")} đ`;
}

export function normalizeInviteCode(raw: string): string {
  const trimmed = raw.trim();
  const uriMatch = /[?&]code=([A-Za-z0-9-]+)/i.exec(trimmed);
  const extracted = uriMatch ? uriMatch[1] : trimmed;
  return extracted.toUpperCase();
}

export function sanitizeMemoText(raw: string): string {
  return raw
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .replace(/đ/g, "d")
    .replace(/Đ/g, "D")
    .replace(/[^A-Za-z0-9 ]/g, " ")
    .replace(/\s+/g, " ")
    .trim();
}
