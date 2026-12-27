# ADR-007: Recurring Expense Schedules in `.wallet` v2 Backup/Restore

- **Status**: Implemented (codec in Plan `047`; live `RecurringBackupPort` + `.wallet` v2 archive & worker coordination in Plan `072`)
- **Date**: 2026-12-26
- **Related**: `core/.../domain/backup/RecurringScheduleBackupCodec.kt`, `feature/transaction/.../recurring/RecurringStore.kt`, `feature/security/.../backup/WalletBackupManager.kt`, Plan `047`

## 1. Context & Problem

Recurring expense schedules live inside the `monthly_expenses` Preferences DataStore (`:feature:transaction`), outside Room's `student_wallet.db`. Because `.wallet` v2 backups archive only the SQLite database and receipt files, migrating devices silently drops every monthly rent/utility schedule, and restoring on the same device risks `RecurringWorker` posting against stale `categoryId`s during database replacement.

## 2. Decision — Optional v2 Archive Entry (`recurring_schedules.json`)

- Store a versioned JSON payload `{ "schemaVersion": 1, "schedules": [...] }` as an optional entry named `recurring_schedules.json` inside `.wallet` v2 ZIP archives alongside `student_wallet.db` and `receipts/`.
- Older `.wallet` v1/v2 archives without `recurring_schedules.json` continue to restore normally without failing.
- Volatile `pendingId` fields are intentionally omitted from export/restore so restored schedules never reference non-existent local transaction rows.

## 3. Decision — Module Boundary & Worker Coordination

- Keep strict module isolation (`:feature:security` must never import `:feature:transaction`).
- Define a `:core` port (`RecurringBackupPort`: `exportSnapshot()`, `pauseWorker()`, `replaceFromSnapshot(schedules)`, `resumeWorker()`) implemented in `:feature:transaction` and injected via Koin.
- Before swapping Room DB during restore: cancel/await `RecurringWorker` and acquire `RecurringStore.mutex`.
- After restoring Room DB: run `RecurringScheduleBackupCodec.reconcileAgainstCategories(...)` against the restored `EXPENSE` category IDs to drop or remap orphaned schedules, then re-enqueue `RecurringWorker`.

## 4. Open Questions & Rollout Outline

1. When restoring an older `.wallet` archive lacking `recurring_schedules.json`, should existing device recurring schedules be kept intact or cleared?
2. Should schedules referencing a missing `EXPENSE` category ID be skipped and reported in the restore summary, or remapped to the first restored `EXPENSE` category?
3. Rollout steps after sign-off: add `RecurringBackupPort` in `:core`, implement adapter in `:feature:transaction`, wire into `WalletBackupManager` / `WalletBackupCoordinator`, and add full v2 round-trip tests.
