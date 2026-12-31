# ADR 010: Recurring bill restore preview

- **Status**: Accepted & Implemented
- **Date**: 2026-12-29
- **Scope**: `:core`, `:feature:security`, and restore confirmation UI
- **Related**: [ADR-007](007-recurring-schedules-backup-restore.md), `core/.../domain/backup/RecurringScheduleBackupCodec.kt`, `feature/security/.../backup/WalletModels.kt`, `feature/security/.../backup/WalletBackupManager.kt`

## 1. Context & Problem

A student restoring a `.wallet` backup currently sees transaction, category, and receipt counts before confirming. The same restore can silently retain existing recurring bills, replace them with fewer bills than expected, or replace them with zero bills because their categories are missing. Without recurring-schedule preview information, the confirmation screen cannot tell the student which outcome will occur.

[ADR-007](007-recurring-schedules-backup-restore.md) stores schedules as an optional `recurring_schedules.json` entry inside `.wallet` v2 archives, keeps strict module isolation (`:feature:security` never imports `:feature:transaction`), coordinates `RecurringWorker` across restore, and preserves older archives without the entry. This proposal keeps ADR-007, the archive format, the current retention contract, worker coordination, and rollback intact.

Current code behavior (line numbers verified at `ca98b46`, with shifts from unmerged Plan 089 commit `f02ff25` noted in parentheses):

- **Inspection preview models:** `WalletModels.kt:36–51` defines `BackupPreviewInfo` and `RestoreSummary` with `transactionCount`, `categoryCount`, and `receiptCount` only.
- **Staged inspection:** `WalletBackupManager.kt:160–193` unpacks the backup into a staging directory, calls `verifyStagedDatabase(...)` (`678–695`; post-089 `697–714`), opens the staged SQLite file with `SQLiteDatabase.OPEN_READONLY` (`685`; post-089 `704`), and stores a `StagedRestoreSession` carrying `preview` and `extracted`.
- **Confirmation decode and reconcile:** `executeStagedRestore(...)` (`220–233`; post-089 `221–234`) decodes `session.extracted.recurringSchedulesJson` with `RecurringScheduleBackupCodec.decode(raw)` and throws `WalletBackupException(IO_FAILURE, ...)` on failure. After applying the database and settings (`342–356`; post-089 `343–357`), if `decodedSchedules != null`, it queries `SELECT id FROM categories WHERE type = 'EXPENSE'` on the restored live Room database, runs `RecurringScheduleBackupCodec.reconcileAgainstCategories(decodedSchedules, expenseCategoryIds)`, and calls `recurring.replaceFromSnapshot(plan.validSchedules)`.
- **Codec deduplication and partitioning:** `RecurringScheduleBackupCodec.kt:58–96,98–104` validates `schemaVersion == 1`, limits `schedules` to `MAX_SCHEDULES` (`500`), validates each entry's fields, keeps the first duplicate ID via `LinkedHashMap.putIfAbsent`, and partitions deduplicated schedules with `schedules.partition { it.categoryId in restoredExpenseCategoryIds }`, returning `RecurringRestorePlan(validSchedules, skippedCount)`.
- **Empty-export omission policy:** `WalletBackupManager.kt:609–614` omits `recurring_schedules.json` (`null`) when the exported schedule list is empty. Plan 089 (`f02ff25`) moves the read inside `restoreMutex.withLock` and `recurringBackupPort.withRestoreLock` via `recurring.exportSnapshotLocked()` (`617`) and keeps the identical omission rule (`621–625`).
- **Absent-entry retention and ambiguity:** `WalletBackupManagerTest.kt:445–462` verifies `missingRecurringEntryRetainsSchedulesAndCoordinatesWorker()`: when `recurring_schedules.json` is absent, existing local schedules are retained while the worker is still paused and resumed. Because empty exports are also omitted, an absent entry does not reveal whether the backup came from an older app version, had zero schedules at export time, or omitted the entry for another reason.
- **Older schema restore copy:** `replaceDatabaseFromFile(...)` (`725–759`; post-089 `744–778`) clears live user tables and copies only `commonTables` and `commonCols` from the backup DB opened with `SQLiteDatabase.OPEN_READONLY` (`732`; post-089 `751`). An older staged database may therefore lack the `categories` table or its `type` column.

