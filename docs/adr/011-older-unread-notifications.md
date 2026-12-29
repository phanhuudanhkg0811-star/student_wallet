# ADR 011: Access to older unread linked notifications

- **Status**: Accepted & Implemented
- **Date**: 2026-12-29
- **Scope**: Linked notification inbox contract and client pagination (`server/`, `:core`, `:feature:group`)
- **Related**: [ADR-006](006-linked-notification-inbox-and-cooldown.md) (`docs/adr/006-linked-notification-inbox-and-cooldown.md`), `server/src/db.ts`, `server/src/index.ts`, `server/src/routes/authRoutes.ts`, `AccountAuthApiClient.kt`, `GroupSyncViewModel.kt`, `LinkedNotificationInboxSheet.kt`

## 1. Context & Problem

[ADR-006](006-linked-notification-inbox-and-cooldown.md) (lines 3, 13–18) defines the account-scoped linked notification inbox backed by `push_notifications` with a 90-day retention job, strict `req.auth!.userId` scoping, a 1..50 row limit, and no exposure of internal `error_message` fields.

Today, a student with **31 notifications** where only the oldest item is unread sees a badge of `1`, yet every row visible in the sheet is already read. Tracing the 31-notification case across the stack shows why the oldest unread row is unreachable without clearing the entire badge:

1. **Server (`server/src/routes/authRoutes.ts:563–601`)**: `GET /api/auth/me/notifications` defaults invalid/missing `limit` to `30`, clamps valid values to `1..50`, and queries `WHERE user_id = ? ORDER BY created_at DESC, id DESC LIMIT ?`. Separately, it computes `unreadCount` with `SELECT COUNT(*) AS cnt FROM push_notifications WHERE user_id = ? AND read_at IS NULL`, which counts every retained unread row—including row 31.
2. **Server read endpoint (`server/src/routes/authRoutes.ts:604–641`)**: `POST /api/auth/me/notifications/read` validates `{ notificationIds?: number[] }` (max 100 positive ints), marks all unread rows for the user when `ids === undefined`, marks only the matching owned unread rows when `ids.length > 0`, leaves rows unchanged when `ids.length === 0`, and returns `{ ok: true, updatedCount, unreadCount }`.
3. **Retention (`server/src/index.ts:40–44`)**: `RETENTION_MS = 90 * 24 * 60 * 60 * 1000` prunes `push_notifications` rows older than 90 days daily (and on startup), so expired notifications may already have been deleted before a user pages back to them.
4. **API client (`core/src/main/java/com/example/student_wallet/core/account/AccountAuthApiClient.kt:176–222`)**: `getNotifications` applies `limit.coerceIn(1, 50)` and calls `GET /api/auth/me/notifications?limit=$clamped`. `markNotificationsRead` treats a Kotlin `null` list by omitting `notificationIds` from the JSON body, and returns `0` locally without a network write when `notificationIds` is an empty list.
5. **ViewModel (`feature/group/src/main/java/com/example/student_wallet/feature/group/sync/GroupSyncViewModel.kt:554–627`)**: `refreshNotifications()` always requests `limit = 30`. Both refresh and read acknowledgements serialize inside `inboxMutex`, check `isCurrentInboxSession(session)` (matching `token`, `serverUrl`, and `user?.id`), and guard `unreadNotificationCount` updates on writes with `write == latestInboxWrite`. Opening a single notification (`lines 629–648`) updates the row and decrements the badge optimistically, enqueues a write for `listOf(item.id)`, and navigates immediately to `openGroupDetail(groupId)`.
6. **UI sheet (`feature/group/src/main/java/com/example/student_wallet/feature/group/sync/LinkedNotificationInboxSheet.kt:38–151`)**: Enables the `Mark all` button whenever `unreadCount > 0` (line 60) and renders only `items(notifications, key = { it.id })` (line 89), with no action to load older notifications.

In the 31-notification case, the student sees rows 31..2 (all read), `unreadCount` is `1`, row 1 is invisible, and the only enabled control for clearing the badge is `Mark all`—which acknowledges row 1 unseen.

