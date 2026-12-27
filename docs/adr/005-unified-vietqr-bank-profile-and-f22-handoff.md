# ADR-005: Unified Local-First VietQR `BankProfile` & Pre-Filled Group → F22 Handoff

- **Status**: Proposed (Group → F22 pre-fill handoff implemented in Plan `045`; `LocalBankProfileRepository` unification pending sign-off)
- **Date**: 2026-12-26
- **Related**: `core/.../account/AccountModels.kt`, `core/.../domain/payment/VietQrPrefillDraft.kt`, `feature/scanner/.../debt/DebtStore.kt`, `app/.../MainActivity.kt`, Plan `045`

## 1. Context & Problem

`BankProfile` (`bankBin`, `bankName`, `accountNumber`, `accountName`) now lives in `:core` and Settings, yet F22 ("Thu tiền bằng QR" in `:feature:scanner`) stores a separate `ReceivingAccount` inside `scanner_debts` DataStore. In addition, `:feature:group`'s `onOpenVietQrPayment` previously navigated to a blank `ScannerRoutes.DEBT` screen instead of pre-filling the transfer amount and memo (unlike `:feature:assistant`).

## 2. Decision 1 — Pre-Filled Group → F22 Handoff (Implemented)

- Add pure-Kotlin `VietQrPrefillDraft(amount, note)` in `:core` with `fromSettlement(groupName, fromName, toName, amount)` returning `null` for non-positive amounts and a sanitized memo `<= 50` chars.
- Pass `VietQrPrefillDraft?` through `GroupEffect.OpenVietQrPayment` → `GroupScreen.onOpenVietQrPayment` → `MainActivity` → `ScannerRoutes.debtRequest(draft.amount, draft.note)` (falling back to `ScannerRoutes.DEBT` when `null`).

## 3. Decision 2 — Local-First `LocalBankProfileRepository` (Design Spec)

- Introduce a local-first `LocalBankProfileRepository` in `:core` backed by Preferences DataStore excluded from Android Auto Backup (`backup_rules.xml` & `data_extraction_rules.xml`).
- Seed F22's default `ReceivingAccount` from this single local profile (100% offline-capable).
- Sync upward to `server/` (`PUT /api/auth/me/profile`) only when the user is signed in.
- Keep each historical F22 `DebtRequest`'s embedded `ReceivingAccount` snapshot immutable so past payment records never shift when bank details change.

## 4. Open Questions & Rollout Outline

1. Should an existing F22 `ReceivingAccount` migrate automatically into `LocalBankProfileRepository` on first read when the Settings profile is blank?
2. When signed in on a second device with a newer server `BankProfile`, should the app prompt before overwriting the local profile or apply last-write-wins?