## 2. Options

| Option | Clarity | Extra inspection work | Privacy | Older DB compatibility |
| --- | --- | --- | --- | --- |
| Current counts only | Low. Shows transactions, categories, and receipts only; students cannot tell Retain vs Replace or spot skipped schedules. | None. | Highest; exposes no recurring metadata. | Unchanged, because no recurring inspection runs. |
| Payload-presence warning | Medium-low. Says whether `recurring_schedules.json` is present or absent, distinguishing Retain from possible Replace, but hides `skippedCount`, duplicates, and zero-valid replacements. | Negligible (null check on the already extracted JSON string). | High; exposes presence bit only. | High; does not query the staged database schema. |
| Computed staged preview (Recommended) | High. Reports Retain vs Replace, post-deduplication valid count, `skippedCount`, explicit zero replacement, and invalid or unavailable states before confirmation. | Small. Decodes up to 500 JSON entries and runs one `OPEN_READONLY` category ID query on the staged DB already opened in `verifyStagedDatabase`. | High when restricted to counts and outcome mode (no bill names, amounts, category names, or `pendingId`s). | Requires graceful fallback: if the staged DB lacks `categories` or `type`, report preview unavailable instead of inferring zero. |

**Recommendation.** Adopt the **computed staged preview**. It directly answers what will happen to recurring bills using the same codec already shared in `:core`, adds minimal work during staging, and avoids leaking bill details.

**When to reject this option.** Reject or defer computed staged preview if reading staged category IDs proves unsafe across supported older schemas, if privacy review forbids even recurring counts before confirmation, or if product review concludes that a simpler payload-presence warning meets student needs without confirmation-time mismatch handling.

**Example copy (preview only; resource-backed in implementation):**

- **Retain (absent entry):**
  - **English:** “Recurring bills: Not included in this backup. Your existing recurring bills on this device will be kept.”
  - **Tiếng Việt:** “Chi tiêu định kỳ: Không có trong bản sao lưu này. Các khoản định kỳ hiện có trên thiết bị sẽ được giữ nguyên.”
- **Replace (valid and skipped counts):**
  - **English:** “Recurring bills: Replaces your existing schedules with 1 bill from this backup (1 skipped because its expense category is missing).”
  - **Tiếng Việt:** “Chi tiêu định kỳ: Thay thế các lịch hiện có bằng 1 khoản từ bản sao lưu này (bỏ qua 1 khoản do thiếu danh mục chi).”

## 3. Recommendation

Add a structured recurring preview result to the staged inspection output (`BackupPreviewInfo` or a sibling preview field) without changing the `.wallet` archive format or introducing any new archive flag.

**Codec and staged-database reconciliation.** During inspection, if `extracted.recurringSchedulesJson` is non-null:

1. Decode the payload using `RecurringScheduleBackupCodec.decode(raw)`.
2. Query `SELECT id FROM categories WHERE type = 'EXPENSE'` on the verified `SQLiteDatabase.OPEN_READONLY` **staged database** (never the live database).
3. Run `RecurringScheduleBackupCodec.reconcileAgainstCategories(decoded, stagedExpenseCategoryIds)` to produce `RecurringRestorePlan(validSchedules, skippedCount)`.
4. Compute all displayed counts **after deduplication** (first duplicate ID wins, matching `decode`). Never report raw JSON array length as the restored count.

**Outcome states.** Model preview outcomes distinctly instead of collapsing them into a single nullable integer:

- **Absent entry (`recurringSchedulesJson == null`):** Outcome is **Retain**. State clearly that local recurring bills will be kept, and note neutrally that the backup does not include recurring schedules (without claiming whether the backup was older or empty at export time).
- **Present empty (`{"schemaVersion":1,"schedules":[]}`):** Outcome is **Replace** with `validCount = 0`, `skippedCount = 0`. Expose this explicitly as a destructive zero replacement that clears existing local recurring bills.
- **Present non-empty with valid and/or skipped schedules:** Outcome is **Replace** with `validSchedules.size` and `skippedCount`. When `validSchedules.isEmpty()` and `skippedCount > 0` (**All orphaned**), expose this explicitly as a destructive zero replacement caused by missing staged expense categories.
- **Invalid payload:** Decoding failure (corrupt JSON, unsupported `schemaVersion`, out-of-range fields, blank required strings, or count exceeding `MAX_SCHEDULES`) fails inspection or marks the recurring payload invalid and **blocks confirmation** before any destructive write.
- **Unavailable (older schema or inspection error):** If the staged database lacks the `categories` table or its `type` column, or the read-only category query fails, report the recurring preview as unavailable. Never infer zero valid schedules or zero skipped schedules from an error.