This proposal does **not** change authentication, 90-day retention, reminder cooldown, notification delivery, `POST /api/auth/me/notifications/read` semantics, or existing ordering guarantees. It is a design study only; no source, test, schema, localization, dependency, or service files change under this ADR.

## 2. Options

Raising the fixed `limit` (for example, from 30 to 50 or 100) only moves the cutoff; a student with 51 or 101 notifications hits the same unreachable-unread failure mode while increasing every routine refresh payload. The three real options are compared below:

| Option | Discovery effort | Accessibility | Offline behavior | Server cost |
| --- | --- | --- | --- | --- |
| **Keep current sheet** (fixed `limit = 30`) | Oldest unread row past position 30 is unreachable; user can only use `Mark all` blindly. | Badge count contradicts visible list with no remediation path or explanation. | Shows last fetched head only; no change. | Lowest (one capped query per refresh). |
| **Unread filter** (add unread-only view or toggle) | Fast jump to unread items within the retained window, but hides read context and still requires pagination once unread count exceeds 50 (e.g., 51 unread). | Adds filter mode state and announcements; users switching tabs must track whether they are seeing all items or only unread items. | Cannot inspect uncached unread rows while offline; needs a separate filtered cache/list or re-fetch. | Low per filtered query, especially with partial index `idx_push_notifications_user_unread` (`server/src/db.ts:191–193`), but adds a second query mode and does not solve browsing older read items. |
| **Cursor pagination** (with explicit load-older action) | Predictable chronological review: student taps **Load older** to reach row 31, row 51, or any retained row without hiding read items. | Simple linear list with one explicit button at the bottom, clear loading/error/end states, and straightforward focus handling. | Already-loaded pages remain visible; tapping **Load older** offline fails safely with retry and keeps loaded rows intact. | Small, bounded queries (`<= 50` rows) using keyset continuation; initial head refresh cost is unchanged. |

### Provisional recommendation and rejection conditions

**Provisional recommendation**: Adopt **cursor pagination** with an explicit **Load older** action as the smallest backwards-compatible change that eliminates any finite reachability cutoff for both unread and read retained items while preserving existing global `unreadCount` and `Mark all` semantics.

Reject or revisit this choice if any of the following occur:
- **High discovery friction in usability testing**: students regularly have hundreds of read notifications separating them from a few unread reminders, making repeated **Load older** taps tedious (in which case an unread filter may be proposed as a follow-up ADR layered on top of cursor pagination).
- **Changed retention or visibility policy**: the server stops pruning at 90 days or introduces per-group/per-role filtering inside the inbox.
- **Any requirement violating existing invariants**: a proposal requiring cross-account cursors, automatic mark-read on page view, or narrowing `Mark all` to only visible rows must be rejected or escalated separately.

## 3. Recommendation

### 3.1 Backwards-compatible GET contract

Extend `GET /api/auth/me/notifications` (`requireAuth`) with an optional `cursor` query parameter and an optional `nextCursor` response field:

```text
GET /api/auth/me/notifications?limit=30[&cursor=<opaque>]
-> 200 {
     notifications: NotificationItem[],
     unreadCount: number,
     nextCursor?: string | null
   }
```

Contract rules:
- **Actor scoping**: Every query filters strictly by `WHERE user_id = ?` using `req.auth!.userId`. The cursor **never** carries or overrides `user_id`; replaying another user's cursor only queries the caller's own rows at that `(created_at, id)` boundary.
- **Ordering and strict continuation**: Retain `ORDER BY created_at DESC, id DESC`. When `cursor` is provided and decoded to `{ createdAt, id }`, add:
  ```sql
  AND (created_at < ? OR (created_at = ? AND id < ?))
  ```
  Because `(created_at, id)` is strictly unique (`id` is `INTEGER PRIMARY KEY AUTOINCREMENT` in `server/src/db.ts:157`), rows sharing identical `created_at` timestamps are never duplicated or skipped across pages.
