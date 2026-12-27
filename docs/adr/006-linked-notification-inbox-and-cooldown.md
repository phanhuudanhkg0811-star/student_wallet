# ADR-006: Linked Notification Inbox & Reminder Cooldown

- **Status**: Implemented (server inbox + 90-day pruning + Android `LinkedNotificationInboxSheet` across 10 locales in Plan `071`)
- **Date**: 2026-12-26
- **Related**: `server/src/db.ts`, `server/src/routes/authRoutes.ts`, Plan `032` (`remindLimiter`), Plan `046`

## 1. Context

`push_notifications` in `server/src/db.ts` already records every remote push event (`EXPENSE_ADDED`, `MEMBER_JOINED`, `PAYMENT_REMINDER`, `SETTLEMENT_*`) with index `idx_push_notifications_user(user_id, created_at DESC)`, but the table is currently write-only. Users who were offline or dismissed a system banner cannot review missed payment reminders or pending 2-way receipt requests.

## 2. API Contract

1. **`GET /api/auth/me/notifications?limit=30`** (`requireAuth`):
   - `limit` is clamped to `1..50` (default `30` on missing/invalid input).
   - Scoped strictly to `req.auth!.userId`.
   - Returns `{ notifications: NotificationItem[], unreadCount: number }`.
   - Each `NotificationItem` contains `{ id, groupId, eventType, title, body, deliveryStatus, createdAt, readAt }` — internal `error_message` values are NEVER exposed.
2. **`POST /api/auth/me/notifications/read`** (`requireAuth`):
   - Optional body `{ notificationIds?: number[] }` (validated via `zod`: max 100 positive ints).
   - Always filters `WHERE user_id = ? AND read_at IS NULL` to prevent cross-user IDOR.
   - Returns `{ ok: true, updatedCount, unreadCount }`.

## 3. Reminder Cooldown Policy

Builds directly on Plan `032`'s sliding-window limiters on `POST /api/groups/:groupId/remind` (5 reminders / 15 min per creditor→group→debtor pair, 15 / 15 min per actor). A future UI iteration can surface a local cooldown badge derived from the most recent `PAYMENT_REMINDER` entry returned by the inbox endpoint.

## 4. Follow-up Android UI Plan

- Add a notification bell button with `unreadCount` badge in `LinkedGroupWorkspace`.
- Render a modal bottom sheet listing recent alerts with deep-link navigation to the target group and a "Mark all read" action (localized across all 10 languages).
- Optionally add a server retention job pruning `push_notifications` rows older than 90 days.