**Confirmation revalidation and mismatch guard.** Inside `executeStagedRestore(...)`, after applying the restored database and before replacing schedules, recompute `RecurringRestorePlan` against the restored live `EXPENSE` category IDs (using the same codec and query as today). Compare the outcome mode, `validSchedules.size`, and `skippedCount` against the previewed result shown to the user:

- If they match, proceed with `recurring.replaceFromSnapshot(plan.validSchedules)` and `recurring.resumeWorker()`.
- On **Preview mismatch** (for example, schema adaptation altered available `EXPENSE` categories or the staged session changed), abort before committing destructive changes (or trigger rollback if the database has already been swapped), leave live schedules intact via the recovery snapshot, and require renewed user review with the updated preview. Never silently apply a different count than previewed.

**No side effects during preview.** Inspection must only read the decrypted staged archive and `OPEN_READONLY` staged database. It must not pause `RecurringWorker`, acquire a live restore lock, modify DataStore or Room, or create recovery snapshots.

**Privacy and scope guardrails.** Keep preview data free of bill names, amounts, category names, and device-local `pendingId`s unless explicitly approved in a future ADR. Preserve ADR-007's module boundaries, current retention policy, worker pause/resume sequence, and rollback behavior (including restoring local schedules when `recoveryCopy.hasRecurringSnapshot` is true).

## 4. Worked cases

The `Duplicate ID` case reuses `RecurringScheduleBackupCodecTest.kt:66–85` (`assertEquals(2, decoded.size)`): two entries share ID `"dup"` (`"First"` with `categoryId = 1` and `"Second"` with `categoryId = 1`), and one entry `"orphan"` has `categoryId = 999`. Reconciling against staged `EXPENSE` category IDs `{1, 2}` keeps `"First"` and yields `validSchedules.size = 1`, `skippedCount = 1`.

| Case | Initial state (live / staged / entry) | Proposed message | Confirm eligibility | Outcome |
| --- | --- | --- | --- | --- |
| Duplicate ID + orphan (`RecurringScheduleBackupCodecTest.kt:66–85`) | Live has 2 bills. Staged `EXPENSE` IDs `{1, 2}`. Entry has 3 raw objects: `"dup"` (`First`, cat 1), `"dup"` (`Second`, cat 1), `"orphan"` (cat 999). | Replace: replaces local schedules with 1 valid bill (`1` skipped due to missing category). Deduplication applied; no names or amounts shown. | Eligible | Replaces local schedules with `["dup" ("First")]`; `skippedCount = 1`. |
| Different live vs staged category IDs | Live `EXPENSE` IDs `{10, 20}` (2 bills). Staged `EXPENSE` IDs `{1, 2}`. Entry has 1 bill with `categoryId = 1`. | Replace: replaces local schedules with 1 valid bill (`0` skipped). Reconciled against staged DB `{1, 2}`, not live `{10, 20}`. | Eligible | After DB swap, live has `{1, 2}`; replaces local schedules with the 1 valid bill. |
| Absent entry (local bills retained) | Live has 2 bills. Staged `EXPENSE` IDs `{1, 2}`. `recurring_schedules.json` is absent (`null`). | Retain: no recurring schedules included in this backup; existing local recurring bills will be kept. Does not assert why entry is absent. | Eligible | Retains both local bills (`replaceFromSnapshot` not called); pauses and resumes worker. |
| Present empty | Live has 2 bills. Staged `EXPENSE` IDs `{1, 2}`. Entry is `{"schemaVersion":1,"schedules":[]}`. | Replace (destructive zero): replaces existing schedules with 0 bills. Existing recurring bills on this device will be cleared. | Eligible after explicit zero-replacement visibility/warning | Clears local schedules (`replaceFromSnapshot(emptyList())`); resumes worker. |
| All orphaned | Live has 2 bills. Staged `EXPENSE` IDs `{1, 2}`. Entry has 2 bills, both with `categoryId = 999`. | Replace (destructive zero): 0 valid bills can be restored (`2` skipped because their categories are missing). Existing bills will be cleared. | Eligible after explicit zero-replacement visibility/warning | Clears local schedules (`replaceFromSnapshot(emptyList())`); `skippedCount = 2`. |
| Invalid payload | Live has 2 bills. Staged `EXPENSE` IDs `{1, 2}`. Entry is corrupt JSON, unsupported `schemaVersion`, out-of-range field, or `>500` schedules. | Error: recurring schedule data in this backup is invalid and cannot be restored. | Blocked | Inspection fails or confirmation is disabled; no destructive writes occur; live bills and DB remain untouched. |
| Older schema unable to inspect | Live has 2 bills. Staged DB lacks `categories` or its `type` column. Entry has 1 bill. | Unavailable: could not verify recurring bill compatibility with this older backup format. Never displays `0`. | Pending product decision (block or warn-and-review) | Does not infer zero. No silent clear; confirmation requires the approved policy. |
| Preview mismatch | Preview showed Replace with 1 valid, `0` skipped. During confirm, revalidation against restored live DB yields 0 valid, `1` skipped (or different mode). | Warning: restore result no longer matches preview; review updated counts before continuing. | Blocked until renewed review | Aborts/rolls back before finalizing mismatched schedule replacement; live state matches recovery snapshot. |
| Rollback | Live has 2 bills. Preview showed Replace with 1 valid, `0` skipped. Confirm starts, DB/receipts swap succeeds, then schedule apply fails mid-restore. | Standard restore failure message after rollback completes. | Eligible initially; failed at confirm | Rollback restores DB, receipts, settings, and local schedules via `recoveryCopy.hasRecurringSnapshot`, then resumes worker. Live 2 bills remain intact. |