- **Limit cap and end-of-list**: Keep `limit` defaulted to `30` on missing/invalid input and capped to `1..50`. Query `limit + 1` rows; if more than `limit` rows come back, return the first `limit` rows and set `nextCursor` from the last returned row. Otherwise return `nextCursor: null` (end-of-list).
- **Opaque cursor & invalid input**: Encode `{ createdAt, id }` as an opaque token (e.g., versioned base64url). Validate that decoded `createdAt` is a finite non-negative integer and `id` is a positive safe integer. Reject malformed, truncated, or wrong-version cursors with HTTP `400` and a generic safe error message—never silently reset to page 1 and never leak parser, SQL, or stack details.
- **No internal fields**: Keep the existing `NotificationItem` projection (`id`, `groupId`, `eventType`, `title`, `body`, `deliveryStatus`, `createdAt`, `readAt`). Internal `error_message` / `errorMessage` values are never exposed.
- **Global unread count on every response**: Continue computing `unreadCount` with `SELECT COUNT(*) AS cnt FROM push_notifications WHERE user_id = ? AND read_at IS NULL` so every page reflects the caller's current global unread count across all retained rows.
- **Legacy server compatibility**: In `:core`, parse `nextCursor` with optional/nullable handling so a **Legacy server** that omits the field maps to `null`. When `nextCursor == null`, the client hides **Load older** and treats the loaded rows as the full available list.
- **Retention behavior**: The server's **90-day** pruning job (`server/src/index.ts:40–44`) may delete older rows before or between page requests. Keyset continuation (`<`) degrades cleanly with no offset drift: if rows older than the cursor were pruned, the next request returns fewer rows (or empty) and `nextCursor: null`. If a specific row disappears after it was fetched, tapping **Mark all** or opening it updates zero rows without failing.

### 3.2 Read endpoint and copy semantics

`POST /api/auth/me/notifications/read` remains unchanged (`server/src/routes/authRoutes.ts:604–641`):
- **Omitted `notificationIds`** (Kotlin `null`): Marks all unread rows for `req.auth!.userId` **at write time**, across the entire retained inbox including unseen older pages.
- **Non-empty `notificationIds`**: Marks only unread rows owned by `req.auth!.userId` whose `id` is in the list.
- **Empty `notificationIds` (`[]`)**: Performs no database write and returns the real server `unreadCount`. An empty list must never clear the badge. Note that `AccountAuthApiClient.kt:214` currently returns `0` locally without a request when given an empty list; callers must never pass an empty list to clear or overwrite `unreadNotificationCount`.
- **No passive acknowledgements**: Opening the inbox sheet or fetching/appending a page alone acknowledges nothing.

Copy for `Mark all`:
- Existing labels (`values-en/strings_group.xml:475`: `"Mark all read"`, `values/strings_group.xml:493`: `"Đánh dấu đã đọc tất cả"`) should be clarified via localized wording or supporting helper/dialog copy so students understand it marks **all unread notifications across the entire retained inbox**, including older items not yet loaded. All new and updated strings must exist across all 10 display languages (`vi`, `en`, `ja`, `ko`, `zh-CN`, `th`, `fr`, `de`, `es`, `pt`).

### 3.3 Ordering, concurrency, and session isolation

Keep the existing `:feature:group` coordination primitives (`inboxMutex`, `latestInboxWrite`, `isCurrentInboxSession`) and add an inbox generation counter (`inboxGeneration`) incremented on every head refresh, `Mark all`, account switch, **Server switch**, and sign-out:

