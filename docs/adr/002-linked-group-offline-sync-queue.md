# ADR 002: Offline-First Linked-Group Sync Queue

- **Status**: Accepted & Implemented (Plan `044` — Stage 1 Server Idempotency + Stage 2 Android Outbox & WorkManager)
- **Date**: 2026-12-26
- **Scope**: `:feature:group` (`sync/`) and `server/` (`linked_expenses`, `linked_settlements`)

## 1. Context & Problem

Linked (Online) Groups currently execute direct HTTP mutations in `GroupSyncApiClient` (`POST /api/groups/:groupId/expenses`, `POST /api/groups/:groupId/settlements`, and `POST /api/groups/:groupId/settlements/offline-confirm`) with no local persistence or retry queue. On offline or flaky campus Wi-Fi connections, mutations fail immediately and must be manually re-entered by the user.

Two codebase facts drive this design:

1. **Duplicate-write hazard on retry**: In `server/src/db.ts`, neither `linked_expenses` (lines 84–97) nor `linked_settlements` (lines 108–128) defines a `client_mutation_id` column or unique index. If a client blindly retries a `POST` after a read timeout where the server actually committed the write, duplicate expenses or duplicate settlements are inserted.
2. **Exception hierarchy gotcha in Android client**: In `feature/group/src/main/java/com/example/student_wallet/feature/group/sync/GroupSyncApiClient.kt:13-16`, `GroupSyncApiException(val statusCode: Int, override val message: String)` **subclasses `IOException`**. Any future drain worker catching exceptions to classify delivery outcomes MUST catch `GroupSyncApiException` **before** catching generic `IOException`, otherwise HTTP `4xx` / `401` errors would be misclassified as retryable transport failures.

## 2. Protocol Design — Idempotency Keys (`Idempotency-Key` / `clientMutationId`)

- Every offline-enqueued mutation is assigned a client-generated UUIDv4 `mutationId` at enqueue time (before the first network attempt).
- The client sends this key both as the HTTP `Idempotency-Key` header and/or the `clientMutationId` JSON field on mutation `POST` requests.
- Server schema adds `client_mutation_id TEXT` (nullable) to both `linked_expenses` and `linked_settlements` with partial unique indexes:

  ```sql
  CREATE UNIQUE INDEX IF NOT EXISTS idx_linked_expenses_group_mutation
    ON linked_expenses (group_id, client_mutation_id)
    WHERE client_mutation_id IS NOT NULL;

  CREATE UNIQUE INDEX IF NOT EXISTS idx_linked_settlements_group_mutation
    ON linked_settlements (group_id, client_mutation_id)
    WHERE client_mutation_id IS NOT NULL;
  ```

