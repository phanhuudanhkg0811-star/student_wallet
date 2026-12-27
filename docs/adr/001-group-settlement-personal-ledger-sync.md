# ADR 001: Group Settlement ↔ Personal Ledger Sync

- **Status**: Accepted & Implemented (Plan `042` — nullable soft-link `linkedTransactionId` + index on `group_settlements`)
- **Date**: 2026-12-26
- **Context Commit**: `2c71fb4`
- **Scope**: `:core`, `:feature:group` (follow-up Room v4→v5 migration & UI rollout)

## 1. Context & Problem

In StudentWallet, group expense sharing and the personal ledger are currently stored in disconnected tables:

- `group_settlements` (`GroupSettlementEntity` in `core/src/main/java/com/example/student_wallet/core/data/local/entity/GroupEntities.kt`) stores `id`, `groupId`, `fromMemberId`, `toMemberId`, `amount`, `note`, `settledAtMillis`, `isReverted`, and `revertedAtMillis` — with no link to a personal transaction.
- `transactions` (`TransactionEntity` in `core/src/main/java/com/example/student_wallet/core/data/local/entity/TransactionEntity.kt`) backs Home balance, monthly budgets, analytics, and soft-deletion (`isDeleted: Boolean`).

Because the app enforces strict module isolation (`:feature:group` and `:feature:transaction` depend only on `:core` and never cross-import each other), any cross-ledger mapping and transactional bridge must live in `:core`.

Without a link between the two ledgers, students must double-enter every paid or received group debt to keep their personal balance accurate. Conversely, naively auto-inserting personal transactions risks double-counting expenses, inverting cashflow polarity, or leaving orphaned transactions after `safeRevertSettlement()`.

## 2. Decision — Opt-In Toggle & Direction Rules

1. **Opt-in per settlement**: Add `syncToPersonalLedger: Boolean = false` (default off) on `DebtSettlementDraft` (`core/src/main/java/com/example/student_wallet/core/domain/model/GroupModels.kt`), optionally pre-filled from a user preference stored in `DataStore`.
2. **Strict polarity from `isCurrentUser`**: Direction is derived exclusively from `MemberEntity.isCurrentUser` (projected to `GroupMember.isCurrentUser`):
   - `fromMember.isCurrentUser && !toMember.isCurrentUser` → `TransactionType.EXPENSE` (user paid debt).
   - `toMember.isCurrentUser && !fromMember.isCurrentUser` → `TransactionType.INCOME` (user received reimbursement).
   - Neither member is current user (third-party settlement), both are flagged as current user, or `fromMember.id == toMember.id` (self-transfer) → **no personal transaction created** (`SettlementLedgerProjection.NotApplicable`).
3. **Positive amounts only**: `amount <= 0L` yields `SettlementLedgerProjection.NotApplicable`.
4. **Domain contract**: Pure-Kotlin projection lives in `core/src/main/java/com/example/student_wallet/core/domain/group/GroupSettlementLedgerMapper.kt` returning the sealed `SettlementLedgerProjection` (`Ready`, `NotApplicable`, `MissingCategory`).

## 3. Decision — Category Resolution & Note Format

- **Category resolution**:
  1. Prefer caller-selected `preferredCategoryId` when a category exists with matching `id == preferredCategoryId && type == resolvedType`.
  2. Otherwise fall back to the first category matching `type == resolvedType && id > 0L`. This stays deterministic across all 10 supported display languages (`AppLanguage`: `vi`, `en`, `ja`, `ko`, `zh-CN`, `th`, `fr`, `de`, `es`, `pt`) without relying on hardcoded localized category names.
  3. If no category of the resolved `TransactionType` exists, return `SettlementLedgerProjection.MissingCategory` rather than inserting a broken row.
- **Note format**:
  - Header: `"[<groupName>] <fromName> → <toName>"`
  - Optional note appended as `": <trimmedNote>"` when non-blank.
  - Truncated cleanly to `GroupSettlementLedgerMapper.MAX_NOTE_LENGTH` (`200` UTF-16 code units) without splitting a surrogate pair (dropping a trailing high surrogate if the boundary falls mid-emoji).