- **Single-flight append**: `loadOlderNotifications()` is a no-op if a load-older request is already in flight or if `nextCursor == null`. Repeated taps issue at most one HTTP request.
- **Deduplication by ID**: When appending a page, filter out any item whose `id` is already present in the current list, then preserve strict `created_at DESC, id DESC` order. (A new push inserted before a load-older request can otherwise shift rows without duplicating them.)
- **Head refresh supersedes older pages**: Calling `refreshNotifications()` cancels any active load-older job, increments `inboxGeneration`, replaces `notifications` with the new head page, resets `nextCursor` to the head response's cursor, and clears any load-older error state. A **Late page** from a prior generation is ignored completely.
- **Session and server isolation**: Capture `session` (`token`, `serverUrl`, `user?.id`) and `generation` before starting a load-older call. Check `isCurrentInboxSession(session)` and `generation == inboxGeneration` both before issuing the request inside `inboxMutex` and after awaiting the response. On account switch, **Server switch** (even when both servers use identical row IDs like `1` or `101`), or sign-out, `cancelAllReadJobs()` cancels both head refresh and load-older jobs, increments `inboxGeneration`, clears `notifications`, `unreadNotificationCount`, `nextCursor`, and local read overrides, and ignores any late response.
- **Preserving write ordering and navigation**:
  - Serialized acknowledgements remain guarded by `inboxMutex`.
  - Optimistic badge decrements and `latestInboxWrite` continue to prevent an older write response from overwriting a newer optimistic badge.
  - A **Late page** must never revive items that were marked read locally (either by `Mark all` or by `openNotification`) and must never replace a newer `unreadCount` (only update `unreadNotificationCount` from a page response when `write == latestInboxWrite` and no newer write or generation superseded it).
  - Failed writes keep optimistic UI until the next head refresh reconciles state from the server.
  - Group navigation (`openGroupDetail(groupId)`) stays immediate and never waits on `inboxMutex`.
- **Index note**: Existing `idx_push_notifications_user(user_id, created_at DESC)` (`server/src/db.ts:175`) already covers `user_id` and `created_at DESC`; adding `id DESC` to the index is an optional future optimization if inbox sizes warrant it, not a prerequisite for correctness.

### 3.4 UI, accessibility, and usability gate

- **Footer action**: Render a localized **Load older** button below the notification rows when `nextCursor != null`. While loading, disable repeated taps and show a progress indicator with localized loading text.
- **Retry UX**: If loading older rows fails (e.g., offline or transient HTTP error), keep all already-loaded rows and the current `nextCursor` intact, and show an inline error message with a localized **Retry** action inside the footer so the group hub is never disrupted.
- **Accessibility focus**: Use screen-reader announcements / focus cues when older items finish loading (announcing the count appended or that no more older notifications exist) and keep focus reachable on the **Load older** / **Retry** control with standard touch target sizing. Do not rely on color alone to distinguish unread rows from read rows.
- **Localization**: Provide localized labels for load-older, loading, retry, load-older failure, end-of-list (if shown), and clarified mark-all text across all 10 display languages.
- **Explicit usability gate**: In the 31-notification case with only row 1 unread, the student must be able to open the sheet, activate **Load older**, inspect row 1, and tap it to mark only row 1 read—without marking any other row read.

## 4. Worked cases

All cases assume authenticated owner A unless stated otherwise, `limit = 30`, and existing ordering `created_at DESC, id DESC`. Synthetic IDs `1..N` are ordered oldest (`1`) to newest (`N`).