- Using `WHERE client_mutation_id IS NOT NULL` keeps the migration backward-compatible with older Android clients that send `null` / omit the field.
- When a `POST` replays an existing `(group_id, client_mutation_id)`, the server MUST NOT insert a duplicate row. Instead, it returns HTTP `200` with the existing `buildGroupDetail(...)` payload (wrapped in the route's standard response shape for settlement endpoints).
- **Safety gate**: Automatic retry of `POST /api/groups/:groupId/expenses` or `POST /api/groups/:groupId/settlements` MUST NOT be enabled in production until Stage 1 (server `client_mutation_id` columns and unique indexes) is deployed.

## 3. Outbox State Machine & Retry Policy

### States

- `QUEUED`: Ready to send once `nextAttemptAtMillis <= nowMillis` and it is head-of-line for its `groupId`.
- `IN_FLIGHT`: Currently dispatched over HTTP; blocks subsequent mutations in the same `groupId`.
- `ACKED` (pruned): Server returned `2xx`; entry is removed from the queue immediately, unblocking the next entry for that `groupId`.
- `FAILED_RETRYABLE`: Transient failure; retained with incremented `attemptCount` and scheduled `nextAttemptAtMillis` using capped exponential backoff.
- `PAUSED_AUTH`: Server returned `401`; queue pauses for re-authentication without discarding entries or incrementing `attemptCount`. On re-auth, `PAUSED_AUTH` entries return to `QUEUED` with `nextAttemptAtMillis = nowMillis`.
- `FAILED_TERMINAL`: Non-retryable client/conflict error or exhausted retry budget; preserved with `lastError` for UI banner inspection, dismiss, or edit.

### HTTP & Error Classification

| Result | Transition | Attempt Counter | Notes |
| --- | --- | --- | --- |
| `2xx` | `ACKED` (removed) | n/a | Unblocks next queued mutation for the same `groupId`. |
| `401` | `PAUSED_AUTH` | unchanged | Pause queue until re-auth; do not discard or burn retries. |
| `400`, `403`, `404`, `409`, `422` | `FAILED_TERMINAL` | unchanged | Preserve server error message for UI banner. |
| `408`, `429`, `5xx`, non-HTTP `IOException` | `FAILED_RETRYABLE` (or `FAILED_TERMINAL` at `maxAttempts`) | `+1` | Schedule capped exponential backoff; max `8` attempts before surfacing manual retry. |
| Any other unexpected `GroupSyncApiException` status | `FAILED_TERMINAL` | unchanged | Fail closed rather than blindly retrying unknown responses. |

*Note on exception mapping*: Catch `GroupSyncApiException` before `IOException` because `GroupSyncApiException` extends `IOException`.

### Backoff Schedule & Ordering

- Base delay: `5_000L` (5s), multiplier: `3x`, cap: `300_000L` (5m), `maxAttempts = 8`.
- Delay progression (`backoffMillis(attempt)`): `5s`, `15s`, `45s`, `135s` (~2m15s), `300s` (5m cap) for attempts 5–7 (plan summary: `5s, 15s, 45s, 2m, 5m`); attempt 8 flips to `FAILED_TERMINAL`.
- **Strict per-group FIFO**: At most one head-of-line entry per `groupId` may be dispatched at a time. If a group's head entry is `IN_FLIGHT`, `FAILED_TERMINAL`, `PAUSED_AUTH`, or waiting for `nextAttemptAtMillis > nowMillis`, later entries for that same `groupId` MUST NOT leapfrog it. Different `groupId`s drain independently.

## 4. Conflict & Security Boundaries

- **Server authority**: The server remains authoritative for group membership (`403` if removed), settlement confirmation races (`409` if already confirmed or rejected), and SHA-256 `verification_hash` generation.
- **Backup & account-switch isolation**: The local outbox store MUST be excluded from Android Auto Backup and device-to-device transfer in both `app/src/main/res/xml/backup_rules.xml` and `app/src/main/res/xml/data_extraction_rules.xml` (mirroring the exclusion of `student_wallet_group_sync.xml`), and MUST be wiped on sign-out to prevent cross-account mutation replay.
- **Large attachments**: Proof images (`proofImageBase64`) MUST be stored as private app-cache file paths referenced by the outbox record and read/encoded only during upload — NOT inlined as multi-MB strings in Preferences DataStore or Room rows.

## 5. Transport & Triggering

- Drain the outbox via a WorkManager `OneTimeWorkRequest` constrained with `NetworkType.CONNECTED`.
- Trigger an immediate foreground drain attempt on `GroupSyncViewModel` resume/refresh when signed in and network is available.
- Keep the reducer (`LinkedMutationQueueReducer`) pure Kotlin with zero Android, WorkManager, or network imports so state transitions stay deterministically unit-testable on the JVM.

## 6. Staged Rollout Plan

1. **Stage 1 (Server idempotency)**: Add `client_mutation_id` columns and partial unique indexes to `linked_expenses` and `linked_settlements` in `server/src/db.ts`, update route handlers in `server/src/routes/groupRoutes.ts` to accept `Idempotency-Key` / `clientMutationId` and return HTTP `200` with existing `buildGroupDetail(...)` on replay, and add server tests verifying duplicate replay suppression.
2. **Stage 2 (Android persistent outbox & worker)**: Add a persistent outbox store (Room table or encrypted JSON file excluded from backup and cleared on sign-out) backed by `LinkedMutationQueueReducer`, wire a WorkManager `NetworkType.CONNECTED` drain worker into `GroupSyncViewModel`, store settlement proof images as private cache file references, and surface a `"Pending sync (N)"` badge plus terminal-error retry/dismiss controls in the Linked Groups UI.