## 4. Decision — Atomicity, Room v5 Schema & Safe Revert

The current database is `AppDatabase` `version = 4` (`core/src/main/java/com/example/student_wallet/core/data/local/AppDatabase.kt`). The follow-up rollout will introduce `MIGRATION_4_5` in `core/src/main/java/com/example/student_wallet/core/data/local/AppDatabaseMigrations.kt`:

- Add nullable `linkedTransactionId: Long? = null` to `group_settlements` (with `ON DELETE SET NULL` referencing `transactions(id)` or explicit cleanup on transaction deletion) and an index on `linkedTransactionId`.
- In `OfflineGroupRepository.recordSettlement(...)`, execute both the `group_settlements` insert and (when opted in and `SettlementLedgerProjection.Ready`) the `transactions` insert inside a single `database.withTransaction { ... }` block so partial writes cannot happen.
- In `OfflineGroupRepository.safeRevertSettlement(settlementId)`, if `linkedTransactionId != null`, soft-delete the linked row in `transactions` (`isDeleted = true`) inside the same Room transaction (when not already deleted), keeping group balances and personal balances 100% consistent and reversible.
- Existing `group_settlements` rows migrate with `linkedTransactionId = NULL` and require no backfill.

## 5. Alternatives Considered & Open Questions for Team Sign-off

### Alternatives considered

- **Sync raw group expenses instead of settlements**: Rejected as the default because it causes double-counting whenever the payer already logged a shared bill (e.g., dinner or rent) in their personal ledger. Syncing at settlement time reflects actual cash movement out of or back into the student's wallet.
- **Always-on automatic sync**: Rejected because it risks surprising existing users and duplicating manual entries they already logged before upgrading.
- **Feature-to-feature call from `:feature:group` to `:feature:transaction`**: Disallowed by repository module boundaries; placing the mapper and transactional write in `:core` keeps both features decoupled.

### Open questions for team sign-off

1. **Linked (Online) group settlements**: Should confirmed remote settlements (`LinkedSettlementStatus.CONFIRMED` in `feature/group/src/main/java/com/example/student_wallet/feature/group/sync/GroupSyncModels.kt`) also expose a one-tap *"Log to Personal Ledger"* action once confirmed?
2. **Foreign key vs. soft link**: Should `linkedTransactionId` declare a SQLite foreign key (`ON DELETE SET NULL`) to `transactions(id)` (requiring table rebuild in `MIGRATION_4_5`), or stay a plain indexed nullable column managed explicitly by repository transactions?
3. **Remembered defaults**: Should `DataStore` remember separate default categories for `EXPENSE` vs `INCOME` settlements, or prompt per settlement?

## 6. Follow-up Implementation Plan Outline

After team sign-off on this ADR:

1. **Room v4→v5 migration**: Add `linkedTransactionId: Long? = null` to `GroupSettlementEntity`, add `MIGRATION_4_5` in `AppDatabaseMigrations.kt`, export schema JSON `5.json`, and add a `MigrationTestHelper` case in `GroupDatabaseMigrationTest.kt`.
2. **Repository integration**: Extend `DebtSettlementDraft` with `syncToPersonalLedger: Boolean = false`, `paymentMethod: PaymentMethod`, and `preferredCategoryId: Long? = null`; update `OfflineGroupRepository.recordSettlement` and `safeRevertSettlement` to call `GroupSettlementLedgerMapper` inside `database.withTransaction`.
3. **UI & localization**: Add an opt-in switch (plus optional payment method/category selector when enabled) in `SettlementConfirmSheet` (`feature/group/src/main/java/com/example/student_wallet/feature/group/ui/GroupSettlementSection.kt`), and add localized string resources across all 10 languages (`values/` + `values-{de,en,es,fr,ja,ko,pt,th,zh-rCN}/`).