| Case | Synthetic inputs | Response order / server behavior | Visible IDs | Badge (`unreadCount`) | Permitted writes |
| --- | --- | --- | --- | --- | --- |
| **31 notifications, oldest unread** | IDs `1..31`; only ID `1` has `read_at = null`. | Page 1 returns `31..2`, `nextCursor` at `(t_2, 2)`, `unreadCount = 1`. Page 2 returns `[1]`, `nextCursor = null`, `unreadCount = 1`. | After page 1: `31..2`. After **Load older**: `31..1`. | `1` throughout paging; becomes `0` only after opening ID `1` or tapping `Mark all`. | None on page open/append. Opening ID `1` writes `notificationIds: [1]`. |
| **51 unread** | IDs `1..51`, all unread. | Page 1 (`limit=30`) returns `51..22`, `nextCursor` at `22`. Page 2 returns `21..1`, `nextCursor = null`. All responses return `unreadCount = 51`. | After page 1: `51..22`. After page 2: `51..1`. | `51` until user acts. | None on paging; `openNotification(k)` writes `[k]`; `Mark all` omits `notificationIds` and marks all 51. |
| **Timestamp ties** | IDs `1..32` all share `created_at = 1000`. | Page 1 orders by `id DESC` and returns `32..3`, `nextCursor` encodes `(1000, 3)`. Page 2 filters `created_at < 1000 OR (created_at = 1000 AND id < 3)` and returns `[2, 1]`, `nextCursor = null`. | After page 2: `32..1` (no duplicate, no skip). | Matches count of unread among all 32 rows. | None on paging. |
| **Push during append** | Page 1 loaded `31..2` (`nextCursor = (t_2, 2)`). New ID `32` arrives before page 2 request. | Page 2 strictly continues before `(t_2, 2)` and returns `[1]`, `nextCursor = null`, `unreadCount` includes ID `32`. Push also triggers head refresh in `AccountPushEventBus` (which supersedes older page if it runs first). | Either `31..1` (before head refresh settles, deduplicated) or `32..3` (after head refresh supersedes). | Reflects server `unreadCount` including ID `32` once settled. | None on push or paging. |
| **Repeated tap** | User double-taps **Load older** while page 2 is in flight, or double-taps unread ID `1`. | Load-older single-flight ignores the second tap (1 GET). Duplicate `openNotification(1)` sees `isUnread == false` after first optimistic update (1 POST). | `31..1` (no duplicate rows). | Single decrement on opening ID `1`; unchanged on repeated load-older tap. | At most one `POST` for `[1]`. |
| **Mark-all racing a late page** | Page 2 for `unread` ID `1` is in flight when user taps `Mark all`. `Mark all` finishes with `0` unread; **Late page** resolves afterward carrying ID `1` with `readAt = null` and `unreadCount = 1`. | `Mark all` increments `inboxGeneration`, sets `latestInboxWrite`, marks loaded rows read, and sets badge to `0`. **Late page** fails the generation check and is dropped. | Loaded rows remain marked read; ID `1` is not revived as unread. | Stays `0`. | Only the single `Mark all` `POST` with omitted `notificationIds`. |
| **Failed write** | User opens unread ID `1`; optimistic UI sets row read and badge `0`; `POST` fails with `IOException`. | Optimistic state stays until the next head refresh, which fetches server truth (`ID 1` still unread, `unreadCount = 1`). | Before refresh: `1` shown read. After refresh: `1` shown unread again. | `0` optimistically, reconciled to `1` on head refresh. | Failed `POST [1]`; no automatic retry loop. |
| **Pruned row** | **Pruned row** ID `1` is older than 90 days and removed by retention job between page 1 (`31..2`) and page 2. | Page 2 query with cursor `(t_2, 2)` returns `[]`, `nextCursor = null`, `unreadCount = 0`. If ID `1` was already visible before pruning, `POST [1]` returns `updatedCount = 0`, `unreadCount = 0`. | `31..2` with **Load older** hidden. | `0` (pruned unread row no longer counted). | None on paging; zero-row update if user taps a now-pruned item. |
| **Legacy server** | **Legacy server** responds to `GET` with `{ notifications: [31..2], unreadCount: 1 }` and omits `nextCursor`. | Client parses `nextCursor = null`. Does not send `cursor` and does not crash or loop. | `31..2`; **Load older** is hidden. | `1` (known limitation of legacy server; `Mark all` copy still warns it covers all unread rows). | None on paging. |
| **Offline retry** | User has `31..2` loaded with `nextCursor = (t_2, 2)`. Network drops when tapping **Load older**. | Request fails; client retains `31..2` and `nextCursor`, shows inline error + **Retry**. When network returns, tapping **Retry** fetches `[1]`. | Failure: `31..2` preserved. After retry: `31..1`. | Unchanged during error; accurate after retry. | None on failed or retried GET. |
| **Server switch with equal IDs** | User views ID `101` (`read_at = null`) on Server A with page 2 in flight. **Server switch** connects to Server B where ID `101` exists with different content and `read_at != null`. | Session observer detects `(serverUrl, userId)` change, calls `cancelAllReadJobs()`, increments `inboxGeneration`, clears rows, badge, and `nextCursor`. Server A's late response fails `isCurrentInboxSession` and is dropped. | Empty during transition, then Server B's head page only. | Reset to `0`, then Server B's `unreadCount`. | Queued Server A writes are skipped; Server A never mutates Server B state. |
| **Unavailable group** | Notification ID `1` points to `groupId = 999` (deleted group or user removed from group; or belongs to another member). | Inbox still returns owner A's own notification row (without leaking another member's group title, expenses, or roster). Tapping ID `1` opens `openGroupDetail(999)` immediately; the group endpoint enforces membership/existence and surfaces an unavailable error without exposing foreign data. | ID `1` marked read optimistically; group detail shows existing error state. | Decremented by 1 for owner A's notification; foreign user's badge untouched. | `POST [1]` scoped strictly to owner A. |