## 5. Validation and open questions

- **Synthetic usability check (design validation):** Before implementation ships, test the proposed preview copy with synthetic scenarios (no real wallet data) covering Absent entry, Present empty, All orphaned, Duplicate ID + orphan, Invalid payload, Older schema unavailable, and Preview mismatch. Before confirming, participants must correctly predict:
  1. Whether existing local bills are retained or replaced.
  2. How many schedules will remain after restore.
  3. How many schedules are skipped (`skippedCount`).
- **Rollout blockers:** Block rollout if participants misread Absent entry as deleting local bills, misread Present empty or All orphaned as retaining local bills, confuse raw duplicate entries with the deduplicated restore count, or interpret an inspection error/unavailable state as zero bills.
- **Ten-locale and accessibility review:** Localize all preview strings and plurals across all 10 display languages (`vi`, `en`, `ja`, `ko`, `zh-CN`, `th`, `fr`, `de`, `es`, `pt`). Verify screen-reader reading order announces outcome mode (Retain vs Replace vs Unavailable/Invalid), valid count, and skipped count in words, and conveys destructive zero-replacement warnings with text rather than color or icon placement alone.
- **Locked product decisions (implemented):**
  1. **Destructive zero replacements (`Present empty` and `All orphaned`):** Require an explicit acknowledgment checkbox on the Restore confirmation dialog before enabling Confirm.
  2. **Older schemas (`Unavailable` when staged `categories` or `categories.type` cannot be inspected):** Allow restore only after an explicit “cannot preview recurring bills” warning + acknowledgment checkbox (never infers `0`, preserving legacy backup recovery).
  3. **Invalid payloads:** Hard-block confirmation before any destructive write (no checkbox override).
  4. **Privacy scope:** Preview remains strictly count-only (no schedule names, amounts, category names, or `pendingId`s).
- **Future implementation test gates (do not run for this design study):**
  - `.\gradlew.bat :core:testDebugUnitTest --tests "*RecurringScheduleBackupCodecTest"`
  - `.\gradlew.bat :feature:security:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.example.student_wallet.feature.security.backup.WalletBackupManagerTest"` (on a disposable emulator)
  - `node scripts/check-locale-parity.mjs`
- **Maintenance notes:** Recheck preview semantics whenever `RecurringScheduleBackupCodec`, category table migrations, the empty-export omission policy, or recovery/rollback boundaries change. Keep previews free of bill names, amounts, and device-local `pendingId`s unless explicitly approved.
