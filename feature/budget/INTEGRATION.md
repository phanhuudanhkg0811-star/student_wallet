# Budget feature: independent implementation

Branch: `codex/budget-independent-features`, based on `dev`.

## Available now

- 07: Multiple saved inclusive date periods (each up to 366 days), switching without discarding previous limits/history, planned income, category limits with Slider, validation, remaining budget and daily safe spending. Expenses are read from the existing `TransactionRepository`, ignoring soft-deleted and future transactions. Daily safe spending uses all expenses in the selected period, not just allocated categories; divides the nonnegative remainder by remaining inclusive days. Planned income is explicitly entered; it is not assumed to be wallet balance.
- 09: Locally saved planning goals, simulated deposits, progress and forecast using a user-specified daily saving amount. A locally authored Lottie confetti animation and completion message are displayed at 100%. These deposits never change wallet balance.
- 10: Per-category alert switches and 80/90/100 threshold engine, displaying the highest newly reached tier. A button requests Android 13+ notification permission and sends local notifications; acknowledgement or successful dispatch consumes lower tiers too and persists per category/period. Denied permissions or blocked channels leave alerts unconsumed. No automatic background alerts yet.
- 11: Long-press drag between allocation cards or accessible source/destination buttons, amount validation against unspent funds, conserved allocation total, persisted history. Changes are saved as a single planning snapshot.
- 25: Interactive Canvas Donut, stacked weekly bars, daily trend with zero-filled dates, category filtering and transaction details. These read real expense data. No synthetic financial transactions are inserted.
- 08: Conservative VND text parser, explicit debit/credit recognition, allowlist parameter, SHA-256 fingerprint, review/edit UI and local review acknowledgement. UI is a text harness with a synthetic source package; it is not verified support for any bank. Unknown or ambiguous notifications require manual review.

Planning drafts are stored separately in feature-owned `SharedPreferences` JSON, versioned by file name. IO happens off the main thread. State survives navigation/restart. Corrupt data is not overwritten. This is interim draft storage, not the final shared Room budget schema. It is not included in `.wallet` backups.

## Integration work intentionally pending

1. Danh + Chinh: agree on Budget/Allocation/Goal/Deposit/Reallocation entities, DAO/repository, Room migration and atomic wallet transfer semantics. Move draft persistence behind the final shared repository and decide whether/how drafts migrate.
2. Viet + Chinh: clarify time zone, income rules, group spending attribution, edit/delete/undo semantics and saving transfers excluded from expenses. Current amounts are treated as VND; currency preferences do not convert these amounts.
3. Danh: connect actual monthly budget to widget and audit. Neither feature is imported here. Agree navigation and lifecycle scheduling for automatic background alerts. Local platform notification delivery and its permission request already live in the budget module.
4. 08: connect `NotificationListenerService`, package selection/allowlist, Android manifest and system notification-access settings with Danh. Obtain anonymized real samples for 2–3 banks and extend parser/tests. No notification access is requested in this branch.
5. Viet: connect reviewed bank drafts to final transaction entry and persist source identity; define cross-source duplicate checks. Current fingerprint only identifies the same source/key/content. It does not claim to deduplicate bank messages against imports/manual entries, nor different notification IDs for the same transaction.
6. Complete full notification/background/device QA after the integrations are agreed.

## Local checks

`./gradlew :feature:budget:testDebugUnitTest :app:assembleDebug`

Tests cover period boundaries, overspending, allocation constraints, transfer conservation, alert tiers, forecasting, chart gaps, parser ambiguity, signed amount vs balance, source allowlist and fingerprint behavior.