## 5. Validation and open questions

### Future implementation tests

When implementation begins (not run during this design study), add tests following existing repository anchors:

- **Server tests** — follow `server/tests/security-and-domain.test.ts:2070–2079` (`const ctx = await startTestServer();`):
  - Two-owner isolation: Owner B replaying Owner A's `nextCursor` cannot read or acknowledge Owner A's notifications.
  - 31 notifications (oldest unread) and 51 unread across pages with `limit=30` and `limit=50`.
  - Timestamp ties ordered strictly by `created_at DESC, id DESC` with no duplicates or skips.
  - Invalid/malformed/wrong-version cursor returns HTTP `400` with no SQL/internal error leak.
  - No `error_message` or `errorMessage` field on any paged response.
  - Global `unreadCount` accuracy across pages, after pruning a row older than 90 days, and for `notificationIds: []` vs. omitted `notificationIds`.
- **Android ViewModel tests** — follow `feature/group/src/test/java/com/example/student_wallet/feature/group/sync/GroupSyncViewModelTest.kt:406–607` (`notificationInbox_oldRefreshDoesNotUndoMarkAll`, `notificationInbox_sessionSwitchSkipsQueuedOldWriteAndIgnoresOldResponse`):
  - Single-flight **Load older** ignores repeated taps and deduplicates overlapping IDs.
  - Head refresh cancels and supersedes an in-flight older page.
  - **Late page** arriving after `Mark all` or `openNotification` never revives read items or overwrites a newer `unreadCount`.
  - Failed load-older keeps loaded rows and `nextCursor`, and succeeds on retry.
  - **Legacy server** omitting `nextCursor` hides **Load older**.
  - **Server switch** with equal IDs drops late pages and skips queued old writes.
  - Failed write reconciles on next head refresh; group navigation does not wait on `inboxMutex`.
  - End-to-end reachability assertion: in a 31-notification inbox with only ID `1` unread, paging and opening ID `1` writes only `[1]`.

### Future implementation gates (do not run in this design study)

- In `server/`: `npm run typecheck` and `npm test`
- From repo root: `.\gradlew.bat :core:testDebugUnitTest :feature:group:testDebugUnitTest`
- From repo root: `node scripts/check-locale-parity.mjs`

### Outstanding product choices

1. **Confirmation for `Mark all` with unseen unread items**: Should tapping `Mark all` mark immediately with clearer button/subtitle wording, or open a lightweight confirmation dialog whenever `unreadCount` exceeds the visible unread count?
2. **Follow-up unread filter**: After cursor pagination ships, measure whether students with heavy notification volume need an optional unread-only filter chip as a separate ADR.
3. **Final copy across 10 locales**: Approve localized strings for **Load older**, loading indicator, inline retry error, and clarified `Mark all` copy across `vi`, `en`, `ja`, `ko`, `zh-CN`, `th`, `fr`, `de`, `es`, and `pt`.
4. **End-of-list UI cue**: Decide whether to show a quiet "No older notifications" footer when `nextCursor == null` after loading more than one page, or simply hide the footer.
5. **Composite tie-breaker index**: Decide whether to add `(user_id, created_at DESC, id DESC)` to `push_notifications` in a future migration once real inbox sizes justify it.

### Maintenance notes

Revisit this ADR if retention pruning (`RETENTION_MS`), session identity tracking (`serverUrl` / `userId` / `token`), notification visibility rules, or acknowledgement ordering (`inboxMutex` / `latestInboxWrite`) change. Keep linked group history and the account-wide notification inbox independently paged.
